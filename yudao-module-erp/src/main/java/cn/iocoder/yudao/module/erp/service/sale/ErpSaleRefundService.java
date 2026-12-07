package cn.iocoder.yudao.module.erp.service.sale;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.refund.ErpSaleRefundPageReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.refund.ErpSaleRefundSaveReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.returns.ErpSaleReturnRefundConfirmReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.returns.ErpSaleReturnRefundFinishPreviewRespVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleRefundDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleReturnItemDO;
import cn.iocoder.yudao.module.erp.service.sale.bo.ErpSaleRefundCapSummaryBO;
import jakarta.validation.Valid;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * ERP 售后退款单 Service 接口
 *
 * @author 智慧管理平台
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
     * 设置红冲标记（平台定制：本期只置标记，不生成红字发票）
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

    // ==================== 平台定制 L75：退款收口（保留累计口径 + 人工确认完成） ====================

    /**
     * 退款收口预览：已退款 / 应退上限（与退款单校验同口径）/ 剩余应退 / 能否人工确认及阻塞原因
     *
     * @param id 退货单编号
     * @return 预览
     */
    ErpSaleReturnRefundFinishPreviewRespVO getSaleRefundFinishPreview(Long id);

    /**
     * 人工确认退款完成：置 refund_finished=1 并留痕（操作人 / 时间 / 备注）
     *
     * 校验：退货单存在且已审核、goods_finished=1、不存在状态 0/2 的退款单、refundPrice > 0；
     * refund_finished 已为 1 时幂等返回成功、不重复留痕。不改累计达上限的自动置位逻辑。
     *
     * @param reqVO 退货单编号 + 可选备注
     */
    void confirmSaleRefundFinished(@Valid ErpSaleReturnRefundConfirmReqVO reqVO);

    // ==================== 平台定制 L119：列表页 cap 口径字段 ====================

    /**
     * 批量取退货单的退款额度汇总（已退款 / 应退上限 / 剩余应退），口径与退款收口预览完全一致
     *
     * 数据按当前页批量加载，查询次数与页内行数无关（禁止逐行查 MES）；
     * 计算失败的退货单不出现在结果中，调用方应让三字段留空，不得以 0 冒充
     *
     * @param ids 退货单编号集合
     * @return key 退货单编号，value 额度汇总
     */
    Map<Long, ErpSaleRefundCapSummaryBO> getSaleRefundCapSummaryMap(Collection<Long> ids);

    /**
     * 批量取退货单的退款额度汇总（复用调用方已加载的退货行，避免同一请求内重复查一次退货行表）
     *
     * @param ids              退货单编号集合
     * @param saleReturnItemMap 已加载的退货行（key 退货单编号）；为 null 时内部自行加载
     * @return key 退货单编号，value 额度汇总
     */
    Map<Long, ErpSaleRefundCapSummaryBO> getSaleRefundCapSummaryMap(Collection<Long> ids,
                                                                  Map<Long, List<ErpSaleReturnItemDO>> saleReturnItemMap);

}
