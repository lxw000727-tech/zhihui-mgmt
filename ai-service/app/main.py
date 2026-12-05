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
    """编排入口——**阶段三第 9 部分实现**。

    这里明确返回 501，而不是返回一个"看起来能用"的空回答：
    没有检索、没有生成、没有拒答口径之前，任何回答都是不可信的。
    """
    return JSONResponse(status_code=501, content={
        "code": "NOT_IMPLEMENTED",
        "message": "编排管线将在阶段三第 9 部分实现（当前仅骨架与鉴权）",
        "caller": caller,
        "echo": {"tenantId": payload.tenant_id, "userId": payload.user_id,
                 "knowledgeIds": payload.knowledge_ids, "queryLength": len(payload.query)},
    })