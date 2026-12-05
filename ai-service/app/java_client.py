"""Java 侧检索客户端。

契约要点（详见 docs/contract.md）：
- **只调用 Java 的检索接口**，不直连 ES / Milvus；权限与过滤全在 Java 完成。
- 透传 Java 需要的头：`tenant-id`，以及 Java 侧要求的内部调用凭证（阶段三第 9 部分接入）。
- 本阶段只提供健康探测与单库/多库检索两三个方法，编排管线在阶段三第 9 部分接入。
"""
from __future__ import annotations

from dataclasses import dataclass
from typing import Any, Dict, List, Optional

import httpx

from app.config import Settings


@dataclass
class JavaSearchResult:
    """Java 检索返回的归一化结果。"""

    segments: List[Dict[str, Any]]
    incomplete: bool
    raw_status: int


class JavaClient:
    def __init__(self, settings: Settings) -> None:
        self._settings = settings

    def _headers(self, tenant_id: int, internal_token: str | None = None) -> Dict[str, str]:
        headers = {"tenant-id": str(tenant_id), "Accept": "application/json"}
        if internal_token:
            headers["X-Internal-Token"] = internal_token
        return headers

    async def ping(self) -> Dict[str, Any]:
        """探测 Java 是否可达（打一个无需登录的公开端点）。"""
        url = f"{self._settings.java_base}/admin-api/actuator/health"
        try:
            async with httpx.AsyncClient(timeout=self._settings.java_timeout_seconds) as client:
                resp = await client.get(url)
            return {"reachable": resp.status_code < 500, "status": resp.status_code}
        except Exception as ex:  # 网络不可达不是 500，但要让调用方看见原因
            return {"reachable": False, "error": f"{type(ex).__name__}: {ex}"}

    async def search_segment(
        self,
        tenant_id: int,
        knowledge_id: int,
        content: str,
        top_k: Optional[int] = None,
        bearer_token: Optional[str] = None,
        internal_token: Optional[str] = None,
    ) -> JavaSearchResult:
        """单库检索（对应 Java `GET /ai/knowledge/segment/search`）。

        注意：Java 侧该端点走登录用户权限；Python 侧调用时携带的是**用户身份令牌**
        （由 Java 转发），不是内部令牌——两者语义不同，见契约文档。
        """
        params: Dict[str, Any] = {"knowledgeId": knowledge_id, "content": content}
        if top_k:
            params["topK"] = top_k
        headers = self._headers(tenant_id, internal_token)
        if bearer_token:
            headers["Authorization"] = f"Bearer {bearer_token}"
        url = f"{self._settings.java_base}/admin-api/ai/knowledge/segment/search"
        async with httpx.AsyncClient(timeout=self._settings.java_timeout_seconds) as client:
            resp = await client.get(url, params=params, headers=headers)
        if resp.status_code >= 400:
            raise JavaCallError(resp.status_code, resp.text[:300])
        body = resp.json()
        data = body.get("data") or []
        # Java 契约：partialFailure 体现在每个 segment 的 incomplete 标记上
        incomplete = any(bool(item.get("incomplete")) for item in data if isinstance(item, dict))
        return JavaSearchResult(segments=data, incomplete=incomplete, raw_status=resp.status_code)


class JavaCallError(RuntimeError):
    def __init__(self, status_code: int, detail: str) -> None:
        super().__init__(f"java call failed status={status_code} detail={detail}")
        self.status_code = status_code
        self.detail = detail