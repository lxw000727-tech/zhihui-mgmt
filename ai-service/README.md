# AI 编排服务（Python / FastAPI）— 阶段三

FastAPI 服务，负责**编排**：调 Java 侧检索接口拿候选段落，调百炼生成回答。
权限校验、双引擎过滤、部门/版本过滤**全部留在 Java 侧**，本服务不直连 ES / Milvus，也不拼任何权限表达式。

## 目录

```
app/
  main.py         FastAPI 应用：/health、/v1/orchestrate、/v1/diagnostics + 鉴权依赖
  config.py       环境变量配置（内部 token 强制注入，缺失即启动失败）
  auth.py         服务间鉴权：X-Internal-Token + X-Caller-Id
  java_client.py  调用 Java 检索接口（/admin-api/ai/knowledge/segment/*）
  llm_client.py   百炼 OpenAI 兼容模式（主 deepseek-v4.1-flash / 备 qwen3.8-flash）
docs/contract.md  与 Java 侧的接口契约（先落字，后实现）
tests/            单测（鉴权正反例、健康检查、配置缺失）
```

## 本地运行

```bash
python -m pip install -r requirements.txt
export TUOPU_AI_SHARED_TOKEN=<内部令牌>      # 必填，缺失启动失败
export TUOPU_JAVA_BASE=http://127.0.0.1:48082
uvicorn app.main:app --host 0.0.0.0 --port 48090
```

## 部署（VM Docker）

`/opt/tuopu-ai-service` 由 `/opt/tuopu-compose/docker-compose.yml` 的 `ai-service` 服务构建，
端口 `192.168.150.101:48090`；内部令牌来自同目录 `.env` 的 `TUOPU_AI_SHARED_TOKEN`（不入仓）。

## 鉴权

除 `/health` 外所有端点必须带：

```
X-Internal-Token: <TUOPU_AI_SHARED_TOKEN>
X-Caller-Id: <调用方标识，如 yudao-server>
```

缺任一项或 token 不匹配 → **401**，响应体不回显期望值。终端用户上下文（userId/tenantId）
只能由 Java 侧签名后传入，本服务不信任终端直传。

## 边界（重要）

- 不直连 ES / Milvus / MySQL：一切检索走 Java 接口。
- 不实现权限规则：拿到什么段落就用什么，越权判定在 Java。
- 不新增未定版行为：模型意图/分工路由按续批十三决策卡 v2/v3 **不启用**。