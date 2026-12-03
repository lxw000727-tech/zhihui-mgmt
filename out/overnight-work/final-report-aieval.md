# 第一部分最终报告：AI 评测与可观测

- 基线 HEAD：`0fdef1bf`（开工实测）
- 本部分提交：见文末（独立提交）
- 四模块开工基线：ERP 186 F0/E0、AI 141 F0/E0/S85、MES 230 F0/E0、system 526 F0/E85/S8
- 本部分收尾：AI **142**（+1 域准确率测试），ERP 186、MES 230、system 526/E85 不变

## 一、五步流水线与结构化日志

在 `AiChatMessageServiceImpl.sendMessage` 主链路显性拆分五步，同一 `traceId`（UUID 去横线）贯穿：

| 步骤 | 枚举 | 日志样例（同一 traceId） |
| --- | --- | --- |
| 意图 | INTENT | `[ai-trace][0323888c...] step=INTENT cost=0ms domain=null` |
| 敏感 | SENSITIVE | `step=SENSITIVE cost=0ms result=PASS` |
| 检索 | RETRIEVE | `step=RETRIEVE cost=847ms segments=1 type=NONE` |
| 生成 | GENERATE | `step=GENERATE cost=2672ms modelId=6 inputTokens=257 outputTokens=253` |
| 审计 | AUDIT | `step=AUDIT cost=7ms type=CHAT_DONE` |

- traceId 在请求入口生成，五步共用；拒绝分支（SENSITIVE/OUT_OF_DOMAIN）也记录完整五步（GENERATE cost=0）。
- 检索步包含业务工具查数 + 知识库召回（报告口径）。
- 模型行 id、命中分段数、敏感类目均入日志摘要。

## 二、可观测落数

- 表：`ai_chat_observability`，SQL：`out/overnight-work/l198-chat-observability.sql`
- 字段：tenant_id、trace_id、user_id、conversation_id、domain、sensitive_result、input_tokens、output_tokens、五步耗时、total_ms、refused、refusal_reason、审计字段。
- 真实记录样例（trace `0323888c...`）：

| tenant | user | domain | sensitive | input | output | intent | sensitive | retrieve | generate | audit | total | refused | reason |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 1 | 9500 | NULL | PASS | 257 | 253 | 0 | 0 | 847 | 2672 | 7 | 3526 | 0 | NULL |

- token 从 `ChatResponse.getMetadata().getUsage()` 取真实值；取不到记 -1（本样例取得真实值）。
- NO_BASIS 口径：知识库召回为空且业务查询无命中 → refused=true、reason=NO_BASIS（实测 trace `523e11f9...` 已落 `NO_BASIS`）。
- 按日聚合 SQL（报告原文）：

```sql
SELECT DATE(create_time) day,
       COUNT(*) total,
       SUM(refused=1) refused_total,
       SUM(refusal_reason='NO_BASIS') no_basis,
       SUM(refusal_reason='SENSITIVE') sensitive,
       SUM(refusal_reason='OUT_OF_DOMAIN') out_of_domain,
       ROUND(AVG(total_ms),1) avg_total_ms,
       SUM(CASE WHEN input_tokens >= 0 THEN input_tokens ELSE 0 END) input_tokens,
       SUM(CASE WHEN output_tokens >= 0 THEN output_tokens ELSE 0 END) output_tokens,
       SUM(CASE WHEN input_tokens = -1 OR output_tokens = -1 THEN 1 ELSE 0 END) token_unknown_rows
FROM ai_chat_observability
WHERE deleted=0
GROUP BY DATE(create_time)
ORDER BY day DESC;
```

## 三、评测集

| 集 | 路径 | 格式 | 条数 | 覆盖 |
| --- | --- | --- | --- | --- |
| 问法标注集 | `yudao-module-ai/src/test/resources/ai-eval/domain-questions.json` | JSON（version/items: question/expectedDomain） | 60 | 6 域各 8 条、域外 6、敏感 6；同意图多问法 |
| 检索评测集 | `yudao-module-ai/src/test/resources/ai-eval/retrieval-questions.json` | JSON（question/expectedSegmentId） | 60 | 基于 KB id=3 分段 241/242/243，各 20 条，多问法 |

版本：`2026-12-03-v1`。未向生产知识库 id=3 写入任何测试语料。

## 四、基线数字（实测）

| 指标 | 实测值 | 说明 |
| --- | --- | --- |
| 域分类准确率 | **95.00%**（57/60） | `AiEvalDomainAccuracyTest`，`classifyDomain` 离线判定 |
| 检索召回@5 | **98.33%**（59/60） | 现网链路（向量召回+重排），KB id=3，topK=10 |
| 检索召回@10 | **98.33%**（59/60） | 同上 |
| 拒答探针 SENSITIVE | **2/2** | zhangwei 问利润/工资，均敏感拦截 |
| 拒答探针 OUT_OF_DOMAIN | **2/2** | zhangwei 问采购/工单，均矩阵拒绝 |
| 拒答探针 NO_BASIS | **2/2** | 食堂/火星问题，召回为空且无业务命中，观测记 NO_BASIS |

重跑命令：
- 域准确率：`mvn -o -pl yudao-module-ai test -Dtest=AiEvalDomainAccuracyTest`
- 检索：`python /tmp/retrieval_eval.py`（脚本逻辑：登录 tenant1 → `/ai/knowledge/segment/search` 逐题 topK=10 → 统计期望分段是否在前 5/10）

说明：拒答率来自 6 条探针（敏感/域外/无依据各 2），不是 60 条全量逐条调用模型；全量成本高，报告如实标注。

## 五、回归

| 套件 | 本部分收尾 |
| --- | --- |
| AI | 142 F0/E0/S85（+1） |
| ERP | 186 F0/E0 |
| MES | 230 F0/E0 |
| system | 526 F0/E85/S8（E 恒等） |

原有问答冒烟（48083）：SOP 题引用原文、语料外无依据、销售分布问答正常。

## 六、改动文件

- `AiChatMessageServiceImpl.java`（五步日志、traceId、token、可观测落数、NO_BASIS）
- 新增 `AiChatObservabilityService.java`
- `AiBizDataQueryService.java`（`classifyDomain` 供评测）
- 新增 `AiEvalDomainAccuracyTest.java`
- 新增评测集 2 个 JSON
- 新增 `out/overnight-work/l198-chat-observability.sql`
- 修改 `AiChatMessageServiceImplTest.java`（补 observability mock）

## 七、遗留

- stream 路径（`sendChatMessageStream`）未逐步埋点，本部分只覆盖非流式主链路；后续如需可同口径补齐。
- 拒答率为探针口径，不是全量 60 条逐条模型调用；已在报告注明。