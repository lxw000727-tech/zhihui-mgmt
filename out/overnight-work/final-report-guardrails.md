# AI 工具调用四项护栏批最终报告

- 项目：`E:\xm\yudao-vue-pro`，分支 `snapshot`，推送 `myhub snapshot:main`
- 开工基线：远端 HEAD `49536ffe`（`git ls-remote` 与工作区一致，开工时工作区干净）
- 本批提交：
  - 护栏一：`1be1958b`，补充 `e6e3ba40`（每次超限均落审计）
  - 护栏二：`2e91b7f4`
  - 护栏三：`59792761`
  - 护栏四：`4e37832f`
- 验证实例：**48084**（本批临时启动，已停止）。开工时 48083 已被非本批进程占用（PID 42340，12:44 启动，未操作），故改用 48084；48082（PID 40860）全程未重启。
- 租户：所有实测均在租户 1；租户 100 仅做只读工具探针，无写入。

## 一、四护栏配置清单

配置文件：`yudao-server/src/main/resources/application.yaml`（`yudao.ai.guardrails`），代码读取：`AiGuardrailProperties.java:21/24/27/30`（`@Value`）。

| 配置键 | 默认值 | 含义 | 热生效 |
| --- | --- | --- | --- |
| `yudao.ai.guardrails.max-tool-rounds` | 5 | 单次问答工具调用次数上限 | 否（启动读取） |
| `yudao.ai.guardrails.max-tool-rows` | 50 | 单工具返回行数上限 | 否 |
| `yudao.ai.guardrails.max-tool-chars` | 12000 | 单工具返回字符数上限 | 否 |
| `yudao.ai.guardrails.daily-quota` | 200 | 每用户每自然日问答次数上限 | 否 |

验证时通过启动参数覆盖：`--yudao.ai.guardrails.daily-quota=3`、`--yudao.ai.guardrails.max-tool-rows=10`；回归时恢复默认。

## 二、护栏一：工具调用最大迭代轮数

- 实现：`AiToolCallGuard.java`，在 `AiChatMessageServiceImpl.java:591` 用 `wrapAll` 包装 `ToolCallback`；每次问答在 `:262`（非流式）/`:377`（流式）建立 `RequestContext`。
- 口径：按**工具回调次数**计轮；同一轮模型并行调用多个工具时每个工具各计 1 次。
- 超限行为：第 6 次回调不再执行真实工具，返回 `{"error":"TOOL_CALL_LIMIT",...,"message":"工具调用已达上限..."}`；非流式回答末尾追加“本次工具调用已达上限”系统提示（`:280` 附近），流式在完成时追加并落库。
- 审计：`AiToolCallAuditService.java:22` 每次超限调用都插入 `ai_tool_call_audit`（时间、tenant、trace、user、conversation、question_id、tool、round、max）；表 SQL：`out/overnight-work/guardrails-tool-audit.sql`，本地库已执行。
- 单测：`AiToolCallGuardTest` 2 条 + `AiToolCallAuditServiceTest` 1 条（H2 真实落库）。
- **实测证据（真实库 + 真实审计表）**：
  - 临时 live 用例（已删除、不提交）对真实工具回调包装后连续调用 6 次：前 5 次真实执行，第 6 次返回 `TOOL_CALL_LIMIT`。
  - 审计表实查：
    ```
    trace_id=guard-live-1796274782048  tenant=1 user=9500 conversation=86
    tool=erp_sale_order_query round_no=6 max_rounds=5 create_time=2026-12-03 13:13:02
    ```
  - 正常 1–2 轮调用单测通过，不产生审计。
- 说明：真实模型对“连续调用 6 次”的指令拒绝配合（只基于已有快照回答，未发起 6 次工具调用），因此第 6 次截停使用可执行用例验证，而非依赖模型自愿循环。

## 三、护栏二：工具结果行数/字符截断

- 实现：`AiToolResultTruncator.java:28`；单工具数组最多 50 行、整体最多 12000 字符；超限时追加：
  - `truncated=true`
  - `truncatedNote="已截断，共 N 行，返回前 M 行"`
  - `returnedRows=M`
