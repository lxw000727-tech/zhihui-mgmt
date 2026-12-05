# 选型冻结记录（续批十三 · 第 1 部分第一交付物）

冻结日期：2026-12-05　冻结依据：库中配置现值 + 代码常量（可复算）
机器可读副本：`out/overnight-work/selection-freeze.json`
**参数哈希（sha256 over canonical JSON）**：`a86d45f8fd409734cf70205f3b1ed9e765ce12eccaccdb74ee1162a54523283e`

## 1. Embedding
| 项 | 值 | 出处 |
| --- | --- | --- |
| 模型 | `text-embedding-v3` | `ai_model` id=3（platform=TongYi，name=百炼向量） |
| 维度 | **1024** | `MilvusNativeProperties.dimension=1024`；Milvus v2 schema `FLOAT_VECTOR(1024)`；实测与 DashScope 返回一致 |
| 平台/密钥 | TongYi / `ai_api_key` id=3（ENV 加密，不落明文） | `AiModelServiceImpl.getEmbeddingModel` |

## 2. Rerank
| 项 | 值 | 出处 |
| --- | --- | --- |
| 模型 | `gte-rerank-v2` | `ai_model` id=8（name=百炼重排 gte-rerank-v2） |
| 调用参数 | `withTopN(5)`、模型名取启用配置 | `AiKnowledgeSegmentServiceImpl` 重排段 |
| 失败策略 | 保留 RRF 融合原序，不置 incomplete、不阻断 | 同上 try/catch |

## 3. 召回参数（与续批十二第 3 部分对表一致）
| 参数 | 值 | 出处 |
| --- | --- | --- |
| 每库送生成条数 | 5 | `ai_knowledge.top_k=5`（KB 3/4/5/6 全部为 5） |
| 每路召回 | **20** | `topK × RERANK_RETRIEVAL_FACTOR(4)`（`AiKnowledgeSegmentServiceImpl:314`） |
| 融合 | RRF，k=60 | `RrfFusionService.RRF_K=60` |
| 精排 | 取前 5 | `DashScopeRerankOptions.withTopN(topK=5)` |
| 相似度阈值 | 0.5（仅作用于向量路） | `ai_knowledge.similarity_threshold=0.5` |

## 4. 引擎与索引
| 项 | 值 |
| --- | --- |
| Milvus 物理集合 / 读别名 | `tuopu_kb_seg_native_v1` / `tuopu_kb_seg_read_milvus` |
| Milvus 索引 / 度量 / 一致性 | `FLAT` / `COSINE` / `Strong` |
| ES v2 索引 / 读别名 | `tuopu_kb_seg_v2_20261205` / `tuopu_kb_seg_read` |
| ES 分析器 | ngram 2-3（letter+digit） |

## 5. 不符合项补记（续批十二）
- **不符合项**：续批十二在第 4 部分评估时只做了 pilot（dev 抽样 25 题、生成 6 题），**未先落字选型冻结记录即进入第 5/6 部分**（ES 元数据与 Milvus 原生服务）。
- 处置：本记录为补记，冻结值取**当前库中配置与代码常量**（非评估期临时值）；评估结论以第 1 部分 test 集全量数据为准。
- 影响：第 5/6 部分的实现未依赖未冻结的临时参数（ES/Milvus 索引维度、metric、analyzer 均与上表一致），故不构成返工项；但流程不符合已被记录，后续批次须“先冻结、后实现”。

## 6. 冻结边界
- 本批第 3/4 部分（88 题终验、延迟补测）必须使用本记录的值；任何变更需重新出冻结记录并说明原因。
- 评测只读使用，**不改** `application.yaml` 默认开关（`mysql`/`simple`/`java`）。
