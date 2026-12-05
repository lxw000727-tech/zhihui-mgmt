"""AI 编排服务入口（阶段三第 8 部分：骨架 + 鉴权 + 契约自检）。

端点：
- `GET  /health`              无鉴权，容器健康检查用
- `GET  /v1/diagnostics`      需鉴权，返回 Java 连通性 + LLM 配置摘要（不含密钥）
- `POST /v1/orchestrate`      需鉴权，**第 9 部分实现**；当前返回 501 并说明原因，
                              不返回假回答（宁可明确未实现）
"""
from __future__ import annotations

import logging
from contextlib import asynccontextmanager
from typing import Any, Dict, Optional

from fastapi import Depends, FastAPI
from fastapi.responses import JSONResponse
from pydantic import BaseModel, Field

from app.auth import verify_internal_request
from app.config import ConfigError, Settings, load_settings
from app.java_client import JavaClient
from app.llm_client import LlmClient
from app.pipeline import Orchestrator, PipelineDependencyUnavailable, REQUIRED_JAVA_ENDPOINTS

logging.basicConfig(level=logging.INFO,
                    format="%(asctime)s %(levelname)s %(name)s %(message)s")
logger = logging.getLogger("ai-service")

@asynccontextmanager
async def lifespan(instance: FastAPI):
    """启动时装配配置：缺令牌直接启动失败，绝不带空令牌对外服务。"""
    try:
        settings = load_settings()
    except ConfigError as ex:
        logger.error("[startup] 配置错误：%s", ex)
        raise
    instance.state.settings = settings
    instance.state.java_client = JavaClient(settings)
    instance.state.llm_client = LlmClient(settings)
    instance.state.orchestrator = Orchestrator(settings, instance.state.java_client,
                                               instance.state.llm_client)
    logger.info("[startup] java_base=%s llm_primary=%s llm_configured=%s",
                settings.java_base, settings.llm_primary_model,
                instance.state.llm_client.configured)
    yield


app = FastAPI(title="tuopu-ai-service", version="0.1.0", lifespan=lifespan)


@app.get("/health")
def health() -> Dict[str, Any]:
    """容器健康检查：不依赖下游，只证明进程活着且配置已装配。"""
    settings: Optional[Settings] = getattr(app.state, "settings", None)
    return {"status": "UP", "configured": settings is not None}


@app.get("/v1/diagnostics")
async def diagnostics(caller: str = Depends(verify_internal_request)) -> Dict[str, Any]:
    """骨架自检：Java 连通性 + LLM 配置摘要（不含密钥）+ 调用方。"""
    settings: Settings = app.state.settings
    java = await app.state.java_client.ping()
    return {
        "caller": caller,
        "java_base": settings.java_base,
        "java_reachable": java.get("reachable", False),
        "java_detail": java,
        "llm": app.state.llm_client.describe(),
    }


class OrchestrateRequest(BaseModel):
    tenant_id: int = Field(alias="tenantId")
    user_id: int = Field(alias="userId")
    query: str
    knowledge_ids: list[int] = Field(default_factory=list, alias="knowledgeIds")
    conversation_id: Optional[int] = Field(default=None, alias="conversationId")

    model_config = {"populate_by_name": True}


@app.post("/v1/orchestrate")
async def orchestrate(payload: OrchestrateRequest,
                      caller: str = Depends(verify_internal_request)) -> JSONResponse:
    """编排入口（阶段三第 9 部分：管线骨架已按 Java 阶段对齐）。

    Prompt 组装与生成已实现；配额/前置/召回/审计四段依赖 Java 侧新增接口，
    未就绪时返回 **503 + `JAVA_DEPENDENCY_NOT_EXPOSED`**，并带上缺口清单——
    不返回假回答，也不在 Python 侧另起一套实现。
    """
    orchestrator: Orchestrator = app.state.orchestrator
    try:
        result = await orchestrator.run(
            tenant_id=payload.tenant_id, user_id=payload.user_id, query=payload.query,
            knowledge_ids=payload.knowledge_ids, conversation_id=payload.conversation_id)
    except PipelineDependencyUnavailable as ex:
        return JSONResponse(status_code=503, content={
            "code": "JAVA_DEPENDENCY_NOT_EXPOSED",
            "stage": ex.stage,
            "message": str(ex),
            "requiredEndpoints": REQUIRED_JAVA_ENDPOINTS,
        })
    return JSONResponse(status_code=200, content={
        "answer": result.answer,
        "refused": result.refused,
        "refuseReason": result.refuse_reason,
        "incomplete": result.incomplete,
        "noBasis": result.no_basis,
        "segments": result.segments,
        "model": result.model,
        "stageMs": result.stage_ms,
        "caller": caller,
    })