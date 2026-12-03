# progress-backend（MES L166–L168）

- 2026-12-02 19:35 确认 ERP 加固批已推送：基线 HEAD `e016b25e`，工作区干净；48082 运行中（PID 20580），未操作。
- 19:36 盘点 8 个目标 finish 方法；全仓扫描出 7 个同型方法（杂项出入库、外协出入库、供应商退货、调拨、生产入库），一并纳入。
- 19:40 新增错误码：到货通知超收、销售/收货数量差额、销售明细超行数量/状态不可编辑、通知累计实拣超量、物料消耗不存在/状态错误；新增 `PARTIAL_RECEIPT=6` 与枚举值。
- 19:41 增加 Mapper：通知单 `selectByIdForUpdate`、收货单 `selectListByNoticeId`、收货明细 `selectListByReceiptIds`。
- 19:42 L166：15 个方法全部改为「状态条件原子更新，0 行抛错」；收货完成先 CAS 再锁通知推进，再生成事务。
- 19:44 L167：成品销售/成品入库完成前强制明细=行数量；明细保存校验父单状态与同行合计；发货通知完成改按实拣明细汇总并拦超发。
- 19:46 L168：通知单锁内汇总 FINISHED 收货单实收量，推进 6/4；创建收货接受 3/6 两态；超收专用错误码。
- 19:48 新增 3 个并发测试；修既有 itemreceipt 测试对旧 `finishArrivalNotice` 的断言。
- 19:49 MES 全量 **230 F0/E0**（基线 227+3）。
- 19:52 外部副本构建 server jar SUCCESS（396 MB）。
- 19:53 执行字典 SQL（value=6 部分收货），启动 48083。
- 19:54 实链①：通知 127 收 4/10 → status 6；第二张收货单可建；再收 6 → status 4。
- 19:55 实链②：出库 24 少拣 1 → `1040714010` 且报文含差额 1.0000，状态保持 3。
- 19:56 实链③：出库 25 并发 finish → `[0,1040714007]`，事务表仅 1 条（失败单 0 条）；停止 48083。
- 19:57 ERP **183 F0/E0**、AI **125 F0/E0**；新 jar 覆盖标准路径。
- 19:58 提交 `d9396d82`；报告 `out/overnight-work/final-report-mesfix.md`，准备推送。
## AI 智询修复批（L169/L170/AI-3/AI-6）

- 20:20 确认基线 HEAD `9dbe73df`；导出 tenant 1 部门树（25 节点）与 29 个角色编码。
- 20:25 L169：DEPT_MATRIX 改为 25 个真实部门显式名单；新增祖先继承与 DENY 警告；isGM 兜底改「总经理室」。
- 20:28 L170：审计 tenant_id 改 `TenantContextHolder.getRequiredTenantId()`；扫描 AI 模块仅 1 处 JdbcTemplate 写。
- 20:30 AI-3：ToolStatusUtils 工单六值；AiBizDataQueryService 删除本地旧映射。
- 20:32 AI-6：fin_admin→fin_manager、hr_admin→hr_staff、ps_admin→plan_manager；FUND/PROFIT/AMOUNT 改角色白名单，确保 fin_accountant 被拒。
- 20:34 AI 测试首轮 7F1E；修既有 domain 测试的旧部门名与租户上下文，补矩阵/审计/状态工具测试；AI **133 F0/E0**。
- 20:40 48083 首跑发现非管理员 `DeptApi.getDept` 被数据权限拦截抛 NPE；给 `DeptApiImpl` 加 `@DataPermission(enable=false)` 后恢复。
- 20:48 冒烟：zhangwei SALE 通/采购拒；sunying 采购通；wangfang 库存通；zhoujian 工单通；zhouhui 利润放行、linjing 拒绝；审计行 16–26 均 tenant_id=1。
- 20:49 退货范围：zhangwei 1 条（creator=9506），admin 10 条；SQL 日志证实数据权限拦截器覆盖 AI 查询。
- 20:50 ERP **183 F0/E0**、MES **230 F0/E0**、system **521 E85/F0（基线不变）**；停止 48083。
- 20:53 新 jar 覆盖标准路径；报告 `out/overnight-work/final-report-aifix2.md`，准备提交推送。

