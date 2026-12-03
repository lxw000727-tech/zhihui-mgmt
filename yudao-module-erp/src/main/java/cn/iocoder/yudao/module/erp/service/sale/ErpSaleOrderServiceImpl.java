package cn.iocoder.yudao.module.erp.service.sale;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.common.util.number.MoneyUtils;
import cn.iocoder.yudao.framework.common.util.object.BeanUtils;
import cn.iocoder.yudao.module.erp.api.event.ErpSaleOrderFlowCheckEvent;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.order.ErpSaleOrderPageReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.order.ErpSaleOrderSaveReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.product.ErpProductDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOrderDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOrderItemDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOutDO;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleOutMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleOutItemMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleOrderItemMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleOrderMapper;
import cn.iocoder.yudao.module.erp.dal.redis.no.ErpNoRedisDAO;
import cn.iocoder.yudao.module.erp.enums.ErpAuditStatus;
import cn.iocoder.yudao.module.erp.service.finance.ErpAccountService;
import cn.iocoder.yudao.module.erp.service.product.ErpProductService;
import cn.iocoder.yudao.module.system.api.user.AdminUserApi;
import jakarta.annotation.Resource;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;
import java.time.LocalDateTime;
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
 * ERP 销售订单 Service 实现类
 *
 * @author 拓普 ERP
 */
@Service
@Validated
public class ErpSaleOrderServiceImpl implements ErpSaleOrderService {

    @Resource
    private ErpSaleOrderMapper saleOrderMapper;
    @Resource
    private ErpSaleOrderItemMapper saleOrderItemMapper;
    @Resource
    @Lazy // 延迟加载，避免与销售出库服务循环依赖
    private ErpSaleOutMapper saleOutMapper;
    @Resource
    @Lazy // 延迟加载，避免与销售出库服务循环依赖
    private ErpSaleOutItemMapper saleOutItemMapper;

    @Resource
    private ErpNoRedisDAO noRedisDAO;

    @Resource
    private ErpProductService productService;
    @Resource
    private ErpCustomerService customerService;
    @Resource
    private ErpAccountService accountService;

    @Resource
    private AdminUserApi adminUserApi;

    @Resource
    private ApplicationEventPublisher eventPublisher;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long createSaleOrder(ErpSaleOrderSaveReqVO createReqVO) {
        // 1.0 L164：金额字段非负（优惠率、定金、表头金额、明细单价/税率）
        validateSaleOrderAmounts(createReqVO);
        // 1.1 校验订单项的有效性
        List<ErpSaleOrderItemDO> saleOrderItems = validateSaleOrderItems(createReqVO.getItems());
        // 1.2 校验客户
        customerService.validateCustomer(createReqVO.getCustomerId());
        // 1.3 校验结算账户
        if (createReqVO.getAccountId() != null) {
            accountService.validateAccount(createReqVO.getAccountId());
        }
        // 1.4 校验销售人员
        if (createReqVO.getSaleUserId() != null) {
            adminUserApi.validateUser(createReqVO.getSaleUserId());
        }
        // 1.5 生成订单号，并校验唯一性
        String no = noRedisDAO.generate(ErpNoRedisDAO.SALE_ORDER_NO_PREFIX);
        if (saleOrderMapper.selectByNo(no) != null) {
            throw exception(SALE_ORDER_NO_EXISTS);
        }

        // 2.1 插入订单
        ErpSaleOrderDO saleOrder = BeanUtils.toBean(createReqVO, ErpSaleOrderDO.class, in -> in
                .setNo(no).setStatus(ErpAuditStatus.PROCESS.getStatus()));
        calculateTotalPrice(saleOrder, saleOrderItems);
        validateHeaderTotalPrice(createReqVO.getTotalPrice(), saleOrder.getTotalPrice());
        saleOrderMapper.insert(saleOrder);
        // 2.2 插入订单项
        saleOrderItems.forEach(item -> item.setOutCount(BigDecimal.ZERO).setReturnCount(BigDecimal.ZERO));
        saleOrderItems.forEach(o -> o.setOrderId(saleOrder.getId()));
        saleOrderItemMapper.insertBatch(saleOrderItems);
        return saleOrder.getId();
    }

