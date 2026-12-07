package cn.iocoder.yudao.module.erp.service.purchase;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.common.util.number.MoneyUtils;
import cn.iocoder.yudao.framework.common.util.object.BeanUtils;
import cn.iocoder.yudao.module.erp.controller.admin.purchase.vo.order.ErpPurchaseOrderPageReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.purchase.vo.order.ErpPurchaseOrderSaveReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.purchase.vo.order.ErpPurchaseTransitDetailRespVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.product.ErpProductDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.purchase.ErpPurchaseOrderDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.purchase.ErpPurchaseOrderItemDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.purchase.ErpSupplierDO;
import cn.iocoder.yudao.module.erp.dal.mysql.purchase.ErpPurchaseOrderItemMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.purchase.ErpPurchaseOrderMapper;
import cn.iocoder.yudao.module.erp.dal.redis.no.ErpNoRedisDAO;
import cn.iocoder.yudao.module.erp.enums.ErpAuditStatus;
import cn.iocoder.yudao.module.erp.service.finance.ErpAccountService;
import cn.iocoder.yudao.module.erp.service.product.ErpProductService;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.framework.common.util.collection.CollectionUtils.*;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.*;

// TODO 芋艿：记录操作日志

/**
 * ERP 采购订单 Service 实现类
 *
 * @author 智慧管理平台
 */
@Service
@Validated
public class ErpPurchaseOrderServiceImpl implements ErpPurchaseOrderService {

    @Resource
    private ErpPurchaseOrderMapper purchaseOrderMapper;
    @Resource
    private ErpPurchaseOrderItemMapper purchaseOrderItemMapper;

    @Resource
    private ErpNoRedisDAO noRedisDAO;

