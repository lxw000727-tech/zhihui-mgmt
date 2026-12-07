package cn.iocoder.yudao.module.erp.service.sale;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.common.util.object.BeanUtils;
import cn.iocoder.yudao.module.erp.api.event.ErpSaleShipmentCarrierEvent;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.shipment.ErpSaleShipmentCreateReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.shipment.ErpSaleShipmentNodeCreateReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.shipment.ErpSaleShipmentPageReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.shipment.ErpSaleShipmentSignReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.shipment.ErpSaleVmiStatsRespVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOutDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOutItemDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOrderDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleShipmentDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleShipmentItemDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleShipmentNodeDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.stock.ErpWarehouseDO;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleOrderMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleOutItemMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleOutMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleShipmentItemMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleShipmentMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleShipmentNodeMapper;
import cn.iocoder.yudao.module.erp.dal.redis.no.ErpNoRedisDAO;
import cn.iocoder.yudao.module.erp.enums.ErpAuditStatus;
import cn.iocoder.yudao.module.erp.service.product.ErpProductService;
import cn.iocoder.yudao.module.erp.service.stock.ErpWarehouseService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.framework.common.util.collection.CollectionUtils.convertList;
import static cn.iocoder.yudao.framework.common.util.collection.CollectionUtils.convertMap;
import static cn.iocoder.yudao.framework.common.util.collection.CollectionUtils.convertSet;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_SHIPMENT_DELIVERY_INFO_INVALID;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_SHIPMENT_EXCEED_OUT_COUNT;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_SHIPMENT_ITEM_NOT_MATCH;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_SHIPMENT_ITEMS_EMPTY;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_SHIPMENT_ITEM_COUNT_INVALID;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_SHIPMENT_SIGN_COUNT_INVALID;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_SHIPMENT_SIGN_DELTA_EMPTY;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_SHIPMENT_NOT_EXISTS;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_SHIPMENT_NO_EXISTS;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_SHIPMENT_NODE_NOT_FORWARD;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_SHIPMENT_OUT_NOT_APPROVE;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_SHIPMENT_OUT_NOT_EXISTS;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_SHIPMENT_RETURN_NO_NOT_ALLOWED;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_SHIPMENT_SIGN_EXCEED_COUNT;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_SHIPMENT_SIGN_NOT_FULL;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_SHIPMENT_SIGN_REASON_REQUIRED;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_SHIPMENT_STATUS_INVALID;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_SHIPMENT_VMI_WAREHOUSE_REQUIRED;

/**
 * ERP 销售发运单 Service 实现类（平台定制，规格书第⑨项）
 *
 * 三单分工：发货通知单管仓内指令、销售出库单管库存与应收、发运单管运输与签收；
 * 发运单不记库存账、不记应收账，不触碰 updateStockCountReserved / updateSaleOrderDeliveryStatus
 *
 * @author 智慧管理平台
 */
@Service
@Validated
@Slf4j
public class ErpSaleShipmentServiceImpl implements ErpSaleShipmentService {

    @Resource
    private ErpSaleShipmentMapper shipmentMapper;
    @Resource
    private ErpSaleShipmentItemMapper shipmentItemMapper;
    @Resource
    private ErpSaleShipmentNodeMapper shipmentNodeMapper;
    @Resource
    private ErpSaleOutMapper saleOutMapper;
    @Resource
    private ErpSaleOutItemMapper saleOutItemMapper;
    @Resource
    private ErpSaleOrderMapper saleOrderMapper;
    @Resource
    private ErpNoRedisDAO noRedisDAO;
    @Resource
    private ErpProductService productService;
    @Resource
    private ErpWarehouseService warehouseService;
    @Resource
    private ApplicationEventPublisher eventPublisher;
    @Resource
    private cn.iocoder.yudao.module.erp.service.sale.mq.ErpShipmentNotifyEventPublisher notifyEventPublisher;

    // ==================== 查询 ====================

    @Override
    public ErpSaleShipmentDO getSaleShipment(Long id) {
        return shipmentMapper.selectById(id);
    }

    @Override
    public PageResult<ErpSaleShipmentDO> getSaleShipmentPage(ErpSaleShipmentPageReqVO pageReqVO) {
        return shipmentMapper.selectPage(pageReqVO);
    }

    @Override
    public List<ErpSaleShipmentItemDO> getShipmentItemListByShipmentId(Long shipmentId) {
        return shipmentItemMapper.selectListByShipmentId(shipmentId);
    }

    @Override
    public List<ErpSaleShipmentNodeDO> getShipmentTimeline(Long shipmentId) {
        validateShipmentExists(shipmentId);
        return shipmentNodeMapper.selectTimelineByShipmentId(shipmentId);
    }

    @Override
    public List<ErpSaleShipmentDO> getWaybillPendingList() {
        return shipmentMapper.selectWaybillPendingList();
    }

