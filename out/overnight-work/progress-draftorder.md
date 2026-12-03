# AI 起草办单试点批进度

- 开工基线：HEAD `884b5fbf`（L199 收尾）；四模块实测 ERP 195、AI 164、MES 230、system 528，全部 F0/E0。
- 步骤0 护栏核验：`AiGuardrailProperties` 四键仍在（maxToolRounds=5、maxToolRows=50、maxToolChars=12000、dailyQuota=200）；`AiToolCallGuard` 的 TOOL_CALL_LIMIT/wrapAll 仍在；application.yaml 配置块仍在。
- 步骤0 默认 50 行补测：tenant1 临时补 20 张 TEST-AIDRAFT 销售订单（总数 36→56），真实工具 + 默认 maxToolRows=50 实测返回 50 行、`truncatedNote=已截断，共 56 行`；测试后删除 20 张测试订单，恢复 36 张。
- 步骤1/2：新增 `ai_sale_order_draft` 表、草稿 DO/Mapper/VO/Service/Controller；创建草稿走默认 ChatModel 抽取 + 客户/产品精确匹配 + `validateSaleOrderForDraft`（与手工建单同校验链）；提交走 `createSaleOrder`，diff 落 `submit_diff` + 操作日志，0→2 抢占防并发重复。
- 步骤3：接口契约：POST /ai/sale-order/draft/create、GET /ai/sale-order/draft/get、POST /ai/sale-order/draft/submit。
- 待办：临时实例全链路实测、报告、四模块回归、推送。- 21:35 实链路：draft id=2（客户6057/产品7217/10@100）→ 人工改 12 提交 → 正式单 15111 ttotal_price=1200，diff `items[0].count ai=10 human=12`；重复提交 duplicated=true。
- 21:40 非法：客户不存在 1040012000；数量 -5 → 1020201013；单价 -100 → 1020201015；他人查/提交 1040012007；无权限提交 403；审计 system_operate_log tenant_id=1（CREATE/SUBMIT/DENY）。
- 21:45 AI 169、ERP 195、MES 230、system 528；jar 396,137,390 B SHA-256 bc36936b...；48085 已停止。
- 复测补充：L199 presigned/create 业务角色 zhangwei 均 code=0；空目录默认 attachment（白名单内）实测成功；非法目录仍 1001003005。
- mode：接口需 ai:knowledge:query（tenant1 仅超管），新增 super_admin 门禁；admin vector=[]、fused=[241]，zhangwei 403；定性低风险技术债。
- 步骤4：L195 tenant100 销售工具 total=3 与库一致；L194 KB 242/243/241；矩阵 zhangwei 采购拒绝；销售分布 12/24。
- 收尾：AI 169、ERP 195、MES 230、system 528；jar 396,137,928 B SHA-256 44af3708...；48085 已停止。