## L195 独立批（AI 工具原生 SQL 租户隔离）

- 21:00 基线 `e8263119`；自查 5 个工具 SQL 无 tenant_id，租户缺失默认 1。
- 21:03 步骤 0 修复前实测：tenant=100 调销售工具 total=39（15 已审/24 未审），对照全表 39、tenant100 仅 3 → 泄漏确认。
- 21:05 核表：10 张涉及表全部有 tenant_id，无缺列表。
- 21:08 新增 `ToolTenantUtils.requireTenantId` 与错误码 1_040_010_002；5 个工具补 `tenant_id = ?` 与 join 同租户条件，聚合复用 baseSql。
- 21:12 同型扩展：Attendance、UserProfile、AiUserCreateHandler 5 处 raw SQL 补租户；扫描异步：标题 CompletableFuture 已传租户；Image/Knowledge @Async 未传递（仅报告）；无工具结果缓存。
- 21:15 新增 `ToolTenantIsolationTest` 5 条；修销售工具既有参数断言。
- 21:18 AI **138 F0/E0**、ERP **183 F0/E0**、MES **230 F0/E0**。
- 21:20 修复后实测：tenant100=3、tenant1=36，与对照 SQL 一致；缺失上下文抛 1040010002。
- 21:22 外部副本打包 jar；报告 `out/overnight-work/final-report-l195.md`，准备提交推送。

## L196 小修批（日期数组参数绑定 400）

- 21:25 基线 `f1ecc40a`；复现：采购 orderTime / 发运 createTime 传纯日期、ISO Z、毫秒均报 String→LocalDateTime 400；完整 `yyyy-MM-dd HH:mm:ss` 正常。
- 21:28 根因：字段注解只支持单一 pattern，框架无全局宽松 String→LocalDateTime 转换器；数组元素无兜底。
- 21:30 新增 `StringToLocalDateTimeConverter` 并在 `YudaoWebAutoConfiguration` 注册全局 converter，兼容日期/日期时间/ISO Z/偏移/毫秒/秒时间戳。
- 21:34 重建临时 jar，48083 验证：采购/发运四种格式全部 200；发运范围内 1/范围外 0，采购范围内 4/范围外 0；对照 infra 日志筛选 31 条仍正常。
- 21:38 全量扫描 109 个 PageReqVO / 124 个 LocalDateTime[] 字段，逐字段请求：123 个 200/0；仅 BPM 因模块禁用 501（非绑定失败）。
- 21:40 ERP 183、AI 138、MES 230 全绿；framework-web converter 单测 2 条通过。
- 21:42 标准 jar 覆盖（396,056,451 B）；报告 `out/overnight-work/final-report-l196.md`，准备提交推送。

## AI 小修批（AI-3 纠正 + 矩阵 dept_id 化）

- 23:25 基线 `a1c24ad5`；核盘内 `MesProWorkOrderStatusEnum` = 0草稿/1已确认/2已完成/3已取消；库内 status 1=1、2=1；字典 `mes_pro_work_order_status` 与枚举一致。
- 23:27 AI-3：`ToolStatusUtils.workOrderStatusName` 由六值改为 0–3 实际枚举，未知仍「未知状态（N）」；单测改全枚举。
- 23:29 L169：DEPT_MATRIX 改为 `Map<Long,Set>`（20001–20025），解析沿 parent_id 深度上限 10、DENY warn deptId/name；`mappedDeptIds` 供完整性测试。
- 23:31 更新矩阵/域/SALE 测试使用真实 dept_id；AI 139 F0/E0。
- 23:34 外部副本构建 jar，48083 六问复跑全部符合；WO202611300002 显示「已完成」，回答无「审批中」。
- 23:36 ERP 183、MES 230 全绿；停止 48083。
- 23:37 标准 jar 覆盖（396,056,243 B）；报告 `out/overnight-work/final-report-aifix3.md`，准备提交推送。

## L194 知识库重排接线批

