package cn.iocoder.yudao.module.erp.service.sale;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.refund.ErpSaleRefundPageReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.refund.ErpSaleRefundSaveReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleRefundDO;
import jakarta.validation.Valid;

/**
 * ERP 售后退款单 Service 接口
 *
 * @author 拓普定制
 */
public interface ErpSaleRefundService {

    /**
     * 创建售后退款单（待退款）
     *
     * 金额校验：退货退款按 MES 实收合格汇总计算应退上限；仅退款 ≤ 已收 − 已退
     *
     * @param createReqVO 创建信息
     * @return 编号
     */
    Long createSaleRefund(@Valid ErpSaleRefundSaveReqVO createReqVO);

    /**
     * 执行退款（也可用于失败可重试状态的重试）
     *
     * 状态条件更新抢占（0待退款/2失败可重试 → 1）防并发重复执行；成功后生成负数冲抵收款单并回填 receipt_id；
     * 任何执行失败会将退款单标记为失败可重试并抛出异常
     *
     * @param id 编号
     */
    void executeSaleRefund(Long id);

    /**
     * 取消退款单（仅待退款/失败可重试可取消，取消后释放退款额度）
     *
     * @param id 编号
     */
    void cancelSaleRefund(Long id);

    /**
     * 设置红冲标记（拓普定制：本期只置标记，不生成红字发票）
     *
     * @param id 编号
     * @param invoiceRedFlag 红冲标记：0无需红冲、1待红冲、2已红冲
     */
    void updateSaleRefundInvoiceRedFlag(Long id, Integer invoiceRedFlag);

    /**
     * 获得售后退款单
     *
     * @param id 编号
     * @return 售后退款单
     */
    ErpSaleRefundDO getSaleRefund(Long id);

    /**
     * 获得售后退款单分页
     *
     * @param pageReqVO 分页查询
     * @return 售后退款单分页
     */
    PageResult<ErpSaleRefundDO> getSaleRefundPage(ErpSaleRefundPageReqVO pageReqVO);

}
