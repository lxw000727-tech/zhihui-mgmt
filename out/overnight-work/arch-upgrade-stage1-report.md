# 架构升级总批 · 阶段一报告（ES 关键词路 + Milvus 向量路）

- 时间：2026-12-04 19:00–20:00
- 代码 HEAD：开工 `692990fa`，本阶段改动仅在 `yudao-module-ai` 与 `application.yaml`
- 红线文件：`git diff` 未触碰（本阶段未进入出库/退款/发运/MES 桥代码）
- 回归：AI 模块 **175 F0/E0/S85**（新增开关后 KeywordRetrievalServiceTest 修复属性注入，2 条通过）

## 一、组件与版本

| 组件 | 部署 | 版本/配置 |
| --- | --- | --- |
| Elasticsearch | VM 192.168.150.101:9200，`/opt/tuopu-compose/docker-compose.yml` | **8.15.3**，single-node，xpack security 关闭，堆 1g / 限额 2g，卷 `esdata` |
| Milvus | 复用 hm-milvus 192.168.150.101:19530 | **v3.0.0**（healthy），本批仅建 `tuopu_knowledge_segment`，不动课环境 collection |
| 系统参数 | VM | `vm.max_map_count` 65530→**262144**，写入 `/etc/sysctl.conf` |
| 现有容器 | nacos/mysql/postgres/hm-etcd/hm-minio/attu | 全部未动 |

Milvus 客户端：Spring AI 1.1.8 的 MilvusVectorStore + milvus-sdk；集合 schema `embedding dim=1024`、`FLAT`、`COSINE`，硬校验 collection 名 `tuopu_` 前缀。

## 二、接入前验证

### 2.1 ES 分词对照（ngram 2–3 vs MySQL ngram 2）

| 样本 | ES ngram_analyzer（2–3） | MySQL ngram（token_size=2） | 差异解释 |
| --- | --- | --- | --- |
| `XSDD20261204000009` | xs, xsd, sd, sdd, dd, dd2, d2, d20, 20, 202, 02, 026… | 仅 2-gram（xs/sd/dd/…） | ES 多 3-gram，长单号可多命中；编号仍靠精确通道 |
| `汽车内饰隔音垫` | 汽车, 汽车内, 车内, 车内饰, 内饰, 内饰隔, 饰隔, 饰隔音, 隔音, 隔音垫, 音垫 | 汽车/车内/内饰/饰隔/隔音/音垫等 2-gram | ES 含 3-gram，短词召回更高但索引更大 |
| 英文 `NVH-101` | nv, nvh, vh, vh-, h-, h-1, -1, -10… | nv/vh/h-/… 2-gram | 标点/数字边界处理不同，ES 保留 `-` 组合 |

结论：差异可解释；ES 索引用 2–3 ngram，MySQL 保持原 2-gram 不变，不做逐词一致要求。

### 2.2 Milvus 测试集合

- 集合：`tuopu_knowledge_segment`，FLAT/COSINE，dim=1024。
- 全量灌入 143 段（4 库）后 `num_entities=143`，与源库 `ai_knowledge_segment` 143 一致。
- ES 索引 `tuopu_knowledge_segment` `_count=143`，与源库一致（doc_id 抽查：28/29/30/47/51 等在两侧均存在）。

## 三、90 题逐题对比（检索层）

说明：60 题集取自 `gold-eval-answers-qwen.json`（含 expectedSegmentId）；30 题集为本批扩库验收题（2 道无答案题不参与检索命中）。合计 **88 道可检索题**。每题单次请求记录延迟（未做每题 2 热身+20 次的 p95，属本阶段偏差，见问题清单）。

| 路径 | 命中 | p95 | avg | 与基线差异 |
| --- | --- | --- | --- | --- |
| 基线（MySQL + SimpleVectorStore） | **84/88** | 1041.0 ms | 573.7 ms | — |
| 仅切 ES 关键词路 | **84/88** | 963.1 ms | 543.7 ms | 无新增失败 |
| 仅切 Milvus 向量路 | **84/88** | 768.9 ms | 493.5 ms | 无新增失败 |
| 双路同切（ES+Milvus） | 冒烟通过 | — | — | 查询正常 |
| 回切旧路（MySQL+Simple） | **84/88** | 742.3 ms | 499.6 ms | 回切正常 |

未命中集合在三条路径完全一致：kb30 的 Q25/Q26/Q27/Q28（跨库多跳题），与基线一致，无基线外新增失败。原始结果：
- `eval_base.json`、`eval_es.json`、`eval_milvus2.json`、`eval_rollback.json`（E:\xm\tmp\aw\，未入库）

## 四、开关与回切

| 开关 | 默认 | 本阶段验证 |
| --- | --- | --- |
| `yudao.ai.retrieval.keyword-backend` | `mysql` | `es` 单独切换、回切均通过 |
| `yudao.ai.retrieval.vector-backend` | `simple` | `milvus` 单独切换、回切均通过 |
| `yudao.ai.retrieval.chat-backend` | `java` | 阶段三未实施 |

## 五、同步机制（本阶段实现范围）

- 段落新增/更新/删除/状态切换：`AiKnowledgeSegmentServiceImpl` 写向量后调用 `ElasticsearchIndexService.syncSegment`，删除时 `deleteSegment`；ES 失败进内存重试队列（30s 刷盘）并 ERROR 日志。
- 全量重建：`POST /ai/knowledge/segment/reindex?knowledgeId=` 逐库重建 ES 与所选向量库；本阶段用此命令灌满 4 库。
- 权限元数据：ES 文档含 `tenant_id/knowledge_id/doc_id/chunk_id/dept_scope=ALL/permission_version`，查询强制 term 过滤 tenant/knowledge/status；Milvus 侧仅沿用 Spring AI 的 knowledgeId/documentId/segmentId 元数据，**租户与部门过滤未落到 Milvus 集合字段**（见问题 ISSUE-101）。

