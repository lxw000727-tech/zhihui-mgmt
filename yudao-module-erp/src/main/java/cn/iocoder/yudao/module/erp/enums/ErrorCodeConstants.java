package cn.iocoder.yudao.module.erp.enums;

import cn.iocoder.yudao.framework.common.exception.ErrorCode;

/**
 * ERP 错误码枚举类
 * <p>
 * erp 系统，使用 1-030-000-000 段
 */
public interface ErrorCodeConstants {

    // ========== ERP 供应商（1-030-100-000） ==========
    ErrorCode SUPPLIER_NOT_EXISTS = new ErrorCode(1_030_100_000, "供应商不存在");
    ErrorCode SUPPLIER_NOT_ENABLE = new ErrorCode(1_030_100_000, "供应商({})未启用");

    // ========== ERP 采购订单（1-030-101-000） ==========
    ErrorCode PURCHASE_ORDER_NOT_EXISTS = new ErrorCode(1_030_101_000, "采购订单不存在");
    ErrorCode PURCHASE_ORDER_DELETE_FAIL_APPROVE = new ErrorCode(1_030_101_001, "采购订单({})已审核，无法删除");
    ErrorCode PURCHASE_ORDER_PROCESS_FAIL = new ErrorCode(1_030_101_002, "反审核失败，只有已审核的采购订单才能反审核");
    ErrorCode PURCHASE_ORDER_APPROVE_FAIL = new ErrorCode(1_030_101_003, "审核失败，只有未审核的采购订单才能审核");
    ErrorCode PURCHASE_ORDER_NO_EXISTS = new ErrorCode(1_030_101_004, "生成采购单号失败，请重新提交");
    ErrorCode PURCHASE_ORDER_UPDATE_FAIL_APPROVE = new ErrorCode(1_030_101_005, "采购订单({})已审核，无法修改");
    ErrorCode PURCHASE_ORDER_NOT_APPROVE = new ErrorCode(1_030_101_006, "采购订单未审核，无法操作");
    ErrorCode PURCHASE_ORDER_ITEM_IN_FAIL_PRODUCT_EXCEED = new ErrorCode(1_030_101_007, "采购订单项({})超过最大允许入库数量({})");
    ErrorCode PURCHASE_ORDER_PROCESS_FAIL_EXISTS_IN = new ErrorCode(1_030_101_008, "反审核失败，已存在对应的采购入库单");
ErrorCode PURCHASE_ORDER_ITEM_RETURN_FAIL_IN_EXCEED = new ErrorCode(1_030_101_009, "采购订单项({})超过最大允许退货数量({})");
    ErrorCode PURCHASE_ORDER_PROCESS_FAIL_EXISTS_RETURN = new ErrorCode(1_030_101_010, "反审核失败，已存在对应的采购退货单");
    // L161：采购入库显式超量拦截（上限=订购量，已入=全部入库单累计，本次=相对已审核增量）
    ErrorCode PURCHASE_ORDER_ITEM_IN_EXCEED = new ErrorCode(1_030_101_012, "采购订单项({})入库超限：上限({})，已入({})，本次({})，剩余({})");
    // L150：退货超退显式拦截（上限、已退合计、本次变动、可退剩余）
    ErrorCode PURCHASE_ORDER_ITEM_RETURN_EXCEED = new ErrorCode(1_030_101_011, "采购订单项({})退货超限：此前已退({})，本次({})，上限({})，可退剩余({})");
    // L164：单据金额字段非负（负数会反向放大优惠/税额，造成资金口径失真）
    ErrorCode PURCHASE_ORDER_AMOUNT_NEGATIVE = new ErrorCode(1_030_101_013, "采购订单金额字段({})不能为负数");

    // ========== ERP 采购入库（1-030-102-000） ==========
    ErrorCode PURCHASE_IN_NOT_EXISTS = new ErrorCode(1_030_102_000, "采购入库单不存在");
    ErrorCode PURCHASE_IN_DELETE_FAIL_APPROVE = new ErrorCode(1_030_102_001, "采购入库单({})已审核，无法删除");
    ErrorCode PURCHASE_IN_PROCESS_FAIL = new ErrorCode(1_030_102_002, "反审核失败，只有已审核的入库单才能反审核");
    ErrorCode PURCHASE_IN_APPROVE_FAIL = new ErrorCode(1_030_102_003, "审核失败，只有未审核的入库单才能审核");
    ErrorCode PURCHASE_IN_NO_EXISTS = new ErrorCode(1_030_102_004, "生成入库单失败，请重新提交");
    ErrorCode PURCHASE_IN_UPDATE_FAIL_APPROVE = new ErrorCode(1_030_102_005, "采购入库单({})已审核，无法修改");
    ErrorCode PURCHASE_IN_NOT_APPROVE = new ErrorCode(1_030_102_006, "采购入库单未审核，无法操作");
    ErrorCode PURCHASE_IN_FAIL_PAYMENT_PRICE_EXCEED = new ErrorCode(1_030_102_007, "付款金额({})超过采购入库单总金额({})");
    ErrorCode PURCHASE_IN_PROCESS_FAIL_EXISTS_PAYMENT = new ErrorCode(1_030_102_008, "反审核失败，已存在对应的付款单");
    // L160：采购入库明细的订单行归属/产品一致性
    ErrorCode PURCHASE_IN_ORDER_ITEM_INVALID = new ErrorCode(1_030_102_009, "采购入库单明细订单行({})不属于订单({})或产品不一致");

