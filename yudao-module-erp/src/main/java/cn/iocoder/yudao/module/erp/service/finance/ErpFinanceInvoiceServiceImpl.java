package cn.iocoder.yudao.module.erp.service.finance;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.erp.controller.admin.finance.vo.invoice.ErpFinanceInvoicePageReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.finance.vo.invoice.ErpFinanceInvoiceRedReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.finance.vo.invoice.ErpFinanceInvoiceSaveReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.finance.ErpFinanceInvoiceDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.purchase.ErpPurchaseInDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOutDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleRefundDO;
import cn.iocoder.yudao.module.erp.dal.mysql.finance.ErpFinanceInvoiceMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.purchase.ErpPurchaseInMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleOutMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleRefundMapper;
import cn.iocoder.yudao.module.erp.enums.finance.ErpFinanceInvoiceBizTypeEnum;
import cn.iocoder.yudao.module.erp.enums.finance.ErpFinanceInvoiceStatusEnum;
import cn.iocoder.yudao.module.erp.enums.finance.ErpFinanceInvoiceTypeEnum;
import cn.iocoder.yudao.module.erp.service.purchase.ErpPurchaseOrderService;
import cn.iocoder.yudao.module.erp.service.sale.ErpSaleOrderService;
import cn.iocoder.yudao.module.erp.service.sale.ErpSaleRefundService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;
import java.util.List;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.*;

/**
 * ERP 财务发票 Service 实现
 *
 * 并发：登记事务内**重新汇总**该单据的正常状态发票金额后再落库，配合「同租户发票号唯一索引」，
 * 双重保证不超开、不重号；超开抛业务异常整体回滚，不落脏数据。
 *
 * @author 智慧管理平台
 */
@Service
@Validated
@Slf4j
public class ErpFinanceInvoiceServiceImpl implements ErpFinanceInvoiceService {

    /** 金额容差 */
    private static final BigDecimal TOLERANCE = new BigDecimal("0.01");
    /** 退款成功状态 */
    private static final Integer REFUND_STATUS_SUCCESS = 1;
    /** 红冲标记：已红冲 */
    private static final Integer INVOICE_RED_FLAG_DONE = 2;

