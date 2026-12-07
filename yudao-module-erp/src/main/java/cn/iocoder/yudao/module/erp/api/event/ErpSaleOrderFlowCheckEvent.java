package cn.iocoder.yudao.module.erp.api.event;

import jakarta.validation.constraints.NotNull;
import lombok.Data;
import lombok.experimental.Accessors;
import org.springframework.context.ApplicationEvent;

/**
 * ERP 销售订单流转校验 Event
 *
 * 发布时机：订单关闭、反审核落库前（同步事件、同事务）
 * 用途：下游模块（如 MES）校验是否存在未完结的下推单据，存在则抛异常投否决票，阻断本次流转
 *
 * @author 智慧管理平台
 */
@Data
@Accessors(chain = true)
public class ErpSaleOrderFlowCheckEvent extends ApplicationEvent {

    /**
     * 流转类型
     */
    @NotNull(message = "流转类型不能为空")
    private Type type;
    /**
     * 销售订单编号
     */
    @NotNull(message = "销售订单编号不能为空")
    private Long orderId;
    /**
     * 销售订单单号
     */
    @NotNull(message = "销售订单单号不能为空")
    private String orderNo;

    public ErpSaleOrderFlowCheckEvent(Object source) {
        super(source);
    }

    /**
     * 流转类型枚举
     */
    public enum Type {

        /**
         * 关闭订单：下游存在未完工的下推单据时阻断
         */
        CLOSE,
        /**
         * 反审核：下游存在未取消的下推单据时阻断
         */
        UNAPPROVE

    }

}