    // ========== ERP 采购退货（1-030-103-000） ==========
    ErrorCode PURCHASE_RETURN_NOT_EXISTS = new ErrorCode(1_030_103_000, "采购退货单不存在");
    ErrorCode PURCHASE_RETURN_DELETE_FAIL_APPROVE = new ErrorCode(1_030_103_001, "采购退货单({})已审核，无法删除");
    ErrorCode PURCHASE_RETURN_PROCESS_FAIL = new ErrorCode(1_030_103_002, "反审核失败，只有已审核的退货单才能反审核");
    ErrorCode PURCHASE_RETURN_APPROVE_FAIL = new ErrorCode(1_030_103_003, "审核失败，只有未审核的退货单才能审核");
    ErrorCode PURCHASE_RETURN_NO_EXISTS = new ErrorCode(1_030_103_004, "生成退货单失败，请重新提交");
    ErrorCode PURCHASE_RETURN_UPDATE_FAIL_APPROVE = new ErrorCode(1_030_103_005, "采购退货单({})已审核，无法修改");
    ErrorCode PURCHASE_RETURN_NOT_APPROVE = new ErrorCode(1_030_103_006, "采购退货单未审核，无法操作");
    ErrorCode PURCHASE_RETURN_FAIL_REFUND_PRICE_EXCEED = new ErrorCode(1_030_103_007, "退款金额({})超过采购退货单总金额({})");
    ErrorCode PURCHASE_RETURN_PROCESS_FAIL_EXISTS_REFUND = new ErrorCode(1_030_103_008, "反审核失败，已存在对应的退款单");
    ErrorCode PURCHASE_RETURN_ORDER_ITEM_INVALID = new ErrorCode(1_030_103_009, "采购退货单明细订单行({})不属于订单({})或产品不一致");

    // ========== ERP 客户（1-030-200-000）==========
    ErrorCode CUSTOMER_NOT_EXISTS = new ErrorCode(1_020_200_000, "客户不存在");
    ErrorCode CUSTOMER_NOT_ENABLE = new ErrorCode(1_020_200_001, "客户({})未启用");

    // ========== ERP 销售订单（1-030-201-000） ==========
    ErrorCode SALE_ORDER_NOT_EXISTS = new ErrorCode(1_020_201_000, "销售订单不存在");
    ErrorCode SALE_ORDER_DELETE_FAIL_APPROVE = new ErrorCode(1_020_201_001, "销售订单({})已审核，无法删除");
    ErrorCode SALE_ORDER_PROCESS_FAIL = new ErrorCode(1_020_201_002, "反审核失败，只有已审核的销售订单才能反审核");
    ErrorCode SALE_ORDER_APPROVE_FAIL = new ErrorCode(1_020_201_003, "审核失败，只有未审核的销售订单才能审核");
    ErrorCode SALE_ORDER_NO_EXISTS = new ErrorCode(1_020_201_004, "生成销售单号失败，请重新提交");
    ErrorCode SALE_ORDER_UPDATE_FAIL_APPROVE = new ErrorCode(1_020_201_005, "销售订单({})已审核，无法修改");
    ErrorCode SALE_ORDER_NOT_APPROVE = new ErrorCode(1_020_201_006, "销售订单未审核，无法操作");
    ErrorCode SALE_ORDER_ITEM_OUT_FAIL_PRODUCT_EXCEED = new ErrorCode(1_020_201_007, "销售订单项({})超过最大允许出库数量({})");
    ErrorCode SALE_ORDER_PROCESS_FAIL_EXISTS_OUT = new ErrorCode(1_020_201_008, "反审核失败，已存在对应的销售出库单");
    ErrorCode SALE_ORDER_ITEM_RETURN_FAIL_OUT_EXCEED = new ErrorCode(1_020_201_009, "销售订单项({})超过最大允许退货数量({})");
    ErrorCode SALE_ORDER_PROCESS_FAIL_EXISTS_RETURN = new ErrorCode(1_020_201_010, "反审核失败，已存在对应的销售退货单");
    ErrorCode SALE_ORDER_CLOSED_NOT_ALLOW = new ErrorCode(1_020_201_011, "销售订单({})已关闭，无法操作，请先开启订单");
    ErrorCode SALE_ORDER_CLOSED_FAIL_NOT_APPROVE = new ErrorCode(1_020_201_012, "只有已审核的订单才能关闭");
    // L151：退货超退显式拦截（上限、已退合计、本次变动、可退剩余）
    ErrorCode SALE_ORDER_ITEM_RETURN_EXCEED = new ErrorCode(1_020_201_013, "销售订单项({})退货超限：此前已退({})，本次({})，上限({})，可退剩余({})");
    // L161：销售出库显式超量拦截（上限=订单数量，已出=全部出库单累计）
    ErrorCode SALE_ORDER_ITEM_OUT_EXCEED = new ErrorCode(1_020_201_014, "销售订单项({})出库超限：上限({})，已出({})，本次({})，剩余({})");
    // L164：单据金额字段非负（负数会反向放大优惠/税额，造成资金口径失真）
    ErrorCode SALE_ORDER_AMOUNT_NEGATIVE = new ErrorCode(1_020_201_015, "销售订单金额字段({})不能为负数");
    ErrorCode SALE_OUT_COUNT_POSITIVE = new ErrorCode(1_020_202_010, "销售出库单明细({})数量必须大于 0");
    ErrorCode SALE_RETURN_COUNT_POSITIVE = new ErrorCode(1_020_203_010, "销售退货单明细({})数量必须大于 0");
    ErrorCode SALE_ORDER_COUNT_POSITIVE = new ErrorCode(1_020_201_013, "销售订单明细({})数量必须大于 0");
    ErrorCode SALE_ORDER_TOTAL_PRICE_MISMATCH = new ErrorCode(1_020_201_014, "销售订单表头总金额({})与明细合计({})不一致");
    ErrorCode PURCHASE_ORDER_COUNT_POSITIVE = new ErrorCode(1_020_101_010, "采购订单明细({})数量必须大于 0");
    ErrorCode PURCHASE_ORDER_IN_COUNT_UNDERFLOW = new ErrorCode(1_020_101_011, "采购订单({})已入库数量不足，无法冲减 {}");
    ErrorCode PURCHASE_ORDER_IN_COUNT_UPDATE_FAIL = new ErrorCode(1_020_101_012, "采购订单({})在途数量更新失败，请刷新后重试");
    ErrorCode PURCHASE_IN_COUNT_POSITIVE = new ErrorCode(1_030_401_006, "采购入库单明细({})数量必须大于 0");
    ErrorCode PURCHASE_RETURN_COUNT_POSITIVE = new ErrorCode(1_030_401_007, "采购退货单明细({})数量必须大于 0");
    ErrorCode STOCK_IN_ITEM_COUNT_POSITIVE = new ErrorCode(1_030_401_008, "其它入库单明细({})数量必须大于 0");
    ErrorCode STOCK_OUT_ITEM_COUNT_POSITIVE = new ErrorCode(1_030_402_010, "其它出库单明细({})数量必须大于 0");
    ErrorCode STOCK_MOVE_COUNT_POSITIVE = new ErrorCode(1_030_403_010, "库存调拨明细({})数量必须大于 0");

