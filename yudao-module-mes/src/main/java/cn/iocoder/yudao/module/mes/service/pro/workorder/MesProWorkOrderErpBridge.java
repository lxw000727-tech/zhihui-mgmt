package cn.iocoder.yudao.module.mes.service.pro.workorder;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.module.erp.api.event.ErpSaleOrderFlowCheckEvent;
import cn.iocoder.yudao.module.erp.dal.dataobject.product.ErpProductDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpCustomerDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOrderDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOrderItemDO;
import cn.iocoder.yudao.module.erp.service.product.ErpProductService;
import cn.iocoder.yudao.module.erp.service.sale.ErpCustomerService;
import cn.iocoder.yudao.module.erp.service.sale.ErpSaleOrderService;
import cn.iocoder.yudao.module.mes.controller.admin.md.client.vo.MesMdClientPageReqVO;
import cn.iocoder.yudao.module.mes.controller.admin.pro.workorder.vo.MesProWorkOrderErpBridgeRespVO;
import cn.iocoder.yudao.module.mes.controller.admin.pro.workorder.vo.MesProWorkOrderSaveReqVO;
import cn.iocoder.yudao.module.mes.dal.dataobject.md.client.MesMdClientDO;
import cn.iocoder.yudao.module.mes.dal.dataobject.md.item.MesMdItemDO;
import cn.iocoder.yudao.module.mes.dal.dataobject.md.item.MesMdProductBomDO;
import cn.iocoder.yudao.module.mes.dal.dataobject.pro.workorder.MesProWorkOrderDO;
import cn.iocoder.yudao.module.mes.dal.mysql.pro.workorder.MesProWorkOrderMapper;
import cn.iocoder.yudao.module.mes.enums.md.autocode.MesMdAutoCodeRuleCodeEnum;
import cn.iocoder.yudao.module.mes.enums.pro.MesProWorkOrderSourceTypeEnum;
import cn.iocoder.yudao.module.mes.enums.pro.MesProWorkOrderStatusEnum;
import cn.iocoder.yudao.module.mes.enums.pro.MesProWorkOrderTypeEnum;
import cn.iocoder.yudao.module.mes.service.md.autocode.MesMdAutoCodeRecordService;
import cn.iocoder.yudao.module.mes.service.md.client.MesMdClientService;
import cn.iocoder.yudao.module.mes.service.md.item.MesMdItemService;
import cn.iocoder.yudao.module.mes.service.md.item.MesMdProductBomService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.framework.common.util.collection.CollectionUtils.convertList;
import static cn.iocoder.yudao.framework.common.util.collection.CollectionUtils.convertSet;
import static cn.iocoder.yudao.module.mes.enums.ErrorCodeConstants.PRO_WORK_ORDER_ERP_ITEM_NOT_MATCH;
import static cn.iocoder.yudao.module.mes.enums.ErrorCodeConstants.PRO_WORK_ORDER_ERP_ORDER_CLOSE_HAS_UNFINISHED;
import static cn.iocoder.yudao.module.mes.enums.ErrorCodeConstants.PRO_WORK_ORDER_ERP_ORDER_NO_ITEMS;
import static cn.iocoder.yudao.module.mes.enums.ErrorCodeConstants.PRO_WORK_ORDER_ERP_ORDER_UNAPPROVE_HAS_NOT_CANCELED;

/**
 * ERP 销售订单 → MES 生产工单桥接
 *
 * 业务流转（智慧管理平台）：
 * ERP 销售订单审核通过 → 人工确认下推 → 按订单行生成 MES 生产工单
 * （工单 orderSourceType = ERP_SALE_ORDER，orderSourceCode = ERP 订单号，可追溯）
 *
 * 物料匹配规则：erp_product.bar_code = mes_md_item.code（两套主数据通过编码对齐）
 * 防重复：同订单行已存在未取消工单时，按已生成工单数量扣减，生成剩余数量；已足额则跳过
 *
 * @author 智慧管理平台
 */