    @Resource
    private ErpFinanceInvoiceMapper invoiceMapper;
    @Resource
    private ErpSaleOutMapper saleOutMapper;
    @Resource
    private ErpPurchaseInMapper purchaseInMapper;
    @Resource
    private ErpSaleRefundMapper saleRefundMapper;
    @Resource
    private ErpSaleRefundService saleRefundService;
    @Resource
    private ErpSaleOrderService saleOrderService;
    @Resource
    private ErpPurchaseOrderService purchaseOrderService;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long createBlueInvoice(ErpFinanceInvoiceSaveReqVO reqVO) {
        validateTotalAmount(reqVO.getAmountWithoutTax(), reqVO.getTaxAmount(), reqVO.getTotalAmount());
        validateTypeAndBiz(reqVO.getInvoiceType(), reqVO.getBizType());

        ErpFinanceInvoiceDO invoice = new ErpFinanceInvoiceDO();
        invoice.setInvoiceType(reqVO.getInvoiceType());
        invoice.setInvoiceNo(reqVO.getInvoiceNo());
        invoice.setInvoiceCode(reqVO.getInvoiceCode());
        invoice.setIssueDate(reqVO.getIssueDate());
        invoice.setBizType(reqVO.getBizType());
        invoice.setBizId(reqVO.getBizId());
        invoice.setIsRed(0);
        invoice.setStatus(ErpFinanceInvoiceStatusEnum.NORMAL.getStatus());
        invoice.setAmountWithoutTax(reqVO.getAmountWithoutTax());
        invoice.setTaxAmount(reqVO.getTaxAmount());
        invoice.setTotalAmount(reqVO.getTotalAmount());
        invoice.setFileUrl(reqVO.getFileUrl());
        invoice.setRemark(reqVO.getRemark());

        // 业务单据校验 + 带出单据号/订单/往来单位/单据金额
        BigDecimal bizAmount = fillBizInfo(invoice, reqVO.getPartyId(), reqVO.getPartyName());
        // L163：锁来源订单全部行 + 来源单据行，再重算累计开票
        lockInvoiceSource(invoice);
        // 累计（含本张）不得超单据金额；事务内实时汇总，避免并发超开
        BigDecimal accumulated = invoiceMapper.sumNormalTotalByBiz(invoice.getBizType(), invoice.getBizId());
        BigDecimal after = accumulated.add(reqVO.getTotalAmount());
        if (after.compareTo(bizAmount.add(TOLERANCE)) > 0) {
            throw exception(INVOICE_OVER_BIZ_AMOUNT, after, bizAmount);
        }
        // 发票号唯一：先查友好报错，唯一索引兜底并发
        if (invoiceMapper.selectByInvoiceNo(reqVO.getInvoiceNo()) != null) {
            throw exception(INVOICE_NO_DUPLICATE, reqVO.getInvoiceNo());
        }
        try {
            invoiceMapper.insert(invoice);
        } catch (DuplicateKeyException e) {
            throw exception(INVOICE_NO_DUPLICATE, reqVO.getInvoiceNo());
        }
        writebackBizInvoicePrice(invoice.getBizType(), invoice.getBizId());
        return invoice.getId();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long createRedInvoice(ErpFinanceInvoiceRedReqVO reqVO) {
        validateTotalAmount(reqVO.getAmountWithoutTax(), reqVO.getTaxAmount(), reqVO.getTotalAmount());
        // 1. 原蓝字发票校验（L163：锁原发票行，红冲/作废互斥）
        ErpFinanceInvoiceDO original = invoiceMapper.selectByIdForUpdate(reqVO.getOriginalInvoiceId());
        if (original == null) {
            throw exception(INVOICE_RED_ORIGINAL_INVALID, reqVO.getOriginalInvoiceId());
        }
        if (Integer.valueOf(1).equals(original.getIsRed())
                || ErpFinanceInvoiceStatusEnum.VOIDED.getStatus().equals(original.getStatus())) {
            throw exception(INVOICE_RED_ORIGINAL_INVALID, original.getInvoiceNo());
        }
        // 2. 退款单校验：必须存在且退款成功
        ErpSaleRefundDO refund = saleRefundMapper.selectById(reqVO.getRefundId());
        if (refund == null) {
            throw exception(INVOICE_RED_REFUND_REQUIRED);
        }
        if (!REFUND_STATUS_SUCCESS.equals(refund.getStatus())) {
            throw exception(INVOICE_RED_REFUND_NOT_SUCCESS,
                    StrUtil.blankToDefault(refund.getNo(), String.valueOf(refund.getId())));
        }
        // L163：退款单必须与原蓝票同一订单，禁止任意退款单给无关发票背书
        if (!java.util.Objects.equals(refund.getOrderId(), original.getOrderId())) {
            throw exception(INVOICE_RED_REFUND_ORDER_MISMATCH,
                    StrUtil.blankToDefault(refund.getNo(), String.valueOf(refund.getId())), original.getInvoiceNo());
        }
        // L163：锁来源订单全部行 + 来源单据行，再重算已红冲余额
        lockInvoiceSource(original);
        // 3. 可红冲余额 = 原票价税合计 − 已红冲（取绝对值累计）
        BigDecimal redAlready = sumRedAmount(original.getId());
        BigDecimal remaining = original.getTotalAmount().abs().subtract(redAlready);
        if (reqVO.getTotalAmount().compareTo(remaining.add(TOLERANCE)) > 0) {
            throw exception(INVOICE_RED_OVER_ORIGINAL, reqVO.getTotalAmount(), remaining);
        }
        // 4. 落红字票（金额按负数记账）
        ErpFinanceInvoiceDO invoice = new ErpFinanceInvoiceDO();
        invoice.setInvoiceType(original.getInvoiceType());
        invoice.setInvoiceNo(reqVO.getInvoiceNo());
        invoice.setInvoiceCode(reqVO.getInvoiceCode());
        invoice.setIssueDate(reqVO.getIssueDate());
        invoice.setBizType(original.getBizType());
        invoice.setBizId(original.getBizId());
        invoice.setBizNo(original.getBizNo());
        invoice.setOrderId(original.getOrderId());
        invoice.setOrderNo(original.getOrderNo());
        invoice.setPartyId(original.getPartyId());
        invoice.setPartyName(original.getPartyName());
        invoice.setAmountWithoutTax(reqVO.getAmountWithoutTax().negate());
        invoice.setTaxAmount(reqVO.getTaxAmount().negate());
        invoice.setTotalAmount(reqVO.getTotalAmount().negate());
        invoice.setIsRed(1);
        invoice.setOriginalInvoiceId(original.getId());
        invoice.setRefundId(refund.getId());
        invoice.setRefundNo(refund.getNo());
        invoice.setStatus(ErpFinanceInvoiceStatusEnum.NORMAL.getStatus());
        invoice.setFileUrl(reqVO.getFileUrl());
        invoice.setRemark(reqVO.getRemark());
        if (invoiceMapper.selectByInvoiceNo(reqVO.getInvoiceNo()) != null) {
            throw exception(INVOICE_NO_DUPLICATE, reqVO.getInvoiceNo());
        }
        try {
            invoiceMapper.insert(invoice);
        } catch (DuplicateKeyException e) {
            throw exception(INVOICE_NO_DUPLICATE, reqVO.getInvoiceNo());
        }
        // 5. 退款单红冲标记回写（走退款服务方法，不直改其表）
        saleRefundService.updateSaleRefundInvoiceRedFlag(refund.getId(), INVOICE_RED_FLAG_DONE);
        // 6. 重算业务单据已开票金额
        writebackBizInvoicePrice(invoice.getBizType(), invoice.getBizId());
        return invoice.getId();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void voidInvoice(Long id) {
        // L163：锁发票行 + 来源订单/单据，作废与红冲互斥
        ErpFinanceInvoiceDO invoice = invoiceMapper.selectByIdForUpdate(id);
        if (invoice == null) {
            throw exception(INVOICE_NOT_EXISTS);
        }
        if (ErpFinanceInvoiceStatusEnum.VOIDED.getStatus().equals(invoice.getStatus())) {
            throw exception(INVOICE_STATUS_INVALID, invoice.getInvoiceNo());
        }
        lockInvoiceSource(invoice);
        // 蓝票已有有效红字时禁止直接作废（须先处理红字）
        if (Integer.valueOf(0).equals(invoice.getIsRed())
                && !invoiceMapper.selectNormalRedListByOriginalId(id).isEmpty()) {
            throw exception(INVOICE_VOID_HAS_RED, invoice.getInvoiceNo());
        }
        int updated = invoiceMapper.updateStatusById(id, ErpFinanceInvoiceStatusEnum.VOIDED.getStatus());
        if (updated == 0) {
            throw exception(INVOICE_STATUS_INVALID, invoice.getInvoiceNo());
        }
        // 红字作废：若该退款单已无其它有效红字，回滚其红冲标记
        if (Integer.valueOf(1).equals(invoice.getIsRed()) && invoice.getRefundId() != null
                && invoiceMapper.selectNormalRedListByRefundId(invoice.getRefundId()).isEmpty()) {
            saleRefundService.updateSaleRefundInvoiceRedFlag(invoice.getRefundId(), 0);
        }
        writebackBizInvoicePrice(invoice.getBizType(), invoice.getBizId());
    }

    @Override
    public ErpFinanceInvoiceDO getInvoice(Long id) {
        ErpFinanceInvoiceDO invoice = invoiceMapper.selectById(id);
        if (invoice == null) {
            throw exception(INVOICE_NOT_EXISTS);
        }
        return invoice;
    }

    @Override
    public PageResult<ErpFinanceInvoiceDO> getInvoicePage(ErpFinanceInvoicePageReqVO reqVO) {
        return invoiceMapper.selectPage(reqVO);
    }

    // ==================== 内部方法 ====================

    private void lockInvoiceSource(ErpFinanceInvoiceDO invoice) {
        if (invoice.getOrderId() != null) {
            if (ErpFinanceInvoiceBizTypeEnum.SALE_OUT.getType().equals(invoice.getBizType())) {
                saleOrderService.lockSaleOrderItems(List.of(invoice.getOrderId()));
            } else {
                purchaseOrderService.lockPurchaseOrderItems(List.of(invoice.getOrderId()));
            }
        }
        if (invoice.getBizId() != null) {
            if (ErpFinanceInvoiceBizTypeEnum.SALE_OUT.getType().equals(invoice.getBizType())) {
                saleOutMapper.selectByIdForUpdate(invoice.getBizId());
            } else {
                purchaseInMapper.selectByIdForUpdate(invoice.getBizId());
            }
        }
    }

    static void validateTotalAmount(BigDecimal withoutTax, BigDecimal tax, BigDecimal total) {
        // L164：请求侧金额必须非负；红字票由系统统一取负落库
        checkNonNegative(withoutTax, "不含税金额");
        checkNonNegative(tax, "税额");
        checkNonNegative(total, "价税合计");
        BigDecimal expect = withoutTax.add(tax).abs();
        if (total.abs().subtract(expect).abs().compareTo(TOLERANCE) > 0) {
            throw exception(INVOICE_AMOUNT_MISMATCH, total, withoutTax.add(tax));
        }
    }

    private static void checkNonNegative(BigDecimal value, String field) {
        if (value != null && value.signum() < 0) {
            throw exception(INVOICE_AMOUNT_NEGATIVE, field);
        }
    }

    private void validateTypeAndBiz(Integer invoiceType, Integer bizType) {
        boolean match = (ErpFinanceInvoiceTypeEnum.OUTPUT.getType().equals(invoiceType)
                && ErpFinanceInvoiceBizTypeEnum.SALE_OUT.getType().equals(bizType))
                || (ErpFinanceInvoiceTypeEnum.INPUT.getType().equals(invoiceType)
                && ErpFinanceInvoiceBizTypeEnum.PURCHASE_IN.getType().equals(bizType));
        if (!match) {
            throw exception(INVOICE_TYPE_BIZ_MISMATCH, invoiceType, bizType);
        }
    }

    /**
     * 校验业务单据并带出单据号、订单、往来单位；返回单据金额（价税合计）
     */
    private BigDecimal fillBizInfo(ErpFinanceInvoiceDO invoice, Long partyId, String partyName) {
        if (ErpFinanceInvoiceBizTypeEnum.SALE_OUT.getType().equals(invoice.getBizType())) {
            ErpSaleOutDO saleOut = saleOutMapper.selectById(invoice.getBizId());
            if (saleOut == null) {
                throw exception(INVOICE_BIZ_NOT_EXISTS, invoice.getBizId());
            }
            invoice.setBizNo(saleOut.getNo());
            invoice.setOrderId(saleOut.getOrderId());
            invoice.setOrderNo(saleOut.getOrderNo());
            invoice.setPartyId(partyId != null ? partyId : saleOut.getCustomerId());
            invoice.setPartyName(partyName);
            return nz(saleOut.getTotalPrice());
        }
        ErpPurchaseInDO purchaseIn = purchaseInMapper.selectById(invoice.getBizId());
        if (purchaseIn == null) {
            throw exception(INVOICE_BIZ_NOT_EXISTS, invoice.getBizId());
        }
        invoice.setBizNo(purchaseIn.getNo());
        invoice.setOrderId(purchaseIn.getOrderId());
        invoice.setOrderNo(purchaseIn.getOrderNo());
        invoice.setPartyId(partyId != null ? partyId : purchaseIn.getSupplierId());
        invoice.setPartyName(partyName);
        return nz(purchaseIn.getTotalPrice());
    }

    private BigDecimal sumRedAmount(Long originalInvoiceId) {
        List<ErpFinanceInvoiceDO> redList = invoiceMapper.selectNormalRedListByOriginalId(originalInvoiceId);
        return redList.stream().map(ErpFinanceInvoiceDO::getTotalAmount)
                .filter(java.util.Objects::nonNull)
                .map(BigDecimal::abs)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /**
     * 回写业务单据已开票金额：= 该单据全部正常状态发票价税合计之和（红字为负）
     */
    private void writebackBizInvoicePrice(Integer bizType, Long bizId) {
        if (bizId == null) {
            return;
        }
        BigDecimal invoicePrice = invoiceMapper.sumNormalTotalByBiz(bizType, bizId);
        if (ErpFinanceInvoiceBizTypeEnum.SALE_OUT.getType().equals(bizType)) {
            ErpSaleOutDO updateObj = new ErpSaleOutDO();
            updateObj.setId(bizId);
            updateObj.setInvoicePrice(invoicePrice);
            saleOutMapper.updateById(updateObj);
            return;
        }
        ErpPurchaseInDO updateObj = new ErpPurchaseInDO();
        updateObj.setId(bizId);
        updateObj.setInvoicePrice(invoicePrice);
        purchaseInMapper.updateById(updateObj);
    }

    private static BigDecimal nz(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }

}
