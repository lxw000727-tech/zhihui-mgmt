package cn.iocoder.yudao.module.erp.service.sale;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.aftersale.ErpSaleAfterSaleCreateReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.aftersale.ErpSaleAfterSalePageReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleAfterSaleDO;

/** 售后/索赔记录：只记录与状态流转，不触发库存/资金。 */
public interface ErpSaleAfterSaleService {
    Long create(ErpSaleAfterSaleCreateReqVO reqVO);

    PageResult<ErpSaleAfterSaleDO> getPage(ErpSaleAfterSalePageReqVO reqVO);

    void updateStatus(Long id, Integer status, String result);
}