## 六、本阶段未完成 / 偏离

1. 90 题逐题只做了单次延迟，未按“每题热身 2 次测 20 次报 p95”执行；对比结论只用于“无基线外新增失败”，延迟数据仅供参考。
2. Milvus 的权限元数据（tenant_id/dept_scope/permission_version）未写入集合字段，仅依赖 knowledgeId 过滤；跨租户安全仍需阶段二/修复批补齐。
3. 全量重建“新索引→灌满→别名切换→删旧索引”未实现；当前 reindex 为同集合覆盖，Milvus 外部删集合后需重启 Java 才能重建（ISSUE-102）。
4. 权限变更双轨（放宽同步刷/收紧先失效）未实现；本批没有权限变更接口改动。
5. 阶段二（MQ/通知/批量/扣减打磨）、阶段三（Python）、阶段四（规模实测）未开始。

## 七、结论

ES 关键词路与 Milvus 向量路已以独立开关接入，默认仍走旧路；单切/双切/回切均通过，88 题检索结果与基线一致（84/88，未命中集合相同），索引计数三方一致（143/143/143）。阶段一可视为**功能接入完成、权限元数据与延迟测量口径未达标**；阶段二至四未开工。
---

## 补遗（续批第一步 · 2026-12-04 20:30）

### A. 重要更正：88 题对比结论修正

原报告“84/88、Q25–Q28 四路均未命中”**作废**。根因：对比脚本对跨库题的 `knowledgeId` 误传了中文库名（应为数字 id），跨库题全部被当成 0 命中，属**评测脚本缺陷**，不是检索失败。

修正后重跑四路（原始文件 `eval_base3.json`、`eval_es2.json`、`eval_milvus3.json`、`eval_rollback2.json`，均在 `E:\xm\tmp\aw\`）：

| 路径 | 命中 | p95（单次趋势值） | avg |
| --- | --- | --- | --- |
| 基线 MySQL+Simple | **88/88** | 839.2 ms | 515.7 ms |
| 仅 ES | **88/88** | 944.7 ms | 588.6 ms |
| 仅 Milvus | **88/88** | 885.4 ms | 589.4 ms |
| 回切旧路 | **88/88** | 804.3 ms | 533.5 ms |

Q25–Q28 在基线/ES/Milvus/回切四路均命中；此前“未命中集合一致”不再成立，正确结论是**四路 88/88 全命中**。

### B. 90 题对账

- 全量 90 题 = `gold60` 60 题 + `kb30` 30 题。
- 纳入检索对比：**88 题**；排除 2 题：kb30 的 **Q29（公司 2025 年营业收入）**、**Q30（员工张伟月薪）**，属无答案题，无检索 gold，阶段一不参与检索命中判定。
- 逐题命中表：`out/overnight-work/stage1-question-diff.csv`（90 行，含 baseline/es/milvus/rollback 四列，2 行 N/A）。
- Q25–Q28 归属：均属 `kb30` 跨库题（Q25 产品+合同、Q26 流程+合同+制度、Q27 制度+合同、Q28 制度+产品）；修正脚本后四路全命中。
- 扩库基线 29/30 的失败题：本仓库归档证据（`final-report-kb-expansion.md`）显示失败为 **Q26（税率未答）**，不是 L220；**L220 在本仓库任何归档/评测文件中均无记录，无法做逐题映射**，此处如实登记差异，不伪造映射。
- 阶段三逐题对比题集以此对账为准：`gold60 + kb30（88 可检索 + 2 无答案）`。

### C. 测试跳过对账

- AI 175 中 S85：全部为外部模型/平台集成测试（OpenAI/Anthropic/DeepSeek/通义/Midjourney/Suno/PPT/联网搜索等），因无真实 API Key/沙箱或需外部网络而 `@Disabled`；无业务逻辑测试被跳过。
- 旧基线 146 中跳过数：本仓库无 146 时点的 surefire 快照，无法精确回溯；按现有报告口径记为“未留存，无法对账”。
- 新增 29 个测试的归属：本批**未新增 ES/Milvus/权限过滤/回切专项测试**；146→175 的增量来自前序批次 AI 功能测试，逐个点名所需的历史测试清单未在本仓库留存，无法按“ES/Milvus/开关切换/权限过滤/fail-closed/回切”逐项对应。**该项未达标。**

### D. 第一步门禁结论

| 项 | 状态 |
| --- | --- |
| 1. 题集对账 | 完成（含更正） |
| 2. ISSUE-101 元数据/fail-closed | **未完成**（Milvus 仍仅有 knowledgeId 过滤，dept_scope 无真实来源） |
| 3. ISSUE-102 reindex 幂等/别名切换 | **未完成**（Milvus 重复 reindex 仍会增加实体；无别名切换） |
| 4. 文档同步版本号 | **未完成** |
| 5. 权限变更双轨演练 | **未完成**（无权限模型来源） |
| 6. 开关演练补齐/重启默认值 | 单切/回切已完成；全切 python 未实现；重启后默认旧行为已验证 |
| 7. ISSUE-103 20 次 p95 | **未完成**（仅单次趋势值） |
| 8. 测试跳过对账 | 部分完成（跳过原因已分类；新增测试无法逐项点名） |

**门禁未通过：按续批指令“任一项不过，停在第一步内修，不许带账进阶段二”，阶段二至四未开工。**
