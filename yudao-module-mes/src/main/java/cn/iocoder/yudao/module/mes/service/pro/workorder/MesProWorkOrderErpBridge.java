package cn.iocoder.yudao.module.mes.service.pro.workorder;

import cn.hutool.core.collection.CollUtil;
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
 * 业务流转（拓普）：
 * ERP 销售订单审核通过 → 人工确认下推 → 按订单行生成 MES 生产工单
 * （工单 orderSourceType = ERP_SALE_ORDER，orderSourceCode = ERP 订单号，可追溯）
 *
 * 物料匹配规则：erp_product.bar_code = mes_md_item.code（两套主数据通过编码对齐）
 * 防重复：同订单行已存在未取消工单时，按已生成工单数量扣减，生成剩余数量；已足额则跳过
 *
 * @author 拓普定制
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
        // 1. 校验订单已审核（流转铁律 R1：未审核订单不允许生成工单）
        // 加 FOR UPDATE 行锁串行化同一订单的并发下推：防超推不能靠"先查后写"（两个事务会读到相同的已下推数量），
        // 必须让后到事务等先到事务提交后再计算剩余量
        ErpSaleOrderDO order = saleOrderService.validateSaleOrderForUpdate(orderId);
        // 2. 校验订单行
        List<ErpSaleOrderItemDO> orderItems = saleOrderService.getSaleOrderItemListByOrderId(orderId);
        if (CollUtil.isEmpty(orderItems)) {
            throw exception(PRO_WORK_ORDER_ERP_ORDER_NO_ITEMS);
        }

        // 3. 物料匹配（erp_product.bar_code = mes_md_item.code），任一行匹配不到则整体失败
        String customerName = getCustomerName(order.getCustomerId());
        Long clientId = matchClientId(customerName);
        List<String> unmatchedProducts = new ArrayList<>();
        for (ErpSaleOrderItemDO orderItem : orderItems) {
            if (matchMesItem(order, orderItem) == null) {
                unmatchedProducts.add(getProductBarCode(orderItem));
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

        // 5. 按订单行生成工单
        List<String> workOrderCodes = new ArrayList<>();
        int skippedCount = 0;
        // 5.1 创建工单前，判定本次会生成工单的物料 BOM 是否为空（无 BOM 的产品，生成的工单 BOM 会静默为空，清单透出便于补录主数据）：
        //     预扫描订单行按剩余量过滤，再按产品去重（LinkedHashMap 保留订单行首次出现顺序）
        Map<Long, MesMdItemDO> createItems = new LinkedHashMap<>();
        for (ErpSaleOrderItemDO orderItem : orderItems) {
            MesMdItemDO mesItem = matchMesItem(order, orderItem);
            if (calcRemainingQuantity(orderItem, mesItem, existWorkOrders).compareTo(BigDecimal.ZERO) > 0) {
                createItems.putIfAbsent(mesItem.getId(), mesItem);
            }
        }
        Set<Long> hasBomItemIds = createItems.isEmpty() ? Collections.emptySet() : convertSet(
                productBomService.getProductBomListByItemIds(createItems.keySet()), MesMdProductBomDO::getItemId);
        List<String> noBomProducts = convertList(createItems.values(),
                item -> "[" + item.getCode() + "] " + item.getName(),
                item -> !hasBomItemIds.contains(item.getId()));

        // 5.2 按订单行创建工单（编号走自动编码规则，来源可追溯）
        for (ErpSaleOrderItemDO orderItem : orderItems) {
            MesMdItemDO mesItem = matchMesItem(order, orderItem);
            BigDecimal remaining = calcRemainingQuantity(orderItem, mesItem, existWorkOrders);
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
     */
    @EventListener
    public void validateSaleOrderFlow(ErpSaleOrderFlowCheckEvent event) {
        List<MesProWorkOrderDO> workOrders = workOrderMapper.selectListByOrderSourceCode(event.getOrderNo()).stream()
                .filter(workOrder -> MesProWorkOrderSourceTypeEnum.ERP_SALE_ORDER.getType()
                        .equals(workOrder.getOrderSourceType()))
                .toList();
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
                throw exception(PRO_WORK_ORDER_ERP_ORDER_CLOSE_HAS_UNFINISHED,
                        event.getOrderNo(), String.join("、", unfinishedCodes));
            }
        } else {
            List<String> notCanceledCodes = workOrders.stream()
                    .filter(workOrder -> !MesProWorkOrderStatusEnum.CANCELED.getStatus().equals(workOrder.getStatus()))
                    .map(MesProWorkOrderDO::getCode)
                    .toList();
            if (CollUtil.isNotEmpty(notCanceledCodes)) {
                throw exception(PRO_WORK_ORDER_ERP_ORDER_UNAPPROVE_HAS_NOT_CANCELED,
                        event.getOrderNo(), String.join("、", notCanceledCodes));
            }
        }
    }

    private MesMdItemDO matchMesItem(ErpSaleOrderDO order, ErpSaleOrderItemDO orderItem) {
        ErpProductDO product = productService.getProduct(orderItem.getProductId());
        if (product == null || product.getBarCode() == null) {
            return null;
        }
        return itemService.getItemByCode(product.getBarCode());
    }

    /**
     * 计算订单行剩余可生成数量 = 订单行数量 - 该产品已生成未取消工单数量合计
     */
    private BigDecimal calcRemainingQuantity(ErpSaleOrderItemDO orderItem, MesMdItemDO mesItem,
                                             List<MesProWorkOrderDO> existWorkOrders) {
        BigDecimal existQuantity = existWorkOrders.stream()
                .filter(workOrder -> mesItem.getId().equals(workOrder.getProductId()))
                .map(MesProWorkOrderDO::getQuantity)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return orderItem.getCount().subtract(existQuantity);
    }

    private String getProductBarCode(ErpSaleOrderItemDO orderItem) {
        ErpProductDO product = productService.getProduct(orderItem.getProductId());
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
