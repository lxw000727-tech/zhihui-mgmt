# 多知识库完善批 · 执行日志

- 项目：`E:/xm/yudao-vue-pro`，开工 HEAD `f21425d2`
- 目标实例：**48082**（用户实例）。开工时 48082 与 6379 均未运行；本批用用户既有 `yudao-server/target/yudao-server.jar` + `--spring.profiles.active=local --server.port=48082` 启动，Redis 用 `E:/xm/redis` 既有实例（6379），**未换 jar、未改任何配置**。
- 租户 1；tenant 100 零写入；只走 AI 知识库接口，不直插数据库、不改代码。

## 步骤 0 · 盘点与接口确认

### 0.1 现有知识库 id=3

- 名称：`TEST-AILIVE-20261202-知识库`；embeddingModelId=3（百炼向量 `text-embedding-v3`，维度 1024），topK=5，similarityThreshold=0.5。
- 文档 3 篇，每篇 1 个切片（共 3 切片）：
  | 文档 id | 名称 | 主题 |
  | --- | --- | --- |
  | 28 | sales-order-sop.md | 销售订单录入：原始订单、客户料号对照、转换成交价、超转/重复/缺价/冻结拦截 |
  | 29 | return-refund-sop.md | 销售退货与退款：关联已审核订单、退款 cap、退款完成、售后关闭限制 |
  | 30 | invoice-sop.md | 开票操作：销项/进项关联、红字发票、作废重算 |
- 主题归属：3 篇均属**业务流程/系统操作**，与“流程系统库”一致；无制度/合同/产品内容，故不需要迁移或删除。旧 3 切片保留，与本批新文档不重复立篇（新流程文档只做衔接与扩展）。

### 0.2 绑定盘点（回滚依据）

| 配置 | 原值 |
| --- | --- |
| 知识库 id=3 原名 | `TEST-AILIVE-20261202-知识库` |
| ai_chat_role id=1 小普智询 | knowledgeIds=`[3]`，modelId=7 |
| ai_chat_role id=2 TEST-AILIVE-20261202-小普智询 | knowledgeIds=`[3]`，modelId=7 |
| ai_chat_role id=3 TEST-AILIVE-20261202-无知识库 | knowledgeIds=`[]` |
| 会话绑定 knowledge_id=3 | 0 条 |
| 其他引用 | 未发现（`ai_chat_role` 全表 3 行，会话 0 条） |

> 本批只按指令改 **id=1** 的 knowledgeIds；id=2 保留原绑定不动；id=3 知识库只改显示名，ID 与 3 个切片不动。

### 0.3 主数据冻结版本（产品文档依据）

- 版本：2026-12-04 14:44；产品 **50**、客户 20、供应商 20；BOM 41 行/18 父件；最小集 12。
- 分类分布：隔音垫 7、涤纶类 6、汽车内饰件 4、助剂与包材 4、地毯 4、坯毡 4、隔热垫 4、无纺布类 3、胶膜类 3、行李箱内饰 3、其他内饰 2、复合坯布 2、板材与膜材 2、顶棚面料 2。
- 快照：`out/overnight-work/master-data-freeze-20261204.csv`，SHA-256 `6cf41717dd4bfef9fbee130714e37abba81d77468ae07ae31f05e6d6fd3a26c9`。
- 第 13/14 篇产品编码/名称/分类**只从这里取**；C 级指标另标“（示例）”。

### 0.4 知识库接口确认（全部可用，无需人工页面）

| 动作 | 接口 |
| --- | --- |
| 新建知识库 | `POST /admin-api/ai/knowledge/create`，body `{name,description,embeddingModelId,topK,similarityThreshold,status}` |
| 改名/更新知识库 | `PUT /admin-api/ai/knowledge/update`（全量字段） |
| 新建文档（URL） | `POST /admin-api/ai/knowledge/document/create`，body `{knowledgeId,name,url,segmentMaxTokens}`；服务端下载 URL 内容并异步切片/向量化 |
| 文档分页/详情 | `GET /ai/knowledge/document/page?knowledgeId=`、`GET /ai/knowledge/document/get?id=` |
| 处理状态轮询 | `GET /ai/knowledge/segment/get-process-list?documentIds=` |
| 切片预览 | `GET /ai/knowledge/segment/split?url=&segmentMaxTokens=` |
| 检索 | `GET /ai/knowledge/segment/search?knowledgeId=&content=&topK=&mode=` |
| 角色绑定 | `PUT /admin-api/ai/chat-role/update`（全量字段，含 `knowledgeIds`） |

