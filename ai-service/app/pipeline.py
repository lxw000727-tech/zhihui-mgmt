"""编排管线骨架（阶段三第 9 部分）。

节点与 Java 现行管线**一一对应**，便于逐段对比：

| 段 | Java 实现 | Python 侧状态 |
| --- | --- | --- |
| 0 配额 | `AiChatQuotaService.checkAndIncrement`（Redis 原子计数） | **阻塞**：Java 未暴露 HTTP 端点 |
| 1 域分类 | `AiBizDataQueryService.classifyDomain` | **阻塞**：无端点、词表不在 Python |
| 2 敏感词 | `AiSensitiveGuard.check` | **阻塞**：同上 |
| 3 业务数据 | `AiBizDataQueryService.query`（DENY/DATA） | **阻塞**：同上 |
| 4 检索 | `AiKnowledgeSegmentService.searchKnowledgeSegments`（多库统一召回，内部双路+RRF+rerank） | **阻塞**：多库入口未暴露；单库端点已含 RRF+rerank，拿不到 RRF 前候选，无法做到「同口径」 |
| 5 Prompt 组装 | `buildPrompt` + `<Reference>` 模板 | ✅ 已按 Java 模板实现 |
| 6 生成 | Spring AI ChatModel | ✅ 已实现（百炼兼容模式） |
| 7 审计 | `observabilityService.record` → `ai_query_audit` | **阻塞**：Java 未暴露 HTTP 端点 |

**为什么不在 Python 里"就近实现"这四段**：
- 配额：任务要求「仍走 Java 侧同一 Redis 计数，不许 Python 另起一套」——Python 自己连 Redis 会形成第二套计数；
- 敏感词/域分类：词表与规则在 Java 侧（DB/配置），Python 复制一份必然漂移；
- 审计：任务要求「经 Java 接口，不直写库表」；
- 检索：单库端点返回的是「已 RRF + 已 rerank 的 top5」，Python 再做跨库合并会把两次重排叠加，与 Java 口径不同。

因此本模块把「已能做的」做实（Prompt/生成/流式），把「需要 Java 暴露接口的」显式标记为
`PipelineDependencyUnavailable`（HTTP 503 + 稳定码），**不伪造等价**。
"""
from __future__ import annotations

import time
from dataclasses import dataclass, field
from typing import Any, Dict, List, Optional

from app.config import Settings
from app.java_client import JavaClient
from app.llm_client import LlmClient


class PipelineDependencyUnavailable(RuntimeError):
    """Java 侧尚未暴露管线所需接口。用稳定码对外，不降级、不伪造。"""

    def __init__(self, stage: str, detail: str) -> None:
        super().__init__(f"stage={stage} {detail}")
        self.stage = stage
        self.detail = detail


# Java 侧需新增的接口（第 9 部分阻塞项，待主审裁定方案）
REQUIRED_JAVA_ENDPOINTS = [
    {
        "stage": "quota",
        "suggest": "POST /admin-api/ai/internal/chat/quota/increment",
        "body": {"tenantId": "int", "userId": "int"},
        "note": "复用 Java 现有 Redis 原子计数，Python 不另起一套",
    },
    {
        "stage": "precheck",
        "suggest": "POST /admin-api/ai/internal/chat/precheck",
        "body": {"tenantId": "int", "userId": "int", "content": "str"},
        "note": "返回 domain / sensitive(notice) / bizData(type,text)，口径与 Java 内部完全同源",
    },
    {
        "stage": "recall",
        "suggest": "POST /admin-api/ai/internal/knowledge/recall",
        "body": {"tenantId": "int", "userId": "int", "knowledgeIds": "list[int]", "content": "str"},
        "note": "返回**RRF 前的原始候选**（每库每路 topK=20 + 元数据），供 Python 用同参数做 RRF(k=60)+gte-rerank-v2(topN=5)",
    },
    {
        "stage": "audit",
        "suggest": "POST /admin-api/ai/internal/chat/audit",
        "body": {"traceId": "str", "userId": "int", "conversationId": "int", "domain": "str",
                 "costs": "dict", "refused": "bool", "refuseType": "str"},
        "note": "写 Java 侧同一审计表（ai_query_audit），Python 不直连库",
    },
]

# 与 Java 侧同值同义的关键参数（改这里必须同步改 Java）
RRF_K = 60
RERANK_TOP_N = 5
PER_ROUTE_TOP_K = 20
REFUSAL_NO_BASIS_MARK = "NO_BASIS"


@dataclass
class RecallBundle:
    """检索结果：segments 为最终用于 Prompt 的段落（topN=5/库）。"""

    segments: List[Dict[str, Any]] = field(default_factory=list)
    incomplete: bool = False
    no_basis: bool = False


@dataclass
class OrchestrateResult:
    answer: str
    refused: bool
    refuse_reason: Optional[str]
    incomplete: bool
    no_basis: bool
    segments: List[Dict[str, Any]]
    model: str
    stage_ms: Dict[str, int]


