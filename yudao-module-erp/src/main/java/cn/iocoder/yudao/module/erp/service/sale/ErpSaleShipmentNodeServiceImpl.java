package cn.iocoder.yudao.module.erp.service.sale;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.shipment.ErpSaleShipmentNodeCreateReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleShipmentDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleShipmentNodeDO;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleShipmentNodeMapper;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_SHIPMENT_NODE_CANCELED;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_SHIPMENT_NODE_NOT_FORWARD;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_SHIPMENT_NODE_SIGN_ITEMS_REQUIRED;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_SHIPMENT_NODE_TIME_INVALID;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_SHIPMENT_STATUS_INVALID;

/**
 * ERP 发运运输节点 Service 实现类（平台定制，9.9 运输节点跟踪）
 *
 * @author 智慧管理平台
 */
@Service
@Validated
public class ErpSaleShipmentNodeServiceImpl implements ErpSaleShipmentNodeService {

    @Resource
    private ErpSaleShipmentService shipmentService;
    @Resource
    private ErpSaleShipmentNodeMapper nodeMapper;

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Long registerNode(ErpSaleShipmentNodeCreateReqVO reqVO) {
        ErpSaleShipmentDO shipment = shipmentService.lockShipmentForNode(reqVO.getId());
        if (ErpSaleShipmentDO.STATUS_CANCELED == shipment.getStatus()) {
            throw exception(SALE_SHIPMENT_NODE_CANCELED, shipment.getNo());
        }
        // 已完成的发运单不再接受任何节点登记（此前只靠下游状态校验间接拒绝，这里按状态显式拒绝）
        if (ErpSaleShipmentDO.STATUS_FINISHED == shipment.getStatus()) {
            throw exception(SALE_SHIPMENT_STATUS_INVALID, shipment.getId());
        }
        int nodeStatus = reqVO.getNodeStatus();
        boolean processNode = nodeStatus == 5 || nodeStatus == 6;
        Integer currentNode = shipment.getCurrentNode();
        // 兼容旧版已把 5/6 写入头字段的单据，以最后一个里程碑判断前进方向。
        if (currentNode != null && currentNode > 4) {
            ErpSaleShipmentNodeDO milestone = nodeMapper.selectLatestNode(shipment.getId(), true);
            currentNode = milestone == null ? null : milestone.getNodeStatus();
        }
        int milestoneStatus = currentNode == null ? 0 : currentNode;
        // 过程节点 5/6 与直接签收路径同口径：里程碑 ≥2（已发运/已到达）即可登记；里程碑 <2 拒绝
        if (nodeStatus < 1 || nodeStatus > 6
                || (processNode ? milestoneStatus < 2 : nodeStatus <= milestoneStatus)) {
            throw exception(SALE_SHIPMENT_NODE_NOT_FORWARD, currentNode, nodeStatus);
        }
        // 时间顺序仍以完整时间线为准，包括过程节点。
        // occur_time 落库精度为秒，统一按秒截断后再比较，避免毫秒四舍五入造成"刚写入即超前"的误判。
        LocalDateTime occurTime = reqVO.getOccurTime().truncatedTo(ChronoUnit.SECONDS);
        reqVO.setOccurTime(occurTime);
        ErpSaleShipmentNodeDO latest = nodeMapper.selectLatestNode(shipment.getId(), false);
        LocalDateTime previousTime = latest != null ? latest.getOccurTime() : shipment.getCurrentNodeTime();
        if (occurTime.isAfter(LocalDateTime.now())
                || (previousTime != null && occurTime.isBefore(previousTime))) {
            throw exception(SALE_SHIPMENT_NODE_TIME_INVALID, previousTime);
        }
        if (nodeStatus >= 4) {
            if (reqVO.getSignItems() == null || StrUtil.isBlank(reqVO.getSignPerson())) {
                throw exception(SALE_SHIPMENT_NODE_SIGN_ITEMS_REQUIRED);
            }
            return shipmentService.signForNode(reqVO);
        }
        if (nodeStatus == 1) {
            return shipmentService.loadForNode(reqVO);
        }
        if (nodeStatus == 2) {
            return shipmentService.shipForNode(reqVO);
        }
        if (ErpSaleShipmentDO.STATUS_TRANSIT != shipment.getStatus()) {
            throw exception(SALE_SHIPMENT_STATUS_INVALID, shipment.getId());
        }
        ErpSaleShipmentNodeDO node = ErpSaleShipmentNodeDO.builder()
                .shipmentId(shipment.getId()).shipmentNo(shipment.getNo())
                .nodeStatus(nodeStatus).occurTime(reqVO.getOccurTime())
                .location(reqVO.getLocation()).remark(reqVO.getRemark())
                .source(1).build();
        nodeMapper.insert(node);
        shipmentService.updateCurrentNode(shipment.getId(), nodeStatus, reqVO.getOccurTime());
        return node.getId();
    }

    @Override
    public List<ErpSaleShipmentNodeDO> getTimeline(Long shipmentId) {
        return nodeMapper.selectTimelineByShipmentId(shipmentId);
    }

}
