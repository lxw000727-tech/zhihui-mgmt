# 金标评测执行日志

## 步骤0 材料与参数

- 题目：`yudao-module-ai/src/test/resources/ai-eval/retrieval-questions.json`，version 2026-12-03-v1，60 题，每题含 expectedSegmentId。
- 切片：ai_knowledge_segment 241/242/243，原文导出 `out/overnight-work/gold-eval-segments.txt`。
- 生成参数（线上代码/会话配置）：temperature=0.7、maxTokens=4096、maxContexts=20；评测用角色 id=2、逐题新建会话、不带历史。
- 初始配置：ai_model id7 qwen3.8-flash（sort0，默认），id6 DeepSeek V4.1 Flash（sort1）；ai_chat_role id1/id2 均 model_id=7、knowledge_ids=3。
- 48082 只读核验：切换 id2 到 6 后，GET `/ai/chat/conversation/get-my?id=97`（role1，user9506）返回 `modelId=7, roleId=1`，确认线上角色1未被改。

## 步骤1 金标要点

- `out/overnight-work/gold-eval-keypoints.md`：60 题逐题 1–4 个要点，全部从 expectedSegmentId 切片原文提炼；总要点 73 个。

## 步骤2 双模型生成

- Qwen 轮：角色 id2 model_id=7，临时实例 48085；60 题独立会话；成功 60/60，无拒答/超时；答案 `gold-eval-answers-qwen.md/json`。
- DeepSeek 轮：临时把 id2 model_id 改 6，重启 48085；同法 60 题；成功 60/60；答案 `gold-eval-answers-deepseek.md/json`。
- 每轮均记录时延、回答全文、召回 segmentIds、expected 是否在召回内；两轮 expected 均 60/60 召回（recall@? 该链路 topK 默认 10）。

## 步骤3 盲评

- 种子 20261204，逐题将 A/B 顺序随机；打分时只按要点关键词/原句匹配，不按模型名；记录 `gold-eval-scoring.md`，逐题逐要点带回答原文摘录 + 有害错误标记 + 判语。
- 结果：Qwen 覆盖 74/74=100%，满要点 60/60，有害 0，失败 0，平均 2872.9ms；DeepSeek 覆盖 74/74=100%，满要点 60/60，有害 0，失败 0，平均 3335.2ms。逐题 A/B 全平。

## 步骤4 恢复

- 角色 id2 已改回 model_id=7；核对：role1 model_id=7/knowledge3，role2 model_id=7/knowledge3；ai_model id6 sort1/id7 sort0 未变；临时实例 48085 已停止。
- AI 测试 175 F0/E0/S85。
