# 链收官最终报告：七批链（platfix → 第五部分）

- 项目：`E:\xm\yudao-vue-pro`，分支 `snapshot`，推送 `myhub snapshot:main`
- 链开工 HEAD：`373e505d`（L194 重排收尾）
- 七批首提交：`be6fd1b6`（platfix）
- 七批末提交：`ee394890`（第五部分）
- 收官文档提交：`92d2a514`（本报告 + 进度）
- 远端 HEAD：`92d2a514c8fc17732038840955aa623f2dd712e6`（`git ls-remote myhub refs/heads/main` 已回读确认）

## 一、七批 HEAD 链与一句话结论

| # | 提交 | 批次 | 一句话结论 |
| --- | --- | --- | --- |
| 1 | `be6fd1b6` | platfix（L172/L171/HR-S1/S4/OA） | 默认状态权限、薪酬生成/流转、岗位引用、OA 权限串按代码口径收口，核查包只读通过 |
| 2 | `0fdef1bf` | 库存对账巡检 | Spring `@Scheduled` + 手动巡检按租户遍历，数量/预占差异只告警落差异表，唯一键防重复，实测可检出并恢复 |
| 3 | `0f8dc673` | 第一部分 AI 评测与可观测 | 五步同 traceId 日志 + `ai_chat_observability` 落数；60 域问法/60 检索对实测域准确率 95.00%、recall@5/@10 98.33%、三类拒答探针全过 |
| 4 | `2ae14413` | 第二部分 检索双路 + DFA | DFA 敏感词升级（NFKC/去空白标点零宽 + 版本化）完成；FULLTEXT 双路、RRF、全量重建索引按 40 分钟规则跳过并如实记录 |
| 5 | `562f7fd9` | 第三部分 BGE-M3 门槛 | 第一部分 recall@5 98.33% ≥85%，按门槛停批，未动生产向量/模型 |
| 6 | `f1c98dc7` | 第四部分 AI 起草办单 | 护栏门禁四项未全过（迭代上限/结果截断/每日配额/参数化扫描），按“缺一不许进”跳过，无起草表/代码 |
| 7 | `ee394890` | 第五部分 尾巴小修 + system error | L152 文案、L197 异步租户、L164 金额非负、L165 MRP 去重、L200 薪酬竞态/唯一键全部落地；system 85 error 清零；L199 文件上行接口只读审计完成 |

## 二、最终四模块测试表（本链收尾实测）

| 套件 | 结果 | 链开工基线 | 说明 |
| --- | --- | --- | --- |
| ERP | **195 tests，F0/E0** | 186 | +9：L164 七条、L165 两条；L152 在原并发用例内加断言 |
| AI | **146 tests，F0/E0，S85** | 141 | +5：第一部分域评测、第二部分 DFA、L197 异步租户（历史增量一并计入） |
| MES | **230 tests，F0/E0** | 230 | 未改 |
| system | **528 tests，F0/E0，S8** | 526，E85 | +2（L200）；E 85→0，F 恒 0，S 不变 |

> 测试基线只增不减；system 的 E 从 85 降到 0，F 未增加，S 不变。

## 三、硬约束遵守

- 租户 100：全程只读，未写入任何评测/冒烟/验证数据；第五部分 SQL 也只对本地库 `hr_payroll` 结构操作，未涉及租户 100 数据。
- 账号密码：未改任何账号/密码。
- 48082：未停止、未重启；仅在本地库执行一次加索引 DDL（非破坏、无数据变更）。
- 红线方法体未改：`updateStockCountReserved`、`updateSaleOrderDeliveryStatus`、MES 退货单号联动、退货审批流、`MesProWorkOrderErpBridge`。
- 授权类变更：未新增/修改角色、菜单、`role_menu`、权限串；L199 发现的文件上行权限缺口只在报告附录记录，待主审。
- 验证实例：48083 已停止；本轮未新开常驻实例。
- DB 结构变更仅 L200 明确要求的一处唯一键，SQL 已随提交落盘。

## 四、交付物

- 分部分报告：
  - `out/overnight-work/final-report-platfix.md`（既有）
  - `out/overnight-work/final-report-recon.md`
  - `out/overnight-work/final-report-aieval.md`
  - `out/overnight-work/final-report-dualretrieval.md`
  - `out/overnight-work/final-report-bgem3.md`
  - `out/overnight-work/final-report-draftorder.md`
  - `out/overnight-work/final-report-smalltail.md`
- SQL：`l197-stock-recon-diff.sql`、`l198-chat-observability.sql`、`l200-payroll-unique.sql`
- 标准 jar：`yudao-server/target/yudao-server.jar`（外部副本构建后回拷，大小与 SHA-256 见下）
- 全部提交已推送，工作区干净（以 `git status` 为准）。

## 五、遗留（如实记录，不冒充完成）

1. **第二部分双路检索未实施**：MySQL ngram FULLTEXT 索引、关键词召回、RetrievalService 双实现/RRF、全量重建索引通道、embedding 模型/版本字段均跳过；当前仅向量召回 + L194 重排，DFA 仅为输入侧关键词层。
2. **第四部分 AI 起草办单未实施**：护栏门禁未全过，未建起草表、未写起草代码；需先补统一工具迭代上限、结果行截断、按用户日配额、SQL 参数化扫描后再开。
3. **第一部分仅非流式主链路**：`sendChatMessageStream` 未逐步埋点；拒答率是 6 条探针口径，非 60 条全量逐条模型调用。
4. **L199 文件上行权限未加固**：`upload`/`presigned-url`/`create` 仅登录可达、无权限串；按授权变更禁令未改，待主审决定是否新增 `infra:file:upload` 并补角色。
5. **薪酬唯一键软删除边界**：`uk_tenant_month_user(tenant_id,month,user_id)` 对软删除行同样生效；软删后同月同人重建仍冲突，需主审决定是否把 `deleted` 纳入唯一键或改物理删除。
6. **48082 运行中 jar 锁定**：仓内 `mvn package` 会因 rename 失败产出薄 jar，本链采用仓外副本构建后回拷；后续打包请沿用该方式，勿直接覆盖运行中 jar。

## 六、jar 信息

- 路径：`E:\xm\yudao-vue-pro\yudao-server\target\yudao-server.jar`
- 构建方式：`git archive HEAD` → `E:\xm\yudao-build-ee394890` → `mvn -o -DskipTests package` → 回拷
- 大小：**396,084,206 字节**
- SHA-256：`09706e7cca52654f1c08fd1cd617b064c06f7bde8f7a473f221567420784bd7c`
- 说明：仓外构建成功（exit 0），已回拷覆盖仓内薄 jar；48082 进程未重启，仍监听 48082（PID 40860）。