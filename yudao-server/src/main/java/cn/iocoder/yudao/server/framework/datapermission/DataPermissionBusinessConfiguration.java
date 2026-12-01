package cn.iocoder.yudao.server.framework.datapermission;

import cn.iocoder.yudao.framework.datapermission.core.rule.dept.DeptDataPermissionRuleCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 业务模块（MES / ERP）数据权限配置
 *
 * 按方案 D：主数据全厂共享，单据（工单/报工/检验/出入库/订单）按部门隔离。
 * 表通过 dept_id 归属部门；新建单据由数据库触发器按创建人部门自动填充。
 *
 * L128 修复：原先只注册 dept_id 列，SELF 范围（data_scope=5）用户两个表达式皆为空，
 * 框架兜底拼 EqualsTo(null, null) 变成 AND NULL = NULL 恒假，导致所有 SELF 角色在这批表上列表恒空
 * （连本人创建的单据都看不见）。现为同一批表补 user 列映射 creator，SELF 落为 creator = 当前用户 id；
 * DEPT / ALL 行为不变。
 *
 * 关于 erp_sale_return：L128 时该表无 dept_id 列（仅 creator），若只注册 user 列，
 * DEPT 范围（部门非空 + 不看自己）用户两个条件皆为空，会被 fail-fast 判为配置不自洽而报错，
 * 故当时维持未注册状态（对所有人可见）。
 * L130 已补齐 dept_id 列（存量按 creator 当前部门回填、新建由触发器 trg_erp_sale_return_dept 填充），
 * 该表随之纳入本注册清单，SELF 落为 creator = 当前用户、DEPT 落为 dept_id IN (...)。
 */
@Configuration(proxyBeanMethods = false)
public class DataPermissionBusinessConfiguration {

    /** 需要按部门隔离的业务表 */
    private static final String[] BUSINESS_TABLES = {
            // MES 生产
            "mes_pro_work_order", "mes_pro_feedback", "mes_pro_task",
            // MES 质量
            "mes_qc_iqc", "mes_qc_ipqc", "mes_qc_oqc",
            // MES 仓储
            "mes_wm_item_receipt", "mes_wm_product_issue",
            // MES 设备
            "mes_dv_repair",
            // ERP 采购/销售/库存
            "erp_purchase_order", "erp_purchase_in", "erp_sale_order", "erp_sale_out",
            // ERP 销售退货（L130：补齐 dept_id 列后纳入，见类注释）
            "erp_sale_return"
    };

    /** creator 列存放创建人用户编号（字符串），与 DeptDataPermissionRule.buildUserExpression 的等价比较一致 */
    private static final String USER_COLUMN_NAME = "creator";

    @Bean
    public DeptDataPermissionRuleCustomizer businessDataPermissionRuleCustomizer() {
        return rule -> {
            for (String table : BUSINESS_TABLES) {
                rule.addDeptColumn(table, "dept_id");
                // L128：同一批表补 user 列，SELF 范围才能落为 creator = 当前用户
                rule.addUserColumn(table, USER_COLUMN_NAME);
            }
        };
    }
}
