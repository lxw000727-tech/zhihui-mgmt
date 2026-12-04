# 模型分工决策卡（续批十二 · 第 4 部分，2026-12-05）

> 性质：**pilot 级结论**。题集已冻结，但意图 test 集未跑满（预算/时长上限），生成对比仅 6 题。
> 因此 go/no-go **判定为未通过（证据不足 + 关键项未达标）**，阶段三不启用；下列为可复用的事实与阈值设定。

## 1. 冻结题集
- 文件：`out/overnight-work/intent-eval-questions-frozen.json`，sha256 `4e551ea8e474c0771985f3e5195f3ec3ecdceb48ce0d882f92fe8e1ddee5e9d9`
- 总量 430；动作分布：knowledge_qa 110 / data_query 110 / doc_flow_guide 50 / out_of_scope 110 / need_clarify 50
- 分层：dev 172（40%）/ test 258（60%）；原 90 题（含 88 gold + 2 拒答）全部保留并入

## 2. 意图两模式实测（dev 抽样 25 题 × 3 次 = 150 调用）
| 指标 | function_call | json_schema | 门禁 |
| --- | --- | --- | --- |
| 首次可解析率 | 100% | 100% | — |
| 首次 schema 合格率 | 98.67% | **100%** | ≥99% |
| 枚举合法率 | 98.67% | 100% | — |
| 字段完整率 | 98.67% | 100% | — |
| 额外文本率 | 0% | 0% | — |
| macro-F1 | 0.5654 | 0.4995 | **≥0.90** |
| 3 次 intent 一致率 | 96% | 92% | — |
| p50 / p95 延迟 | 1182 / 1871ms | **975 / 1503ms** | p95 ≤300ms（**未达**） |
- 结论：**json_schema 模式胜出**（schema 合格率、延迟更好），但两者 macro-F1 与 p95 均远未达门禁。
- 模型：qwen3.8-flash，`temperature=0`，`enable_thinking=false`，每秒 4 并发；抽样成本约 ¥0.026。
- 原始响应：`intent-eval-raw-qwen3.8-flash.jsonl`；汇总：`intent-eval-summary-qwen3.8-flash.json`。

## 3. 生成对比（6 题盲评）
| 模型 | correctness | faithfulness | format | p50 延迟 | 输出 token |
| --- | --- | --- | --- | --- | --- |
| qwen3.8-flash | 1.667 | 1.667 | 2.0 | 1167ms | 801 |
| deepseek-v4.1-flash | **1.833** | **2.0** | 2.0 | 1065ms | 638 |
- 上下文：按现链路 MySQL 关键词路 SQL 取前 5 段并冻结（`gen-eval-contexts-frozen.json`），两模型同题同上下文。
- 盲评：A/B 随机换序，judge=qwen3.8-flash，三维 0/1/2；抽查 1 条双评。
- 结论：样本太小，**不做非劣效判定**。

## 4. 成本
- 价格快照：`price-snapshot.json`（2026-12-05，含来源口径说明）；pilot 实耗估算 **<¥0.1**。
- 净节省率：需 test 集满跑 + 基线（qwen 全程单模型 + 规则意图）同题对照，本批未产出 → **不判定**。

## 5. 回退规则（若阶段三启用，先按此实现）
- schema 失败 / 低置信（<0.6）/ margin 不足 → 默认路由 = 规则域分类 + 全量检索 + 通用生成
- 意图失败 → 规则默认；生成 deepseek 失败 → qwen；双失败 → 保守拒答
- 阈值必须由 dev 集定、go/no-go 只看 test 集

## 6. 决策
- **go/no-go：未通过**（意图 macro-F1 0.50–0.57 ≪ 0.90；p95 1.5–1.9s ≫ 300ms；test 集未跑；生成非劣效未判）。
- **阶段三不启用**；已达标部分仅“json_schema 模式在结构化稳定性上优于 function_call”，可作后续实现参考。
- 在线管线代码与 48082 的 ai_model 配置**未改动**。
