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