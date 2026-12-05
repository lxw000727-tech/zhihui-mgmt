"""鉴权与骨架端点测试（阶段三第 8 部分验收：正反例）。"""
from __future__ import annotations

import os

import pytest
from fastapi.testclient import TestClient

TOKEN = "test-internal-token"
CALLER = "yudao-server"


@pytest.fixture()
def client(monkeypatch):
    monkeypatch.setenv("TUOPU_AI_SHARED_TOKEN", TOKEN)
    monkeypatch.setenv("TUOPU_JAVA_BASE", "http://127.0.0.1:48082")
    monkeypatch.delenv("TUOPU_LLM_API_KEY", raising=False)
    from app.main import app

    with TestClient(app) as c:
        yield c


def _headers(token: str | None = TOKEN, caller: str | None = CALLER) -> dict:
    headers = {}
    if token is not None:
        headers["X-Internal-Token"] = token
    if caller is not None:
        headers["X-Caller-Id"] = caller
    return headers


def test_health_requires_no_auth(client):
    resp = client.get("/health")
    assert resp.status_code == 200
    body = resp.json()
    assert body["status"] == "UP"
    assert body["configured"] is True


def test_diagnostics_with_valid_token(client):
    resp = client.get("/v1/diagnostics", headers=_headers())
    assert resp.status_code == 200, resp.text
    body = resp.json()
    assert body["caller"] == CALLER
    assert "api_key_configured" in body["llm"]
    # 绝不回显密钥
    assert TOKEN not in resp.text


@pytest.mark.parametrize("token,caller", [
    (None, CALLER),          # 缺 token
    (TOKEN, None),           # 缺 caller
    ("wrong-token", CALLER),  # token 错
    (TOKEN, "unknown-caller"),  # caller 不在白名单
])
def test_diagnostics_rejects_bad_auth(client, token, caller):
    resp = client.get("/v1/diagnostics", headers=_headers(token, caller))
    assert resp.status_code == 401
    assert TOKEN not in resp.text


def test_orchestrate_reports_missing_java_endpoints(client):
    """第 9 部分：管线依赖未就绪时返回 503 + 缺口清单，不返回假回答。"""
    resp = client.post("/v1/orchestrate", headers=_headers(), json={
        "tenantId": 1, "userId": 9500, "query": "客户原单怎么登记", "knowledgeIds": [3]})
    assert resp.status_code == 503
    body = resp.json()
    assert body["code"] == "JAVA_DEPENDENCY_NOT_EXPOSED"
    assert body["stage"] == "quota"
    stages = {item["stage"] for item in body["requiredEndpoints"]}
    assert stages == {"quota", "precheck", "recall", "audit"}


def test_orchestrate_requires_auth(client):
    resp = client.post("/v1/orchestrate", json={
        "tenantId": 1, "userId": 9500, "query": "x", "knowledgeIds": []})
    assert resp.status_code == 401


def test_startup_fails_without_token(monkeypatch):
    """没有内部令牌时，服务必须启动失败（而不是带着空令牌对外服务）。"""
    monkeypatch.delenv("TUOPU_AI_SHARED_TOKEN", raising=False)
    from app.config import ConfigError, load_settings

    with pytest.raises(ConfigError):
        load_settings()