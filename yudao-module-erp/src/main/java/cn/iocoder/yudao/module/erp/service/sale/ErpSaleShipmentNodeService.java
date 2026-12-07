package cn.iocoder.yudao.module.erp.service.sale;

import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.shipment.ErpSaleShipmentNodeCreateReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleShipmentNodeDO;

import java.util.List;

/**
 * ERP 发运运输节点 Service 接口（平台定制，9.9 运输节点跟踪）
 *
 * @author 智慧管理平台
 */
public interface ErpSaleShipmentNodeService {

    /**
     * 登记节点（9.9）
     *
     * 规则：节点只许前进不许回退（node_status 必须大于当前节点，异常节点 5/6 仅允许已到达之后出现）；
     * occur_time 不得晚于当前时间、不得早于上一节点；发运单已取消禁止登记；
     * 已装车节点驱动 status 0→1、已发运节点驱动 1→2、已到达只落节点 status 保持 2；
     * 签收类节点（4/5/6）禁止只写节点表，必须联动签收逻辑（含明细数量登记与两级回写），同一事务，
     * 联动失败节点不落库；每次登记成功后回写发运单头 current_node/current_node_time
     *
     * @param reqVO 节点登记信息
     * @return 节点编号
     */
    Long registerNode(ErpSaleShipmentNodeCreateReqVO reqVO);

    /**
     * 按发运单查节点时间线（occur_time、id 正序）
     *
     * @param shipmentId 发运单编号
     * @return 节点时间线
     */
    List<ErpSaleShipmentNodeDO> getTimeline(Long shipmentId);

}
