package cn.iocoder.yudao.module.erp.service.sale;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.collection.ListUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.common.util.collection.CollectionUtils;
import cn.iocoder.yudao.framework.common.util.object.BeanUtils;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.module.erp.api.mes.ErpSaleReturnReceivedCapProvider;
import cn.iocoder.yudao.module.erp.controller.admin.finance.vo.receipt.ErpFinanceReceiptSaveReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.refund.ErpSaleRefundPageReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.refund.ErpSaleRefundSaveReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.returns.ErpSaleReturnRefundConfirmReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.returns.ErpSaleReturnRefundFinishPreviewRespVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.product.ErpProductDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOrderDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOutDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleRefundDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleReturnDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleReturnItemDO;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleOutMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleRefundMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleReturnMapper;
import cn.iocoder.yudao.module.erp.dal.redis.no.ErpNoRedisDAO;
import cn.iocoder.yudao.module.erp.enums.ErpAuditStatus;
import cn.iocoder.yudao.module.erp.enums.common.ErpBizTypeEnum;
import cn.iocoder.yudao.module.erp.service.finance.ErpAccountService;
import cn.iocoder.yudao.module.erp.service.finance.ErpFinanceReceiptService;
import cn.iocoder.yudao.module.erp.service.product.ErpProductService;
import cn.iocoder.yudao.module.erp.service.sale.bo.ErpSaleRefundCapSummaryBO;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.*;

/**
 * ERP 售后退款单 Service 实现类
 *
 * 关键设计（智慧管理平台）：
 * 1. 防并发重复退款：执行退款先做状态条件更新抢占（0待退款/2失败可重试 → 1成功），
 *    依赖数据库行锁串行化，抢占 0 行即视为已被其它事务处理，绝不重复生成冲抵收款单
 * 2. 额度串行化：创建/执行退款均对退货单行加 FOR UPDATE 行锁，与关闭售后互斥
 * 3. 应退上限：退货退款按 MES 实收合格数量汇总（{@link ErpSaleReturnReceivedCapProvider}）；
 *    仅退款 ≤ 订单已收 − 已退
 * 4. 冲抵收款单：复用 {@link ErpFinanceReceiptService#createFinanceReceipt} 的 SALE_RETURN 负数链路
 *    （创建即回写退货单 refundPrice），创建后立即审核生效
 *
 * @author 智慧管理平台
 */
@Service
@Validated
@Slf4j
public class ErpSaleRefundServiceImpl implements ErpSaleRefundService {

    @Resource
    private ErpSaleRefundMapper saleRefundMapper;
    @Resource
    private ErpSaleReturnMapper saleReturnMapper;
    @Resource
    private ErpSaleOutMapper saleOutMapper;

    @Resource
    private ErpNoRedisDAO noRedisDAO;

    @Resource
    private ErpProductService productService;
    @Resource
    private ErpSaleReturnService saleReturnService;
    @Resource
    private ErpSaleOrderService saleOrderService;
    @Resource
    private ErpFinanceReceiptService financeReceiptService;

    @Resource
    private ErpAccountService accountService;

    @Resource
    private ErpSaleReturnReceivedCapProvider receivedCapProvider;

    @Resource
    @Lazy // 延迟加载自身，用于开启新事务标记失败状态（失败标记不能与执行事务同生共死）
    private ErpSaleRefundServiceImpl self;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long createSaleRefund(ErpSaleRefundSaveReqVO createReqVO) {
        int refundType = createReqVO.getRefundType() == null ? 1 : createReqVO.getRefundType();
        if (refundType != 1 && refundType != 2) {
            throw exception(SALE_REFUND_TYPE_INVALID, refundType);
        }
        if (refundType == 2) {
            return createStandaloneRefund(createReqVO);
        }
        if (createReqVO.getReturnId() == null) {
            throw exception(SALE_REFUND_RETURN_REQUIRED);
        }
        // 1.0 L76：退款结算账户校验（存在且启用；未传沿用既有可空口径）
        if (createReqVO.getAccountId() != null) {
            accountService.validateAccount(createReqVO.getAccountId());
        }
        // 1.1 锁定退货单行，串行化同退货单的退款创建/执行/关闭
        ErpSaleReturnDO saleReturn = saleReturnMapper.selectByIdForUpdate(createReqVO.getReturnId());
        if (saleReturn == null) {
            throw exception(SALE_RETURN_NOT_EXISTS);
        }
        // 1.2 校验退货单已审核且未关闭
        validateSaleReturnRefundable(saleReturn);
        // 1.2b L75：退款环节已收口（累计达上限自动置位或人工确认）后不再允许新建退款单
        if (Boolean.TRUE.equals(saleReturn.getRefundFinished())) {
            throw exception(SALE_REFUND_RETURN_FINISHED, saleReturn.getNo());
        }
        // 1.3 应退上限校验
        BigDecimal capAmount = calculateCapAmount(saleReturn);
        BigDecimal occupied = calculateOccupiedAmount(saleReturn, null);
        BigDecimal available = capAmount.subtract(occupied);
        if (createReqVO.getRefundPrice().compareTo(available) > 0) {
            throw exception(SALE_REFUND_EXCEED_CAP, createReqVO.getRefundPrice(), capAmount, occupied);
        }
        // 1.4 生成退款单号，并校验唯一性
        String no = noRedisDAO.generate(ErpNoRedisDAO.SALE_REFUND_NO_PREFIX);
        if (saleRefundMapper.selectByNo(no) != null) {
            throw exception(SALE_REFUND_NO_EXISTS);
        }
        // 2. 插入退款单（待退款，红冲标记默认无需红冲）
        ErpSaleRefundDO refund = BeanUtils.toBean(createReqVO, ErpSaleRefundDO.class, in -> in
                .setNo(no).setStatus(ErpSaleRefundDO.STATUS_WAIT)
                .setRefundType(1)
                .setReturnNo(saleReturn.getNo()).setOrderId(saleReturn.getOrderId())
                .setOrderNo(saleReturn.getOrderNo()).setCustomerId(saleReturn.getCustomerId())
                .setInvoiceRedFlag(ErpSaleRefundDO.INVOICE_RED_NONE));
        saleRefundMapper.insert(refund);
        return refund.getId();
    }

