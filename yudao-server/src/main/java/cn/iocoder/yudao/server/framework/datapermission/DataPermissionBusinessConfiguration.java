package cn.iocoder.yudao.server.framework.datapermission;

import cn.iocoder.yudao.framework.datapermission.core.rule.dept.DeptDataPermissionRuleCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 业务模块（MES / ERP）数据权限配置
 *
 * 按方案 D：主数据全厂共享，单据（工单/报工/检验/出入库/订单）按部门隔离。
 * 表通过 dept_id 归属部门；新建单据由数据库触发器按创建人部门自动填充。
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
            "mes_wm_material_stock", "mes_wm_item_receipt", "mes_wm_product_issue",
            // MES 设备
            "mes_dv_repair",
            // ERP 采购/销售/库存
            "erp_purchase_order", "erp_purchase_in", "erp_sale_order", "erp_sale_out", "erp_stock"
    };

    @Bean
    public DeptDataPermissionRuleCustomizer businessDataPermissionRuleCustomizer() {
        return rule -> {
            for (String table : BUSINESS_TABLES) {
                rule.addDeptColumn(table, "dept_id");
            }
        };
    }
}
