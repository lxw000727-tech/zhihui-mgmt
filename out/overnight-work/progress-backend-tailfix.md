# 收尾补测批进度

- 开工 HEAD `d660a1a9`，与 myhub/main 一致，工作区干净。
- 基线：ERP197 F0/E0、AI172 F0/E0/S85、MES230 F0/E0、system533 F0/E0/S8。
- 步骤0：马拉松新增测试对账：HrPayrollServiceTest 总 8（新增3：复活/拒绝/幂等），SensitiveAmountSerializerTest 2，system +5=3+2；ERP +2=ErpStockReconDispositionTest 2；AI +3=ToolDataScopeUtilsTest 3；均已 surefire 实际执行，无未跑测试类。
- 步骤1：erp:stock-recon:dispose 菜单 13556，授 super_admin/gm/wh_manager/fin_manager；实测 plan_manager PUT 403、GET 200；wh_manager PUT 成功；审计照常。
- 步骤2：erp:sale-after-sale:query/create/update 三串；query 授 12 角色、create/update 授 super_admin/sale_manager/sale_clerk/sale_staff（sale_staff 为满足“zhangwei 全链仍走通”补授）；zhangwei 对订单15055 创建→处理中→关闭成功；pur_staff page 403；旧串不再用于注解。
- 步骤3：临时 mask_probe/maskprobe（20130/9730，密码123456）授 payroll query、销售/采购 query+export；薪酬8字段***、销售价格***、采购价格***、导出价格字段缺失、stock 403；清理后 user/role/role_menu/user_role 全0，登录失败。
- 步骤4：ai:audit:query 菜单13560 仅 super_admin；GET /ai/audit/daily-stats 2026-12-02~03 返回两日；表无 tool_name/截断/限轮/配额字段，unsupportedMetrics 明示；非超管 403。
- 回归：ERP197、AI175、MES230、system533，F0/E0；48086 已停止。