- 23:50 基线 `784a2198`；步骤0探针：`gte-rerank-v2` HTTP 200（3 条结果），`gte-rerank` 403 AccessDenied → 定版 gte-rerank-v2。
- 步骤1读码：现有 searchDocument 依赖可选容器 RerankModel Bean（config false 时为空）；AiModelFactoryImpl 无 RERANK 分支 → 选路径 B。
- 00:00 新增 factory `getOrCreateRerankModel`（TongYi，connect 3s/read 5s）、modelService 启用行读取；新增 ai_model id=8 type=6 key_id=3。
- 00:05 searchDocument 改工厂取模型；重排调用 try/catch 降级；发现 DashScope output 文档不带 rerank 分，已显式覆盖 score。
- 00:08 实链发现重排分阈值过滤导致 QA 无召回；阈值恢复作用于向量召回（配置值不变），重排管排序/topK。
- 00:10 单测：反转序 C,B,A 生效；异常回退 A,B,C 不抛错。AI 141、ERP 183、MES 230、system 521/E85。
- 00:12 48083 对比：未启用 242/0.738043、243/0.559338；启用 242/0.654262、243/0.140835；QA 两题正确引用，语料外拒答；停止 48083，标准 jar 覆盖。
- 00:13 报告 `out/overnight-work/final-report-rerank.md`，准备提交推送。

## 平台与薪酬小修批（L172/L171/HR-S1/S4/OA-1/OA-2 + 核查包）

- 00:20 基线 `373e505d`；L172：warehouse/account update-default-status 补 update 权限；全 ERP 写接口扫描无其他缺注解，只读 8 处列报告。
- 00:25 L171：生成改 getUserListByStatus(ENABLE)；提交/复核/发放前整月账号校验（停用/不存在即拒，列出账号）；逐行改 UpdateWrapper 原状态条件更新，0 行抛错；新增错误码 1_030_001_006/007。
- 00:28 HR-S4：PostServiceImpl 单删/批删补存在性 + user_post 引用校验，新增 POST_HAS_USER(1_002_005_004)。
- 00:30 OA：contact/note 分类写端点补 create/update/delete；mail-message 12 端点按 mail-account 体系补 query/update/delete/create。
- 00:32 核查包：@TenantIgnore 58 处；Mapper ${} 137 处（113 静态表达式、24 运态拼接，IoT 为主）；role_menu 13535–13551 清单；review+pay 仅 super_admin；oa_* 48 表均有 tenant_id；web-search.enable=true（application.yaml）。
- 00:36 单测：HrPayrollServiceTest 3 条、PostServiceImplTest 新增 2 条全绿；system 526/E85（DIFF=0）、ERP 183、MES 230、AI 141。
- 00:40 48083：zhangwei 两 update-default → 业务 403；admin 测试仓库/账户 → 200；luodan 提交 2099-12 → 1030001007 整月拦截。
- 00:47 停止 48083，标准 jar 覆盖（396,059,766 B）；报告 `out/overnight-work/final-report-platfix.md`，准备提交推送。

## 库存对账巡检批

- 01:10 实测基线 `be6fd1b6`（平台薪酬批 E 已推送，提示词 373e505d 为 E 前）；48082 PID 40860 未动。
- 01:12 读盘：台账 erp_stock(count/reserved_count)、流水 erp_stock_record(count 正入负出)、未完成出库状态 ERP PROCESS(10)、发运单不参与预占。
- 01:18 新增差异表 erp_stock_recon_diff + SQL；服务按启用租户遍历、两项核对、差异只落表 + warn；单租户 try/catch。
- 01:20 接 Spring @Scheduled（无 Xxl-Job），cron 默认 `0 30 2 * * ?`；手动 POST /erp/stock-recon/run、分页 GET /erp/stock-recon/page。
- 01:26 48083：正常 run tenants=4 checked=44 diff=0；改 tenant1 台账 7217/8010 5282→5283，run diff=1 并落表；恢复 5282 后连跑两次均 diff=0，历史记录按批次保留；tenant100 零差异记录。
- 01:27 有差异单测/失败继续单测 3 条通过；ERP 186、AI 141、MES 230、system 526/E85（DIFF=0）；停止 48083，标准 jar 覆盖。
- 01:28 报告 `out/overnight-work/final-report-recon.md`，准备提交推送。

## 第一部分 AI 评测与可观测