- 嵌套所有数组字段均截断；`total/totalCount/totalRows/count` 用于识别真实总行数，避免工具自身 LIMIT 掩盖总量。
- 单测：`AiToolResultTruncatorTest` 3 条（120→50、正常过滤不截断、20000 字符→preview 仍为合法 JSON）。
- **实测证据（真实库销售订单工具）**：
  - 租户 1 实际销售订单 36 张；临时把 `max-tool-rows` 调为 10，真实工具返回后截断：
    - `orders` 数组 10 条
    - `truncated=true`
    - `truncatedNote="已截断，共 36 行，返回前 10 行"`
  - 默认 50 时，单元用例 120 行 → 返回 50 行、标注“已截断，共 120 行”。
  - 带客户过滤的正常查询（“客户名称包含比亚迪”）未出现截断标注，正常返回 10 条。
- 口径提示：标注中的 N 为工具声明的真实总行数（优先 `total`），不是截断后行数；模型按截断后样本作答。

## 四、护栏三：每用户每日 AI 调用配额

- 实现：`AiChatQuotaService.java:37`；`AiChatMessageServiceImpl.java:171`（非流式）、`:316`（流式）在问答入口计数。
- 计数落点：**Redis 原子 INCR**，键 `ai:quota:{tenantId}:{yyyyMMdd}:{userId}`，首次计数设置 2 天 TTL。
  - 选择 Redis 的理由：高频原子计数、不污染业务库；自然日按应用服务器时区。
  - Redis 故障时 fail-open（记录 warn 后放行），避免基础设施故障导致 AI 整体不可用。
- 错误码：`CHAT_DAILY_QUOTA_EXCEED = 1_040_004_002`（`ErrorCodeConstants.java:35`），文案“今日 AI 调用次数已达上限（{} 次），次日恢复”。
- **实测证据（48084，`daily-quota=3`）**：
  | 请求 | 用户 | 结果 |
  | --- | --- | --- |
  | 第 1/2/3 次 | 9500 admin | `code=0` 正常 |
  | 第 4 次 | 9500 admin | `code=1040004002`，msg=今日 AI 调用次数已达上限（3 次），次日恢复 |
  | 同时 | 9506 zhangwei | `code=0`，未被 A 用户超限影响 |
- 恢复默认：重启 48084（不覆盖 `daily-quota`，即 200）后，同一 admin 再次调用 `code=0`。
- 单测：`AiChatQuotaServiceTest` 3 条（超限、用户隔离、Redis 故障 fail-open）。

## 五、护栏四：工具入参参数化复核

全部原生 SQL/JdbcTemplate 复核如下（SQL 文本拼装的均为固定片段，用户输入全部以 `?` 绑定；LIMIT 已从整数拼接改为 `?`）：

| 工具/位置 | SQL 位置 | 结论 |
| --- | --- | --- |
| 销售订单查询 `ErpSaleOrderQueryToolFunction` | `:77` count、`:78` 分布、`:81` 明细；WHERE `tenant_id / LIKE / status` 均 `?`，`:84` `LIMIT ?` | 通过 |
| 采购订单查询 `ErpPurchaseOrderQueryToolFunction` | `:77/:78/:80/:83`；LIKE/status/tenant `?`，`:86` `LIMIT ?` | 通过 |
| 库存查询 `ErpStockQueryToolFunction` | `:78/:79/:82`；产品/仓库 LIKE、tenant `?`，`:84` `LIMIT ?` | 通过 |
| 工单查询 `MesWorkOrderQueryToolFunction` | `:78/:80/:84`；keyword/status/tenant `?`，`:87` `LIMIT ?` | 通过 |
| IQC 查询 `MesIqcQueryToolFunction` | `:70/:71/:75`；keyword/tenant `?`，`:78` `LIMIT ?` | 通过 |
| 考勤查询 `AttendanceMyQueryToolFunction` | `:65` 统计、`:81` 明细；userId/tenant/days `?`，LIMIT 10 为固定常量 | 通过 |
| 用户资料 `UserProfileQueryToolFunction` | `:84` `AdminUserApi.getUser(id)`，id 走 MyBatis 参数，外层 `TenantUtils.execute` | 通过 |
| 建号意图 `AiUserCreateHandler` | `:350/:432/:450/:470/:486`；username/tenant、dept/post name 均 `?` | 通过 |
| AI 查询审计 `AiBizDataQueryService` | `:471` INSERT 全 `?`（含 tenant_id） | 通过 |

