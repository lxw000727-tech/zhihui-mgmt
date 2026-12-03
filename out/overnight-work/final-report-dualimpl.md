# 双路检索实施批最终报告（诊断 → FULLTEXT → RRF → 全量重建）

- 项目：`E:\xm\yudao-vue-pro`，分支 `snapshot`，推送 `myhub snapshot:main`
- 开工 HEAD：`bae6f5af`（与 `myhub/main` 一致，工作区干净）
- 开工四模块实测：ERP **195** F0/E0、AI **159** F0/E0/S85、MES **230** F0/E0、system **528** F0/E0/S8
- 验证实例：**48085**（本批临时启动，已停止）。48084 开工时被既有进程占用，未操作；48083 亦被既有进程占用；48082 未重启。
- 所有实测租户 1；租户 100 未读写（本批无租户 100 探针）。

## 一、步骤 0：原因诊断（有证据）

| 诊断项 | 实测 | 结论 |
| --- | --- | --- |
| MySQL 版本 | 8.4.5 | 支持 ngram FULLTEXT |
| 存储引擎 | `ai_knowledge_segment` ENGINE=InnoDB | 支持 FULLTEXT |
| ngram | `ngram_token_size=2` | 解析器可用 |
| DDL 权限 | root 具备 `INDEX`、`ALTER`、`CREATE`、`DROP` 等 | 权限足够 |
| 字符集/排序规则 | `utf8mb4` / `utf8mb4_unicode_ci` | 兼容 |
| 表规模 | tenant1 仅 **3 行**（id 241/242/243） | 不存在“大表”规模问题 |
| 锁/长事务 | `INNODB_TRX=0`；PROCESSLIST 无长事务 | 无锁等待 |
| 历史报错 | MySQL error log 无 ngram/FULLTEXT/lock wait 记录 | 无历史失败证据 |

**结论：上次“验证环境做不了大表索引变更”的理由不成立；真实原因是当时未实际执行验证，环境本身完全可建 ngram FULLTEXT。** 本批直接实施。

## 二、步骤 1：FULLTEXT 索引落地

- 正表备份（DDL 前）：`out/overnight-work/backup-ai_knowledge_segment-20261203.sql`（含 CREATE + 数据，4976 B）。
- 影子表 `ai_knowledge_segment_ftshadow`（复制结构 + 3 行数据）：
  - `ADD FULLTEXT INDEX ft_content (content) WITH PARSER ngram` 成功，耗时 **498ms**。
  - `MATCH(content) AGAINST('销售订单')` 返回 3 行；`MATCH('开票')` 返回 1 行。
- 正表：
  - `ALTER TABLE ai_knowledge_segment ADD FULLTEXT INDEX ft_content (content) WITH PARSER ngram` 成功，耗时 **523ms**。
  - `SHOW INDEX` 确认 `ft_content / content / FULLTEXT`。
- SQL 与回滚：`out/overnight-work/dualretrieval-fulltext.sql`；回滚 `ALTER TABLE ai_knowledge_segment DROP INDEX ft_content;`。

## 三、步骤 2：关键词路 + RRF

- 新增薄接口与两路实现：
  - `service/knowledge/retrieval/RetrievalService.java`
  - `VectorRetrievalService.java`（向量路，阈值只作用于本路）
  - `KeywordRetrievalService.java`（FULLTEXT 路，全部参数绑定；结构化编号额外走 `LOCATE(?, content)` 精确通道）
  - `RrfFusionService.java`（k=60，`Σ 1/(k+rank)`）
- 融合后接现有 rerank：`AiKnowledgeSegmentServiceImpl.searchKnowledgeSegment`；L194 口径未动（阈值只作用于向量召回，重排分不回套阈值）。
- 诊断参数：`mode=vector|keyword|fused`（默认 fused），仅用于三路验收，不改变默认行为。
- 三路实测（同一问题“销售退货流程”，topK=5）：

| 路 | 结果（id, score） |
| --- | --- |
| vector | `(242, 0.4594), (243, 0.1546), (241, 0.1419)` |
| keyword | `(242, 0.4588), (243, 0.1546), (241, 0.1419)` |
| fused | `(242, 0.4594), (243, 0.1546), (241, 0.1419)` |

三路均有输出；融合结果与重排后顺序一致。关键词路 SQL 为 `MATCH(content) AGAINST (? IN NATURAL LANGUAGE MODE)`，带 `tenant_id / knowledge_id / deleted / status` 与 `LIMIT ?`。

- 关键词专项（向量漏、关键词捞回）：
  - 问题：“重复行会被拦截吗”
  - vector：`[]`（空）
  - keyword：`[(241, 0.2328)]`
  - fused：`[(241, 0.2328)]`
  - 结论：关键词路成功捞回向量漏掉的 241 分段。

## 四、步骤 3：全量重建索引通道

