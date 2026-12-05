"""服务间鉴权：X-Internal-Token + X-Caller-Id。

设计口径（阶段三第 8 部分验收）：
- 两个头都必需；token 用常量时间比较，避免时序侧信道；
- 失败一律 401，响应体**不回显**期望值，也不区分「缺头」与「token 错」；
- 终端用户上下文（userId/tenantId）不在本服务认证：只接受 Java 侧转发并签名的标识，
  本服务不校验终端身份（那是 Java 的职责），但也不信任终端直传的 userId——见 docs/contract.md。
"""
from __future__ import annotations

import hmac

from fastapi import Header, HTTPException, Request, status

from app.config import Settings

CALLER_HEADER = "X-Caller-Id"
TOKEN_HEADER = "X-Internal-Token"
# 允许的调用方：目前只有后端；后续如接入定时任务/运维脚本需在此登记
ALLOWED_CALLERS = frozenset({"yudao-server", "tuopu-ops"})


def _unauthorized() -> HTTPException:
    return HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="unauthorized")


def verify_internal_request(
    request: Request,
    token: str | None = Header(default=None, alias=TOKEN_HEADER),
    caller: str | None = Header(default=None, alias=CALLER_HEADER),
) -> str:
    """FastAPI 依赖：校验内部令牌与调用方，返回调用方标识。"""
    settings: Settings = request.app.state.settings
    if not token or not caller:
        raise _unauthorized()
    if caller not in ALLOWED_CALLERS:
        raise _unauthorized()
    if not hmac.compare_digest(token, settings.shared_token):
        raise _unauthorized()
    return caller