    // ========== ERP 销售出库（1-030-202-000） ==========
    ErrorCode SALE_OUT_NOT_EXISTS = new ErrorCode(1_020_202_000, "销售出库单不存在");
    ErrorCode SALE_OUT_DELETE_FAIL_APPROVE = new ErrorCode(1_020_202_001, "销售出库单({})已审核，无法删除");
    ErrorCode SALE_OUT_PROCESS_FAIL = new ErrorCode(1_020_202_002, "反审核失败，只有已审核的出库单才能反审核");
    ErrorCode SALE_OUT_APPROVE_FAIL = new ErrorCode(1_020_202_003, "审核失败，只有未审核的出库单才能审核");
    ErrorCode SALE_OUT_NO_EXISTS = new ErrorCode(1_020_202_004, "生成出库单失败，请重新提交");
    ErrorCode SALE_OUT_UPDATE_FAIL_APPROVE = new ErrorCode(1_020_202_005, "销售出库单({})已审核，无法修改");
    ErrorCode SALE_OUT_NOT_APPROVE = new ErrorCode(1_020_202_006, "销售出库单未审核，无法操作");
    ErrorCode SALE_OUT_FAIL_RECEIPT_PRICE_EXCEED = new ErrorCode(1_020_202_007, "收款金额({})超过销售出库单总金额({})");
    ErrorCode SALE_OUT_PROCESS_FAIL_EXISTS_RECEIPT = new ErrorCode(1_020_202_008, "反审核失败，已存在对应的收款单");
    ErrorCode SALE_OUT_PROCESS_FAIL_EXISTS_SHIPMENT = new ErrorCode(1_020_202_009, "反审核失败，出库单({})存在未取消的发运单，请先取消发运单");
    // L160：销售出库明细的订单行归属/产品一致性
    ErrorCode SALE_OUT_ORDER_ITEM_INVALID = new ErrorCode(1_020_202_011, "销售出库单明细订单行({})不属于订单({})或产品不一致");

    // ========== ERP 销售发运单 1-020-205-000（拓普定制，规格书第⑨项） ==========
    ErrorCode SALE_SHIPMENT_NOT_EXISTS = new ErrorCode(1_020_205_000, "发运单不存在");
    ErrorCode SALE_SHIPMENT_NO_EXISTS = new ErrorCode(1_020_205_001, "生成发运单号失败，请重新提交");
    ErrorCode SALE_SHIPMENT_OUT_NOT_APPROVE = new ErrorCode(1_020_205_002, "出库单({})未审核，不能创建发运单");
    ErrorCode SALE_SHIPMENT_OUT_NOT_EXISTS = new ErrorCode(1_020_205_003, "出库单不存在，不能创建发运单");
    ErrorCode SALE_SHIPMENT_EXCEED_OUT_COUNT = new ErrorCode(1_020_205_004, "发运数量超过出库单行可发运数量：出库行[{}] 产品[{}] 出库{} 未取消已建{} 本次申请{}");
    ErrorCode SALE_SHIPMENT_DELIVERY_INFO_INVALID = new ErrorCode(1_020_205_005, "{}");
    ErrorCode SALE_SHIPMENT_STATUS_INVALID = new ErrorCode(1_020_205_006, "发运单({})当前状态不允许该操作");
    ErrorCode SALE_SHIPMENT_SIGN_EXCEED_COUNT = new ErrorCode(1_020_205_007, "签收登记数量超过发运数量：产品[{}] 发运{} 已登记(签收{}+拒收{}) 本次新增(签收{}+拒收{})");
    ErrorCode SALE_SHIPMENT_SIGN_NOT_FULL = new ErrorCode(1_020_205_008, "存在数量未登记完整的发运行（signed+rejected 必须=count），差额强制归类为拒收/少货");
    ErrorCode SALE_SHIPMENT_SIGN_REASON_REQUIRED = new ErrorCode(1_020_205_009, "发运行({})存在拒收/少货数量，必须在备注写明原因");
    ErrorCode SALE_SHIPMENT_ITEM_NOT_MATCH = new ErrorCode(1_020_205_010, "发运行({})不属于当前发运单");
    ErrorCode SALE_SHIPMENT_NODE_NOT_FORWARD = new ErrorCode(1_020_205_011, "节点只许前进不许回退：当前节点({})，登记节点({})");
    ErrorCode SALE_SHIPMENT_NODE_TIME_INVALID = new ErrorCode(1_020_205_012, "节点时间不得晚于当前时间或早于上一节点({})");
    ErrorCode SALE_SHIPMENT_NODE_CANCELED = new ErrorCode(1_020_205_013, "发运单({})已取消，禁止登记节点");
    ErrorCode SALE_SHIPMENT_NODE_SIGN_ITEMS_REQUIRED = new ErrorCode(1_020_205_014, "签收类节点(4/5/6)必须携带签收明细并联动签收逻辑");
    ErrorCode SALE_SHIPMENT_RETURN_NO_NOT_ALLOWED = new ErrorCode(1_020_205_015, "只有拒收(sign_result=3)的发运单才能回填退货单号");
    ErrorCode SALE_SHIPMENT_VMI_WAREHOUSE_REQUIRED = new ErrorCode(1_020_205_016, "配送方式3(送中转仓VMI)必须填写中转仓");
    ErrorCode SALE_SHIPMENT_ITEMS_EMPTY = new ErrorCode(1_020_205_017, "发运明细不能为空");
    ErrorCode SALE_SHIPMENT_ITEM_COUNT_INVALID = new ErrorCode(1_020_205_018, "出库行({})的发运数量必须大于 0，且最多两位小数");
    ErrorCode SALE_SHIPMENT_SIGN_COUNT_INVALID = new ErrorCode(1_020_205_019, "发运行({})的签收和拒收增量必须非负，且最多两位小数");
    ErrorCode SALE_SHIPMENT_SIGN_DELTA_EMPTY = new ErrorCode(1_020_205_020, "签收登记失败：未点完成时，签收/拒收增量不能全部为 0");

