package cn.iocoder.yudao.module.erp.controller.admin.sale.vo.aftersale;

import cn.iocoder.yudao.framework.common.pojo.PageParam;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
public class ErpSaleAfterSalePageReqVO extends PageParam {
    private Long orderId;
    private Long customerId;
    private Integer status;
}