    @Override
    public void validateSaleOrderForDraft(ErpSaleOrderSaveReqVO reqVO) {
        // 与手工建单保持同一套校验链（金额非负、数量正数、客户/账户/销售员、表头总额）
        validateSaleOrderAmounts(reqVO);
        List<ErpSaleOrderItemDO> items = validateSaleOrderItems(reqVO.getItems());
        customerService.validateCustomer(reqVO.getCustomerId());
        if (reqVO.getAccountId() != null) {
            accountService.validateAccount(reqVO.getAccountId());
        }
        if (reqVO.getSaleUserId() != null) {
            adminUserApi.validateUser(reqVO.getSaleUserId());
        }
        ErpSaleOrderDO order = BeanUtils.toBean(reqVO, ErpSaleOrderDO.class);
        calculateTotalPrice(order, items);
        validateHeaderTotalPrice(reqVO.getTotalPrice(), order.getTotalPrice());
    }

    @Override
    public void markAiDraft(Long id) {
        saleOrderMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<ErpSaleOrderDO>()
                .set("ai_draft", true).eq("id", id));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateSaleOrder(ErpSaleOrderSaveReqVO updateReqVO) {
        // 1.0 L164：金额字段非负（优惠率、定金、表头金额、明细单价/税率）
        validateSaleOrderAmounts(updateReqVO);
        // 1.1 校验存在
        ErpSaleOrderDO saleOrder = validateSaleOrderExists(updateReqVO.getId());
        if (ErpAuditStatus.APPROVE.getStatus().equals(saleOrder.getStatus())) {
            throw exception(SALE_ORDER_UPDATE_FAIL_APPROVE, saleOrder.getNo());
        }
        // 1.2 校验客户
        customerService.validateCustomer(updateReqVO.getCustomerId());
        // 1.3 校验结算账户
        if (updateReqVO.getAccountId() != null) {
            accountService.validateAccount(updateReqVO.getAccountId());
        }
        // 1.4 校验销售人员
        if (updateReqVO.getSaleUserId() != null) {
            adminUserApi.validateUser(updateReqVO.getSaleUserId());
        }
        // 1.5 校验订单项的有效性
        List<ErpSaleOrderItemDO> saleOrderItems = validateSaleOrderItems(updateReqVO.getItems());

        // 2.1 更新订单
        ErpSaleOrderDO updateObj = BeanUtils.toBean(updateReqVO, ErpSaleOrderDO.class);
        calculateTotalPrice(updateObj, saleOrderItems);
        saleOrderMapper.updateById(updateObj);
        // 2.2 更新订单项
        updateSaleOrderItemList(updateReqVO.getId(), saleOrderItems);
    }

    private void calculateTotalPrice(ErpSaleOrderDO saleOrder, List<ErpSaleOrderItemDO> saleOrderItems) {
        saleOrder.setTotalCount(getSumValue(saleOrderItems, ErpSaleOrderItemDO::getCount, BigDecimal::add));
        saleOrder.setTotalProductPrice(getSumValue(saleOrderItems, ErpSaleOrderItemDO::getTotalPrice, BigDecimal::add, BigDecimal.ZERO));
        saleOrder.setTotalTaxPrice(getSumValue(saleOrderItems, ErpSaleOrderItemDO::getTaxPrice, BigDecimal::add, BigDecimal.ZERO));
        saleOrder.setTotalPrice(saleOrder.getTotalProductPrice().add(saleOrder.getTotalTaxPrice()));
        // 计算优惠价格
        if (saleOrder.getDiscountPercent() == null) {
            saleOrder.setDiscountPercent(BigDecimal.ZERO);
        }
        saleOrder.setDiscountPrice(MoneyUtils.priceMultiplyPercent(saleOrder.getTotalPrice(), saleOrder.getDiscountPercent()));
        saleOrder.setTotalPrice(saleOrder.getTotalPrice().subtract(saleOrder.getDiscountPrice()));
    }