- 10:50 开工基线实测：HEAD 0fdef1bf；erp186/ai141/mes230/system526(E85/F0/S8)。
- 10:55 五步 traceId 日志（INTENT/SENSITIVE/RETRIEVE/GENERATE/AUDIT）+ ai_chat_observability 表/落数；token 取真实 usage。
- 11:00 评测集 60 域问法 + 60 检索对落 test resources；域准确率 95.00%（57/60）。
- 11:01 48083 检索实测 recall@5=98.33%、recall@10=98.33%；五步日志样例与观测行落库。
- 11:05 拒答探针：SENSITIVE 2/2、OUT_OF_DOMAIN 2/2、NO_BASIS 2/2（代码已记 NO_BASIS）；AI 142 F0/E0，其余模块不回退。
- 11:07 报告 `final-report-aieval.md`；准备第一部分提交推送。

## 第二部分 检索双路 + DFA

- 11:15 开始；DFA 升级：AiSensitiveGuard 子串匹配改 Hutool WordTree，NFKC/小写/去空白标点零宽归一化，词表版本 2026-12-03-v1。
- 11:20 新增 3 条归一化绕过用例，AiSensitiveGuardTest 9 条全绿；类目与放行口径未变。
- 11:25 双路检索/FULLTEXT/重建索引因验证环境 FULLTEXT 索引与表结构变更风险，按 40 分钟卡点规则跳过；报告 `final-report-dualretrieval.md` 记录未完成项。
- 本部分提交见 git log。

## 第三部分 BGE-M3 探针

- 11:30 开始；读取第一部分报告：召回@5=98.33% ≥85%，按门槛规则停批。
- 未调用硅基流动、未创建探针模型/影子向量；报告 `final-report-bgem3.md`。

## 第四部分 AI 起草办单

- 11:35 开始；按门禁核查四项护栏：迭代上限/结果截断/每日配额/参数化。
- 11:40 判定门禁未全过（配额与统一迭代上限未落地），按“缺一不许进步骤1”跳过，未写任何起草代码/表；报告 `final-report-draftorder.md`。

## 第五部分 尾巴小修七任务 + system error

- 11:15 L152 退货超限文案改为“此前已退/本次/上限/可退剩余”，销售采购两侧参数顺序修正，并发边界用例补三段数字断言。
- 11:22 L197 图片与知识库异步任务改为提交前捕获 tenantId，异步体内 TenantUtils.execute 恢复；知识库 5 个调用点改签名，新增 2 条租户上下文单测。
- 11:26 L164 销售/采购订单与收发发票金额字段非负校验，新增 3 个错误码；新增/扩展 7 条单测。
- 11:30 L165 核实 MRP 子集重算确会重复：按订单号交集作废旧待确认建议，新增 2 条单测。
- 11:35 system 85 error 定位为 3 个测试类缺新依赖 Bean，补 Mock 后 system 528/F0/E0/S8。
- 11:42 L200 薪酬编辑改条件更新（id+草稿），并发生成捕获唯一键冲突；生产库索引改为 uk_tenant_month_user(tenant_id,month,user_id)，SQL 落盘。
- 11:44 L199 文件模块上行接口只读审计：upload/presigned/create 仅登录无权限串，下载 PermitAll；按授权变更约束不改代码，报告附录记录。
- 11:46 四模块全量：ERP 195、AI 146、MES 230、system 528，全部 F0/E0；报告 `final-report-smalltail.md`，准备第五部分提交推送。

## 链收官

- 11:50 七批链末提交 ee394890 已推送并 ls-remote 回读；四模块 195/146/230/528 全 F0/E0。
- 11:53 仓内直接 package 因 48082 占用 jar 出现 rename 失败并产出薄 jar；改用 git archive 到 `E:\xm\yudao-build-ee394890` 仓外构建。
- 12:00 仓外构建 exit 0，fat jar 396,084,206 字节，SHA-256 09706e7c... 已回拷 `yudao-server/target/yudao-server.jar`；48082 PID 40860 未动，48083 未监听。
- 12:01 报告 `final-report-chain-finale.md` 落盘，准备最终提交推送。

## AI 工具调用四项护栏批