@Service
@Validated
@Slf4j
public class MesProWorkOrderErpBridge {

    @Resource
    private ErpSaleOrderService saleOrderService;
    @Resource
    private ErpProductService productService;
    @Resource
    private ErpCustomerService customerService;
    @Resource
    private MesMdItemService itemService;
    @Resource
    private MesMdProductBomService productBomService;
    @Resource
    private MesMdClientService clientService;
    @Resource
    private MesMdAutoCodeRecordService autoCodeRecordService;
    @Resource
    private MesProWorkOrderService workOrderService;
    @Resource
    private MesProWorkOrderMapper workOrderMapper;

    /**
     * 根据 ERP 销售订单生成生产工单
     *
     * @param orderId ERP 销售订单编号
     * @return 生成结果（生成数量/跳过数量/工单编码）
     */
    @Transactional(rollbackFor = Exception.class)
    public MesProWorkOrderErpBridgeRespVO createWorkOrdersFromSaleOrder(Long orderId) {
        log.info("[createWorkOrdersFromSaleOrder][开始下推工单，orderId={}]", orderId);
        // 1. 校验订单已审核（流转铁律 R1：未审核订单不允许生成工单）
        // 加 FOR UPDATE 行锁串行化同一订单的并发下推：防超推不能靠"先查后写"（两个事务会读到相同的已下推数量），
        // 必须让后到事务等先到事务提交后再计算剩余量
        ErpSaleOrderDO order = saleOrderService.validateSaleOrderForUpdate(orderId);
        // 2. 校验订单行
        List<ErpSaleOrderItemDO> orderItems = saleOrderService.getSaleOrderItemListByOrderId(orderId);
        if (CollUtil.isEmpty(orderItems)) {
            throw exception(PRO_WORK_ORDER_ERP_ORDER_NO_ITEMS);
        }
        log.info("[createWorkOrdersFromSaleOrder][orderId={} orderNo={} 订单行数={}]",
                orderId, order.getNo(), orderItems.size());

        // 2.1 逐行取产品、匹配 MES 物料：每行只查一次并按下标缓存，步骤 3 与 5.1/5.2 全部复用（避免重复查库）
        List<ErpProductDO> lineProducts = new ArrayList<>(orderItems.size());
        List<MesMdItemDO> matchedItems = new ArrayList<>(orderItems.size());
        for (ErpSaleOrderItemDO orderItem : orderItems) {
            ErpProductDO product = productService.getProduct(orderItem.getProductId());
            lineProducts.add(product);
            matchedItems.add(matchMesItem(product));
        }

        // 3. 物料匹配（erp_product.bar_code = mes_md_item.code），任一行匹配不到则整体失败
        String customerName = getCustomerName(order.getCustomerId());
        Long clientId = matchClientId(customerName);
        List<String> unmatchedProducts = new ArrayList<>();
        for (int i = 0; i < orderItems.size(); i++) {
            if (matchedItems.get(i) == null) {
                unmatchedProducts.add(getProductBarCode(lineProducts.get(i), orderItems.get(i)));
            }
        }
        if (CollUtil.isNotEmpty(unmatchedProducts)) {
            throw exception(PRO_WORK_ORDER_ERP_ITEM_NOT_MATCH, order.getNo(),
                    String.join("、", unmatchedProducts));
        }

        // 4. 查询该订单已生成的工单（未取消），用于防重与剩余数量计算
        List<MesProWorkOrderDO> existWorkOrders = workOrderMapper.selectListByOrderSourceCode(order.getNo()).stream()
                .filter(workOrder -> MesProWorkOrderSourceTypeEnum.ERP_SALE_ORDER.getType().equals(workOrder.getOrderSourceType()))
                .filter(workOrder -> !MesProWorkOrderStatusEnum.CANCELED.getStatus().equals(workOrder.getStatus()))
                .toList();
        // 4.1 逐行剩余量：先按产品汇总已推量，再按订单行顺序分配；同产品多行共用一份已推池，不会被反复扣减（L43）
        //     查池键必须用 MES 物料 id（与工单 productId 同一空间），不能用 ERP 产品 id
        List<BigDecimal> lineRemaining = calcRemainingQuantityList(orderItems, matchedItems, existWorkOrders);

        // 5. 按订单行生成工单
        List<String> workOrderCodes = new ArrayList<>();
        int skippedCount = 0;
        // 5.1 创建工单前，判定本次会生成工单的物料 BOM 是否为空（无 BOM 的产品，生成的工单 BOM 会静默为空，清单透出便于补录主数据）：
        //     预扫描订单行按剩余量过滤，再按产品去重（LinkedHashMap 保留订单行首次出现顺序）
        Map<Long, MesMdItemDO> createItems = new LinkedHashMap<>();
        for (int i = 0; i < orderItems.size(); i++) {
            if (lineRemaining.get(i).compareTo(BigDecimal.ZERO) > 0) {
                createItems.putIfAbsent(matchedItems.get(i).getId(), matchedItems.get(i));
            }
        }
        Set<Long> hasBomItemIds = createItems.isEmpty() ? Collections.emptySet() : convertSet(
                productBomService.getProductBomListByItemIds(createItems.keySet()), MesMdProductBomDO::getItemId);
        List<String> noBomProducts = convertList(createItems.values(),
                item -> "[" + item.getCode() + "] " + item.getName(),
                item -> !hasBomItemIds.contains(item.getId()));

        // 5.2 按订单行创建工单（编号走自动编码规则，来源可追溯）
        for (int i = 0; i < orderItems.size(); i++) {
            MesMdItemDO mesItem = matchedItems.get(i);
            BigDecimal remaining = lineRemaining.get(i);
            if (remaining.compareTo(BigDecimal.ZERO) <= 0) {
                skippedCount++;
                continue;
            }
            MesProWorkOrderSaveReqVO createReqVO = new MesProWorkOrderSaveReqVO()
                    .setCode(autoCodeRecordService.generateAutoCode(MesMdAutoCodeRuleCodeEnum.PRO_WORK_ORDER_CODE.getCode()))
                    .setName("【销售订单】" + order.getNo() + " " + mesItem.getName())
                    .setType(MesProWorkOrderTypeEnum.SELF.getType())
                    .setOrderSourceType(MesProWorkOrderSourceTypeEnum.ERP_SALE_ORDER.getType())
                    .setOrderSourceCode(order.getNo())
                    .setProductId(mesItem.getId())
                    .setQuantity(remaining)
                    .setClientId(clientId)
                    .setRequestDate(order.getOrderTime() != null ? order.getOrderTime() : LocalDateTime.now())
                    .setRemark("由 ERP 销售订单 " + order.getNo() + " 下推生成");
            workOrderService.createWorkOrder(createReqVO);
            workOrderCodes.add(createReqVO.getCode());
        }
        log.info("[createWorkOrdersFromSaleOrder][下推完成，orderNo={} 生成工单={} skippedCount={} 无BOM产品={}]",
                order.getNo(), workOrderCodes, skippedCount, noBomProducts);
        return new MesProWorkOrderErpBridgeRespVO()
                .setCreatedCount(workOrderCodes.size())
                .setSkippedCount(skippedCount)
                .setWorkOrderCodes(workOrderCodes)
                .setNoBomProducts(noBomProducts);
    }

