package cn.iocoder.yudao.module.erp.service.finance;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.erp.controller.admin.finance.vo.invoice.ErpFinanceInvoicePageReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.finance.vo.invoice.ErpFinanceInvoiceRedReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.finance.vo.invoice.ErpFinanceInvoiceSaveReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.finance.ErpFinanceInvoiceDO;

/**
 * ERP 财务发票 Service 接口
 *
 * 口径（平台）：
 * 1. 销项票关联销售出库、进项票关联采购入库；累计开票额（含本张）不得超过单据金额
 * 2. 红字票必须关联原蓝字票 + 一张退款成功的退款单，红冲额不得超过原票可红冲余额
 * 3. 回写：业务单据 invoice_price = 该单据全部正常状态发票价税合计之和（红字按负计入）
 *
 * @author 智慧管理平台
 */
public interface ErpFinanceInvoiceService {

    /**
     * 登记蓝字发票
     *
     * @param reqVO 登记参数
     * @return 发票编号
     */
    Long createBlueInvoice(ErpFinanceInvoiceSaveReqVO reqVO);

    /**
     * 登记红字发票
     *
     * @param reqVO 登记参数
     * @return 发票编号
     */
    Long createRedInvoice(ErpFinanceInvoiceRedReqVO reqVO);

    /**
     * 作废发票（标记不物理删除，作废后重算业务单据已开票金额）
     *
     * @param id 发票编号
     */
    void voidInvoice(Long id);

    ErpFinanceInvoiceDO getInvoice(Long id);

    PageResult<ErpFinanceInvoiceDO> getInvoicePage(ErpFinanceInvoicePageReqVO reqVO);

}