### 0.5 分段能力

- 文档入库仅暴露 `segmentMaxTokens`（默认 800），**无 overlap/按标题切分/按表格切分参数**；`GET /segment/split` 可预览切片。
- 步骤 4 的调整手段：改文档结构（小标题、表格独立成节、一产品一节）+ 调整 `segmentMaxTokens` + 重传该篇；不假设不存在的参数。
- 文档通过本机临时 HTTP 服务（`127.0.0.1:18080`，只读 `E:/xm/kb-docs`）提供 URL，服务端下载入库；验证后关闭。

## 步骤 1 · 口径矩阵（待主审审定）

| # | 口径 | 定值/表述 | 级别 | 唯一权威文档 |
| --- | --- | --- | --- | --- |
| 1 | 质保期 | 成品 12 个月或 2 万公里（以先到为准）；面料类 12 个月 | C（示例） | 12《售后服务与索赔处理条款》 |
| 2 | 销售账期 | 主机厂 60 天、一级供应商 45 天、经销商 30 天；未约定按 45 天 | C（示例） | 9《销售合同通用条款》 |
| 3 | 采购账期 | 月结 60 天（自对账确认次月起算） | C（示例） | 10《采购合同通用条款》 |
| 4 | 税率 | 货物销售/采购增值税 **13%**；运输服务 9%（如单独结算） | B | 8《财务管理制度》 |
| 5 | 标准交期 | 常规品 15 个工作日、定制开发件 25 个工作日（自订单审核且技术确认后起算） | C（示例） | 9《销售合同通用条款》 |
| 6 | 检验判定 | 按 GB/T 2828.1 正常检验一次抽样：致命缺陷 AQL 0、严重缺陷 0.65、轻微缺陷 1.5；致命缺陷零接收 | B | 16《产品检验标准》 |
| 7 | 索赔时限 | 外观/数量异议到货后 7 日内；内在质量异议 30 日内；逾期视为验收合格（隐蔽缺陷除外） | C（示例） | 12《售后服务与索赔处理条款》 |
| 8 | 审批权限 | 系统审核按角色：销售订单 sale_manager/gm、出库 wh_manager/gm、收款 fin_manager/gm、发运 ship_staff；金额分级为示例：折扣≤5% 销售经理、>5% 总经理 | A（角色）+ C（金额） | 21《ERP 系统使用与数据规范》 |

自查：八项均只有一个权威文档写值；其余文档只写“按《XX》执行”。C 级值在文档内就地标“（示例）”。
## 步骤 4 · 入库与绑定

- 新建:制度法规库 id=**4**、合同商务库 id=**5**、产品技术库 id=**6**；id=3 改名 **流程系统库**（ID/3 切片不动）。
- 22 篇文档经 `document/create` 逐篇入库（URL 由本机 18080 临时 HTTP 服务提供），segmentMaxTokens=800。
- 首轮向量化：20 篇完成；**03 薪酬（4/7）、08 财务（3/9）卡住**。按“失败重传一次”删除并以同 URL 重传，新文档 id=53/54，二次 140/140 全部完成。
- 切片：制度 58、合同 39、产品 27、流程新增 16；加旧 3 = **143**。向量维度 1024（向量库抽样验证）。
- Manifest：`out/overnight-work/kb-manifest-<库名>.json`，含文档 ID/文件 SHA-256/切片数/维度/状态。
- 角色绑定：`PUT /ai/chat-role/update` 将 id=1 的 knowledgeIds 由 `[3]` 改为 `[3,4,5,6]`，`GET` 读回一致；id=2 保持 `[3]` 未动。

## 步骤 5 · 检索验收

- 检索层：28 道可答题（单库 24 + 跨库 4）按目标库 Top5 验证，gold 文档全部命中；Q26 初次因 gold 写的是被重传前的财务文档 id(38)，修正为 54 后命中（未改题目，只修正验收清单中的文档 id）。
- 回答层：30 题均用角色 id=1 新建会话实答。27/28 可答题要点正确；**Q26 未答出 13% 税率**（回答称片段未含财务制度），记未命中并列入清单。
- 无答案题 2 题（营收、个人月薪）均明确拒答/说明知识库无此内容，通过。
- 去重：旧 3 主题检索中文档 28/29/30 各仅 1 条片段，无重复召回。
- 合计：**29/30**（可答 27/28 + 无答案 2/2）。