    private Long createStandaloneRefund(ErpSaleRefundSaveReqVO reqVO) {
        if (reqVO.getReturnId() != null) {
            throw exception(SALE_REFUND_STANDALONE_RETURN_FORBIDDEN);
        }
        if (reqVO.getOrderId() == null) {
            throw exception(SALE_REFUND_ORDER_REQUIRED);
        }
        if (StrUtil.isBlank(reqVO.getReason())) {
            throw exception(SALE_REFUND_REASON_REQUIRED);
        }
        if (reqVO.getAccountId() != null) {
            accountService.validateAccount(reqVO.getAccountId());
        }
        ErpSaleOrderDO order = saleOrderService.getSaleOrder(reqVO.getOrderId());
        if (order == null) {
            throw exception(SALE_ORDER_NOT_EXISTS);
        }
        // 与退货退款同一锁纪律：锁订单行，串行化同订单的创建/执行
        saleOrderService.lockSaleOrderItems(java.util.List.of(order.getId()));
        BigDecimal cap = calculateStandaloneCap(order.getId(), null);
        if (reqVO.getRefundPrice().compareTo(cap) > 0) {
            throw exception(SALE_REFUND_EXCEED_CAP, reqVO.getRefundPrice(), cap, BigDecimal.ZERO);
        }
        String no = noRedisDAO.generate(ErpNoRedisDAO.SALE_REFUND_NO_PREFIX);
        if (saleRefundMapper.selectByNo(no) != null) {
            throw exception(SALE_REFUND_NO_EXISTS);
        }
        ErpSaleRefundDO refund = BeanUtils.toBean(reqVO, ErpSaleRefundDO.class, in -> in
                .setNo(no).setStatus(ErpSaleRefundDO.STATUS_WAIT).setRefundType(2)
                .setReturnId(null).setReturnNo(null).setOrderId(order.getId()).setOrderNo(order.getNo())
                .setCustomerId(order.getCustomerId()).setInvoiceRedFlag(ErpSaleRefundDO.INVOICE_RED_NONE));
        saleRefundMapper.insert(refund);
        return refund.getId();
    }

    /** 订单现金可退：已收(净) - 已执行退货退款 - 占用中(type1+2)；已执行独立退款已通过负数收款净额体现 */
    private BigDecimal calculateStandaloneCap(Long orderId, Long excludeRefundId) {
        BigDecimal received = calculateOrderReceivedAmount(orderId);
        BigDecimal refundedReturn = calculateOrderRefundedAmount(orderId);
        BigDecimal pending = saleRefundMapper.selectPendingRefundPriceSumByOrderId(orderId, excludeRefundId);
        if (pending == null) {
            pending = BigDecimal.ZERO;
        }
        return received.subtract(refundedReturn).subtract(pending).max(BigDecimal.ZERO);
    }

    private boolean isStandalone(ErpSaleRefundDO refund) {
        return Integer.valueOf(2).equals(refund.getRefundType());
    }

    private void doExecuteStandalone(ErpSaleRefundDO refund) {
        saleOrderService.lockSaleOrderItems(java.util.List.of(refund.getOrderId()));
        BigDecimal cap = calculateStandaloneCap(refund.getOrderId(), refund.getId());
        if (refund.getRefundPrice().compareTo(cap) > 0) {
            throw exception(SALE_REFUND_EXCEED_CAP, refund.getRefundPrice(), cap, BigDecimal.ZERO);
        }
        List<ErpSaleOutDO> saleOuts = saleOutMapper.selectListByOrderId(refund.getOrderId());
        if (CollUtil.isEmpty(saleOuts)) {
            throw exception(SALE_REFUND_NO_SALE_OUT, refund.getOrderNo());
        }
        Long receiptId = createStandaloneOffsetReceipt(refund, saleOuts.get(0));
        saleRefundMapper.updateById(new ErpSaleRefundDO().setId(refund.getId())
                .setReceiptId(receiptId).setRefundTime(LocalDateTime.now()));
    }

    private Long createStandaloneOffsetReceipt(ErpSaleRefundDO refund, ErpSaleOutDO saleOut) {
        ErpFinanceReceiptSaveReqVO createReqVO = new ErpFinanceReceiptSaveReqVO();
        createReqVO.setCustomerId(refund.getCustomerId());
        createReqVO.setAccountId(refund.getAccountId());
        createReqVO.setReceiptTime(LocalDateTime.now());
        createReqVO.setDiscountPrice(BigDecimal.ZERO);
        createReqVO.setRemark("独立退款单 " + refund.getNo() + " 自动冲抵（订单 " + refund.getOrderNo() + "）");
        ErpFinanceReceiptSaveReqVO.Item item = new ErpFinanceReceiptSaveReqVO.Item();
        item.setBizType(ErpBizTypeEnum.SALE_OUT.getType());
        item.setBizId(saleOut.getId());
        item.setReceiptedPrice(BigDecimal.ZERO);
        item.setReceiptPrice(refund.getRefundPrice().negate());
        createReqVO.setItems(ListUtil.toList(item));
        Long receiptId = financeReceiptService.createFinanceReceipt(createReqVO);
        financeReceiptService.updateFinanceReceiptStatus(receiptId, ErpAuditStatus.APPROVE.getStatus());
        return receiptId;
    }

