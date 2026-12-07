package cn.iocoder.yudao.module.erp.service.purchase;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.erp.controller.admin.purchase.vo.order.ErpPurchaseOrderPageReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.purchase.vo.order.ErpPurchaseOrderSaveReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.purchase.vo.order.ErpPurchaseTransitDetailRespVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.purchase.ErpPurchaseOrderDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.purchase.ErpPurchaseOrderItemDO;
import jakarta.validation.Valid;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * ERP 采购订单 Service 接口
 *
 * @author 智慧管理平台
 */
public interface ErpPurchaseOrderService {

    /**
     * 创建采购订单
     *
     * @param createReqVO 创建信息
     * @return 编号
     */
    Long createPurchaseOrder(@Valid ErpPurchaseOrderSaveReqVO createReqVO);

    /**
     * 更新采购订单
     *
     * @param updateReqVO 更新信息
     */
    void updatePurchaseOrder(@Valid ErpPurchaseOrderSaveReqVO updateReqVO);

    /**
     * 更新采购订单的状态
     *
     * @param id 编号
     * @param status 状态
     */
    void updatePurchaseOrderStatus(Long id, Integer status);

    /**
     * 按增量更新采购订单的已入库数量（L115：原子增量，不再做快照聚合后的整值覆盖）
     *
     * 仅由采购入库单状态流转调用：审核传正增量、反审核传负增量；调用方须已以入库单状态条件更新
     * （影响行数 = 1）保证本次流转只生效一次。未审核入库单的增删改不产生增量，不要调用本方法
     *
     * @param id              采购订单编号
     * @param inCountDeltaMap 入库数量增量 Map：key 采购订单行编号；value 本次入库数量（审核为正、反审核为负）
     */
    void updatePurchaseOrderInCount(Long id, Map<Long, BigDecimal> inCountDeltaMap);

    /**
     * 更新采购订单的退货数量
     *
     * @param orderId 编号
     * @param returnCountMap 退货数量 Map：key 采购订单项编号；value 退货数量
     */
    void updatePurchaseOrderReturnCount(Long orderId, Map<Long, BigDecimal> returnCountMap);

    /**
     * 锁定订单行（L150：退货计数重算前串行化，按订单行主键升序加锁）
     *
     * @param orderIds 订单编号集合
     */
    void lockPurchaseOrderItems(Collection<Long> orderIds);

    /**
     * 删除采购订单
     *
     * @param ids 编号数组
     */
    void deletePurchaseOrder(List<Long> ids);

    /**
     * 获得采购订单
     *
     * @param id 编号
     * @return 采购订单
     */
    ErpPurchaseOrderDO getPurchaseOrder(Long id);

    /**
     * 校验采购订单，已经审核通过
     *
     * @param id 编号
     * @return 采购订单
     */
    ErpPurchaseOrderDO validatePurchaseOrder(Long id);

    /**
     * 获得采购订单分页
     *
     * @param pageReqVO 分页查询
     * @return 采购订单分页
     */
    PageResult<ErpPurchaseOrderDO> getPurchaseOrderPage(ErpPurchaseOrderPageReqVO pageReqVO);

    // ==================== 采购订单项 ====================

    /**
     * 获得采购订单项列表
     *
     * @param orderId 采购订单编号
     * @return 采购订单项列表
     */
    List<ErpPurchaseOrderItemDO> getPurchaseOrderItemListByOrderId(Long orderId);

    /**
     * 获得采购订单项 List
     *
     * @param orderIds 采购订单编号数组
     * @return 采购订单项 List
     */
    List<ErpPurchaseOrderItemDO> getPurchaseOrderItemListByOrderIds(Collection<Long> orderIds);

    /**
     * 获得引用指定产品的采购订单项数量
     *
     * @param productId 产品编号
     * @return 数量
     */
    Long getPurchaseOrderItemCountByProductId(Long productId);

    // ==================== 平台定制：采购在途 ====================

    /**
     * 按产品批量计算"采购在途"未到数量
     *
     * 口径（智慧管理平台，写死）：在途 = Σ 已审核采购订单行的 (count - in_count)，按产品聚合，负数截断 0；
     * 仅统计，不落库、不参与可用量计算
     *
     * @param productIds 产品编号集合，为空时返回全部产品的在途
     * @return key = 产品编号，value = 在途未到数量
     */
    Map<Long, BigDecimal> getPurchaseTransitCountMap(Collection<Long> productIds);

    /**
     * 获得采购在途明细（订单号 / 供应商 / 未到数量）
     *
     * 仅返回未到数量 > 0 的已审核采购订单行
     *
     * @param productId 产品编号，可为 null（返回全部产品）
     * @return 在途明细列表
     */
    List<ErpPurchaseTransitDetailRespVO> getPurchaseTransitDetailList(Long productId);

}
