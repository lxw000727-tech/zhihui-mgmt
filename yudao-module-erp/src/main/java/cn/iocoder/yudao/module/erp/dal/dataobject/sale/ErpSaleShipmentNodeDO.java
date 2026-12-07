package cn.iocoder.yudao.module.erp.dal.dataobject.sale;

import cn.iocoder.yudao.framework.mybatis.core.dataobject.BaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.*;

import java.time.LocalDateTime;

/**
 * ERP 发运运输节点 DO（平台定制，运输节点跟踪）
 *
 * @author 智慧管理平台
 */
@TableName(value = "erp_sale_shipment_node")
@KeySequence("erp_sale_shipment_node_seq")
@Data
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ErpSaleShipmentNodeDO extends BaseDO {

    /**
     * 编号
     */
    @TableId
    private Long id;
    /**
     * 发运单编号
     *
     * 关联 {@link ErpSaleShipmentDO#getId()}
     */
    private Long shipmentId;
    /**
     * 发运单号快照
     */
    private String shipmentNo;
    /**
     * 节点状态：0待发运/1已装车/2已发运运输中/3已到达/4已签收/5部分签收/6拒收
     */
    private Integer nodeStatus;
    /**
     * 节点发生时间（不得晚于当前时间、不得早于上一节点）
     */
    private LocalDateTime occurTime;
    /**
     * 地点文本
     */
    private String location;
    /**
     * 备注（异常节点必填原因）
     */
    private String remark;
    /**
     * 来源：1手工登记/2系统自动/3物流API同步（本期只用1和2，禁止调用任何外部物流API）
     */
    private Integer source;

}
