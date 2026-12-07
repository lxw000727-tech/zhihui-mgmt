package cn.iocoder.yudao.module.erp.dal.mysql.finance;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.erp.controller.admin.finance.vo.invoice.ErpFinanceInvoicePageReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.finance.ErpFinanceInvoiceDO;
import cn.iocoder.yudao.module.erp.enums.finance.ErpFinanceInvoiceStatusEnum;
import org.apache.ibatis.annotations.Mapper;

import java.math.BigDecimal;
import java.util.List;

/**
 * ERP 财务发票 Mapper
 *
 * @author 智慧管理平台
 */
@Mapper
public interface ErpFinanceInvoiceMapper extends BaseMapperX<ErpFinanceInvoiceDO> {

    /**
     * 按编号锁定发票行（L163：红冲/作废互斥）
     */
    default ErpFinanceInvoiceDO selectByIdForUpdate(Long id) {
        return selectOne(new LambdaQueryWrapperX<ErpFinanceInvoiceDO>()
                .eq(ErpFinanceInvoiceDO::getId, id)
                .last("FOR UPDATE"));
    }

    default PageResult<ErpFinanceInvoiceDO> selectPage(ErpFinanceInvoicePageReqVO reqVO) {
        return selectPage(reqVO, new LambdaQueryWrapperX<ErpFinanceInvoiceDO>()
                .eqIfPresent(ErpFinanceInvoiceDO::getInvoiceType, reqVO.getInvoiceType())
                .likeIfPresent(ErpFinanceInvoiceDO::getInvoiceNo, reqVO.getInvoiceNo())
                .eqIfPresent(ErpFinanceInvoiceDO::getBizType, reqVO.getBizType())
                .eqIfPresent(ErpFinanceInvoiceDO::getBizId, reqVO.getBizId())
                .eqIfPresent(ErpFinanceInvoiceDO::getBizNo, reqVO.getBizNo())
                // 往来方：销项为客户、进项为供应商，统一存 party_id
                .eqIfPresent(ErpFinanceInvoiceDO::getPartyId, reqVO.getCounterpartyId())
                .eqIfPresent(ErpFinanceInvoiceDO::getIsRed, reqVO.getIsRed())
                .eqIfPresent(ErpFinanceInvoiceDO::getStatus, reqVO.getStatus())
                .betweenIfPresent(ErpFinanceInvoiceDO::getIssueDate, reqVO.getIssueDate())
                .orderByDesc(ErpFinanceInvoiceDO::getId));
    }

    default ErpFinanceInvoiceDO selectByInvoiceNo(String invoiceNo) {
        return selectOne(ErpFinanceInvoiceDO::getInvoiceNo, invoiceNo);
    }

    /**
     * 指定业务单据下的正常状态发票（用于累计已开票额与超开校验）
     */
    default List<ErpFinanceInvoiceDO> selectNormalListByBiz(Integer bizType, Long bizId) {
        return selectList(new LambdaQueryWrapperX<ErpFinanceInvoiceDO>()
                .eq(ErpFinanceInvoiceDO::getBizType, bizType)
                .eq(ErpFinanceInvoiceDO::getBizId, bizId)
                .eq(ErpFinanceInvoiceDO::getStatus, ErpFinanceInvoiceStatusEnum.NORMAL.getStatus()));
    }

    /**
     * 指定原蓝字发票下未作废的红字发票
     */
    default List<ErpFinanceInvoiceDO> selectNormalRedListByOriginalId(Long originalInvoiceId) {
        return selectList(new LambdaQueryWrapperX<ErpFinanceInvoiceDO>()
                .eq(ErpFinanceInvoiceDO::getOriginalInvoiceId, originalInvoiceId)
                .eq(ErpFinanceInvoiceDO::getStatus, ErpFinanceInvoiceStatusEnum.NORMAL.getStatus()));
    }

    /**
     * 指定退款单下未作废的红字发票（L163：红字作废时回滚红冲标记判断）
     */
    default List<ErpFinanceInvoiceDO> selectNormalRedListByRefundId(Long refundId) {
        return selectList(new LambdaQueryWrapperX<ErpFinanceInvoiceDO>()
                .eq(ErpFinanceInvoiceDO::getRefundId, refundId)
                .eq(ErpFinanceInvoiceDO::getIsRed, 1)
                .eq(ErpFinanceInvoiceDO::getStatus, ErpFinanceInvoiceStatusEnum.NORMAL.getStatus()));
    }

    default int updateStatusById(Long id, Integer status) {
        ErpFinanceInvoiceDO updateObj = new ErpFinanceInvoiceDO();
        updateObj.setStatus(status);
        return update(updateObj, new LambdaQueryWrapperX<ErpFinanceInvoiceDO>()
                .eq(ErpFinanceInvoiceDO::getId, id)
                .eq(ErpFinanceInvoiceDO::getStatus, ErpFinanceInvoiceStatusEnum.NORMAL.getStatus()));
    }

    /**
     * 汇总指定业务单据的正常发票金额（红字为负计入，本表 total_amount 已按正负号存储）
     */
    default BigDecimal sumNormalTotalByBiz(Integer bizType, Long bizId) {
        return selectNormalListByBiz(bizType, bizId).stream()
                .map(ErpFinanceInvoiceDO::getTotalAmount)
                .filter(java.util.Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

}
