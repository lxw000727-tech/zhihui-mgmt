package cn.iocoder.yudao.module.erp.service.sale;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.shipment.ErpSaleShipmentNodeCreateReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleShipmentDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleShipmentNodeDO;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleShipmentNodeMapper;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import java.time.LocalDateTime;
import java.util.List;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_SHIPMENT_NODE_CANCELED;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_SHIPMENT_NODE_NOT_FORWARD;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_SHIPMENT_NODE_SIGN_ITEMS_REQUIRED;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_SHIPMENT_NODE_TIME_INVALID;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_SHIPMENT_NOT_EXISTS;

/**
 * ERP 发运运输节点 Service 实现类（拓普定制，9.9 运输节点跟踪）
 *
 * @author 拓普定制
 */
@Service
@Validated
public class ErpSaleShipmentNodeServiceImpl implements ErpSaleShipmentNodeService {

    @Resource
    private ErpSaleShipmentService shipmentService;
    @Resource
    private ErpSaleShipmentNodeMapper nodeMapper;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long registerNode(ErpSaleShipmentNodeCreateReqVO reqVO) {
        // 1.1 校验发运单存在；已取消禁止登记
        ErpSaleShipmentDO shipment = shipmentService.validateShipmentExistsForNode(reqVO.getId());
        if (ErpSaleShipmentDO.STATUS_CANCELED == shipment.getStatus()) {
            throw exception(SALE_SHIPMENT_NODE_CANCELED, shipment.getNo());
        }
        // 1.2 节点只许前进不许回退：node_status 必须大于当前节点；异常节点 5/6 仅允许已到达(3)之后出现
        Integer currentNode = shipment.getCurrentNode();
        if (reqVO.getNodeStatus() == 0
                || (currentNode != null && reqVO.getNodeStatus() <= currentNode)) {
            throw exception(SALE_SHIPMENT_NODE_NOT_FORWARD, currentNode, reqVO.getNodeStatus());
        }
        if ((reqVO.getNodeStatus() == 5 || reqVO.getNodeStatus() == 6)
                && (currentNode == null || currentNode < 3)) {
            throw exception(SALE_SHIPMENT_NODE_NOT_FORWARD, currentNode, reqVO.getNodeStatus());
        }
        // 1.3 occur_time 不得晚于当前时间、不得早于上一节点
        LocalDateTime now = LocalDateTime.now();
        if (reqVO.getOccurTime().isAfter(now)) {
            throw exception(SALE_SHIPMENT_NODE_TIME_INVALID,
                    shipment.getCurrentNodeTime() != null ? shipment.getCurrentNodeTime() : null);
        }
        if (shipment.getCurrentNodeTime() != null && reqVO.getOccurTime().isBefore(shipment.getCurrentNodeTime())) {
            throw exception(SALE_SHIPMENT_NODE_TIME_INVALID, shipment.getCurrentNodeTime());
        }
        // 2. 分派：
        //    签收类节点（4/5/6）禁止只写节点表，必须联动签收逻辑（含明细数量登记与两级回写），同一事务
        if (reqVO.getNodeStatus() >= 4 && reqVO.getNodeStatus() <= 6) {
            if (reqVO.getSignItems() == null || StrUtil.isBlank(reqVO.getSignPerson())) {
                throw exception(SALE_SHIPMENT_NODE_SIGN_ITEMS_REQUIRED);
            }
            shipmentService.signForNode(reqVO); // 联动失败抛异常 → 本事务回滚，节点不落库；节点由签收逻辑内落（source=2）
            return null;
        }
        // 2.1 已装车节点 → 驱动 status 0→1（自提联动全量签收，status 直达 3）
        if (reqVO.getNodeStatus() == 1) {
            shipmentService.loadForNode(reqVO.getId());
            return null;
        }
        // 2.2 已发运节点 → 驱动 status 1→2（含 MES 承运回填事件）
        if (reqVO.getNodeStatus() == 2) {
            shipmentService.shipForNode(reqVO.getId());
            return null;
        }
        // 2.3 已到达(3)只落节点，status 保持 2；手工登记 source=1
        ErpSaleShipmentNodeDO node = ErpSaleShipmentNodeDO.builder()
                .shipmentId(shipment.getId()).shipmentNo(shipment.getNo())
                .nodeStatus(reqVO.getNodeStatus()).occurTime(reqVO.getOccurTime())
                .location(reqVO.getLocation()).remark(reqVO.getRemark())
                .source(reqVO.getSource() != null ? reqVO.getSource() : 1)
                .build();
        nodeMapper.insert(node);
        // 2.4 回写发运单头 current_node/current_node_time
        shipmentService.updateCurrentNode(shipment.getId(), reqVO.getNodeStatus(), reqVO.getOccurTime());
        return node.getId();
    }

    @Override
    public List<ErpSaleShipmentNodeDO> getTimeline(Long shipmentId) {
        return nodeMapper.selectTimelineByShipmentId(shipmentId);
    }

}
