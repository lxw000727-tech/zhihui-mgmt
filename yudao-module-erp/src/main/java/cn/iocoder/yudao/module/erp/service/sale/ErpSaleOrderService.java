package cn.iocoder.yudao.module.erp.service.sale;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.order.ErpSaleOrderPageReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.order.ErpSaleOrderSaveReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOrderDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOrderItemDO;
import jakarta.validation.Valid;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * ERP 销售订单 Service 接口
 *
 * @author 智慧管理平台
 */
public interface ErpSaleOrderService {

    /**
     * 创建销售订单
     *
     * @param createReqVO 创建信息
     * @return 编号
     */
    Long createSaleOrder(@Valid ErpSaleOrderSaveReqVO createReqVO);

    /**
     * AI 草稿校验：复用手工建单的同一套校验链，但不落正式单
     *
     * @param reqVO 草稿内容
     */
    void validateSaleOrderForDraft(@Valid ErpSaleOrderSaveReqVO reqVO);

    /** 草稿提交生成正式单后，服务端置 AI 来源标记 */
    void markAiDraft(Long id);

    /**
     * 更新销售订单
     *
     * @param updateReqVO 更新信息
     */
    void updateSaleOrder(@Valid ErpSaleOrderSaveReqVO updateReqVO);

    /**
     * 更新销售订单的状态
     *
     * @param id 编号
     * @param status 状态
     */
    void updateSaleOrderStatus(Long id, Integer status);

    /**
     * 更新销售订单的出库数量
     *
     * @param id 编号
     * @param outCountMap 出库数量 Map：key 销售订单项编号；value 出库数量
     */
    void updateSaleOrderOutCount(Long id, Map<Long, BigDecimal> outCountMap);

    /**
     * 更新销售订单的退货数量
     *
     * @param orderId 编号
     * @param returnCountMap 退货数量 Map：key 销售订单项编号；value 退货数量
     */
    void updateSaleOrderReturnCount(Long orderId, Map<Long, BigDecimal> returnCountMap);

    /**
     * 锁定订单行（L151：退货计数重算前串行化，按订单行主键升序加锁）
     *
     * @param orderIds 订单编号集合
     */
    void lockSaleOrderItems(Collection<Long> orderIds);

    /**
     * 删除销售订单
     *
     * @param ids 编号数组
     */
    void deleteSaleOrder(List<Long> ids);

    /**
     * 重算销售订单发货状态
     *
     * 口径 = 已审核出库单行数量聚合 vs 订单行数量：
     * 无已审核出库单 → 0 未发货；全部行发完 → 2 已发货；其余 → 1 部分发货。
     * 由出库单创建/更新/审核/反审核/删除后回调
     *
     * @param orderId 销售订单编号
     */
    void updateSaleOrderDeliveryStatus(Long orderId);

    /**
     * 关闭/开启销售订单
     *
     * 关闭为终态：关闭后不可再创建出库单、退货单、生成生产工单（出库/退货已有单据不受影响）
     *
     * @param id 编号
     * @param closed true 关闭；false 开启
     */
    void updateSaleOrderClosed(Long id, boolean closed);

    /**
     * 获得销售订单
     *
     * @param id 编号
     * @return 销售订单
     */
    ErpSaleOrderDO getSaleOrder(Long id);

    /**
     * 校验销售订单，已经审核通过
     *
     * @param id 编号
     * @return 销售订单
     */
    ErpSaleOrderDO validateSaleOrder(Long id);

    /**
     * 校验销售订单可下推，并对订单行加 FOR UPDATE 行锁
     *
     * 校验规则与 {@link #validateSaleOrder(Long)} 一致，但会对订单行加行锁并持有到调用方事务提交：
     * 并发下推同一订单时在此串行化，防止各事务读到相同的已下推数量导致超推。
     * 必须在事务内调用（实现带 MANDATORY 事务传播，无事务调用会抛错而不是锁失效）
     *
     * @param id 编号
     * @return 销售订单
     */
    ErpSaleOrderDO validateSaleOrderForUpdate(Long id);

    /**
     * 获得销售订单分页
     *
     * @param pageReqVO 分页查询
     * @return 销售订单分页
     */
    PageResult<ErpSaleOrderDO> getSaleOrderPage(ErpSaleOrderPageReqVO pageReqVO);

    // ==================== 销售订单项 ====================

    /**
     * 获得销售订单项列表
     *
     * @param orderId 销售订单编号
     * @return 销售订单项列表
     */
    List<ErpSaleOrderItemDO> getSaleOrderItemListByOrderId(Long orderId);

    /**
     * 获得销售订单项 List
     *
     * @param orderIds 销售订单编号数组
     * @return 销售订单项 List
     */
    List<ErpSaleOrderItemDO> getSaleOrderItemListByOrderIds(Collection<Long> orderIds);

    /**
     * 获得引用指定产品的销售订单项数量
     *
     * @param productId 产品编号
     * @return 数量
     */
    Long getSaleOrderItemCountByProductId(Long productId);

}