    @Resource
    private ErpProductService productService;
    @Resource
    private ErpSupplierService supplierService;
    @Resource
    private ErpAccountService accountService;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long createPurchaseOrder(ErpPurchaseOrderSaveReqVO createReqVO) {
        // 1.0 L164：金额字段非负（优惠率、定金、明细单价/税率）
        validatePurchaseOrderAmounts(createReqVO);
        // 1.1 校验订单项的有效性
        List<ErpPurchaseOrderItemDO> purchaseOrderItems = validatePurchaseOrderItems(createReqVO.getItems());
        // 1.2 校验供应商
        supplierService.validateSupplier(createReqVO.getSupplierId());
        // 1.3 校验结算账户
        if (createReqVO.getAccountId() != null) {
            accountService.validateAccount(createReqVO.getAccountId());
        }
        // 1.4 生成订单号，并校验唯一性
        String no = noRedisDAO.generate(ErpNoRedisDAO.PURCHASE_ORDER_NO_PREFIX);
        if (purchaseOrderMapper.selectByNo(no) != null) {
            throw exception(PURCHASE_ORDER_NO_EXISTS);
        }

        // 2.1 插入订单
        ErpPurchaseOrderDO purchaseOrder = BeanUtils.toBean(createReqVO, ErpPurchaseOrderDO.class, in -> in
                .setNo(no).setStatus(ErpAuditStatus.PROCESS.getStatus()));
        calculateTotalPrice(purchaseOrder, purchaseOrderItems);
        purchaseOrderMapper.insert(purchaseOrder);
        // 2.2 插入订单项
        purchaseOrderItems.forEach(item -> item.setInCount(BigDecimal.ZERO).setReturnCount(BigDecimal.ZERO));
        purchaseOrderItems.forEach(o -> o.setOrderId(purchaseOrder.getId()));
        purchaseOrderItemMapper.insertBatch(purchaseOrderItems);
        return purchaseOrder.getId();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updatePurchaseOrder(ErpPurchaseOrderSaveReqVO updateReqVO) {
        // 1.0 L164：金额字段非负（优惠率、定金、明细单价/税率）
        validatePurchaseOrderAmounts(updateReqVO);
        // 1.1 校验存在
        ErpPurchaseOrderDO purchaseOrder = validatePurchaseOrderExists(updateReqVO.getId());
        if (ErpAuditStatus.APPROVE.getStatus().equals(purchaseOrder.getStatus())) {
            throw exception(PURCHASE_ORDER_UPDATE_FAIL_APPROVE, purchaseOrder.getNo());
        }
        // 1.2 校验供应商
        supplierService.validateSupplier(updateReqVO.getSupplierId());
        // 1.3 校验结算账户
        if (updateReqVO.getAccountId() != null) {
            accountService.validateAccount(updateReqVO.getAccountId());
        }
        // 1.4 校验订单项的有效性
        List<ErpPurchaseOrderItemDO> purchaseOrderItems = validatePurchaseOrderItems(updateReqVO.getItems());

        // 2.1 更新订单
        ErpPurchaseOrderDO updateObj = BeanUtils.toBean(updateReqVO, ErpPurchaseOrderDO.class);
        calculateTotalPrice(updateObj, purchaseOrderItems);
        purchaseOrderMapper.updateById(updateObj);
        // 2.2 更新订单项
        updatePurchaseOrderItemList(updateReqVO.getId(), purchaseOrderItems);
    }

    private void calculateTotalPrice(ErpPurchaseOrderDO purchaseOrder, List<ErpPurchaseOrderItemDO> purchaseOrderItems) {
        purchaseOrder.setTotalCount(getSumValue(purchaseOrderItems, ErpPurchaseOrderItemDO::getCount, BigDecimal::add));
        purchaseOrder.setTotalProductPrice(getSumValue(purchaseOrderItems, ErpPurchaseOrderItemDO::getTotalPrice, BigDecimal::add, BigDecimal.ZERO));
        purchaseOrder.setTotalTaxPrice(getSumValue(purchaseOrderItems, ErpPurchaseOrderItemDO::getTaxPrice, BigDecimal::add, BigDecimal.ZERO));
        purchaseOrder.setTotalPrice(purchaseOrder.getTotalProductPrice().add(purchaseOrder.getTotalTaxPrice()));
        // 计算优惠价格
        if (purchaseOrder.getDiscountPercent() == null) {
            purchaseOrder.setDiscountPercent(BigDecimal.ZERO);
        }
        purchaseOrder.setDiscountPrice(MoneyUtils.priceMultiplyPercent(purchaseOrder.getTotalPrice(), purchaseOrder.getDiscountPercent()));
        purchaseOrder.setTotalPrice(purchaseOrder.getTotalPrice().subtract(purchaseOrder.getDiscountPrice()));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updatePurchaseOrderStatus(Long id, Integer status) {
        boolean approve = ErpAuditStatus.APPROVE.getStatus().equals(status);
        // 1.1 校验存在
        ErpPurchaseOrderDO purchaseOrder = validatePurchaseOrderExists(id);
        // 1.2 校验状态
        if (purchaseOrder.getStatus().equals(status)) {
            throw exception(approve ? PURCHASE_ORDER_APPROVE_FAIL : PURCHASE_ORDER_PROCESS_FAIL);
        }
        // 1.3 存在采购入单，无法反审核
        if (!approve && purchaseOrder.getInCount().compareTo(BigDecimal.ZERO) > 0) {
            throw exception(PURCHASE_ORDER_PROCESS_FAIL_EXISTS_IN);
        }
        // 1.4 存在采购退货单，无法反审核
        if (!approve && purchaseOrder.getReturnCount().compareTo(BigDecimal.ZERO) > 0) {
            throw exception(PURCHASE_ORDER_PROCESS_FAIL_EXISTS_RETURN);
        }

        // 2. 更新状态
        int updateCount = purchaseOrderMapper.updateByIdAndStatus(id, purchaseOrder.getStatus(),
                new ErpPurchaseOrderDO().setStatus(status));
        if (updateCount == 0) {
            throw exception(approve ? PURCHASE_ORDER_APPROVE_FAIL : PURCHASE_ORDER_PROCESS_FAIL);
        }
    }

    /** L164：金额类字段非负，避免负数优惠/税额反向放大应付 */
    static void validatePurchaseOrderAmounts(ErpPurchaseOrderSaveReqVO reqVO) {
        checkNonNegative(reqVO.getDiscountPercent(), "优惠率");
        checkNonNegative(reqVO.getDepositPrice(), "定金金额");
        if (reqVO.getItems() != null) {
            for (ErpPurchaseOrderSaveReqVO.Item item : reqVO.getItems()) {
                checkNonNegative(item.getProductPrice(), "产品单价");
                checkNonNegative(item.getTaxPercent(), "税率");
            }
        }
    }

    private static void checkNonNegative(BigDecimal value, String field) {
        if (value != null && value.signum() < 0) {
            throw exception(PURCHASE_ORDER_AMOUNT_NEGATIVE, field);
        }
    }

    private List<ErpPurchaseOrderItemDO> validatePurchaseOrderItems(List<ErpPurchaseOrderSaveReqVO.Item> list) {
        // 平台加固：数量必须为正数（负数会绕过额度/预占造成库存方向反转，资金级漏洞）
        for (ErpPurchaseOrderSaveReqVO.Item item : list) {
            if (item.getCount() == null || item.getCount().compareTo(BigDecimal.ZERO) <= 0) {
                throw exception(PURCHASE_ORDER_COUNT_POSITIVE, item.getProductId());
            }
        }
        // 1. 校验产品存在
        List<ErpProductDO> productList = productService.validProductList(
                convertSet(list, ErpPurchaseOrderSaveReqVO.Item::getProductId));
        Map<Long, ErpProductDO> productMap = convertMap(productList, ErpProductDO::getId);
        // 2. 转化为 ErpPurchaseOrderItemDO 列表
        return convertList(list, o -> BeanUtils.toBean(o, ErpPurchaseOrderItemDO.class, item -> {
            item.setProductUnitId(productMap.get(item.getProductId()).getUnitId());
            item.setTotalPrice(MoneyUtils.priceMultiply(item.getProductPrice(), item.getCount()));
            if (item.getTotalPrice() == null) {
                return;
            }
            if (item.getTaxPercent() != null) {
                item.setTaxPrice(MoneyUtils.priceMultiplyPercent(item.getTotalPrice(), item.getTaxPercent()));
            }
        }));
    }

    private void updatePurchaseOrderItemList(Long id, List<ErpPurchaseOrderItemDO> newList) {
        // 第一步，对比新老数据，获得添加、修改、删除的列表
        List<ErpPurchaseOrderItemDO> oldList = purchaseOrderItemMapper.selectListByOrderId(id);
        List<List<ErpPurchaseOrderItemDO>> diffList = diffList(oldList, newList, // id 不同，就认为是不同的记录
                (oldVal, newVal) -> oldVal.getId().equals(newVal.getId()));

        // 第二步，批量添加、修改、删除
        if (CollUtil.isNotEmpty(diffList.get(0))) {
            diffList.get(0).forEach(o -> o.setOrderId(id));
            purchaseOrderItemMapper.insertBatch(diffList.get(0));
        }
        if (CollUtil.isNotEmpty(diffList.get(1))) {
            purchaseOrderItemMapper.updateBatch(diffList.get(1));
        }
        if (CollUtil.isNotEmpty(diffList.get(2))) {
            purchaseOrderItemMapper.deleteByIds(convertList(diffList.get(2), ErpPurchaseOrderItemDO::getId));
        }
    }

    @Override
    public void updatePurchaseOrderInCount(Long id, Map<Long, BigDecimal> inCountDeltaMap) {
        if (CollUtil.isEmpty(inCountDeltaMap)) {
            return;
        }
        // 1. 逐行原子累加：in_count = in_count + delta，不读取旧值，并发审核互不覆盖
        inCountDeltaMap.forEach((orderItemId, delta) -> {
            if (delta == null || delta.signum() == 0) {
                return;
            }
            int updated = purchaseOrderItemMapper.updateInCountDelta(orderItemId, delta);
            if (updated == 0) {
                // L137：负增量触发 SQL 下限守卫（0 行）；正增量 0 行则为数据不一致
                if (delta.signum() < 0) {
                    throw exception(PURCHASE_ORDER_IN_COUNT_UNDERFLOW, orderItemId, delta.abs());
                }
                throw exception(PURCHASE_ORDER_IN_COUNT_UPDATE_FAIL, orderItemId);
            }
        });
        // 2. 订单头同步累加同一增量合计
        BigDecimal totalDelta = getSumValue(inCountDeltaMap.values(), value -> value, BigDecimal::add, BigDecimal.ZERO);
        if (totalDelta.signum() != 0) {
            int updated = purchaseOrderMapper.updateInCountDelta(id, totalDelta);
            if (updated == 0) {
                if (totalDelta.signum() < 0) {
                    throw exception(PURCHASE_ORDER_IN_COUNT_UNDERFLOW, id, totalDelta.abs());
                }
                throw exception(PURCHASE_ORDER_IN_COUNT_UPDATE_FAIL, id);
            }
        }
    }

    @Override
    public void lockPurchaseOrderItems(Collection<Long> orderIds) {
        if (CollUtil.isEmpty(orderIds)) {
            return;
        }
        // 按订单行主键升序加锁，避免多订单并发时死锁；锁随当前事务释放
        orderIds.stream().filter(Objects::nonNull).distinct().sorted()
                .forEach(purchaseOrderItemMapper::selectListByOrderIdForUpdate);
    }

    @Override
    public void updatePurchaseOrderReturnCount(Long orderId, Map<Long, BigDecimal> returnCountMap) {
        List<ErpPurchaseOrderItemDO> orderItems = purchaseOrderItemMapper.selectListByOrderId(orderId);
        // L150：锁内显式超退校验（与写回同口径）；写回拦截保留作兜底
        validatePurchaseReturnCountLimit(orderItems, returnCountMap);
        // 1. 更新每个采购订单项
        orderItems.forEach(item -> {
            BigDecimal returnCount = returnCountMap.getOrDefault(item.getId(), BigDecimal.ZERO);
            BigDecimal oldReturnCount = zeroIfNull(item.getReturnCount());
            BigDecimal inCount = zeroIfNull(item.getInCount());
            if (oldReturnCount.compareTo(returnCount) == 0) {
                return;
            }
            if (returnCount.compareTo(inCount) > 0) {
                throw exception(PURCHASE_ORDER_ITEM_RETURN_FAIL_IN_EXCEED,
                        productService.getProduct(item.getProductId()).getName(), inCount);
            }
            purchaseOrderItemMapper.updateById(new ErpPurchaseOrderItemDO().setId(item.getId()).setReturnCount(returnCount));
        });
        // 2. 更新采购订单
        BigDecimal totalReturnCount = getSumValue(returnCountMap.values(), value -> value, BigDecimal::add, BigDecimal.ZERO);
        purchaseOrderMapper.updateById(new ErpPurchaseOrderDO().setId(orderId).setReturnCount(totalReturnCount));
    }

    private void validatePurchaseReturnCountLimit(List<ErpPurchaseOrderItemDO> orderItems,
                                                  Map<Long, BigDecimal> returnCountMap) {
        orderItems.forEach(item -> {
            BigDecimal targetReturnCount = returnCountMap.getOrDefault(item.getId(), BigDecimal.ZERO);
            BigDecimal oldReturnCount = zeroIfNull(item.getReturnCount());
            BigDecimal inCount = zeroIfNull(item.getInCount());
            if (targetReturnCount.compareTo(inCount) > 0) {
                BigDecimal delta = targetReturnCount.subtract(oldReturnCount);
                BigDecimal remaining = inCount.subtract(oldReturnCount).max(BigDecimal.ZERO);
                throw exception(PURCHASE_ORDER_ITEM_RETURN_EXCEED,
                        productService.getProduct(item.getProductId()).getName(),
                        oldReturnCount, delta, inCount, remaining);
            }
        });
    }

    private static BigDecimal zeroIfNull(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deletePurchaseOrder(List<Long> ids) {
        // 1. 校验不处于已审批
        List<ErpPurchaseOrderDO> purchaseOrders = purchaseOrderMapper.selectByIds(ids);
        if (CollUtil.isEmpty(purchaseOrders)) {
            return;
        }
        purchaseOrders.forEach(purchaseOrder -> {
            if (ErpAuditStatus.APPROVE.getStatus().equals(purchaseOrder.getStatus())) {
                throw exception(PURCHASE_ORDER_DELETE_FAIL_APPROVE, purchaseOrder.getNo());
            }
        });

        // 2. 遍历删除，并记录操作日志
        purchaseOrders.forEach(purchaseOrder -> {
            // 2.1 删除订单
            purchaseOrderMapper.deleteById(purchaseOrder.getId());
            // 2.2 删除订单项
            purchaseOrderItemMapper.deleteByOrderId(purchaseOrder.getId());
        });
    }

    private ErpPurchaseOrderDO validatePurchaseOrderExists(Long id) {
        ErpPurchaseOrderDO purchaseOrder = purchaseOrderMapper.selectById(id);
        if (purchaseOrder == null) {
            throw exception(PURCHASE_ORDER_NOT_EXISTS);
        }
        return purchaseOrder;
    }

    @Override
    public ErpPurchaseOrderDO getPurchaseOrder(Long id) {
        return purchaseOrderMapper.selectById(id);
    }

    @Override
    public ErpPurchaseOrderDO validatePurchaseOrder(Long id) {
        ErpPurchaseOrderDO purchaseOrder = validatePurchaseOrderExists(id);
        if (ObjectUtil.notEqual(purchaseOrder.getStatus(), ErpAuditStatus.APPROVE.getStatus())) {
            throw exception(PURCHASE_ORDER_NOT_APPROVE);
        }
        return purchaseOrder;
    }

    @Override
    public PageResult<ErpPurchaseOrderDO> getPurchaseOrderPage(ErpPurchaseOrderPageReqVO pageReqVO) {
        return purchaseOrderMapper.selectPage(pageReqVO);
    }

    // ==================== 订单项 ====================

    @Override
    public List<ErpPurchaseOrderItemDO> getPurchaseOrderItemListByOrderId(Long orderId) {
        return purchaseOrderItemMapper.selectListByOrderId(orderId);
    }

    @Override
    public List<ErpPurchaseOrderItemDO> getPurchaseOrderItemListByOrderIds(Collection<Long> orderIds) {
        if (CollUtil.isEmpty(orderIds)) {
            return Collections.emptyList();
        }
        return purchaseOrderItemMapper.selectListByOrderIds(orderIds);
    }

    @Override
    public Long getPurchaseOrderItemCountByProductId(Long productId) {
        return purchaseOrderItemMapper.selectCount(ErpPurchaseOrderItemDO::getProductId, productId);
    }

    // ==================== 平台定制：采购在途 ====================

    @Override
    public Map<Long, BigDecimal> getPurchaseTransitCountMap(Collection<Long> productIds) {
        // 1. 已审核采购订单编号
        List<Long> orderIds = convertList(purchaseOrderMapper.selectListByStatus(
                ErpAuditStatus.APPROVE.getStatus()), ErpPurchaseOrderDO::getId);
        if (CollUtil.isEmpty(orderIds)) {
            return Collections.emptyMap();
        }
        // 2. 按产品聚合 SUM(count - in_count)
        Map<Long, BigDecimal> transitMap = purchaseOrderItemMapper.selectTransitCountMapByOrderIdIn(orderIds);
        // 3. 负数截断 0（超收异常场景），并仅保留入参产品（productIds 为空时全量返回）
        return transitMap.entrySet().stream()
                .filter(entry -> CollUtil.isEmpty(productIds) || productIds.contains(entry.getKey()))
                .collect(java.util.stream.Collectors.toMap(Map.Entry::getKey,
                        entry -> entry.getValue().max(BigDecimal.ZERO)));
    }

    @Override
    public List<ErpPurchaseTransitDetailRespVO> getPurchaseTransitDetailList(Long productId) {
        // 1. 已审核采购订单编号
        List<Long> orderIds = convertList(purchaseOrderMapper.selectListByStatus(
                ErpAuditStatus.APPROVE.getStatus()), ErpPurchaseOrderDO::getId);
        if (CollUtil.isEmpty(orderIds)) {
            return Collections.emptyList();
        }
        // 2. 订单行，Java 端过滤未到数量 > 0（容忍新建行 in_count 为 NULL）
        List<ErpPurchaseOrderItemDO> transitItems = purchaseOrderItemMapper
                .selectTransitItemListByOrderIdIn(orderIds, productId).stream()
                .filter(item -> calculateNotInCount(item).compareTo(BigDecimal.ZERO) > 0)
                .toList();
        if (CollUtil.isEmpty(transitItems)) {
            return Collections.emptyList();
        }
        // 3. 拼接订单号与供应商名称
        Map<Long, ErpPurchaseOrderDO> orderMap = convertMap(purchaseOrderMapper.selectByIds(
                convertSet(transitItems, ErpPurchaseOrderItemDO::getOrderId)), ErpPurchaseOrderDO::getId);
        Map<Long, ErpSupplierDO> supplierMap = supplierService.getSupplierMap(
                convertSet(orderMap.values(), ErpPurchaseOrderDO::getSupplierId));
        return convertList(transitItems, item -> {
            ErpPurchaseOrderDO order = orderMap.get(item.getOrderId());
            ErpSupplierDO supplier = order != null ? supplierMap.get(order.getSupplierId()) : null;
            return new ErpPurchaseTransitDetailRespVO()
                    .setOrderId(item.getOrderId())
                    .setOrderNo(order != null ? order.getNo() : null)
                    .setSupplierId(supplier != null ? supplier.getId() : null)
                    .setSupplierName(supplier != null ? supplier.getName() : null)
                    .setNotInCount(calculateNotInCount(item))
                    .setOrderTime(order != null ? order.getOrderTime() : null);
        });
    }

    /**
     * 计算订单行未到数量 = count - in_count（in_count 为 NULL 按 0，可为负数，由调用方截断/过滤）
     */
    private BigDecimal calculateNotInCount(ErpPurchaseOrderItemDO item) {
        BigDecimal inCount = item.getInCount() != null ? item.getInCount() : BigDecimal.ZERO;
        return item.getCount().subtract(inCount);
    }

}