    @Override
    public void executeSaleRefund(Long id) {
        try {
            self.doExecuteSaleRefund(id);
        } catch (ServiceException ex) {
            // 抢占失败的语义（已成功/已取消/状态不允许/不存在/账户无效）不标记失败，直接透出
            if (SALE_REFUND_ALREADY_SUCCESS.getCode().equals(ex.getCode())
                    || SALE_REFUND_ALREADY_CANCELED.getCode().equals(ex.getCode())
                    || SALE_REFUND_EXECUTE_STATUS_FAIL.getCode().equals(ex.getCode())
                    || SALE_REFUND_NOT_EXISTS.getCode().equals(ex.getCode())
                    || SALE_REFUND_ACCOUNT_INVALID.getCode().equals(ex.getCode())) {
                throw ex;
            }
            // 其余执行失败：回滚后标记失败可重试（独立事务），再透出原始异常
            self.markSaleRefundFail(id, ex.getMessage());
            throw ex;
        } catch (Exception ex) {
            self.markSaleRefundFail(id, ex.getMessage());
            throw exception(SALE_REFUND_EXECUTE_FAIL, ex.getMessage());
        }
    }

    /**
     * 执行退款事务体：抢占状态 → 校验额度 → 生成并审核负数冲抵收款单 → 回填收款单号 → 判定退款环节完成
     */
    @Transactional(rollbackFor = Exception.class)
    public void doExecuteSaleRefund(Long id) {
        // 1. 校验存在 + 状态条件更新抢占（0待退款/2失败可重试 → 1），防并发重复执行
        ErpSaleRefundDO refund = saleRefundMapper.selectById(id);
        if (refund == null) {
            throw exception(SALE_REFUND_NOT_EXISTS);
        }
        // L144：执行抢占前校验结算账户，缺失/无效直接拒绝，不占用额度、不落库
        validateRefundAccount(refund);
        int updateCount = saleRefundMapper.updateStatusByStatusIn(id,
                Arrays.asList(ErpSaleRefundDO.STATUS_WAIT, ErpSaleRefundDO.STATUS_FAIL_RETRYABLE),
                new ErpSaleRefundDO().setStatus(ErpSaleRefundDO.STATUS_SUCCESS));
        if (updateCount == 0) {
            // 并发下已被其它事务抢占/处理，按当前真实状态给出明确错误
            ErpSaleRefundDO current = saleRefundMapper.selectById(id);
            if (current == null) {
                throw exception(SALE_REFUND_NOT_EXISTS);
            }
            if (ErpSaleRefundDO.STATUS_SUCCESS == current.getStatus()) {
                throw exception(SALE_REFUND_ALREADY_SUCCESS, current.getNo());
            }
            if (ErpSaleRefundDO.STATUS_CANCELED == current.getStatus()) {
                throw exception(SALE_REFUND_ALREADY_CANCELED, current.getNo());
            }
            throw exception(SALE_REFUND_EXECUTE_STATUS_FAIL, current.getNo());
        }

        // 2. 独立退款：锁订单行 → 校验订单现金上限 → 负数收款冲抵（不复用退货单）
        if (isStandalone(refund)) {
            doExecuteStandalone(refund);
            return;
        }
        // 2. 锁定退货单行并校验（抢占成功后再校验，任何失败都会回滚抢占并标记失败可重试）
        ErpSaleReturnDO saleReturn = saleReturnMapper.selectByIdForUpdate(refund.getReturnId());
        if (saleReturn == null) {
            throw exception(SALE_RETURN_NOT_EXISTS);
        }
        validateSaleReturnRefundable(saleReturn);
        BigDecimal capAmount = calculateCapAmount(saleReturn);
        // 排除自身：待执行/失败重试的退款单已预先占用额度，执行时不能自己占用自己
        BigDecimal occupied = calculateOccupiedAmount(saleReturn, refund.getId());
        if (refund.getRefundPrice().compareTo(capAmount.subtract(occupied)) > 0) {
            throw exception(SALE_REFUND_EXCEED_CAP, refund.getRefundPrice(), capAmount, occupied);
        }

        // 3. 生成负数冲抵收款单并立即审核（createFinanceReceipt 内部会回写退货单 refundPrice）
        BigDecimal refundedBefore = saleReturn.getRefundPrice() != null ? saleReturn.getRefundPrice() : BigDecimal.ZERO;
        Long receiptId = createOffsetReceipt(refund, refundedBefore);

        // 4. 回填收款单编号 + 退款成功时间
        saleRefundMapper.updateById(new ErpSaleRefundDO().setId(id)
                .setReceiptId(receiptId).setRefundTime(LocalDateTime.now()));

        // 5. 退款环节完成判定：累计退款达到应退上限则回写 refund_finished
        ErpSaleReturnDO latestReturn = saleReturnMapper.selectById(saleReturn.getId());
        BigDecimal refundPrice = latestReturn.getRefundPrice() != null ? latestReturn.getRefundPrice() : BigDecimal.ZERO;
        if (refundPrice.compareTo(capAmount) >= 0) {
            saleReturnService.updateSaleReturnRefundFinished(saleReturn.getId());
        }
    }