class Orchestrator:
    def __init__(self, settings: Settings, java: JavaClient, llm: LlmClient) -> None:
        self._settings = settings
        self._java = java
        self._llm = llm

    async def run(self, tenant_id: int, user_id: int, query: str,
                  knowledge_ids: List[int], conversation_id: Optional[int] = None,
                  bearer_token: Optional[str] = None) -> OrchestrateResult:
        stage_ms: Dict[str, int] = {}

        # ===== 0 配额（阻塞）=====
        t = time.monotonic()
        await self._quota(tenant_id, user_id, bearer_token)
        stage_ms["quota"] = int((time.monotonic() - t) * 1000)

        # ===== 1-3 前置：域分类 / 敏感词 / 业务数据（阻塞）=====
        t = time.monotonic()
        precheck = await self._precheck(tenant_id, user_id, query, bearer_token)
        stage_ms["precheck"] = int((time.monotonic() - t) * 1000)
        if precheck.get("refused"):
            return OrchestrateResult(
                answer=precheck.get("notice", ""), refused=True,
                refuse_reason=precheck.get("reason", "SENSITIVE"), incomplete=False,
                no_basis=False, segments=[], model=self._settings.llm_primary_model,
                stage_ms=stage_ms)

        # ===== 4 检索（阻塞）=====
        t = time.monotonic()
        recall = await self._recall(tenant_id, user_id, query, knowledge_ids, bearer_token)
        stage_ms["recall"] = int((time.monotonic() - t) * 1000)

        # ===== 5 Prompt 组装（已实现，与 Java 模板同文）=====
        messages = self._build_messages(query, recall.segments, precheck.get("bizData"))

        # ===== 6 生成（已实现）=====
        t = time.monotonic()
        answer = await self._llm.complete(messages)
        stage_ms["generate"] = int((time.monotonic() - t) * 1000)

        # ===== 7 审计（阻塞）=====
        t = time.monotonic()
        await self._audit(tenant_id, user_id, conversation_id, query, recall, stage_ms, bearer_token)
        stage_ms["audit"] = int((time.monotonic() - t) * 1000)

        return OrchestrateResult(
            answer=answer, refused=False, refuse_reason=None,
            incomplete=recall.incomplete, no_basis=recall.no_basis,
            segments=recall.segments, model=self._settings.llm_primary_model,
            stage_ms=stage_ms)

    # ---------- 已实现 ----------

    def _build_messages(self, query: str, segments: List[Dict[str, Any]],
                        biz_data: Optional[str]) -> List[Dict[str, str]]:
        """与 Java `KNOWLEDGE_USER_MESSAGE_TEMPLATE` 同文，保证生成侧提示一致。"""
        content = query
        if segments:
            refs = "\n\n".join(
                f"<Reference>\n{seg.get('content', '')}\n</Reference>" for seg in segments)
            content = (
                "使用 <Reference></Reference> 标记中的内容作为本次对话的参考:\n\n"
                f"{refs}\n\n"
                "回答要求：\n- 避免提及你是从 <Reference></Reference> 获取的知识。\n\n"
                f"{query}"
            )
        if biz_data:
            content = (content + "\n\n<BizData>\n" + biz_data + "\n</BizData>\n"
                       "（以上为业务系统实时查询结果：回答数据类问题时必须优先依据它，"
                       "并注明统计时间；涉及金额汇总的请求请提示走敏感审批流程。）")
        return [{"role": "user", "content": content}]

    # ---------- 阻塞段：显式失败，不伪造 ----------

    async def _quota(self, tenant_id: int, user_id: int, bearer_token: Optional[str]) -> None:
        raise PipelineDependencyUnavailable(
            "quota", "Java 未暴露配额端点（AiChatQuotaService 仅内部调用）；"
                     "Python 不得自建 Redis 计数")

    async def _precheck(self, tenant_id: int, user_id: int, query: str,
                        bearer_token: Optional[str]) -> Dict[str, Any]:
        raise PipelineDependencyUnavailable(
            "precheck", "Java 未暴露域分类/敏感词/业务数据前置端点；"
                        "词表与规则在 Java 侧，Python 复制必然漂移")

    async def _recall(self, tenant_id: int, user_id: int, query: str,
                      knowledge_ids: List[int], bearer_token: Optional[str]) -> RecallBundle:
        raise PipelineDependencyUnavailable(
            "recall", "Java 多库召回未对 HTTP 暴露；单库端点返回的是已 RRF+rerank 的 top5，"
                      "Python 无法用同口径重做 RRF(k=60)+gte-rerank-v2")

    async def _audit(self, tenant_id: int, user_id: int, conversation_id: Optional[int],
                     query: str, recall: RecallBundle, stage_ms: Dict[str, int],
                     bearer_token: Optional[str]) -> None:
        raise PipelineDependencyUnavailable(
            "audit", "Java 未暴露审计写入端点；任务要求经 Java 接口写同一审计表，不直连库")