    // ========== ERP 销售退货（1-030-203-000） ==========
    ErrorCode SALE_RETURN_NOT_EXISTS = new ErrorCode(1_020_203_000, "销售退货单不存在");
    ErrorCode SALE_RETURN_DELETE_FAIL_APPROVE = new ErrorCode(1_020_203_001, "销售退货单({})已审核，无法删除");
    ErrorCode SALE_RETURN_PROCESS_FAIL = new ErrorCode(1_020_203_002, "反审核失败，只有已审核的退货单才能反审核");
    ErrorCode SALE_RETURN_APPROVE_FAIL = new ErrorCode(1_020_203_003, "审核失败，只有未审核的退货单才能审核");
    ErrorCode SALE_RETURN_NO_EXISTS = new ErrorCode(1_020_203_004, "生成退货单失败，请重新提交");
    ErrorCode SALE_RETURN_UPDATE_FAIL_APPROVE = new ErrorCode(1_020_203_005, "销售退货单({})已审核，无法修改");
    ErrorCode SALE_RETURN_NOT_APPROVE = new ErrorCode(1_020_203_006, "销售退货单未审核，无法操作");
    ErrorCode SALE_RETURN_FAIL_REFUND_PRICE_EXCEED = new ErrorCode(1_020_203_007, "退款金额({})超过销售退货单总金额({})");
    ErrorCode SALE_RETURN_PROCESS_FAIL_EXISTS_REFUND = new ErrorCode(1_020_203_008, "反审核失败，已存在对应的退款单");
    ErrorCode SALE_RETURN_CLOSED_NOT_ALLOW = new ErrorCode(1_020_203_009, "售后({})已关闭，无法操作，请先开启");
    ErrorCode SALE_RETURN_CLOSED_FAIL_NOT_APPROVE = new ErrorCode(1_020_203_011, "只有已审核的退货单才能关闭售后");
    ErrorCode SALE_RETURN_CLOSE_FAIL_UNFINISHED = new ErrorCode(1_020_203_012, "售后({})存在未完成环节：{}，不能关闭");
    ErrorCode SALE_RETURN_AFTER_SALE_TYPE_INVALID = new ErrorCode(1_020_203_013, "售后类型不合法：{}");
    // L75 退款收口（人工确认退款完成）
    ErrorCode SALE_RETURN_REFUND_CONFIRM_NOT_APPROVE = new ErrorCode(1_020_203_014, "售后({})未审核，不能确认退款完成");
    ErrorCode SALE_RETURN_REFUND_CONFIRM_GOODS_UNFINISHED = new ErrorCode(1_020_203_015, "售后({})货物环节未完成，不能确认退款完成");
    ErrorCode SALE_RETURN_REFUND_CONFIRM_PENDING_REFUND_EXISTS = new ErrorCode(1_020_203_016, "售后({})存在待退款或失败可重试的退款单，不能确认退款完成");
    ErrorCode SALE_RETURN_REFUND_CONFIRM_NO_REFUND = new ErrorCode(1_020_203_017, "售后({})已退款金额为 0，不能确认退款完成");
    ErrorCode SALE_RETURN_TOTAL_PRICE_MISMATCH = new ErrorCode(1_020_203_018, "销售退货单表头总金额({})与明细合计({})不一致");
    ErrorCode SALE_RETURN_ORDER_ITEM_INVALID = new ErrorCode(1_020_203_019, "销售退货单明细订单行({})不属于订单({})或产品不一致");