    /**
     * 创建负数冲抵收款单并审核生效
     *
     * 收款项业务类型 = SALE_RETURN、金额为负数，复用既有"收款单 → 回写退货单已退款"链路；
     * receiptedPrice 记录本次冲抵前的累计已退款金额
     */
    /**
     * L144：执行退款前校验结算账户（建单允许为空，执行时必须有效）
     */
    private void validateRefundAccount(ErpSaleRefundDO refund) {
        if (refund.getAccountId() == null) {
            throw exception(SALE_REFUND_ACCOUNT_INVALID, refund.getNo());
        }
        try {
            accountService.validateAccount(refund.getAccountId());
        } catch (ServiceException ex) {
            if (ACCOUNT_NOT_EXISTS.getCode().equals(ex.getCode())
                    || ACCOUNT_NOT_ENABLE.getCode().equals(ex.getCode())) {
                throw exception(SALE_REFUND_ACCOUNT_INVALID, refund.getNo());
            }
            throw ex;
        }
    }

    private Long createOffsetReceipt(ErpSaleRefundDO refund, BigDecimal refundedBefore) {
        ErpFinanceReceiptSaveReqVO createReqVO = new ErpFinanceReceiptSaveReqVO();
        createReqVO.setCustomerId(refund.getCustomerId());
        createReqVO.setAccountId(refund.getAccountId());
        createReqVO.setReceiptTime(LocalDateTime.now());
        createReqVO.setDiscountPrice(BigDecimal.ZERO);
        createReqVO.setRemark("售后退款单 " + refund.getNo() + " 自动冲抵（退货单 " + refund.getReturnNo() + "）");
        ErpFinanceReceiptSaveReqVO.Item item = new ErpFinanceReceiptSaveReqVO.Item();
        item.setBizType(ErpBizTypeEnum.SALE_RETURN.getType());
        item.setBizId(refund.getReturnId());
        item.setReceiptedPrice(refundedBefore);
        item.setReceiptPrice(refund.getRefundPrice().negate());
        createReqVO.setItems(ListUtil.toList(item));
        Long receiptId = financeReceiptService.createFinanceReceipt(createReqVO);
        // 审核生效：冲抵收款单随退款执行自动闭环，不进入人工审核队列
        financeReceiptService.updateFinanceReceiptStatus(receiptId, ErpAuditStatus.APPROVE.getStatus());
        return receiptId;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void cancelSaleRefund(Long id) {
        // 1. 校验存在
        ErpSaleRefundDO refund = saleRefundMapper.selectById(id);
        if (refund == null) {
            throw exception(SALE_REFUND_NOT_EXISTS);
        }
        // 2. 状态条件更新：仅待退款/失败可重试可取消（取消后释放退款额度）
        int updateCount = saleRefundMapper.updateStatusByStatusIn(id,
                Arrays.asList(ErpSaleRefundDO.STATUS_WAIT, ErpSaleRefundDO.STATUS_FAIL_RETRYABLE),
                new ErpSaleRefundDO().setStatus(ErpSaleRefundDO.STATUS_CANCELED));
        if (updateCount == 0) {
            if (ErpSaleRefundDO.STATUS_SUCCESS == refund.getStatus()) {
                throw exception(SALE_REFUND_ALREADY_SUCCESS, refund.getNo());
            }
            if (ErpSaleRefundDO.STATUS_CANCELED == refund.getStatus()) {
                throw exception(SALE_REFUND_ALREADY_CANCELED, refund.getNo());
            }
            throw exception(SALE_REFUND_EXECUTE_STATUS_FAIL, refund.getNo());
        }
    }

    /**
     * 标记退款失败可重试（独立事务：执行事务已回滚，此处把最终状态落为 2 并记录原因）
     */
    @Transactional(rollbackFor = Exception.class)
    public void markSaleRefundFail(Long id, String failReason) {
        saleRefundMapper.updateStatusByStatusIn(id,
                Arrays.asList(ErpSaleRefundDO.STATUS_WAIT, ErpSaleRefundDO.STATUS_FAIL_RETRYABLE),
                new ErpSaleRefundDO().setStatus(ErpSaleRefundDO.STATUS_FAIL_RETRYABLE)
                        .setFailReason(StrUtil.maxLength(failReason, 500)));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateSaleRefundInvoiceRedFlag(Long id, Integer invoiceRedFlag) {
        // 1. 校验标记合法 + 退款单存在且成功
        if (!Arrays.asList(ErpSaleRefundDO.INVOICE_RED_NONE, ErpSaleRefundDO.INVOICE_RED_WAITING,
                ErpSaleRefundDO.INVOICE_RED_DONE).contains(invoiceRedFlag)) {
            throw exception(SALE_REFUND_INVOICE_FLAG_INVALID, invoiceRedFlag);
        }
        ErpSaleRefundDO refund = saleRefundMapper.selectById(id);
        if (refund == null) {
            throw exception(SALE_REFUND_NOT_EXISTS);
        }
        if (ErpSaleRefundDO.STATUS_SUCCESS != refund.getStatus()) {
            throw exception(SALE_REFUND_NOT_SUCCESS);
        }
        // 2. 更新红冲标记（本期只置标记，不生成红字发票）
        saleRefundMapper.updateById(new ErpSaleRefundDO().setId(id).setInvoiceRedFlag(invoiceRedFlag));
    }

    @Override
    public ErpSaleRefundDO getSaleRefund(Long id) {
        return saleRefundMapper.selectById(id);
    }

    @Override
    public PageResult<ErpSaleRefundDO> getSaleRefundPage(ErpSaleRefundPageReqVO pageReqVO) {
        return saleRefundMapper.selectPage(pageReqVO);
    }

    // ==================== 平台定制 L75：退款收口（保留累计口径 + 人工确认完成） ====================

    @Override
    public ErpSaleReturnRefundFinishPreviewRespVO getSaleRefundFinishPreview(Long id) {
        // 1. 校验存在（预览为只读口径，不加行锁）
        ErpSaleReturnDO saleReturn = saleReturnMapper.selectById(id);
        if (saleReturn == null) {
            throw exception(SALE_RETURN_NOT_EXISTS);
        }
        // 2. 口径与建单/执行统一：已退款 = 退货单 refundPrice；占用额 = max(已退款, 未取消退款单合计)；
        // 剩余 = 上限 − 占用（下限 0）。预览与建单/执行同一口径，避免存在待退款单时预览高估剩余、按预览数建单被拒
        BigDecimal capAmount = calculateCapAmount(saleReturn);
        BigDecimal refundedPrice = ObjectUtil.defaultIfNull(saleReturn.getRefundPrice(), BigDecimal.ZERO);
        BigDecimal occupiedAmount = calculateOccupiedAmount(saleReturn, null);
        BigDecimal remainingAmount = capAmount.subtract(occupiedAmount).max(BigDecimal.ZERO);
        // 3. 可确认判定（与 confirmSaleRefundFinished 的校验逐条同序）
        String blockReason = resolveRefundConfirmBlockReason(saleReturn);
        return new ErpSaleReturnRefundFinishPreviewRespVO()
                .setId(saleReturn.getId()).setNo(saleReturn.getNo())
                .setRefundedPrice(refundedPrice).setCapAmount(capAmount).setRemainingAmount(remainingAmount)
                .setCanConfirm(blockReason == null).setBlockReason(blockReason);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void confirmSaleRefundFinished(ErpSaleReturnRefundConfirmReqVO reqVO) {
        // 1. 锁定退货单行：与建单 / 执行 / 关闭售后共用同一行锁，串行化并发的人工确认与退款执行
        ErpSaleReturnDO saleReturn = saleReturnMapper.selectByIdForUpdate(reqVO.getId());
        if (saleReturn == null) {
            throw exception(SALE_RETURN_NOT_EXISTS);
        }
        // 2. 幂等：已为 1 直接返回成功，不重复留痕
        if (Boolean.TRUE.equals(saleReturn.getRefundFinished())) {
            return;
        }
        // 3. 校验（任一不满足抛明确错误；与预览 blockReason 同序）
        validateSaleReturnRefundConfirmable(saleReturn);
        // 4. 置位 + 留痕（操作人 / 时间 / 备注）
        saleReturnMapper.updateById(new ErpSaleReturnDO().setId(saleReturn.getId())
                .setRefundFinished(true)
                .setRefundConfirmUserId(SecurityFrameworkUtils.getLoginUserId())
                .setRefundConfirmTime(LocalDateTime.now())
                .setRefundConfirmRemark(StrUtil.trimToNull(reqVO.getRemark())));
    }

    /**
     * 人工确认退款完成的阻塞原因；可确认时返回 null（仅用于预览展示，校验口径以 {@link #validateSaleReturnRefundConfirmable} 为准）
     */
    private String resolveRefundConfirmBlockReason(ErpSaleReturnDO saleReturn) {
        if (Boolean.TRUE.equals(saleReturn.getRefundFinished())) {
            return "退款环节已完成（累计退款已达应退上限或此前已人工确认），无需重复确认";
        }
        if (ObjectUtil.notEqual(saleReturn.getStatus(), ErpAuditStatus.APPROVE.getStatus())) {
            return "售后单未审核";
        }
        if (Boolean.TRUE.equals(saleReturn.getClosed())) {
            return "售后单已关闭";
        }
        if (!Boolean.TRUE.equals(saleReturn.getGoodsFinished())) {
            return "货物收退环节未完成（MES 退货收货上架未完成）";
        }
        if (hasPendingSaleRefund(saleReturn.getId())) {
            return "存在待退款或失败可重试的退款单，请先执行或取消";
        }
        BigDecimal refundedPrice = ObjectUtil.defaultIfNull(saleReturn.getRefundPrice(), BigDecimal.ZERO);
        if (refundedPrice.compareTo(BigDecimal.ZERO) <= 0) {
            return "已退款金额为 0（无退款单或手工收款），无可收口的退款";
        }
        return null;
    }

    /**
     * 校验退货单可人工确认退款完成：已审核、goods_finished=1、无待退款/失败可重试退款单、refundPrice > 0
     */
    private void validateSaleReturnRefundConfirmable(ErpSaleReturnDO saleReturn) {
        if (ObjectUtil.notEqual(saleReturn.getStatus(), ErpAuditStatus.APPROVE.getStatus())) {
            throw exception(SALE_RETURN_REFUND_CONFIRM_NOT_APPROVE, saleReturn.getNo());
        }
        if (!Boolean.TRUE.equals(saleReturn.getGoodsFinished())) {
            throw exception(SALE_RETURN_REFUND_CONFIRM_GOODS_UNFINISHED, saleReturn.getNo());
        }
        if (hasPendingSaleRefund(saleReturn.getId())) {
            throw exception(SALE_RETURN_REFUND_CONFIRM_PENDING_REFUND_EXISTS, saleReturn.getNo());
        }
        BigDecimal refundedPrice = ObjectUtil.defaultIfNull(saleReturn.getRefundPrice(), BigDecimal.ZERO);
        if (refundedPrice.compareTo(BigDecimal.ZERO) <= 0) {
            throw exception(SALE_RETURN_REFUND_CONFIRM_NO_REFUND, saleReturn.getNo());
        }
    }

    /**
     * 是否存在状态为 0 待退款 / 2 失败可重试的退款单（两者仍可能继续执行并占用额度，存在时不能人工收口）
     */
    private boolean hasPendingSaleRefund(Long returnId) {
        Long pendingCount = saleRefundMapper.selectCountByReturnIdAndStatusIn(returnId,
                Arrays.asList(ErpSaleRefundDO.STATUS_WAIT, ErpSaleRefundDO.STATUS_FAIL_RETRYABLE));
        return pendingCount != null && pendingCount > 0;
    }

    // ==================== 内部校验与额度计算 ====================

    /**
     * 校验退货单可退款：已审核、未关闭
     */
    private void validateSaleReturnRefundable(ErpSaleReturnDO saleReturn) {
        if (ObjectUtil.notEqual(saleReturn.getStatus(), ErpAuditStatus.APPROVE.getStatus())) {
            throw exception(SALE_RETURN_NOT_APPROVE);
        }
        if (Boolean.TRUE.equals(saleReturn.getClosed())) {
            throw exception(SALE_REFUND_RETURN_CLOSED, saleReturn.getNo());
        }
    }

    /**
     * 计算应退上限
     *
     * 退货退款（afterSaleType=1）：按 MES 实收合格数量汇总 × 退货单价（多行同产品按顺序占用额度）；
     * 仅退款（afterSaleType=2）：min(退货单总价, 订单已收 − 订单已退)
     *
     * 单条入口：按需加载本单所需数据后，套用与批量入口同一份公式
     */
    private BigDecimal calculateCapAmount(ErpSaleReturnDO saleReturn) {
        return calculateCapAmount(saleReturn, buildCapContextSingle(saleReturn));
    }

    /**
     * 应退上限公式本体（单条预览 / 建单 / 执行校验与 L119 列表页共用，禁止另写一套）
     *
     * @param saleReturn 退货单
     * @param ctx        已加载的数据上下文（退货行、条码、MES 实收合格数、订单已收/已退）
     */
    private BigDecimal calculateCapAmount(ErpSaleReturnDO saleReturn, CapContext ctx) {
        // 订单现金可退上限（两类退款共用）：已收 - 已执行退货退款 - 占用中(types1+2)
        BigDecimal received = ctx.orderReceivedAmountMap.getOrDefault(
                ObjectUtil.defaultIfNull(saleReturn.getOrderId(), -1L), BigDecimal.ZERO);
        if (received.compareTo(BigDecimal.ZERO) == 0 && !isRefundOnly(saleReturn)) {
            received = calculateOrderReceivedAmount(saleReturn.getOrderId());
        }
        BigDecimal refunded = ctx.orderRefundedAmountMap.getOrDefault(
                ObjectUtil.defaultIfNull(saleReturn.getOrderId(), -1L), BigDecimal.ZERO);
        if (refunded.compareTo(BigDecimal.ZERO) == 0 && !isRefundOnly(saleReturn)) {
            refunded = calculateOrderRefundedAmount(saleReturn.getOrderId());
        }
        BigDecimal pending = saleRefundMapper.selectPendingRefundPriceSumByOrderId(saleReturn.getOrderId(), null);
        if (pending == null) {
            pending = BigDecimal.ZERO;
        }
        BigDecimal cashCap = received.subtract(refunded).subtract(pending).max(BigDecimal.ZERO);
        if (isRefundOnly(saleReturn)) {
            return cashCap.min(saleReturn.getTotalPrice() != null ? saleReturn.getTotalPrice() : BigDecimal.ZERO);
        }
        // 退货退款：MES 实收合格数量为额度基数
        Map<String, BigDecimal> receivedQuantityMap = ctx.receivedQuantityMapByReturnNo
                .getOrDefault(saleReturn.getNo(), Collections.emptyMap());
        List<ErpSaleReturnItemDO> returnItems = ctx.returnItemMap.getOrDefault(saleReturn.getId(), Collections.emptyList());
        Map<String, BigDecimal> remainingQuantityMap = new HashMap<>(receivedQuantityMap);
        BigDecimal capAmount = BigDecimal.ZERO;
        for (ErpSaleReturnItemDO returnItem : returnItems) {
            String barCode = ctx.barCodeMap.getOrDefault(returnItem.getProductId(), "未知产品#" + returnItem.getProductId());
            BigDecimal remainingQuantity = remainingQuantityMap.getOrDefault(barCode, BigDecimal.ZERO);
            // 本行可退数量 = min(行数量, 该产品剩余实收合格额度)
            BigDecimal usableQuantity = returnItem.getCount().min(remainingQuantity).max(BigDecimal.ZERO);
            BigDecimal unitPrice = returnItem.getProductPrice() != null ? returnItem.getProductPrice() : BigDecimal.ZERO;
            capAmount = capAmount.add(unitPrice.multiply(usableQuantity));
            remainingQuantityMap.put(barCode, remainingQuantity.subtract(usableQuantity));
        }
        // 订单有实收时，再受“已收-已退-占用”现金上限约束；无实收历史数据保持原数量口径
        return cashCap.compareTo(BigDecimal.ZERO) > 0 ? capAmount.min(cashCap) : capAmount;
    }

    // ==================== 平台定制 L119：列表页 cap 口径（批量，与预览同一公式） ====================

    @Override
    public Map<Long, ErpSaleRefundCapSummaryBO> getSaleRefundCapSummaryMap(Collection<Long> ids) {
        return getSaleRefundCapSummaryMap(ids, null);
    }

    @Override
    public Map<Long, ErpSaleRefundCapSummaryBO> getSaleRefundCapSummaryMap(
            Collection<Long> ids, Map<Long, List<ErpSaleReturnItemDO>> saleReturnItemMap) {
        if (CollUtil.isEmpty(ids)) {
            return Collections.emptyMap();
        }
        List<ErpSaleReturnDO> saleReturns = saleReturnMapper.selectByIds(ids);
        if (CollUtil.isEmpty(saleReturns)) {
            return Collections.emptyMap();
        }
        // 1. 按当前页批量加载数据（查询次数与行数无关）；MES 批量调用失败则整体留空，不冒充 0
        CapContext ctx;
        Map<Long, BigDecimal> refundSumMap;
        try {
            ctx = buildCapContextBatch(saleReturns, saleReturnItemMap);
            refundSumMap = saleRefundMapper.selectRefundPriceSumMapByReturnIds(
                    CollectionUtils.convertSet(saleReturns, ErpSaleReturnDO::getId));
        } catch (Exception ex) {
            log.warn("[getSaleRefundCapSummaryMap][退货单额度批量计算失败，本次列表三字段留空，共 {} 条]", saleReturns.size(), ex);
            return Collections.emptyMap();
        }
        // 2. 逐单套公式；单条异常只影响本单
        Map<Long, ErpSaleRefundCapSummaryBO> result = new HashMap<>();
        for (ErpSaleReturnDO saleReturn : saleReturns) {
            try {
                BigDecimal capAmount = calculateCapAmount(saleReturn, ctx);
                BigDecimal refundedPrice = ObjectUtil.defaultIfNull(saleReturn.getRefundPrice(), BigDecimal.ZERO);
                BigDecimal occupiedAmount = resolveOccupiedAmount(saleReturn,
                        refundSumMap.getOrDefault(saleReturn.getId(), BigDecimal.ZERO));
                result.put(saleReturn.getId(), new ErpSaleRefundCapSummaryBO()
                        .setRefundedPrice(refundedPrice).setCapAmount(capAmount)
                        .setRemainingAmount(capAmount.subtract(occupiedAmount).max(BigDecimal.ZERO)));
            } catch (Exception ex) {
                log.warn("[getSaleRefundCapSummaryMap][退货单({}) 额度计算失败，本单三字段留空]", saleReturn.getId(), ex);
            }
        }
        return result;
    }

    /**
     * 应退上限计算所需的数据上下文：单条与批量两种加载方式，公式只读这里的 Map
     */
    private static final class CapContext {

        /** key 退货单编号，value 退货行 */
        private final Map<Long, List<ErpSaleReturnItemDO>> returnItemMap;
        /** key 产品编号，value 产品条码 */
        private final Map<Long, String> barCodeMap;
        /** key ERP 退货单号，value (MES 物料编码 → 实收合格数量) */
        private final Map<String, Map<String, BigDecimal>> receivedQuantityMapByReturnNo;
        /** key 订单编号，value 订单已收金额 */
        private final Map<Long, BigDecimal> orderReceivedAmountMap;
        /** key 订单编号，value 订单已退金额 */
        private final Map<Long, BigDecimal> orderRefundedAmountMap;

        private CapContext(Map<Long, List<ErpSaleReturnItemDO>> returnItemMap, Map<Long, String> barCodeMap,
                           Map<String, Map<String, BigDecimal>> receivedQuantityMapByReturnNo,
                           Map<Long, BigDecimal> orderReceivedAmountMap, Map<Long, BigDecimal> orderRefundedAmountMap) {
            this.returnItemMap = returnItemMap;
            this.barCodeMap = barCodeMap;
            this.receivedQuantityMapByReturnNo = receivedQuantityMapByReturnNo;
            this.orderReceivedAmountMap = orderReceivedAmountMap;
            this.orderRefundedAmountMap = orderRefundedAmountMap;
        }

    }

    /**
     * 单条加载：只按本单的售后类型加载所需数据，保持原有的单条查询调用不变
     */
    private CapContext buildCapContextSingle(ErpSaleReturnDO saleReturn) {
        Map<Long, List<ErpSaleReturnItemDO>> returnItemMap = new HashMap<>();
        Map<Long, String> barCodeMap = new HashMap<>();
        Map<String, Map<String, BigDecimal>> receivedQuantityMapByReturnNo = new HashMap<>();
        Map<Long, BigDecimal> orderReceivedAmountMap = new HashMap<>();
        Map<Long, BigDecimal> orderRefundedAmountMap = new HashMap<>();
        if (isRefundOnly(saleReturn)) {
            orderReceivedAmountMap.put(saleReturn.getOrderId(), calculateOrderReceivedAmount(saleReturn.getOrderId()));
            orderRefundedAmountMap.put(saleReturn.getOrderId(), calculateOrderRefundedAmount(saleReturn.getOrderId()));
        } else {
            receivedQuantityMapByReturnNo.put(saleReturn.getNo(),
                    receivedCapProvider.getReceivedQualifiedQuantityMap(saleReturn.getNo()));
            List<ErpSaleReturnItemDO> returnItems = saleReturnService.getSaleReturnItemListByReturnId(saleReturn.getId());
            returnItemMap.put(saleReturn.getId(), returnItems);
            for (ErpSaleReturnItemDO returnItem : returnItems) {
                barCodeMap.putIfAbsent(returnItem.getProductId(), getProductBarCode(returnItem.getProductId()));
            }
        }
        return new CapContext(returnItemMap, barCodeMap, receivedQuantityMapByReturnNo,
                orderReceivedAmountMap, orderRefundedAmountMap);
    }

    /**
     * 批量加载：退货行 / 条码 / MES 实收 / 订单已收、已退各一次批量查询，禁止逐行查 MES
     */
    private CapContext buildCapContextBatch(List<ErpSaleReturnDO> saleReturns,
                                            Map<Long, List<ErpSaleReturnItemDO>> preloadedItemMap) {
        // 1.1 退货行（当前页）：优先复用调用方已加载的结果，避免同一请求重复查询
        Map<Long, List<ErpSaleReturnItemDO>> returnItemMap = preloadedItemMap != null ? preloadedItemMap
                : CollectionUtils.convertMultiMap(
                        saleReturnService.getSaleReturnItemListByReturnIds(
                                CollectionUtils.convertSet(saleReturns, ErpSaleReturnDO::getId)),
                        ErpSaleReturnItemDO::getReturnId);
        // 1.2 产品条码
        Set<Long> productIds = new HashSet<>();
        returnItemMap.values().forEach(items -> items.forEach(item -> productIds.add(item.getProductId())));
        Map<Long, String> barCodeMap = new HashMap<>();
        if (CollUtil.isNotEmpty(productIds)) {
            productService.getProductVOList(productIds).forEach(product -> barCodeMap.put(product.getId(),
                    product.getBarCode() != null ? product.getBarCode() : "未知产品#" + product.getId()));
        }
        // 1.3 MES 实收合格数（仅退货退款类）
        Map<String, Map<String, BigDecimal>> receivedQuantityMapByReturnNo = new HashMap<>();
        Set<String> returnNos = new HashSet<>();
        for (ErpSaleReturnDO saleReturn : saleReturns) {
            if (!isRefundOnly(saleReturn) && saleReturn.getNo() != null) {
                returnNos.add(saleReturn.getNo());
            }
        }
        if (CollUtil.isNotEmpty(returnNos)) {
            receivedQuantityMapByReturnNo.putAll(ObjectUtil.defaultIfNull(
                    receivedCapProvider.getReceivedQualifiedQuantityMapByReturnNos(returnNos), Collections.emptyMap()));
        }
        // 1.4 订单已收 / 已退（仅仅退款类）
        Map<Long, BigDecimal> orderReceivedAmountMap = new HashMap<>();
        Map<Long, BigDecimal> orderRefundedAmountMap = new HashMap<>();
        Set<Long> orderIds = new HashSet<>();
        for (ErpSaleReturnDO saleReturn : saleReturns) {
            if (isRefundOnly(saleReturn) && saleReturn.getOrderId() != null) {
                orderIds.add(saleReturn.getOrderId());
            }
        }
        if (CollUtil.isNotEmpty(orderIds)) {
            saleOutMapper.selectList(ErpSaleOutDO::getOrderId, orderIds).forEach(out -> orderReceivedAmountMap.merge(
                    out.getOrderId(), ObjectUtil.defaultIfNull(out.getReceiptPrice(), BigDecimal.ZERO), BigDecimal::add));
            saleReturnMapper.selectList(ErpSaleReturnDO::getOrderId, orderIds).forEach(ret -> orderRefundedAmountMap.merge(
                    ret.getOrderId(), ObjectUtil.defaultIfNull(ret.getRefundPrice(), BigDecimal.ZERO), BigDecimal::add));
        }
        return new CapContext(returnItemMap, barCodeMap, receivedQuantityMapByReturnNo,
                orderReceivedAmountMap, orderRefundedAmountMap);
    }

    /** 售后类型是否为仅退款（afterSaleType 为空按退货退款处理） */
    private static boolean isRefundOnly(ErpSaleReturnDO saleReturn) {
        return Integer.valueOf(2).equals(ObjectUtil.defaultIfNull(saleReturn.getAfterSaleType(), 1));
    }

    /**
     * 计算已占用退款额度 = max(退货单已退款金额, 未取消退款单金额合计)
     *
     * 已退款金额来自收款单聚合（含历史手工收款单），退款单金额含待退款/失败可重试（占用额度，取消后释放），
     * 取两者较大值避免两条链路各算各的导致超退
     *
     * @param excludeRefundId 需排除的退款单编号（执行校验排除自身），可为 null
     */
    private BigDecimal calculateOccupiedAmount(ErpSaleReturnDO saleReturn, Long excludeRefundId) {
        BigDecimal refundedByRefundOrder = saleRefundMapper.selectRefundPriceSumByReturnId(
                saleReturn.getId(), excludeRefundId);
        return resolveOccupiedAmount(saleReturn, refundedByRefundOrder);
    }

    /**
     * 已占用额度公式本体：max(退货单已退款金额, 未取消退款单金额合计)
     *
     * @param refundedByRefundOrder 该退货单下未取消退款单金额合计（单查或批量 GROUP BY 均可）
     */
    private BigDecimal resolveOccupiedAmount(ErpSaleReturnDO saleReturn, BigDecimal refundedByRefundOrder) {
        BigDecimal refundedByReceipt = saleReturn.getRefundPrice() != null
                ? saleReturn.getRefundPrice() : BigDecimal.ZERO;
        return refundedByReceipt.max(ObjectUtil.defaultIfNull(refundedByRefundOrder, BigDecimal.ZERO));
    }

    /**
     * 订单已收金额 = 订单下全部销售出库单的已收款合计（与收款单聚合口径一致）
     */
    private BigDecimal calculateOrderReceivedAmount(Long orderId) {
        List<ErpSaleOutDO> saleOuts = saleOutMapper.selectListByOrderId(orderId);
        return saleOuts.stream()
                .map(out -> ObjectUtil.defaultIfNull(out.getReceiptPrice(), BigDecimal.ZERO))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /**
     * 订单已退金额 = 订单下全部退货单的已退款合计
     */
    private BigDecimal calculateOrderRefundedAmount(Long orderId) {
        List<ErpSaleReturnDO> saleReturns = saleReturnMapper.selectListByOrderId(orderId);
        return saleReturns.stream()
                .map(ret -> ObjectUtil.defaultIfNull(ret.getRefundPrice(), BigDecimal.ZERO))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private String getProductBarCode(Long productId) {
        ErpProductDO product = productService.getProduct(productId);
        return product != null && product.getBarCode() != null ? product.getBarCode() : "未知产品#" + productId;
    }

}