    /**
     * ERP 销售订单关闭/反审核前的否决校验（同步事件、同事务，抛异常即阻断本次流转）
     *
     * 关闭：存在未完工（草稿/已确认）的下推工单 → 阻断
     * 反审核：存在未取消的下推工单 → 阻断
     *
     * 工单必须用当前读（FOR UPDATE）查询：发布方已持有订单行锁，监听器同事务运行，
     * 普通 SELECT 读事务快照会漏掉并发下推事务在锁等待期间已提交的工单，导致阻断失效；
     * 锁顺序固定为「订单行 → 工单」，与下推路径一致，不得反转，也不得在监听器内另开事务。
     */
    @EventListener
    public void validateSaleOrderFlow(ErpSaleOrderFlowCheckEvent event) {
        // 0. 契约守卫（fail-closed）：发布方未设置 type / orderNo 属程序错误，不是业务错误，必须立即失败
        //    不允许降级为业务错误码，不允许吞异常；绝不允许 type 异常时落入反审核分支、orderNo 异常时空查放行
        if (event.getType() == null || StrUtil.isBlank(event.getOrderNo())) {
            log.error("[validateSaleOrderFlow][流转校验事件契约破坏，type={} orderId={} orderNo={}]",
                    event.getType(), event.getOrderId(), event.getOrderNo());
            throw new IllegalStateException("销售订单流转校验事件缺失必要字段："
                    + (event.getType() == null ? "type " : "")
                    + (StrUtil.isBlank(event.getOrderNo()) ? "orderNo" : ""));
        }
        // 1. 当前读查工单（FOR UPDATE）：监听器与发布方同事务，普通 SELECT 读的是事务快照，
        //    看不到并发下推事务在锁等待期间已提交的工单，校验会失效；此处必须当前读
        List<MesProWorkOrderDO> workOrders = workOrderMapper.selectListByOrderSourceCodeForUpdate(
                event.getOrderNo(), MesProWorkOrderSourceTypeEnum.ERP_SALE_ORDER.getType());
        if (CollUtil.isEmpty(workOrders)) {
            return;
        }
        if (event.getType() == ErpSaleOrderFlowCheckEvent.Type.CLOSE) {
            List<String> unfinishedCodes = workOrders.stream()
                    .filter(workOrder -> !MesProWorkOrderStatusEnum.FINISHED.getStatus().equals(workOrder.getStatus())
                            && !MesProWorkOrderStatusEnum.CANCELED.getStatus().equals(workOrder.getStatus()))
                    .map(MesProWorkOrderDO::getCode)
                    .toList();
            if (CollUtil.isNotEmpty(unfinishedCodes)) {
                log.warn("[validateSaleOrderFlow][阻断订单关闭，orderNo={} type={} 未完工工单={}]",
                        event.getOrderNo(), event.getType(), unfinishedCodes);
                throw exception(PRO_WORK_ORDER_ERP_ORDER_CLOSE_HAS_UNFINISHED,
                        event.getOrderNo(), String.join("、", unfinishedCodes));
            }
        } else if (event.getType() == ErpSaleOrderFlowCheckEvent.Type.UNAPPROVE) {
            List<String> notCanceledCodes = workOrders.stream()
                    .filter(workOrder -> !MesProWorkOrderStatusEnum.CANCELED.getStatus().equals(workOrder.getStatus()))
                    .map(MesProWorkOrderDO::getCode)
                    .toList();
            if (CollUtil.isNotEmpty(notCanceledCodes)) {
                log.warn("[validateSaleOrderFlow][阻断订单反审核，orderNo={} type={} 未取消工单={}]",
                        event.getOrderNo(), event.getType(), notCanceledCodes);
                throw exception(PRO_WORK_ORDER_ERP_ORDER_UNAPPROVE_HAS_NOT_CANCELED,
                        event.getOrderNo(), String.join("、", notCanceledCodes));
            }
        } else {
            // 枚举新增了类型但监听器未同步处理：同属程序错误，fail-closed
            throw new IllegalStateException("未知的销售订单流转类型：" + event.getType());
        }
    }