    // ========== ERP 售后退款单 1-020-204-000 ==========
    ErrorCode SALE_REFUND_NOT_EXISTS = new ErrorCode(1_020_204_000, "售后退款单不存在");
    ErrorCode SALE_REFUND_NO_EXISTS = new ErrorCode(1_020_204_001, "生成退款单号失败，请重新提交");
    ErrorCode SALE_REFUND_EXCEED_CAP = new ErrorCode(1_020_204_002, "退款金额({})超过应退上限({})，已占用额度({})");
    ErrorCode SALE_REFUND_ALREADY_SUCCESS = new ErrorCode(1_020_204_003, "退款单({})已执行成功，请勿重复执行");
    ErrorCode SALE_REFUND_ALREADY_CANCELED = new ErrorCode(1_020_204_004, "退款单({})已取消");
    ErrorCode SALE_REFUND_EXECUTE_STATUS_FAIL = new ErrorCode(1_020_204_005, "退款单({})当前状态不允许执行退款");
    ErrorCode SALE_REFUND_EXECUTE_FAIL = new ErrorCode(1_020_204_006, "执行退款失败：{}，退款单已标记为失败可重试");
    ErrorCode SALE_REFUND_INVOICE_FLAG_INVALID = new ErrorCode(1_020_204_007, "红冲标记不合法：{}，仅允许 0/1/2");
    ErrorCode SALE_REFUND_NOT_SUCCESS = new ErrorCode(1_020_204_008, "只有退款成功的退款单才能设置红冲标记");
    ErrorCode SALE_REFUND_RETURN_CLOSED = new ErrorCode(1_020_204_009, "售后({})已关闭，不能再发起退款");
    // L75：退款环节已收口（累计达上限自动置位或人工确认）后不再允许新建退款单
    ErrorCode SALE_REFUND_RETURN_FINISHED = new ErrorCode(1_020_204_010, "售后({})退款已收口（累计退款已达应退上限或已人工确认完成），不能再新建退款单");
    // L144：执行退款前结算账户缺失/无效，阻断抢占与额度占用
    ErrorCode SALE_REFUND_ACCOUNT_INVALID = new ErrorCode(1_020_204_011, "退款单({})结算账户缺失或无效，请先在退款单上指定有效结算账户");
    ErrorCode SALE_REFUND_TYPE_INVALID = new ErrorCode(1_020_204_012, "退款类型({})不合法，仅支持 1 退货退款 / 2 独立退款");
    ErrorCode SALE_REFUND_RETURN_REQUIRED = new ErrorCode(1_020_204_013, "退货退款必须指定销售退货单（returnId）");
    ErrorCode SALE_REFUND_STANDALONE_RETURN_FORBIDDEN = new ErrorCode(1_020_204_014, "独立退款不能指定销售退货单（returnId）");
    ErrorCode SALE_REFUND_ORDER_REQUIRED = new ErrorCode(1_020_204_015, "独立退款必须指定销售订单（orderId）");
    ErrorCode SALE_REFUND_REASON_REQUIRED = new ErrorCode(1_020_204_016, "独立退款必须填写退款原因");
    ErrorCode SALE_REFUND_NO_SALE_OUT = new ErrorCode(1_020_204_017, "订单({})没有销售出库单，无法通过现有资金通道执行独立退款");

    // ========== ERP 仓库 1-030-400-000 ==========
    ErrorCode WAREHOUSE_NOT_EXISTS = new ErrorCode(1_030_400_000, "仓库不存在");
    ErrorCode WAREHOUSE_NOT_ENABLE = new ErrorCode(1_030_400_001, "仓库({})未启用");

    // ========== ERP 其它入库单 1-030-401-000 ==========
    ErrorCode STOCK_IN_NOT_EXISTS = new ErrorCode(1_030_401_000, "其它入库单不存在");
    ErrorCode STOCK_IN_DELETE_FAIL_APPROVE = new ErrorCode(1_030_401_001, "其它入库单({})已审核，无法删除");
    ErrorCode STOCK_IN_PROCESS_FAIL = new ErrorCode(1_030_401_002, "反审核失败，只有已审核的入库单才能反审核");
    ErrorCode STOCK_IN_APPROVE_FAIL = new ErrorCode(1_030_401_003, "审核失败，只有未审核的入库单才能审核");
    ErrorCode STOCK_IN_NO_EXISTS = new ErrorCode(1_030_401_004, "生成入库单失败，请重新提交");
    ErrorCode STOCK_IN_UPDATE_FAIL_APPROVE = new ErrorCode(1_030_401_005, "其它入库单({})已审核，无法修改");

    // ========== ERP 其它出库单 1-030-402-000 ==========
    ErrorCode STOCK_OUT_NOT_EXISTS = new ErrorCode(1_030_402_000, "其它出库单不存在");
    ErrorCode STOCK_OUT_DELETE_FAIL_APPROVE = new ErrorCode(1_030_402_001, "其它出库单({})已审核，无法删除");
    ErrorCode STOCK_OUT_PROCESS_FAIL = new ErrorCode(1_030_402_002, "反审核失败，只有已审核的出库单才能反审核");
    ErrorCode STOCK_OUT_APPROVE_FAIL = new ErrorCode(1_030_402_003, "审核失败，只有未审核的出库单才能审核");
    ErrorCode STOCK_OUT_NO_EXISTS = new ErrorCode(1_030_402_004, "生成出库单失败，请重新提交");
    ErrorCode STOCK_OUT_UPDATE_FAIL_APPROVE = new ErrorCode(1_030_402_005, "其它出库单({})已审核，无法修改");

    // ========== ERP 库存调拨单 1-030-403-000 ==========
    ErrorCode STOCK_MOVE_NOT_EXISTS = new ErrorCode(1_030_402_000, "库存调拨单不存在");
    ErrorCode STOCK_MOVE_DELETE_FAIL_APPROVE = new ErrorCode(1_030_402_001, "库存调拨单({})已审核，无法删除");
    ErrorCode STOCK_MOVE_PROCESS_FAIL = new ErrorCode(1_030_402_002, "反审核失败，只有已审核的调拨单才能反审核");
    ErrorCode STOCK_MOVE_APPROVE_FAIL = new ErrorCode(1_030_402_003, "审核失败，只有未审核的调拨单才能审核");
    ErrorCode STOCK_MOVE_NO_EXISTS = new ErrorCode(1_030_402_004, "生成调拨号失败，请重新提交");
    ErrorCode STOCK_MOVE_UPDATE_FAIL_APPROVE = new ErrorCode(1_030_402_005, "库存调拨单({})已审核，无法修改");