    private static final BigDecimal TOTAL_PRICE_TOLERANCE = new BigDecimal("0.01");

    /**
     * 建单一致性校验（E2/L118）：前端传入表头总金额时，必须与按行明细计算出的价税合计一致（容差 0.01）。
     * 只拦截新建，历史单据不改数据。
     */
    static void validateHeaderTotalPrice(BigDecimal headerTotalPrice, BigDecimal calculatedTotalPrice) {
        if (headerTotalPrice == null) {
            return;
        }
        BigDecimal expected = calculatedTotalPrice != null ? calculatedTotalPrice : BigDecimal.ZERO;
        if (headerTotalPrice.subtract(expected).abs().compareTo(TOTAL_PRICE_TOLERANCE) > 0) {
            throw exception(SALE_ORDER_TOTAL_PRICE_MISMATCH, headerTotalPrice, expected);
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateSaleOrderStatus(Long id, Integer status) {
        boolean approve = ErpAuditStatus.APPROVE.getStatus().equals(status);
        // 1.1 校验存在
        ErpSaleOrderDO saleOrder = validateSaleOrderExists(id);
        // 1.2 校验状态
        if (saleOrder.getStatus().equals(status)) {
            throw exception(approve ? SALE_ORDER_APPROVE_FAIL : SALE_ORDER_PROCESS_FAIL);
        }
        // 1.3 存在销售出库单，无法反审核
        if (!approve && saleOrder.getOutCount().compareTo(BigDecimal.ZERO) > 0) {
            throw exception(SALE_ORDER_PROCESS_FAIL_EXISTS_OUT);
        }
        // 1.4 存在销售退货单，无法反审核
        if (!approve && saleOrder.getReturnCount().compareTo(BigDecimal.ZERO) > 0) {
            throw exception(SALE_ORDER_PROCESS_FAIL_EXISTS_RETURN);
        }
        // 1.5 反审核前先锁订单行（与下推生成工单共用同一把行锁，保证 MES 校验与下推串行）
        // 1.6 锁后以锁定读结果复检，并据此发布流转校验事件：锁前校验（1.2~1.4）只作快速失败，
        //     锁后读到的是最新已提交数据，才是权威口径（否则快照读到旧状态会误放行）
        ErpSaleOrderDO lockedOrder = null;
        if (!approve) {
            lockedOrder = saleOrderMapper.selectByIdForUpdate(id);
            if (lockedOrder == null) {
                throw exception(SALE_ORDER_NOT_EXISTS);
            }
            if (lockedOrder.getStatus().equals(status)) {
                throw exception(SALE_ORDER_PROCESS_FAIL);
            }
            if (lockedOrder.getOutCount().compareTo(BigDecimal.ZERO) > 0) {
                throw exception(SALE_ORDER_PROCESS_FAIL_EXISTS_OUT);
            }
            if (lockedOrder.getReturnCount().compareTo(BigDecimal.ZERO) > 0) {
                throw exception(SALE_ORDER_PROCESS_FAIL_EXISTS_RETURN);
            }
            eventPublisher.publishEvent(new ErpSaleOrderFlowCheckEvent(this)
                    .setType(ErpSaleOrderFlowCheckEvent.Type.UNAPPROVE)
                    .setOrderId(id).setOrderNo(lockedOrder.getNo()));
        }

        // 2. 更新状态（反审核期望状态取锁后值；审核分支不锁，沿用已校验的 saleOrder 值）
        int updateCount = saleOrderMapper.updateByIdAndStatus(id,
                approve ? saleOrder.getStatus() : lockedOrder.getStatus(),
                new ErpSaleOrderDO().setStatus(status));
        if (updateCount == 0) {
            throw exception(approve ? SALE_ORDER_APPROVE_FAIL : SALE_ORDER_PROCESS_FAIL);
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateSaleOrderDeliveryStatus(Long orderId) {
        // 1. 聚合该订单已审核出库单的行发货数量（key = 订单项编号）
        List<ErpSaleOutDO> approvedOuts = saleOutMapper.selectListByOrderId(orderId).stream()
                .filter(out -> ErpAuditStatus.APPROVE.getStatus().equals(out.getStatus()))
                .toList();
        int deliveryStatus;
        if (CollUtil.isEmpty(approvedOuts)) {
            deliveryStatus = 0; // 无已审核批次：未发货
        } else {
            Map<Long, BigDecimal> outCountMap = saleOutItemMapper.selectOrderItemCountSumMapByOutIds(
                    convertList(approvedOuts, ErpSaleOutDO::getId));
            // 2. 全部订单行发完 → 已发货(2)；否则部分发货(1)
            boolean allDelivered = saleOrderItemMapper.selectListByOrderId(orderId).stream()
                    .allMatch(item -> item.getCount() != null && outCountMap
                            .getOrDefault(item.getId(), BigDecimal.ZERO)
                            .compareTo(item.getCount()) >= 0);
            deliveryStatus = allDelivered ? 2 : 1;
        }
        // 3. 仅在变化时更新，避免无谓写
        ErpSaleOrderDO order = saleOrderMapper.selectById(orderId);
        if (order != null && !Integer.valueOf(deliveryStatus).equals(order.getDeliveryStatus())) {
            saleOrderMapper.updateById(new ErpSaleOrderDO().setId(orderId).setDeliveryStatus(deliveryStatus));
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateSaleOrderClosed(Long id, boolean closed) {
        // 1.1 校验存在
        ErpSaleOrderDO saleOrder = validateSaleOrderExists(id);
        // 1.2 只有已审核订单才能关闭/开启
        if (ObjectUtil.notEqual(saleOrder.getStatus(), ErpAuditStatus.APPROVE.getStatus())) {
            throw exception(SALE_ORDER_CLOSED_FAIL_NOT_APPROVE);
        }
        // 1.3 状态相同无需操作
        if (Boolean.TRUE.equals(saleOrder.getClosed()) == closed) {
            return;
        }
        // 1.4 关闭前先锁订单行（与下推生成工单共用同一把行锁，保证 MES 校验与下推串行）
        // 1.5 锁后以锁定读结果复检，并据此发布流转校验事件：锁前校验（1.2~1.3）只作快速失败，锁后为权威口径
        if (closed) {
            ErpSaleOrderDO lockedOrder = saleOrderMapper.selectByIdForUpdate(id);
            if (lockedOrder == null) {
                throw exception(SALE_ORDER_NOT_EXISTS);
            }
            if (ObjectUtil.notEqual(lockedOrder.getStatus(), ErpAuditStatus.APPROVE.getStatus())) {
                throw exception(SALE_ORDER_CLOSED_FAIL_NOT_APPROVE);
            }
            if (Boolean.TRUE.equals(lockedOrder.getClosed())) {
                return;
            }
            eventPublisher.publishEvent(new ErpSaleOrderFlowCheckEvent(this)
                    .setType(ErpSaleOrderFlowCheckEvent.Type.CLOSE)
                    .setOrderId(id).setOrderNo(lockedOrder.getNo()));
        }
        // 2. 更新关闭状态
        saleOrderMapper.updateById(new ErpSaleOrderDO()
                .setId(id).setClosed(closed)
                .setClosedTime(closed ? LocalDateTime.now() : null));
    }

    /** L164：金额类字段非负，避免负数优惠/税额反向放大应收 */
    static void validateSaleOrderAmounts(ErpSaleOrderSaveReqVO reqVO) {
        checkNonNegative(reqVO.getDiscountPercent(), "优惠率");
        checkNonNegative(reqVO.getDepositPrice(), "定金金额");
        checkNonNegative(reqVO.getTotalPrice(), "表头总金额");
        if (reqVO.getItems() != null) {
            for (ErpSaleOrderSaveReqVO.Item item : reqVO.getItems()) {
                checkNonNegative(item.getProductPrice(), "产品单价");
                checkNonNegative(item.getTaxPercent(), "税率");
            }
        }
    }

    private static void checkNonNegative(BigDecimal value, String field) {
        if (value != null && value.signum() < 0) {
            throw exception(SALE_ORDER_AMOUNT_NEGATIVE, field);
        }
    }

    private List<ErpSaleOrderItemDO> validateSaleOrderItems(List<ErpSaleOrderSaveReqVO.Item> list) {
        // 拓普加固：数量必须为正数（负数会绕过额度/预占造成库存方向反转，资金级漏洞）
        for (ErpSaleOrderSaveReqVO.Item item : list) {
            if (item.getCount() == null || item.getCount().compareTo(BigDecimal.ZERO) <= 0) {
                throw exception(SALE_ORDER_COUNT_POSITIVE, item.getProductId());
            }
        }
        // 1. 校验产品存在
        List<ErpProductDO> productList = productService.validProductList(
                convertSet(list, ErpSaleOrderSaveReqVO.Item::getProductId));
        Map<Long, ErpProductDO> productMap = convertMap(productList, ErpProductDO::getId);
        // 2. 转化为 ErpSaleOrderItemDO 列表
        return convertList(list, o -> BeanUtils.toBean(o, ErpSaleOrderItemDO.class, item -> {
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

    private void updateSaleOrderItemList(Long id, List<ErpSaleOrderItemDO> newList) {
        // 第一步，对比新老数据，获得添加、修改、删除的列表
        List<ErpSaleOrderItemDO> oldList = saleOrderItemMapper.selectListByOrderId(id);
        List<List<ErpSaleOrderItemDO>> diffList = diffList(oldList, newList, // id 不同，就认为是不同的记录
                (oldVal, newVal) -> oldVal.getId().equals(newVal.getId()));

        // 第二步，批量添加、修改、删除
        if (CollUtil.isNotEmpty(diffList.get(0))) {
            diffList.get(0).forEach(o -> o.setOrderId(id));
            saleOrderItemMapper.insertBatch(diffList.get(0));
        }
        if (CollUtil.isNotEmpty(diffList.get(1))) {
            saleOrderItemMapper.updateBatch(diffList.get(1));
        }
        if (CollUtil.isNotEmpty(diffList.get(2))) {
            saleOrderItemMapper.deleteByIds(convertList(diffList.get(2), ErpSaleOrderItemDO::getId));
        }
    }

    @Override
    public void updateSaleOrderOutCount(Long id, Map<Long, BigDecimal> outCountMap) {
        List<ErpSaleOrderItemDO> orderItems = saleOrderItemMapper.selectListByOrderId(id);
        // L161：锁内显式超量校验（与写回同口径）；写回守卫保留兜底
        validateSaleOutCountLimit(orderItems, outCountMap);
        // 1. 更新每个销售订单项
        orderItems.forEach(item -> {
            BigDecimal outCount = outCountMap.getOrDefault(item.getId(), BigDecimal.ZERO);
            if (item.getOutCount().equals(outCount)) {
                return;
            }
            if (outCount.compareTo(item.getCount()) > 0) {
                throw exception(SALE_ORDER_ITEM_OUT_FAIL_PRODUCT_EXCEED,
                        productService.getProduct(item.getProductId()).getName(), item.getCount());
            }
            saleOrderItemMapper.updateById(new ErpSaleOrderItemDO().setId(item.getId()).setOutCount(outCount));
        });
        // 2. 更新销售订单
        BigDecimal totalOutCount = getSumValue(outCountMap.values(), value -> value, BigDecimal::add, BigDecimal.ZERO);
        saleOrderMapper.updateById(new ErpSaleOrderDO().setId(id).setOutCount(totalOutCount));
    }

    private void validateSaleOutCountLimit(List<ErpSaleOrderItemDO> orderItems,
                                           Map<Long, BigDecimal> outCountMap) {
        orderItems.forEach(item -> {
            BigDecimal target = outCountMap.getOrDefault(item.getId(), BigDecimal.ZERO);
            BigDecimal oldOut = item.getOutCount() != null ? item.getOutCount() : BigDecimal.ZERO;
            if (target.compareTo(item.getCount()) > 0) {
                BigDecimal delta = target.subtract(oldOut);
                BigDecimal remaining = item.getCount().subtract(oldOut).max(BigDecimal.ZERO);
                throw exception(SALE_ORDER_ITEM_OUT_EXCEED,
                        productService.getProduct(item.getProductId()).getName(),
                        item.getCount(), target, delta, remaining);
            }
        });
    }

    @Override
    public void lockSaleOrderItems(Collection<Long> orderIds) {
        if (CollUtil.isEmpty(orderIds)) {
            return;
        }
        // 按订单行主键升序加锁，避免多订单并发时死锁；锁随当前事务释放
        orderIds.stream().filter(Objects::nonNull).distinct().sorted()
                .forEach(saleOrderItemMapper::selectListByOrderIdForUpdate);
    }

    @Override
    public void updateSaleOrderReturnCount(Long orderId, Map<Long, BigDecimal> returnCountMap) {
        List<ErpSaleOrderItemDO> orderItems = saleOrderItemMapper.selectListByOrderId(orderId);
        // L151：锁内显式超退校验（与写回同口径）；写回拦截保留作兜底
        validateSaleReturnCountLimit(orderItems, returnCountMap);
        // 1. 更新每个销售订单项
        orderItems.forEach(item -> {
            BigDecimal returnCount = returnCountMap.getOrDefault(item.getId(), BigDecimal.ZERO);
            BigDecimal oldReturnCount = zeroIfNull(item.getReturnCount());
            BigDecimal outCount = zeroIfNull(item.getOutCount());
            if (oldReturnCount.compareTo(returnCount) == 0) {
                return;
            }
            if (returnCount.compareTo(outCount) > 0) {
                throw exception(SALE_ORDER_ITEM_RETURN_FAIL_OUT_EXCEED,
                        productService.getProduct(item.getProductId()).getName(), outCount);
            }
            saleOrderItemMapper.updateById(new ErpSaleOrderItemDO().setId(item.getId()).setReturnCount(returnCount));
        });
        // 2. 更新销售订单
        BigDecimal totalReturnCount = getSumValue(returnCountMap.values(), value -> value, BigDecimal::add, BigDecimal.ZERO);
        saleOrderMapper.updateById(new ErpSaleOrderDO().setId(orderId).setReturnCount(totalReturnCount));
    }

    private void validateSaleReturnCountLimit(List<ErpSaleOrderItemDO> orderItems,
                                              Map<Long, BigDecimal> returnCountMap) {
        orderItems.forEach(item -> {
            BigDecimal targetReturnCount = returnCountMap.getOrDefault(item.getId(), BigDecimal.ZERO);
            BigDecimal oldReturnCount = zeroIfNull(item.getReturnCount());
            BigDecimal outCount = zeroIfNull(item.getOutCount());
            if (targetReturnCount.compareTo(outCount) > 0) {
                BigDecimal delta = targetReturnCount.subtract(oldReturnCount);
                BigDecimal remaining = outCount.subtract(oldReturnCount).max(BigDecimal.ZERO);
                throw exception(SALE_ORDER_ITEM_RETURN_EXCEED,
                        productService.getProduct(item.getProductId()).getName(),
                        oldReturnCount, delta, outCount, remaining);
            }
        });
    }

    private static BigDecimal zeroIfNull(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteSaleOrder(List<Long> ids) {
        // 1. 校验不处于已审批
        List<ErpSaleOrderDO> saleOrders = saleOrderMapper.selectByIds(ids);
        if (CollUtil.isEmpty(saleOrders)) {
            return;
        }
        saleOrders.forEach(saleOrder -> {
            if (ErpAuditStatus.APPROVE.getStatus().equals(saleOrder.getStatus())) {
                throw exception(SALE_ORDER_DELETE_FAIL_APPROVE, saleOrder.getNo());
            }
        });

        // 2. 遍历删除，并记录操作日志
        saleOrders.forEach(saleOrder -> {
            // 2.1 删除订单
            saleOrderMapper.deleteById(saleOrder.getId());
            // 2.2 删除订单项
            saleOrderItemMapper.deleteByOrderId(saleOrder.getId());
        });
    }

    private ErpSaleOrderDO validateSaleOrderExists(Long id) {
        ErpSaleOrderDO saleOrder = saleOrderMapper.selectById(id);
        if (saleOrder == null) {
            throw exception(SALE_ORDER_NOT_EXISTS);
        }
        return saleOrder;
    }

    @Override
    public ErpSaleOrderDO getSaleOrder(Long id) {
        return saleOrderMapper.selectById(id);
    }

    @Override
    public ErpSaleOrderDO validateSaleOrder(Long id) {
        return validateSaleOrderPushable(saleOrderMapper.selectById(id));
    }

    /**
     * MANDATORY：必须在事务内调用（FOR UPDATE 行锁随调用方事务提交/回滚释放），无事务调用直接报错，避免锁立即失效
     */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public ErpSaleOrderDO validateSaleOrderForUpdate(Long id) {
        return validateSaleOrderPushable(saleOrderMapper.selectByIdForUpdate(id));
    }

    /**
     * 校验订单可下推生产工单：存在、已审核、未关闭
     *
     * @param saleOrder 订单（可为 null，由调用方决定是否加锁查出）
     */
    private ErpSaleOrderDO validateSaleOrderPushable(ErpSaleOrderDO saleOrder) {
        if (saleOrder == null) {
            throw exception(SALE_ORDER_NOT_EXISTS);
        }
        if (ObjectUtil.notEqual(saleOrder.getStatus(), ErpAuditStatus.APPROVE.getStatus())) {
            throw exception(SALE_ORDER_NOT_APPROVE);
        }
        // 校验订单未关闭（关闭为终态，禁止出库/退货/生成工单等新流转）
        if (Boolean.TRUE.equals(saleOrder.getClosed())) {
            throw exception(SALE_ORDER_CLOSED_NOT_ALLOW, saleOrder.getNo());
        }
        return saleOrder;
    }

    @Override
    public PageResult<ErpSaleOrderDO> getSaleOrderPage(ErpSaleOrderPageReqVO pageReqVO) {
        return saleOrderMapper.selectPage(pageReqVO);
    }

    // ==================== 订单项 ====================

    @Override
    public List<ErpSaleOrderItemDO> getSaleOrderItemListByOrderId(Long orderId) {
        return saleOrderItemMapper.selectListByOrderId(orderId);
    }

    @Override
    public List<ErpSaleOrderItemDO> getSaleOrderItemListByOrderIds(Collection<Long> orderIds) {
        if (CollUtil.isEmpty(orderIds)) {
            return Collections.emptyList();
        }
        return saleOrderItemMapper.selectListByOrderIds(orderIds);
    }

    @Override
    public Long getSaleOrderItemCountByProductId(Long productId) {
        return saleOrderItemMapper.selectCount(ErpSaleOrderItemDO::getProductId, productId);
    }

}