- 开工基线：远端 HEAD `49536ffe`（与 myhub/main 一致），工作区干净；四模块上次实测 ERP 195 / AI 146 / MES 230 / system 528（F0/E0），本批以重跑数字为准。
- 口径：护栏一按工具回调次数计轮（并行多工具各计 1）；护栏二单工具 50 行/12000 字符；护栏三 Redis 每日 200 次/用户；护栏四逐工具复核原生 SQL。
- 12:30 护栏一/二：AiToolCallGuard 包装工具回调，第 6 次返回 TOOL_CALL_LIMIT；AiToolResultTruncator 50 行/12000 字符；真实库销售工具 36 行→10 行标注，审计表落 trace guard-live-1796274782048（round 6/max 5）。
- 12:40 护栏三：Redis 键 ai:quota:{tenant}:{day}:{user}，默认 200；48084 配额=3 实测第 4 次 code=1040004002，恢复 200 后 admin 正常，9506 不受影响。
- 12:50 护栏四：五工具 LIMIT 改 ?，SQL 全参数化；特殊字符用例通过；租户 100 销售工具 total=3 与库内一致（tenant1=36 未混入）。
- 13:20 48084 默认配置回归：销售分布 12/24、KB 两题引用原文、语料外拒答、客户过滤查询正常；停止 48084。
- 13:30 提交 1be1958b/2e91b7f4/59792761/4e37832f/e6e3ba40；AI 159、ERP 195、MES 230、system 528 全部 F0/E0；jar 396,096,627 B SHA-256 0f188138... 已回拷。
- 13:35 报告 `out/overnight-work/final-report-guardrails.md`，准备最终推送。

## 双路检索实施批（诊断先行）

- 开工实测：远端 HEAD `bae6f5af`（与 myhub/main 一致），工作区干净。
- 四模块实测基线：ERP 195 F0/E0、AI 159 F0/E0/S85、MES 230 F0/E0、system 528 F0/E0/S8。
- 评测基线读取 `final-report-aieval.md`：检索集 `yudao-module-ai/src/test/resources/ai-eval/retrieval-questions.json`（60 题，KB id=3，分段 241/242/243，期望分段 top5/top10）；纯向量+重排 recall@5/@10 均 98.33%。
- 13:40 步骤0 诊断：MySQL 8.4.5；ai_knowledge_segment ENGINE=InnoDB、utf8mb4_unicode_ci、tenant1 仅 3 行；ngram_token_size=2；root 具备 INDEX/ALTER/CREATE；PROCESSLIST 无长事务（INNODB_TRX=0）；error log 无 ngram/FT/lock wait 历史报错。结论：环境完全支持 ngram FULLTEXT，上次「大表索引变更风险」不成立。
- 13:41 备份：out/overnight-work/backup-ai_knowledge_segment-20261203.sql（含 CREATE+数据）。
- 13:42 影子表 ai_knowledge_segment_ftshadow（3 行）：ADD FULLTEXT ft_content WITH PARSER ngram 成功，耗时 498ms；MATCH('销售订单')=3、MATCH('开票')=1。
- 13:43 正表建索引 ft_content(content) WITH PARSER ngram 成功，耗时 523ms；SHOW INDEX 确认 FULLTEXT；回滚语句见 out/overnight-work/dualretrieval-fulltext.sql。
- 19:50 步骤2：新增 RetrievalService/Vector/Keyword/RRF，融合后接 rerank；三路 mode 实测 vector/keyword/fused 均有输出；关键词专项“重复行会被拦截吗”vector=[]、keyword=[241]、fused=[241]。
- 19:55 步骤3：reindex 入口 POST /ai/knowledge/segment/reindex；先建新向量再删旧；KB3 重建 9,542ms，期间 8 次检索全部 3 条；前后向量数 3→3；embedding_model/version 回填 text-embedding-v3 / 3。
- 19:57 步骤4：60 题评测 vector 98.33%（59/60），fused 100%（60/60）；KB 两题引用原文、语料外拒答；AI 164、ERP 195、MES 230、system 528 全 F0/E0。
- 19:59 报告 final-report-dualimpl.md，jar 396,105,938 B SHA-256 a53038d7... 已回拷；停止 48085。