    // ==================== 建单 ====================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long createSaleShipment(ErpSaleShipmentCreateReqVO createReqVO) {
        if (CollUtil.isEmpty(createReqVO.getItems())) {
            throw exception(SALE_SHIPMENT_ITEMS_EMPTY);
        }
        // 明细非空、逐行数量合法，并按 outItemId 合并：同一出库行只落一行，校验与落库同一口径
        Map<Long, ErpSaleShipmentCreateReqVO.Item> mergedItems = new LinkedHashMap<>();
        for (ErpSaleShipmentCreateReqVO.Item item : createReqVO.getItems()) {
            if (item == null || item.getOutItemId() == null) {
                throw exception(SALE_SHIPMENT_ITEM_NOT_MATCH, (Object) null);
            }
            BigDecimal count = item.getCount();
            if (count == null || count.signum() <= 0 || count.stripTrailingZeros().scale() > 2) {
                throw exception(SALE_SHIPMENT_ITEM_COUNT_INVALID, item.getOutItemId());
            }
            ErpSaleShipmentCreateReqVO.Item merged = mergedItems.get(item.getOutItemId());
            if (merged == null) {
                merged = new ErpSaleShipmentCreateReqVO.Item();
                merged.setOutItemId(item.getOutItemId());
                merged.setCount(count);
                merged.setRemark(item.getRemark());
                mergedItems.put(item.getOutItemId(), merged);
            } else {
                merged.setCount(merged.getCount().add(count));
                if (StrUtil.isBlank(merged.getRemark()) && StrUtil.isNotBlank(item.getRemark())) {
                    merged.setRemark(item.getRemark());
                }
            }
        }
        // 1.1 锁定出库单行：串行化同一出库单的并发建单，保证守恒复查可靠
        ErpSaleOutDO saleOut = saleOutMapper.selectByIdForUpdate(createReqVO.getOutId());
        if (saleOut == null) {
            throw exception(SALE_SHIPMENT_OUT_NOT_EXISTS);
        }
        // 1.2 出库单必须已审核
        if (ObjectUtil.notEqual(saleOut.getStatus(), ErpAuditStatus.APPROVE.getStatus())) {
            throw exception(SALE_SHIPMENT_OUT_NOT_APPROVE, saleOut.getNo());
        }
        // 1.3 配送方式必填校验：方式1 车牌+司机+电话、方式2 承运商、方式3 中转仓、方式4 提货人+电话
        validateDeliveryInfo(createReqVO);
        // 1.4 出库单行映射
        List<ErpSaleOutItemDO> outItems = saleOutItemMapper.selectListByOutId(createReqVO.getOutId());
        Map<Long, ErpSaleOutItemDO> outItemMap = convertMap(outItems, ErpSaleOutItemDO::getId);
        // 1.5 数量守恒复查：按 out_item_id 聚合全部未取消发运单已占用量，本次申请超量则整单拒绝（不落库）
        List<ErpSaleShipmentDO> existShipments = shipmentMapper.selectListByOutId(createReqVO.getOutId(),
                List.of(ErpSaleShipmentDO.STATUS_CANCELED));
        Map<Long, BigDecimal> occupiedMap = new HashMap<>();
        if (CollUtil.isNotEmpty(existShipments)) {
            shipmentItemMapper.selectListByShipmentIdIn(convertList(existShipments, ErpSaleShipmentDO::getId))
                    .forEach(item -> occupiedMap.merge(item.getOutItemId(), item.getCount(), BigDecimal::add));
        }
        for (ErpSaleShipmentCreateReqVO.Item merged : mergedItems.values()) {
            Long outItemId = merged.getOutItemId();
            BigDecimal requested = merged.getCount();
            ErpSaleOutItemDO outItem = outItemMap.get(outItemId);
            if (outItem == null) {
                throw exception(SALE_SHIPMENT_ITEM_NOT_MATCH, outItemId);
            }
            BigDecimal occupied = occupiedMap.getOrDefault(outItemId, BigDecimal.ZERO);
            if (requested.compareTo(outItem.getCount().subtract(occupied)) > 0) {
                var product = productService.getProduct(outItem.getProductId());
                throw exception(SALE_SHIPMENT_EXCEED_OUT_COUNT, outItemId,
                        product != null ? product.getName() : outItem.getProductId(),
                        outItem.getCount(), occupied, requested);
            }
        }
        // 1.6 单号（沿用销售出库单编号方式，前缀 FY）
        String no = noRedisDAO.generate(ErpNoRedisDAO.SALE_SHIPMENT_NO_PREFIX);
        if (shipmentMapper.selectByNo(no) != null) {
            throw exception(SALE_SHIPMENT_NO_EXISTS);
        }
        // 2. 插入发运单头（order/customer/batch_no 从出库单带入；consignee 快照由前端从发货通知单带入）
        ErpSaleShipmentDO shipment = BeanUtils.toBean(createReqVO, ErpSaleShipmentDO.class, in -> in
                .setNo(no).setStatus(ErpSaleShipmentDO.STATUS_WAIT_LOAD)
                .setSignResult(ErpSaleShipmentDO.SIGN_RESULT_NONE)
                .setOutNo(saleOut.getNo()).setBatchNo(saleOut.getBatchNo())
                .setOrderId(saleOut.getOrderId()).setOrderNo(saleOut.getOrderNo())
                .setCustomerId(saleOut.getCustomerId())
                .setTotalCount(mergedItems.values().stream()
                        .map(ErpSaleShipmentCreateReqVO.Item::getCount)
                        .reduce(BigDecimal.ZERO, BigDecimal::add)));
        shipmentMapper.insert(shipment);
        // 3. 插入发运明细（按出库行合并后落库；signed/rejected 初始 0）
        shipmentItemMapper.insertBatch(convertList(mergedItems.values(), item -> {
            ErpSaleOutItemDO outItem = outItemMap.get(item.getOutItemId());
            return new ErpSaleShipmentItemDO().setShipmentId(shipment.getId())
                    .setOutItemId(item.getOutItemId()).setOrderItemId(outItem.getOrderItemId())
                    .setProductId(outItem.getProductId()).setProductUnitId(outItem.getProductUnitId())
                    .setWarehouseId(outItem.getWarehouseId())
                    .setCount(item.getCount()).setSignedCount(BigDecimal.ZERO).setRejectedCount(BigDecimal.ZERO)
                    .setRemark(item.getRemark());
        }));
        // 4. 落建单节点（source=2 系统自动）并回写 current_node
        insertNodeAndRefreshCurrent(shipment, 0, systemNodeTime(),
                "发运单创建", 2, null, false);
        return shipment.getId();
    }

    /**
     * 配送方式必填校验：方式1 车牌+司机+电话；方式2 承运商；方式3 中转仓；方式4 提货人+电话，缺一不可建单
     */
    private void validateDeliveryInfo(ErpSaleShipmentCreateReqVO reqVO) {
        switch (reqVO.getDeliveryMethod()) {
            case 1 -> {
                if (StrUtil.isBlank(reqVO.getVehiclePlate()) || StrUtil.isBlank(reqVO.getDriverName())
                        || StrUtil.isBlank(reqVO.getDriverPhone())) {
                    throw exception(SALE_SHIPMENT_DELIVERY_INFO_INVALID, "方式1(厂家配送自有车)必须填写车牌、司机姓名、司机电话");
                }
            }
            case 2 -> {
                if (StrUtil.isBlank(reqVO.getCarrierName())) {
                    throw exception(SALE_SHIPMENT_DELIVERY_INFO_INVALID, "方式2(第三方物流托运)必须填写承运商");
                }
            }
            case 3 -> {
                if (reqVO.getDestWarehouseId() == null) {
                    throw exception(SALE_SHIPMENT_VMI_WAREHOUSE_REQUIRED);
                }
            }
            case 4 -> {
                if (StrUtil.isBlank(reqVO.getPickupPerson()) || StrUtil.isBlank(reqVO.getPickupPhone())) {
                    throw exception(SALE_SHIPMENT_DELIVERY_INFO_INVALID, "方式4(客户自提)必须填写提货人和提货人电话");
                }
            }
            default -> throw exception(SALE_SHIPMENT_DELIVERY_INFO_INVALID, "配送方式不合法：" + reqVO.getDeliveryMethod());
        }
    }

    // ==================== 装车 / 发运 / 签收 / 取消 / 补录 ====================

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public void updateLoad(Long id) {
        doLoad(id, null);
    }

    private Long doLoad(Long id, ErpSaleShipmentNodeCreateReqVO nodeReq) {
        // 1. 状态前置校验 + 条件更新（0待装车 → 1已装车），重复点同一动作第二次必然被状态不符拒绝
        int updateCount = shipmentMapper.updateStatusByStatus(id, ErpSaleShipmentDO.STATUS_WAIT_LOAD,
                new ErpSaleShipmentDO().setStatus(ErpSaleShipmentDO.STATUS_LOADED).setLoadTime(LocalDateTime.now()));
        if (updateCount == 0) {
            throw exception(SALE_SHIPMENT_STATUS_INVALID, id);
        }
        ErpSaleShipmentDO shipment = validateShipmentExists(id);
        // 2. 节点：已装车（source=2 系统自动）
        Long nodeId = insertActionNode(shipment, 1, nodeReq, false);
        // 2.1 通知事件入 outbox（与状态变更同一事务，回滚则一起回滚）
        notifyEventPublisher.publishLoaded(shipment, nodeId, shipment.getLoadTime());
        // 3. 自提单（方式4）：装车即全量签收，同一动作内直达已完成，不经历在途
        if (Objects.equals(shipment.getDeliveryMethod(), 4)) {
            List<ErpSaleShipmentItemDO> items = shipmentItemMapper.selectListByShipmentId(id);
            items.forEach(item -> shipmentItemMapper.updateById(new ErpSaleShipmentItemDO()
                    .setId(item.getId()).setSignedCount(item.getCount())));
            int finishCount = shipmentMapper.updateStatusByStatus(id, ErpSaleShipmentDO.STATUS_LOADED,
                    new ErpSaleShipmentDO().setStatus(ErpSaleShipmentDO.STATUS_FINISHED)
                            .setSignResult(ErpSaleShipmentDO.SIGN_RESULT_ALL_SIGNED)
                            .setSignTime(LocalDateTime.now()).setSignPerson(shipment.getPickupPerson()));
            if (finishCount == 0) {
                throw exception(SALE_SHIPMENT_STATUS_INVALID, id);
            }
            shipment = validateShipmentExists(id);
            // 自提全量签收节点（source=2），并做两级聚合回写
            Long signNodeId = insertNodeAndRefreshCurrent(shipment, 4, systemNodeTime(), null, 2, null, false);
            // 自提单在同一次动作里完成装车 + 签收，两个节点各发一条通知
            notifyEventPublisher.publishSigned(shipment, signNodeId, shipment.getSignTime(),
                    ErpSaleShipmentDO.SIGN_RESULT_ALL_SIGNED);
            writeBackSignStatus(shipment.getOutId());
        }
        return nodeId;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateShip(Long id) {
        doShip(id, null);
    }

    private Long doShip(Long id, ErpSaleShipmentNodeCreateReqVO nodeReq) {
        // 1. 状态前置校验 + 条件更新（1已装车 → 2在途）
        int updateCount = shipmentMapper.updateStatusByStatus(id, ErpSaleShipmentDO.STATUS_LOADED,
                new ErpSaleShipmentDO().setStatus(ErpSaleShipmentDO.STATUS_TRANSIT).setShipTime(LocalDateTime.now()));
        if (updateCount == 0) {
            throw exception(SALE_SHIPMENT_STATUS_INVALID, id);
        }
        ErpSaleShipmentDO shipment = validateShipmentExists(id);
        // 2. 方式2 校验承运商必填（运单号可空待补）
        if (Objects.equals(shipment.getDeliveryMethod(), 2) && StrUtil.isBlank(shipment.getCarrierName())) {
            throw exception(SALE_SHIPMENT_DELIVERY_INFO_INVALID, "方式2(第三方物流托运)必须填写承运商");
        }
        // 3. 节点：已发运运输中（source=2 系统自动）
        Long nodeId = insertActionNode(shipment, 2, nodeReq, false);
        // 3.1 已发运通知入 outbox
        notifyEventPublisher.publishShipped(shipment, nodeId, shipment.getShipTime());
        // 4. 按 erpOutNo 单向回填 MES mes_wm_product_sales 的 carrier/shippingNumber：
        //    事件同步发布、监听方失败只记日志不回滚发运；禁止反向同步、禁止双录入口
        eventPublisher.publishEvent(new ErpSaleShipmentCarrierEvent(this)
                .setOutId(shipment.getOutId()).setOutNo(shipment.getOutNo())
                .setCarrierName(shipment.getCarrierName()).setWaybillNo(shipment.getWaybillNo()));
        return nodeId;
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public void signSaleShipment(ErpSaleShipmentSignReqVO reqVO) {
        doSign(reqVO, null);
    }

    private Long doSign(ErpSaleShipmentSignReqVO reqVO, ErpSaleShipmentNodeCreateReqVO nodeReq) {
        // 1. 校验在途状态（在途才可签收；自提单在装车动作内完成，不经历本接口）
        ErpSaleShipmentDO shipment = lockShipment(reqVO.getId());
        if (ErpSaleShipmentDO.STATUS_TRANSIT != shipment.getStatus()) {
            throw exception(SALE_SHIPMENT_STATUS_INVALID, reqVO.getId());
        }
        boolean finish = Boolean.TRUE.equals(reqVO.getFinish());
        List<ErpSaleShipmentItemDO> items = shipmentItemMapper.selectListByShipmentId(reqVO.getId());
        Map<Long, ErpSaleShipmentItemDO> itemMap = convertMap(items, ErpSaleShipmentItemDO::getId);
        // 2. 逐行登记（累加）：signed/rejected 非负、signed+rejected ≤ count，超出拒绝并给出各量
        for (ErpSaleShipmentSignReqVO.Item itemReq : reqVO.getItems()) {
            ErpSaleShipmentItemDO item = itemMap.get(itemReq.getItemId());
            if (item == null) {
                throw exception(SALE_SHIPMENT_ITEM_NOT_MATCH, itemReq.getItemId());
            }
            BigDecimal signedNow = itemReq.getSignedCount() != null ? itemReq.getSignedCount() : BigDecimal.ZERO;
            BigDecimal rejectedNow = itemReq.getRejectedCount() != null ? itemReq.getRejectedCount() : BigDecimal.ZERO;
            if (signedNow.signum() < 0 || rejectedNow.signum() < 0
                    || signedNow.stripTrailingZeros().scale() > 2 || rejectedNow.stripTrailingZeros().scale() > 2) {
                throw exception(SALE_SHIPMENT_SIGN_COUNT_INVALID, item.getId());
            }
            BigDecimal newSigned = item.getSignedCount().add(signedNow);
            BigDecimal newRejected = item.getRejectedCount().add(rejectedNow);
            if (newSigned.compareTo(BigDecimal.ZERO) < 0 || newRejected.compareTo(BigDecimal.ZERO) < 0
                    || newSigned.add(newRejected).compareTo(item.getCount()) > 0) {
                throw exception(SALE_SHIPMENT_SIGN_EXCEED_COUNT, productService.getProduct(item.getProductId()).getName(),
                        item.getCount(), item.getSignedCount(), item.getRejectedCount(), signedNow, rejectedNow);
            }
            item.setSignedCount(newSigned).setRejectedCount(newRejected);
            if (itemReq.getRemark() != null) {
                item.setRemark(itemReq.getRemark());
            }
            shipmentItemMapper.updateById(new ErpSaleShipmentItemDO().setId(item.getId())
                    .setSignedCount(newSigned).setRejectedCount(newRejected)
                    .setRemark(item.getRemark()));
        }
        // 3. 完成判定：finish=true 时每行必须 signed+rejected=count（差额强制归类 rejected），拒收行必须写原因
        if (finish) {
            List<ErpSaleShipmentItemDO> latestItems = shipmentItemMapper.selectListByShipmentId(reqVO.getId());
            for (ErpSaleShipmentItemDO item : latestItems) {
                if (item.getSignedCount().add(item.getRejectedCount()).compareTo(item.getCount()) != 0) {
                    throw exception(SALE_SHIPMENT_SIGN_NOT_FULL);
                }
                if (item.getRejectedCount().compareTo(BigDecimal.ZERO) > 0 && StrUtil.isBlank(item.getRemark())) {
                    throw exception(SALE_SHIPMENT_SIGN_REASON_REQUIRED, item.getId());
                }
            }
            // 4. 单头定签收结果：全签=1、有签有拒=2、全拒=3；状态 → 3（条件更新防并发）
            int signResult = resolveSignResult(latestItems);
            // 4.1 显式守卫（与节点登记 API 同口径）：里程碑 <2 不允许落签收类节点，见 assertShipmentDeparted
            int terminalNodeStatus = mapSignResultToNodeStatus(signResult);
            assertShipmentDeparted(shipment, terminalNodeStatus);
            int updateCount = shipmentMapper.updateStatusByStatus(reqVO.getId(), ErpSaleShipmentDO.STATUS_TRANSIT,
                    new ErpSaleShipmentDO().setStatus(ErpSaleShipmentDO.STATUS_FINISHED)
                            .setSignResult(signResult).setSignTime(LocalDateTime.now())
                            .setSignPerson(reqVO.getSignPerson()));
            if (updateCount == 0) {
                throw exception(SALE_SHIPMENT_STATUS_INVALID, reqVO.getId());
            }
            // 5. 节点：按签收结果落节点（source=2 系统自动），与签收逻辑同一事务
            //    结果 2→5、3→6 是签收完成的终态节点，须回写单头（过程登记不回写）；本方法入口已持有发运单行锁
            Long nodeId = insertActionNode(shipment, terminalNodeStatus, nodeReq, true);
            // 5.1 签收通知入 outbox（带签收结果：1 全签 / 2 部分 / 3 全拒）
            notifyEventPublisher.publishSigned(shipment, nodeId, shipment.getSignTime(), signResult);
            // 6. 两级聚合回写（出库单 → 订单），同一事务
            writeBackSignStatus(shipment.getOutId());
            return nodeId;
        } else {
            // 未点完成的部分登记：落"部分签收/拒收"过程节点（source=2），状态保持 2，单头不回写
            boolean anyRejected = reqVO.getItems().stream()
                    .anyMatch(item -> item.getRejectedCount() != null
                            && item.getRejectedCount().compareTo(BigDecimal.ZERO) > 0);
            boolean anySigned = reqVO.getItems().stream()
                    .anyMatch(item -> item.getSignedCount() != null
                            && item.getSignedCount().compareTo(BigDecimal.ZERO) > 0);
            if (!anySigned && !anyRejected) {
                // 零增量不是一次登记，显式拒绝，不再静默返回成功
                throw exception(SALE_SHIPMENT_SIGN_DELTA_EMPTY);
            }
            int processNodeStatus = anyRejected && !anySigned ? 6 : 5;
            assertShipmentDeparted(shipment, processNodeStatus);
            return insertActionNode(shipment, processNodeStatus, nodeReq, false);
        }
    }

    /**
     * 签收登记显式守卫（与节点登记 API 同口径）：里程碑 <2（尚未发运）不允许登记签收类节点。
     * 在途只能由 doShip 的条件更新进入、且同事务必写节点 2，正常数据不会命中；
     * 这里防的是迁移/补录等绕过状态机写入造成的"在途但未发运"脏数据。自提单（方式4）装车即完成，不经签收登记。
     */
    private void assertShipmentDeparted(ErpSaleShipmentDO shipment, int nodeStatus) {
        Integer currentNode = shipment.getCurrentNode();
        // 兼容旧版已把 5/6 写入单头的数据：以时间线最后一个里程碑判断
        if (currentNode != null && currentNode > 4) {
            ErpSaleShipmentNodeDO milestone = shipmentNodeMapper.selectLatestNode(shipment.getId(), true);
            currentNode = milestone == null ? null : milestone.getNodeStatus();
        }
        if (currentNode == null || currentNode < 2) {
            throw exception(SALE_SHIPMENT_NODE_NOT_FORWARD, currentNode, nodeStatus);
        }
    }

    /**
     * 定签收结果：全签=1、有签有拒=2、全拒=3
     */
    private int resolveSignResult(List<ErpSaleShipmentItemDO> items) {
        boolean allRejected = items.stream().allMatch(item -> item.getSignedCount().compareTo(BigDecimal.ZERO) == 0);
        boolean allSigned = items.stream().allMatch(item -> item.getRejectedCount().compareTo(BigDecimal.ZERO) == 0);
        if (allRejected) {
            return ErpSaleShipmentDO.SIGN_RESULT_REJECTED;
        }
        if (allSigned) {
            return ErpSaleShipmentDO.SIGN_RESULT_ALL_SIGNED;
        }
        return ErpSaleShipmentDO.SIGN_RESULT_PART_SIGNED;
    }

    /**
     * 签收结果 → 节点状态映射：1→4已签收、2→5部分签收、3→6拒收
     */
    private int mapSignResultToNodeStatus(int signResult) {
        return switch (signResult) {
            case ErpSaleShipmentDO.SIGN_RESULT_ALL_SIGNED -> 4;
            case ErpSaleShipmentDO.SIGN_RESULT_PART_SIGNED -> 5;
            default -> 6;
        };
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void cancelSaleShipment(Long id) {
        // 1. 仅 0待装车/1已装车 可取消，在途(2)与已完成(3)不可取消；条件更新兜底
        int updateCount = shipmentMapper.updateStatusByStatusIn(id,
                List.of(ErpSaleShipmentDO.STATUS_WAIT_LOAD, ErpSaleShipmentDO.STATUS_LOADED),
                new ErpSaleShipmentDO().setStatus(ErpSaleShipmentDO.STATUS_CANCELED));
        if (updateCount == 0) {
            throw exception(SALE_SHIPMENT_STATUS_INVALID, id);
        }
        // 2. 占用数量自动释放（守恒聚合排除已取消单，无需额外处理）
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateWaybill(Long id, String waybillNo) {
        // 1. 仅方式2、status ∈ {1,2,3} 可补录/更正
        ErpSaleShipmentDO shipment = validateShipmentExists(id);
        if (!Objects.equals(shipment.getDeliveryMethod(), 2)) {
            throw exception(SALE_SHIPMENT_DELIVERY_INFO_INVALID, "仅配送方式2(第三方物流托运)支持补录运单号");
        }
        if (!List.of(ErpSaleShipmentDO.STATUS_LOADED, ErpSaleShipmentDO.STATUS_TRANSIT,
                ErpSaleShipmentDO.STATUS_FINISHED).contains(shipment.getStatus())) {
            throw exception(SALE_SHIPMENT_STATUS_INVALID, id);
        }
        // 2. 只改 waybill_no 一个字段，不动状态机
        shipmentMapper.updateById(new ErpSaleShipmentDO().setId(id).setWaybillNo(waybillNo));
        // 3. 按同样单向规则回填 MES shippingNumber（失败只记日志不回滚）
        eventPublisher.publishEvent(new ErpSaleShipmentCarrierEvent(this)
                .setOutId(shipment.getOutId()).setOutNo(shipment.getOutNo())
                .setCarrierName(shipment.getCarrierName()).setWaybillNo(waybillNo));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateReturnNo(Long id, String returnNo) {
        // 1. 仅拒收(sign_result=3)的发运单可人工回填退货单号（仅追溯，不自动生成退货单）
        ErpSaleShipmentDO shipment = validateShipmentExists(id);
        if (ErpSaleShipmentDO.SIGN_RESULT_REJECTED != shipment.getSignResult()) {
            throw exception(SALE_SHIPMENT_RETURN_NO_NOT_ALLOWED);
        }
        // 2. 只改 return_no
        shipmentMapper.updateById(new ErpSaleShipmentDO().setId(id).setReturnNo(returnNo));
    }

    // ==================== VMI 寄售统计（方式3，只读聚合，严禁记账） ====================

    @Override
    public List<ErpSaleVmiStatsRespVO> getVmiStats() {
        // 1. 方式3 且 status ∈ {2在途, 3已完成} 的发运单
        List<ErpSaleShipmentDO> shipments = shipmentMapper.selectList(
                new cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX<ErpSaleShipmentDO>()
                        .eq(ErpSaleShipmentDO::getDeliveryMethod, 3)
                        .in(ErpSaleShipmentDO::getStatus,
                                ErpSaleShipmentDO.STATUS_TRANSIT, ErpSaleShipmentDO.STATUS_FINISHED));
        if (CollUtil.isEmpty(shipments)) {
            return Collections.emptyList();
        }
        // 2. 明细聚合：在途 = Σ(count - signed - rejected)（仅 status=2）；寄售库存 = Σ signed_count（仅 status=3）
        List<ErpSaleShipmentItemDO> items = shipmentItemMapper.selectListByShipmentIds(
                convertList(shipments, ErpSaleShipmentDO::getId));
        Map<Long, ErpSaleShipmentDO> shipmentMap = convertMap(shipments, ErpSaleShipmentDO::getId);
        Map<String, BigDecimal[]> statMap = new HashMap<>();
        for (ErpSaleShipmentItemDO item : items) {
            ErpSaleShipmentDO shipment = shipmentMap.get(item.getShipmentId());
            String key = item.getProductId() + ":" + shipment.getDestWarehouseId();
            BigDecimal[] stat = statMap.computeIfAbsent(key, k -> new BigDecimal[]{
                    BigDecimal.ZERO, BigDecimal.ZERO});
            if (ErpSaleShipmentDO.STATUS_TRANSIT == shipment.getStatus()) {
                BigDecimal notArrived = item.getCount().subtract(item.getSignedCount()).subtract(item.getRejectedCount());
                stat[0] = stat[0].add(notArrived.max(BigDecimal.ZERO));
            } else {
                stat[1] = stat[1].add(item.getSignedCount());
            }
        }
        // 3. 拼产品与中转仓名称
        Map<Long, cn.iocoder.yudao.module.erp.controller.admin.product.vo.product.ErpProductRespVO> productMap =
                productService.getProductVOMap(convertSet(items, ErpSaleShipmentItemDO::getProductId));
        Map<Long, ErpWarehouseDO> warehouseMap = warehouseService.getWarehouseMap(
                convertSet(shipments, ErpSaleShipmentDO::getDestWarehouseId));
        return statMap.entrySet().stream().map(entry -> {
            String[] keyParts = entry.getKey().split(":");
            Long productId = Long.valueOf(keyParts[0]);
            Long warehouseId = Long.valueOf(keyParts[1]);
            cn.iocoder.yudao.module.erp.controller.admin.product.vo.product.ErpProductRespVO product = productMap.get(productId);
            ErpWarehouseDO warehouse = warehouseMap.get(warehouseId);
            return new ErpSaleVmiStatsRespVO()
                    .setProductId(productId).setProductName(product != null ? product.getName() : null)
                    .setDestWarehouseId(warehouseId)
                    .setDestWarehouseName(warehouse != null ? warehouse.getName() : null)
                    .setConsignmentTransitCount(entry.getValue()[0])
                    .setConsignmentStockCount(entry.getValue()[1]);
        }).toList();
    }

    // ==================== 签收两级聚合回写 ====================

    /**
     * 两级聚合回写（平台定制，第六部分）：
     * 第一级（出库单）：全部未取消发运单 status=3 且未取消发运数量合计=出库数量时才重算——
     *   全部 sign_result=1 → 1已签收；有 2 无 3 → 2部分签收；有 3 或任一行 rejected>0 → 3含拒收；
     *   条件未满足时保持 0，不做中间态回写；signed_time 取最后完成的发运单 sign_time
     * 第二级（订单）：全部出库单 sign_status ≠ 0 时，有3取3、否则有2取2、否则 1
     * 严禁触碰 updateSaleOrderDeliveryStatus，delivery_status 口径一字不动
     */
    private void writeBackSignStatus(Long outId) {
        // 与建单、反审核共用出库单行锁。锁后按 READ_COMMITTED 读取已提交的发运结果。
        ErpSaleOutDO saleOut = saleOutMapper.selectByIdForUpdate(outId);
        if (saleOut == null) {
            throw exception(SALE_SHIPMENT_OUT_NOT_EXISTS);
        }
        // ---------- 第一级：出库单 ----------
        List<ErpSaleShipmentDO> shipments = shipmentMapper.selectListByOutId(outId,
                List.of(ErpSaleShipmentDO.STATUS_CANCELED));
        List<ErpSaleOutItemDO> outItems = saleOutItemMapper.selectListByOutId(outId);
        BigDecimal outTotalCount = outItems.stream()
                .map(ErpSaleOutItemDO::getCount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal shippedTotalCount = shipments.stream()
                .map(s -> s.getTotalCount() != null ? s.getTotalCount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        Integer outSignStatus = 0;
        LocalDateTime signedTime = null;
        if (CollUtil.isNotEmpty(shipments)
                && shipments.stream().allMatch(s -> ErpSaleShipmentDO.STATUS_FINISHED == s.getStatus())
                && shippedTotalCount.compareTo(outTotalCount) == 0) {
            List<ErpSaleShipmentItemDO> shipmentItems = shipmentItemMapper.selectListByShipmentIdIn(
                    convertList(shipments, ErpSaleShipmentDO::getId));
            boolean anyRejectedRow = shipmentItems.stream()
                    .anyMatch(item -> item.getRejectedCount().compareTo(BigDecimal.ZERO) > 0);
            boolean anySignResult2 = shipments.stream()
                    .anyMatch(s -> ErpSaleShipmentDO.SIGN_RESULT_PART_SIGNED == s.getSignResult());
            boolean anySignResult3 = shipments.stream()
                    .anyMatch(s -> ErpSaleShipmentDO.SIGN_RESULT_REJECTED == s.getSignResult());
            if (anySignResult3 || anyRejectedRow) {
                outSignStatus = 3;
            } else if (anySignResult2) {
                outSignStatus = 2;
            } else {
                outSignStatus = 1;
            }
            signedTime = shipments.stream()
                    .map(ErpSaleShipmentDO::getSignTime)
                    .filter(Objects::nonNull)
                    .max(LocalDateTime::compareTo).orElse(null);
        }
        ErpSaleOutDO outUpdate = new ErpSaleOutDO().setId(outId).setSignStatus(outSignStatus);
        if (outSignStatus != 0) {
            outUpdate.setSignedTime(signedTime);
        }
        saleOutMapper.updateById(outUpdate);

        // ---------- 第二级：销售订单 ----------
        if (saleOut.getOrderId() == null || saleOrderMapper.selectByIdForUpdate(saleOut.getOrderId()) == null) {
            return;
        }
        // 各出库单持有自己的行锁，订单锁内用普通读合并结果，避免再锁兄弟出库单。
        List<ErpSaleOutDO> orderOuts = saleOutMapper.selectListByOrderId(saleOut.getOrderId());
        Integer orderSignStatus = 0;
        boolean allNonZero = CollUtil.isNotEmpty(orderOuts) && orderOuts.stream()
                .allMatch(out -> out.getSignStatus() != null && out.getSignStatus() != 0);
        if (allNonZero) {
            boolean any3 = orderOuts.stream().anyMatch(out -> out.getSignStatus() == 3);
            boolean any2 = orderOuts.stream().anyMatch(out -> out.getSignStatus() == 2);
            orderSignStatus = any3 ? 3 : (any2 ? 2 : 1);
        }
        saleOrderMapper.updateById(new ErpSaleOrderDO().setId(saleOut.getOrderId())
                .setSignStatus(orderSignStatus));
    }

    // ==================== 节点辅助 ====================

    private Long insertActionNode(ErpSaleShipmentDO shipment, int nodeStatus, ErpSaleShipmentNodeCreateReqVO nodeReq,
                                   boolean terminalNode) {
        if (nodeReq == null) {
            return insertNodeAndRefreshCurrent(shipment, nodeStatus, systemNodeTime(), null, 2, null, terminalNode);
        }
        return insertNodeAndRefreshCurrent(shipment, nodeStatus, nodeReq.getOccurTime(),
                nodeReq.getLocation(), 1, nodeReq.getRemark(), terminalNode);
    }

    /** 节点时间落库精度为秒，系统动作时间同样按秒截断，避免四舍五入后超前于当前时间。 */
    private static LocalDateTime systemNodeTime() {
        return LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS);
    }

    /**
     * 插入节点并回写单头 current_node/current_node_time。
     * 里程碑 0-4 始终回写；5 部分签收 / 6 拒收 仅作为签收完成的终态（terminalNode=true）时回写，
     * 作为过程登记时只进时间线。5/6 大于任何里程碑，回写不会使单头回退。
     */
    private Long insertNodeAndRefreshCurrent(ErpSaleShipmentDO shipment, int nodeStatus,
                                             LocalDateTime occurTime, String location, int source, String remark,
                                             boolean terminalNode) {
        ErpSaleShipmentNodeDO node = new ErpSaleShipmentNodeDO()
                .setShipmentId(shipment.getId()).setShipmentNo(shipment.getNo())
                .setNodeStatus(nodeStatus).setOccurTime(occurTime)
                .setLocation(location).setRemark(remark).setSource(source);
        shipmentNodeMapper.insert(node);
        if (nodeStatus <= 4 || terminalNode) {
            writeCurrentNode(shipment.getId(), nodeStatus, occurTime);
        }
        return node.getId();
    }

    private ErpSaleShipmentDO validateShipmentExists(Long id) {
        ErpSaleShipmentDO shipment = shipmentMapper.selectById(id);
        if (shipment == null) {
            throw exception(SALE_SHIPMENT_NOT_EXISTS);
        }
        return shipment;
    }

    /**
     * 节点服务回调用：签收类节点（4/5/6）联动签收登记（同一事务，含两级回写）
     */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Long signForNode(ErpSaleShipmentNodeCreateReqVO reqVO) {
        ErpSaleShipmentSignReqVO signReqVO = new ErpSaleShipmentSignReqVO();
        signReqVO.setId(reqVO.getId());
        signReqVO.setSignPerson(reqVO.getSignPerson());
        signReqVO.setFinish(reqVO.getFinish());
        signReqVO.setItems(reqVO.getSignItems());
        return doSign(signReqVO, reqVO);
    }

    /**
     * 节点服务回调用：已装车节点驱动 0→1（自提联动全量签收）
     */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Long loadForNode(ErpSaleShipmentNodeCreateReqVO reqVO) {
        return doLoad(reqVO.getId(), reqVO);
    }

    /**
     * 节点服务回调用：已发运节点驱动 1→2（含 MES 回填事件）
     */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Long shipForNode(ErpSaleShipmentNodeCreateReqVO reqVO) {
        return doShip(reqVO.getId(), reqVO);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public ErpSaleShipmentDO lockShipmentForNode(Long id) {
        return lockShipment(id);
    }

    private ErpSaleShipmentDO lockShipment(Long id) {
        ErpSaleShipmentDO shipment = shipmentMapper.selectByIdForUpdate(id);
        if (shipment == null) {
            throw exception(SALE_SHIPMENT_NOT_EXISTS);
        }
        return shipment;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void updateCurrentNode(Long shipmentId, int nodeStatus, LocalDateTime occurTime) {
        if (nodeStatus > 4) {
            return;
        }
        writeCurrentNode(shipmentId, nodeStatus, occurTime);
    }

    private void writeCurrentNode(Long shipmentId, int nodeStatus, LocalDateTime occurTime) {
        shipmentMapper.updateById(new ErpSaleShipmentDO().setId(shipmentId)
                .setCurrentNode(nodeStatus).setCurrentNodeTime(occurTime));
    }

}