    // ========== ERP 库存盘点单 1-030-403-000 ==========
    ErrorCode STOCK_CHECK_NOT_EXISTS = new ErrorCode(1_030_403_000, "库存盘点单不存在");
    ErrorCode STOCK_CHECK_DELETE_FAIL_APPROVE = new ErrorCode(1_030_403_001, "库存盘点单({})已审核，无法删除");
    ErrorCode STOCK_CHECK_PROCESS_FAIL = new ErrorCode(1_030_403_002, "反审核失败，只有已审核的盘点单才能反审核");
    ErrorCode STOCK_CHECK_APPROVE_FAIL = new ErrorCode(1_030_403_003, "审核失败，只有未审核的盘点单才能审核");
    ErrorCode STOCK_CHECK_NO_EXISTS = new ErrorCode(1_030_403_004, "生成盘点号失败，请重新提交");
    ErrorCode STOCK_CHECK_UPDATE_FAIL_APPROVE = new ErrorCode(1_030_403_005, "库存盘点单({})已审核，无法修改");

    // ========== ERP 产品库存 1-030-404-000 ==========
    ErrorCode STOCK_COUNT_NEGATIVE = new ErrorCode(1_030_404_000, "操作失败，产品({})所在仓库({})的库存：{}，小于变更数量：{}");
    ErrorCode STOCK_COUNT_NEGATIVE2 = new ErrorCode(1_030_404_001, "操作失败，产品({})所在仓库({})的库存不足");
    ErrorCode STOCK_RESERVED_INSUFFICIENT = new ErrorCode(1_030_404_002, "操作失败，产品({})所在仓库({})可用库存不足：账面 {}，已预占 {}，本次需 {}");

    // ========== ERP 产品 1-030-500-000 ==========
    ErrorCode PRODUCT_NOT_EXISTS = new ErrorCode(1_030_500_000, "产品不存在");
    ErrorCode PRODUCT_NOT_ENABLE = new ErrorCode(1_030_500_001, "产品({})未启用");
    ErrorCode PRODUCT_DELETE_FAIL_PURCHASE_ORDER_EXISTS = new ErrorCode(1_030_500_002, "产品已被采购订单引用，无法删除");
    ErrorCode PRODUCT_DELETE_FAIL_PURCHASE_IN_EXISTS = new ErrorCode(1_030_500_003, "产品已被采购入库单引用，无法删除");
    ErrorCode PRODUCT_DELETE_FAIL_PURCHASE_RETURN_EXISTS = new ErrorCode(1_030_500_004, "产品已被采购退货单引用，无法删除");
    ErrorCode PRODUCT_DELETE_FAIL_SALE_ORDER_EXISTS = new ErrorCode(1_030_500_005, "产品已被销售订单引用，无法删除");
    ErrorCode PRODUCT_DELETE_FAIL_SALE_OUT_EXISTS = new ErrorCode(1_030_500_006, "产品已被销售出库单引用，无法删除");
    ErrorCode PRODUCT_DELETE_FAIL_SALE_RETURN_EXISTS = new ErrorCode(1_030_500_007, "产品已被销售退货单引用，无法删除");

    // ========== ERP 产品分类 1-030-501-000 ==========
    ErrorCode PRODUCT_CATEGORY_NOT_EXISTS = new ErrorCode(1_030_501_000, "产品分类不存在");
    ErrorCode PRODUCT_CATEGORY_EXITS_CHILDREN = new ErrorCode(1_030_501_001, "存在存在子产品分类，无法删除");
    ErrorCode PRODUCT_CATEGORY_PARENT_NOT_EXITS = new ErrorCode(1_030_501_002,"父级产品分类不存在");
    ErrorCode PRODUCT_CATEGORY_PARENT_ERROR = new ErrorCode(1_030_501_003, "不能设置自己为父产品分类");
    ErrorCode PRODUCT_CATEGORY_NAME_DUPLICATE = new ErrorCode(1_030_501_004, "已经存在该分类名称的产品分类");
    ErrorCode PRODUCT_CATEGORY_PARENT_IS_CHILD = new ErrorCode(1_030_501_005, "不能设置自己的子分类为父分类");
    ErrorCode PRODUCT_CATEGORY_EXITS_PRODUCT = new ErrorCode(1_030_502_002, "存在产品使用该分类，无法删除");

    // ========== ERP 产品单位 1-030-502-000 ==========
    ErrorCode PRODUCT_UNIT_NOT_EXISTS = new ErrorCode(1_030_502_000, "产品单位不存在");
    ErrorCode PRODUCT_UNIT_NAME_DUPLICATE = new ErrorCode(1_030_502_001, "已存在该名字的产品单位");
    ErrorCode PRODUCT_UNIT_EXITS_PRODUCT = new ErrorCode(1_030_502_002, "存在产品使用该单位，无法删除");

    // ========== ERP 结算账户 1-030-600-000 ==========
    ErrorCode ACCOUNT_NOT_EXISTS = new ErrorCode(1_030_600_000, "结算账户不存在");
    ErrorCode ACCOUNT_NOT_ENABLE = new ErrorCode(1_030_600_001, "结算账户({})未启用");

    // ========== ERP 付款单 1-030-601-000 ==========
    ErrorCode FINANCE_PAYMENT_NOT_EXISTS = new ErrorCode(1_030_601_000, "付款单不存在");
    ErrorCode FINANCE_PAYMENT_DELETE_FAIL_APPROVE = new ErrorCode(1_030_601_001, "付款单({})已审核，无法删除");
    ErrorCode FINANCE_PAYMENT_PROCESS_FAIL = new ErrorCode(1_030_601_002, "反审核失败，只有已审核的付款单才能反审核");
    ErrorCode FINANCE_PAYMENT_APPROVE_FAIL = new ErrorCode(1_030_601_003, "审核失败，只有未审核的付款单才能审核");
    ErrorCode FINANCE_PAYMENT_NO_EXISTS = new ErrorCode(1_030_601_004, "生成付款单号失败，请重新提交");
    ErrorCode FINANCE_PAYMENT_UPDATE_FAIL_APPROVE = new ErrorCode(1_030_601_005, "付款单({})已审核，无法修改");