- 特殊字符用例：`AiToolSqlParameterizationTest` 用 `x' OR '1'='1` 作为客户名，捕获 SQL 断言未出现该串、只作为绑定参数；同时断言 `LIMIT ?` 与 limit 参数。考勤工具断言 SQL 始终含 `user_id = ?`、`tenant_id = ?`。
- **L195 租户条件复核**：五个工具 WHERE 首段仍为 `tenant_id = ?`，未因本次改动丢失；实测租户 100 上下文调用销售订单工具：
  - 工具返回 `total=3`，与库内 `tenant_id=100` 实际 3 行一致；
  - 同库 `tenant_id=1` 为 36 行，未混入租户 100 结果。
  - 探针为临时 JUnit（已删除、不提交），只读，无租户 100 写入。

## 六、端到端集成回归（48084，默认配置）

| 用例 | 结果 |
| --- | --- |
| 销售订单状态分布 | `code=0`，回答“已审核 12 单、未审核 24 单”，注明统计时间 2026-12-03 13:29 |
| KB 题 1：销售订单录入规范 | `code=0`，引用知识库原文要点（原始订单登记、料号对照、成交价 >0、拦截项） |
| KB 题 2：销售退货处理流程 | `code=0`，引用知识库原文流程（关联已审核订单、审核、退款 cap、关闭售后、红冲） |
| 语料外问题：食堂菜单 | `code=0`，明确说明不在数据范围、建议查看行政通知，未编造 |
| 带过滤查询：客户含“比亚迪” | `code=0`，返回 10 条样本，无截断标注 |

结论：护栏全开不误伤正常问答；工具调用、知识库引用、拒答均正常。

## 七、测试与回归

| 套件 | 本批收尾 | 开工基线 | 说明 |
| --- | --- | --- | --- |
| AI | **159 tests，F0/E0/S85** | 146 | +13：护栏一 3、护栏二 3、护栏三 3、护栏四 2、审计/参数化等 |
| ERP | **195 F0/E0** | 195 | 未改，全量回归通过 |
| MES | **230 F0/E0** | 230 | 未改，全量回归通过 |
| system | **528 F0/E0/S8** | 528/F0/E0 | 未改，全量回归通过；E 恒 0 |

## 八、改动文件与数据库

- 主代码：
  - `AiGuardrailProperties.java`、`AiToolCallGuard.java`、`AiToolResultTruncator.java`、`AiToolCallAuditService.java`、`AiChatQuotaService.java`
  - `AiChatMessageServiceImpl.java`（配额入口、工具上下文、超限提示）
  - `ErrorCodeConstants.java`（`CHAT_DAILY_QUOTA_EXCEED`）
  - 五个工具 SQL `LIMIT ?`：销售/采购/库存/工单/IQC
  - `application.yaml` 护栏配置块
- 测试：`AiToolCallGuardTest`、`AiToolResultTruncatorTest`、`AiChatQuotaServiceTest`、`AiToolCallAuditServiceTest`、`AiToolSqlParameterizationTest`、`AiChatMessageServiceImplTest`（补 mock）
- SQL：`out/overnight-work/guardrails-tool-audit.sql`（本地库已执行）
- 标准 jar：`yudao-server/target/yudao-server.jar`，396,096,627 字节，SHA-256 `0f1881380000cc4489f213604187def27811df486da861e7d175345983599681`（仓外 `git archive HEAD` 构建后回拷，避免 48082 占用导致薄 jar）
- 验证实例 48084 已停止；48083 的既有进程（PID 42340）未操作；48082 未重启。

## 九、结论与门禁

四项护栏均有量化验收证据：第 6 次调用截停 + 真实审计行、36→10 行截断标注、配额第 4 次拒绝码 `1040004002`、特殊字符 SQL 绑定与租户 100 行数一致。

**本批关项后，起草办单批可按原提示词重跑，护栏部分以本批产物为准、不再重做。**

遗留：
- 护栏一轮数按“工具回调次数”计，同一轮并行多工具会消耗多次额度；如需按模型回合计数，需改造 Spring AI ToolCallingManager，另行评估。
- 配额 Redis 故障为 fail-open；若要求故障期间也严格限流，需改 fail-closed 并接受 AI 不可用风险。
- 截断标注的 N 依赖工具返回 `total` 字段；新增工具须保持该字段，否则只能按数组实际行数标注。
- 48083 当前被非本批进程占用，后续复测请先确认归属或改用其他端口。