    private MesMdItemDO matchMesItem(ErpProductDO product) {
        if (product == null || product.getBarCode() == null) {
            return null;
        }
        return itemService.getItemByCode(product.getBarCode());
    }

    /**
     * 计算逐行剩余可生成数量（与 orderItems 下标对齐）
     *
     * 口径：先按产品汇总已推量（未取消工单数量合计），再按订单行顺序分配——每行先被该产品的剩余已推量覆盖，
     * 被覆盖的部分不再生成，未被覆盖的部分才生成；分配后扣减该产品的剩余已推量。
     * 恒等式：每产品总生成量 = max(0, 该产品行数量合计 - 该产品已推合计)。
     *
     * 旧口径用「每行数量 - 该产品已推合计」，同产品多行会对同一份已推量重复扣减，导致少推（L43）。
     *
     * id 空间：工单的 productId 落的是 MES 物料 id（创建时 .setProductId(mesItem.getId())），
     * 而订单行的 productId 是 ERP 产品 id；两套主数据仅靠 erp_product.bar_code = mes_md_item.code 关联，
     * 主键无相等保证。因此查池键统一取已匹配的 MES 物料 id（matchedItems 与 orderItems 下标对齐）：
     * 否则查池 miss 时 covered 恒为 0，整行数量会被重复下推（静默超推）；
     * 某行 ERP id 恰等于另一产品的 MES id 时，还会跨产品错配扣减。
     */
    private List<BigDecimal> calcRemainingQuantityList(List<ErpSaleOrderItemDO> orderItems,
                                                       List<MesMdItemDO> matchedItems,
                                                       List<MesProWorkOrderDO> existWorkOrders) {
        // 1. 按产品汇总已推量（待分配），键为 MES 物料 id
        Map<Long, BigDecimal> unassignedPushed = new HashMap<>();
        for (MesProWorkOrderDO workOrder : existWorkOrders) {
            BigDecimal quantity = workOrder.getQuantity() != null ? workOrder.getQuantity() : BigDecimal.ZERO;
            unassignedPushed.merge(workOrder.getProductId(), quantity, BigDecimal::add);
        }
        // 2. 按订单行顺序逐行分配已推量
        List<BigDecimal> lineRemaining = new ArrayList<>(orderItems.size());
        for (int i = 0; i < orderItems.size(); i++) {
            BigDecimal lineCount = orderItems.get(i).getCount() != null
                    ? orderItems.get(i).getCount() : BigDecimal.ZERO;
            Long itemId = matchedItems.get(i).getId();
            BigDecimal pushed = unassignedPushed.getOrDefault(itemId, BigDecimal.ZERO);
            BigDecimal covered = pushed.min(lineCount);
            lineRemaining.add(lineCount.subtract(covered));
            unassignedPushed.put(itemId, pushed.subtract(covered));
        }
        return lineRemaining;
    }

    private String getProductBarCode(ErpProductDO product, ErpSaleOrderItemDO orderItem) {
        return product != null && product.getBarCode() != null ? product.getBarCode() : "未知产品#" + orderItem.getProductId();
    }

    private String getCustomerName(Long customerId) {
        if (customerId == null) {
            return null;
        }
        ErpCustomerDO customer = customerService.getCustomer(customerId);
        return customer != null ? customer.getName() : null;
    }

    /**
     * 按客户名称精确匹配 MES 客户，匹配不到返回 null（工单客户字段可空，不阻断生成）
     */
    private Long matchClientId(String customerName) {
        if (customerName == null || customerName.isEmpty()) {
            return null;
        }
        MesMdClientPageReqVO pageReqVO = new MesMdClientPageReqVO();
        pageReqVO.setName(customerName);
        pageReqVO.setPageSize(1);
        List<MesMdClientDO> clients = clientService.getClientPage(pageReqVO).getList();
        return clients.stream()
                .filter(client -> customerName.equals(client.getName()))
                .findFirst()
                .map(MesMdClientDO::getId)
                .orElse(null);
    }

}