    // ========== ERP 收款单 1-030-602-000 ==========
    ErrorCode FINANCE_RECEIPT_NOT_EXISTS = new ErrorCode(1_030_602_000, "收款单不存在");
    ErrorCode FINANCE_RECEIPT_DELETE_FAIL_APPROVE = new ErrorCode(1_030_602_001, "收款单({})已审核，无法删除");
    ErrorCode FINANCE_RECEIPT_PROCESS_FAIL = new ErrorCode(1_030_602_002, "反审核失败，只有已审核的收款单才能反审核");
    ErrorCode FINANCE_RECEIPT_APPROVE_FAIL = new ErrorCode(1_030_602_003, "审核失败，只有未审核的收款单才能审核");
    ErrorCode FINANCE_RECEIPT_NO_EXISTS = new ErrorCode(1_030_602_004, "生成收款单号失败，请重新提交");
    ErrorCode FINANCE_RECEIPT_UPDATE_FAIL_APPROVE = new ErrorCode(1_030_602_005, "收款单({})已审核，无法修改");

    // ========== MRP 1-030-603-000 ==========
    ErrorCode MRP_RUN_NOT_EXISTS = new ErrorCode(1_030_603_000, "MRP 运算批次不存在");
    ErrorCode MRP_ORDER_PRODUCT_NOT_MAPPED = new ErrorCode(1_030_603_001, "销售订单产品({})未映射到 MES 物料，请先维护产品条码后重新运算");
    ErrorCode MRP_BOM_CYCLE = new ErrorCode(1_030_603_002, "BOM 存在循环引用，物料({})在展开路径中重复出现");
    ErrorCode MRP_BOM_DEPTH_EXCEED = new ErrorCode(1_030_603_003, "BOM 展开层级超过上限（{} 层），物料({})");
    ErrorCode MRP_SUGGESTION_NOT_EXISTS = new ErrorCode(1_030_603_004, "MRP 建议不存在");
    ErrorCode MRP_SUGGESTION_STATUS_INVALID = new ErrorCode(1_030_603_005, "MRP 建议({})当前状态不允许该操作");
    ErrorCode MRP_CONVERT_TYPE_INVALID = new ErrorCode(1_030_603_006, "MRP 建议({})类型与转单动作不匹配");
    ErrorCode MRP_WORK_ORDER_ORDER_MISMATCH = new ErrorCode(1_030_603_007, "销售订单({})不在该建议的需求来源中");
    ErrorCode MRP_WORK_ORDER_PUSH_EMPTY = new ErrorCode(1_030_603_008, "工单下推未生成任何工单，该订单剩余需求可能已被其他途径下推");
    ErrorCode MRP_SUGGESTION_PRODUCT_MISSING = new ErrorCode(1_030_603_009, "MRP 建议({})缺少对应的 ERP 产品，无法转采购订单");



    // ========== 开票管理 1-030-604-000 ==========
    ErrorCode INVOICE_NOT_EXISTS = new ErrorCode(1_030_604_000, "发票不存在");
    ErrorCode INVOICE_NO_DUPLICATE = new ErrorCode(1_030_604_001, "发票号码({})已存在，请勿重复登记");
    ErrorCode INVOICE_AMOUNT_MISMATCH = new ErrorCode(1_030_604_002, "价税合计({})与不含税金额+税额({})不一致（容差 0.01）");
    ErrorCode INVOICE_BIZ_NOT_EXISTS = new ErrorCode(1_030_604_003, "关联的业务单据({})不存在");
    ErrorCode INVOICE_TYPE_BIZ_MISMATCH = new ErrorCode(1_030_604_004, "发票类型({})与业务类型({})不匹配：销项对应销售出库、进项对应采购入库");
    ErrorCode INVOICE_OVER_BIZ_AMOUNT = new ErrorCode(1_030_604_005, "累计开票金额({})超过单据金额({})，不允许超额开票");
    ErrorCode INVOICE_RED_ORIGINAL_REQUIRED = new ErrorCode(1_030_604_006, "红字发票必须关联原蓝字发票");
    ErrorCode INVOICE_RED_ORIGINAL_INVALID = new ErrorCode(1_030_604_007, "原发票({})不是有效蓝字发票，无法红冲");
    ErrorCode INVOICE_RED_REFUND_REQUIRED = new ErrorCode(1_030_604_008, "红字发票必须关联一张退款成功的退款单");
    ErrorCode INVOICE_RED_REFUND_NOT_SUCCESS = new ErrorCode(1_030_604_009, "退款单({})未处于退款成功状态，不允许红冲");
    ErrorCode INVOICE_RED_OVER_ORIGINAL = new ErrorCode(1_030_604_010, "红冲金额({})超过原票可红冲余额({})");
    ErrorCode INVOICE_STATUS_INVALID = new ErrorCode(1_030_604_011, "发票({})当前状态不允许该操作");
    // L163：红冲退款单必须与原蓝票同一订单；已有红冲的蓝票禁止直接作废
    ErrorCode INVOICE_RED_REFUND_ORDER_MISMATCH = new ErrorCode(1_030_604_012, "退款单({})与原蓝字发票({})不属于同一订单，不允许红冲");
    ErrorCode INVOICE_VOID_HAS_RED = new ErrorCode(1_030_604_013, "蓝字发票({})已存在有效红字发票，请先处理红字后再作废");
    // L164：发票金额非负（红字票由系统按正数请求取负落库，请求侧不允许传负数）
    ErrorCode INVOICE_AMOUNT_NEGATIVE = new ErrorCode(1_030_604_014, "发票金额字段({})不能为负数");

