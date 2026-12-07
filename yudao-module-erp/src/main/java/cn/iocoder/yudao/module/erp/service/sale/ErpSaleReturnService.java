package cn.iocoder.yudao.module.erp.service.sale;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.returns.ErpSaleReturnPageReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.returns.ErpSaleReturnSaveReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleReturnDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleReturnItemDO;
import jakarta.validation.Valid;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;

/**
 * ERP 销售退货 Service 接口
 *
 * @author 智慧管理平台
 */
public interface ErpSaleReturnService {

    /**
     * 创建销售退货
     *
     * @param createReqVO 创建信息
     * @return 编号
     */
    Long createSaleReturn(@Valid ErpSaleReturnSaveReqVO createReqVO);

    /**
     * 更新销售退货
     *
     * @param updateReqVO 更新信息
     */
    void updateSaleReturn(@Valid ErpSaleReturnSaveReqVO updateReqVO);

    /**
     * 更新销售退货的状态
     *
     * @param id 编号
     * @param status 状态
     */
    void updateSaleReturnStatus(Long id, Integer status);

    /**
     * 更新销售退货的退款金额
     *
     * @param id 编号
     * @param refundPrice 退款金额
     */
    void updateSaleReturnRefundPrice(Long id, BigDecimal refundPrice);

    /**
     * 锁定退货单行（L78：收款单聚合重算前加行锁，串行化同一退货单的退款金额回写）
     *
     * @param id 退货单编号
     */
    void lockSaleReturnForUpdate(Long id);

    /**
     * 关闭售后（平台定制）：需货物环节与退款环节均完成，缺一不可，否则报错指明缺哪一环
     *
     * @param id 编号
     */
    void closeSaleReturn(Long id);

    /**
     * 开启售后（平台定制）
     *
     * @param id 编号
     */
    void openSaleReturn(Long id);

    /**
     * 回写货物环节完成标记（平台定制，服务层专用）
     *
     * MES 退货收货上架完成后按 ERP 退货单号回写；仅退款类型的售后货物环节天然完成，忽略
     *
     * @param erpReturnNo ERP 销售退货单号
     */
    void updateSaleReturnGoodsFinished(String erpReturnNo);

    /**
     * 回写退款环节完成标记（平台定制，服务层专用）
     *
     * @param id 编号
     */
    void updateSaleReturnRefundFinished(Long id);

    /**
     * 删除销售退货
     *
     * @param ids 编号数组
     */
    void deleteSaleReturn(List<Long> ids);

    /**
     * 获得销售退货
     *
     * @param id 编号
     * @return 销售退货
     */
    ErpSaleReturnDO getSaleReturn(Long id);

    /**
     * 校验销售退货，已经审核通过
     *
     * @param id 编号
     * @return 销售退货
     */
    ErpSaleReturnDO validateSaleReturn(Long id);

    /**
     * 获得销售退货分页
     *
     * @param pageReqVO 分页查询
     * @return 销售退货分页
     */
    PageResult<ErpSaleReturnDO> getSaleReturnPage(ErpSaleReturnPageReqVO pageReqVO);

    // ==================== 销售退货项 ====================

    /**
     * 获得销售退货项列表
     *
     * @param returnId 销售退货编号
     * @return 销售退货项列表
     */
    List<ErpSaleReturnItemDO> getSaleReturnItemListByReturnId(Long returnId);

    /**
     * 获得销售退货项 List
     *
     * @param returnIds 销售退货编号数组
     * @return 销售退货项 List
     */
    List<ErpSaleReturnItemDO> getSaleReturnItemListByReturnIds(Collection<Long> returnIds);

    /**
     * 获得引用指定产品的销售退货项数量
     *
     * @param productId 产品编号
     * @return 数量
     */
    Long getSaleReturnItemCountByProductId(Long productId);

}