- 入口：`POST /ai/knowledge/segment/reindex?knowledgeId=3`（`ai:knowledge:update`，复用现有权限，不新增权限串）。
- 安全重建顺序：**先写新向量 → 更新 vector_id → 再删旧向量**，重建期间旧向量始终可检索；向量路按 segmentId 去重，避免新旧双记录重复。
- 向量记录补记：`embedding_model`、`embedding_version` 写入 segment 表及向量 metadata。
- DDL（已执行，备份见下）：
  - `ALTER TABLE ai_knowledge_segment ADD COLUMN embedding_model VARCHAR(128), ADD COLUMN embedding_version VARCHAR(64)`，耗时 **576ms**。
  - 备份：`out/overnight-work/backup-ai_knowledge_segment-step3-20261203.sql`（5051 B）。
  - SQL/回滚：`out/overnight-work/dualretrieval-embedding-columns.sql`；回滚 `DROP COLUMN embedding_model, DROP COLUMN embedding_version`。
- KB id=3 实跑：
  - 重建前：3 条 segment，`vector_id` 非空 3 条，`embedding_model` 非空 0 条。
  - 重建耗时 **9,542ms**；期间并发 8 次检索全部返回 3 条结果（无中断）。
  - 重建后：3 条 segment，`vector_id` 非空 3 条，`embedding_model` 非空 3 条，值 `text-embedding-v3`，`embedding_version=3`。
  - 前后向量数一致（3 → 3）。

## 五、步骤 4：端到端验收

### 5.1 召回对比（60 题检索集）

| 路 | recall@5 | recall@10 |
| --- | --- | --- |
| 向量路（改造前基线） | **98.33%**（59/60） | **98.33%**（59/60） |
| 双路 + RRF + 重排（改造后） | **100.00%**（60/60） | **100.00%**（60/60） |

唯一向量漏召回题：“重复行会被拦截吗”（期望 241，向量返回空）；关键词路命中 241，融合后补回。提升 +1 题（+1.67pp），原因明确。

### 5.2 KB 问答回归（48085，重建后）

| 题 | 结果 |
| --- | --- |
| 销售订单录入规范 | `code=0`，引用知识库原文 5 点（原始订单、料号对照、成交价 >0、拦截项、草稿审核） |
| 销售退货处理流程 | `code=0`，引用原文流程（关联已审核订单、退款上限、全额/部分退款、关闭限制） |
| 语料外：食堂菜单 | `code=0`，明确“知识库中没有检索到”，建议行政渠道，未编造 |

### 5.3 四模块测试

| 套件 | 本批收尾 | 开工基线 | 增量 |
| --- | --- | --- | --- |
| AI | **164 F0/E0/S85** | 159 | +5（RRF 2、关键词 2、重嵌 1） |
| ERP | **195 F0/E0** | 195 | 0 |
| MES | **230 F0/E0** | 230 | 0 |
| system | **528 F0/E0/S8** | 528 | 0；E 恒 0 |

## 六、改动文件

- 新增：`RetrievalHit.java`、`RetrievalService.java`、`VectorRetrievalService.java`、`KeywordRetrievalService.java`、`RrfFusionService.java`
- 修改：`AiKnowledgeSegmentServiceImpl.java`（双路/RRF/重排/安全重嵌/模型版本）、`AiKnowledgeSegmentController.java`（reindex 入口）、`AiKnowledgeSegmentSearchReqVO/BO`（mode 诊断参数）、`AiKnowledgeSegmentDO.java`（embedding 字段）
- 测试：`AiKnowledgeRerankTest`（改造）、`RrfFusionServiceTest`、`KeywordRetrievalServiceTest`、`AiKnowledgeReindexTest`
- SQL/备份：
  - `out/overnight-work/dualretrieval-fulltext.sql`
  - `out/overnight-work/dualretrieval-embedding-columns.sql`
  - `out/overnight-work/backup-ai_knowledge_segment-20261203.sql`
  - `out/overnight-work/backup-ai_knowledge_segment-step3-20261203.sql`

## 七、遗留与说明

- `mode` 是诊断参数，默认 `fused`；若不希望暴露在生产 API，可在后续去掉或加内部开关。
- 关键词路依赖 ngram FULLTEXT，索引重建/大版本升级后需确认索引仍存在；回滚语句已留档。
- 重嵌目前同步执行，KB id=3 耗时 9.5s；更大知识库建议后续加异步任务/进度表，但本批已验证并发检索不中断。
- 48083/48084 被既有进程占用，本批使用 48085 并已停止；48082 未重启。
- 标准 jar：`yudao-server/target/yudao-server.jar`，396,105,938 字节，SHA-256 `a53038d754fdfb872d1d8c8d33665ed053a8c49b3703c0a55b57561e1313a4f3`（仓外 `git archive HEAD` 构建后回拷）。

**本批完成后，双路检索（向量 + 关键词 + RRF + 重排）与全量重嵌入口均可用；第一部分基线的 98.33% 已提升至 100%。**