    // ========== 原始订单（C2）1-030-605-000 ==========
    ErrorCode RAW_ORDER_NOT_EXISTS = new ErrorCode(1_030_605_000, "原始订单不存在");
    ErrorCode RAW_ORDER_ITEM_NOT_EXISTS = new ErrorCode(1_030_605_001, "原始订单行({})不存在");
    ErrorCode RAW_ORDER_STATUS_NOT_ALLOW = new ErrorCode(1_030_605_002, "原始订单({})当前状态不允许该操作");
    ErrorCode RAW_ORDER_QUANTITY_POSITIVE = new ErrorCode(1_030_605_003, "原始订单行({})数量必须大于 0");
    ErrorCode RAW_ORDER_OVER_CONVERT = new ErrorCode(1_030_605_004, "原始订单行({})转换数量超过剩余可转量（原始 {}，已转 {}，本次 {}）");
    ErrorCode RAW_ORDER_PRICE_REQUIRED = new ErrorCode(1_030_605_005, "原始订单行({})缺少成交价：必须填写大于 0 的成交单价（客户参考价不作默认）");
    ErrorCode RAW_ORDER_CUSTOMER_ITEM_UNMATCHED = new ErrorCode(1_030_605_006, "客户料号({})未匹配内部物料，请先建立客户物料对照后重试");
    ErrorCode RAW_ORDER_IDEMPOTENCY_REQUIRED = new ErrorCode(1_030_605_007, "转换请求必须携带幂等键");
    ErrorCode RAW_ORDER_CONVERTED_ITEM_READONLY = new ErrorCode(1_030_605_008, "原始订单行({})已发生转换，不允许直接修改");
    ErrorCode RAW_ORDER_VOID_CONVERTED = new ErrorCode(1_030_605_009, "原始订单已发生有效转换，不能作废（可关闭剩余量）");
    ErrorCode RAW_ORDER_VOID_REASON_REQUIRED = new ErrorCode(1_030_605_010, "作废原始订单必须填写原因");
    ErrorCode RAW_ORDER_DOCTYPE_INVALID = new ErrorCode(1_030_605_011, "单据类型不合法：{}");
    ErrorCode RAW_ORDER_VERSION_MISMATCH = new ErrorCode(1_030_605_012, "原始订单版本已变化（期望 {}，当前 {}），请刷新后重试");
    ErrorCode RAW_ORDER_ITEM_ORDER_MISMATCH = new ErrorCode(1_030_605_013, "原始订单行({})不属于原始主单({})");
    ErrorCode RAW_ORDER_CONVERT_DUPLICATE = new ErrorCode(1_030_605_014, "幂等键({})重复提交，已返回首次转换结果");
    ErrorCode CUSTOMER_ITEM_MAP_NOT_EXISTS = new ErrorCode(1_030_605_015, "客户物料对照不存在");
    ErrorCode CUSTOMER_ITEM_MAP_DUPLICATE = new ErrorCode(1_030_605_016, "客户料号({})在该生效日期已存在对照");
    ErrorCode RAW_ORDER_FILE_IMMUTABLE = new ErrorCode(1_030_605_017, "原始订单附件不可修改：如需更正请重新接收新版本");
    ErrorCode RAW_ORDER_CREDIT_LIMIT_EXCEEDED = new ErrorCode(1_030_605_018, "客户({})信用额度不足：额度 {}，已用 {}，本次 {}");
    ErrorCode RAW_ORDER_DUPLICATE_ITEM = new ErrorCode(1_030_605_019, "转换请求中原始订单行({})重复出现，请合并数量后重新提交");

    // ========== 库存对账处置 1-030-606-000 ==========
    ErrorCode STOCK_RECON_DIFF_NOT_EXISTS = new ErrorCode(1_030_606_000, "对账差异记录不存在");
    ErrorCode STOCK_RECON_DIFF_STATUS_INVALID = new ErrorCode(1_030_606_001, "对账差异当前状态不允许该处置");

    // ========== 售后记录 1-030-607-000 ==========
    ErrorCode AFTER_SALE_ORDER_NOT_EXISTS = new ErrorCode(1_030_607_000, "销售订单({})不存在");
    ErrorCode AFTER_SALE_STATUS_INVALID = new ErrorCode(1_030_607_001, "售后记录当前状态不允许该流转");

    // ========== 发运通知 1-030-608-000 ==========
    ErrorCode SHIPMENT_NOTIFY_NOT_EXISTS = new ErrorCode(1_030_608_000, "发运通知不存在或不属于当前用户");

    // ========== 销售订单批量导入 1-030-609-000 ==========
    ErrorCode SALE_ORDER_IMPORT_TASK_NOT_EXISTS = new ErrorCode(1_030_609_000, "导入任务不存在或不属于当前用户");
    ErrorCode SALE_ORDER_IMPORT_FILE_EMPTY = new ErrorCode(1_030_609_001, "导入文件为空或只有表头");
    ErrorCode SALE_ORDER_IMPORT_CUSTOMER_NOT_FOUND = new ErrorCode(1_030_609_002, "客户不存在：{}");
    ErrorCode SALE_ORDER_IMPORT_PRODUCT_NOT_FOUND = new ErrorCode(1_030_609_003, "产品不存在：{}");
    ErrorCode SALE_ORDER_IMPORT_ROW_INVALID = new ErrorCode(1_030_609_004, "行数据不合法：{}");
}
