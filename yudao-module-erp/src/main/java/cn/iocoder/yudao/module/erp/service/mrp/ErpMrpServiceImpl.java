package cn.iocoder.yudao.module.erp.service.mrp;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.erp.api.mes.ErpProductBomProvider;
import cn.iocoder.yudao.module.erp.api.mes.ErpWorkOrderPushProvider;
import cn.iocoder.yudao.module.erp.api.mes.dto.ErpWorkOrderPushResultDTO;
import cn.iocoder.yudao.module.erp.api.mes.dto.ErpProductBomComponentDTO;
import cn.iocoder.yudao.module.erp.controller.admin.mrp.vo.run.ErpMrpGenerateReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.mrp.vo.run.ErpMrpGenerateRespVO;
import cn.iocoder.yudao.module.erp.controller.admin.mrp.vo.run.ErpMrpRunPageReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.mrp.vo.suggestion.ErpMrpSuggestionPageReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.mrp.vo.suggestion.ErpMrpSuggestionUpdateCountReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.mrp.vo.convert.ErpMrpConvertPurchaseReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.mrp.vo.convert.ErpMrpConvertPurchaseRespVO;
import cn.iocoder.yudao.module.erp.controller.admin.mrp.vo.convert.ErpMrpConvertWorkOrderReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.mrp.vo.convert.ErpMrpConvertWorkOrderRespVO;
import cn.iocoder.yudao.module.erp.controller.admin.purchase.vo.order.ErpPurchaseOrderSaveReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.purchase.ErpPurchaseOrderDO;
import cn.iocoder.yudao.module.erp.service.purchase.ErpPurchaseOrderService;
import cn.iocoder.yudao.module.erp.dal.dataobject.mrp.ErpMrpRunDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.mrp.ErpMrpSuggestionDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.product.ErpProductDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.purchase.ErpPurchaseOrderDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOrderDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOrderItemDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.stock.ErpStockDO;
import cn.iocoder.yudao.module.erp.dal.mysql.mrp.ErpMrpRunMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.mrp.ErpMrpSuggestionMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.product.ErpProductMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.purchase.ErpPurchaseOrderItemMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.purchase.ErpPurchaseOrderMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleOrderItemMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleOrderMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.stock.ErpStockMapper;
import cn.iocoder.yudao.module.erp.dal.redis.no.ErpNoRedisDAO;
import cn.iocoder.yudao.module.erp.enums.ErpAuditStatus;
import cn.iocoder.yudao.module.erp.enums.mrp.ErpMrpRunStatusEnum;
import cn.iocoder.yudao.module.erp.enums.mrp.ErpMrpSuggestionStatusEnum;
import cn.iocoder.yudao.module.erp.enums.mrp.ErpMrpSuggestionTypeEnum;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.*;

/**
 * ERP MRP Service 实现
 *
 * 口径（定稿）：
 * 1. 毛需求 = 已审核（status=20）且未关闭销售订单行的未交付量（count − outCount）
 * 2. BOM 靠 mes_md_product_bom 展开（itemId=父件、bomItemId=子件、quantity=单件用量），
 *    父件/子件以物料编码标识，编码与 erp_product.bar_code 对齐（沿用 MES 桥接口径）
 * 3. 可用量 = Σ(erp_stock.count − reservedCount)；在途 = ErpPurchaseOrderItemMapper 的采购在途聚合
 * 4. 逐层净算：净需求 = 本层需求 − 可用 − 在途，>0 才出建议并按**净需求**展开下一层子件
 *    （故「需求 10、可用 3」得到净需求 7、子件用量按 7 累乘）；
 *    有 BOM 出工单建议，无 BOM 出请购建议
 * 5. BOM 图先做环检测与深度校验（报错指明物料），再逐层展开，避免运行中出现死循环
 * 6. 只读外部数据，只写 erp_mrp_run / erp_mrp_suggestion 两张表
 *
 * @author 智慧管理平台
 */
@Service
@Validated
@Slf4j
public class ErpMrpServiceImpl implements ErpMrpService {

    /**
     * BOM 展开层级上限（防御异常主数据，正常多级 BOM 很少超过 5 层）
     */
    private static final int MAX_BOM_DEPTH = 10;
    private static final int DEMAND_SCOPE_MAX = 255;
    private static final int SOURCE_ORDER_NOS_MAX = 512;

    @Resource
    private ErpMrpRunMapper mrpRunMapper;
    @Resource
    private ErpMrpSuggestionMapper mrpSuggestionMapper;

    @Resource
    private ErpSaleOrderMapper saleOrderMapper;
    @Resource
    private ErpSaleOrderItemMapper saleOrderItemMapper;
    @Resource
    private ErpProductMapper productMapper;
    @Resource
    private ErpStockMapper stockMapper;
    @Resource
    private ErpPurchaseOrderMapper purchaseOrderMapper;
    @Resource
    private ErpPurchaseOrderItemMapper purchaseOrderItemMapper;
    @Resource
    private ErpProductBomProvider productBomProvider;
    @Resource
    private ErpWorkOrderPushProvider workOrderPushProvider;
    @Resource
    private ErpPurchaseOrderService purchaseOrderService;
    @Resource
    private ErpNoRedisDAO noRedisDAO;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ErpMrpGenerateRespVO generate(ErpMrpGenerateReqVO reqVO) {
        // ========== 1. 归集毛需求：已审核未关闭订单行的未交付量 ==========
        List<ErpSaleOrderDO> orders = selectDemandOrders(reqVO.getOrderNos());
        Map<Long, BigDecimal> grossByProduct = new LinkedHashMap<>();
        Map<Long, Set<String>> sourceOrdersByProduct = new HashMap<>();
        if (CollUtil.isNotEmpty(orders)) {
            List<ErpSaleOrderItemDO> items = saleOrderItemMapper.selectListByOrderIds(
                    orders.stream().map(ErpSaleOrderDO::getId).collect(Collectors.toSet()));
            Map<Long, String> orderNoMap = new HashMap<>();
            orders.forEach(order -> orderNoMap.put(order.getId(), order.getNo()));
            for (ErpSaleOrderItemDO item : items) {
                BigDecimal open = nz(item.getCount()).subtract(nz(item.getOutCount()));
                if (open.compareTo(BigDecimal.ZERO) <= 0 || item.getProductId() == null) {
                    continue;
                }
                grossByProduct.merge(item.getProductId(), open, BigDecimal::add);
                sourceOrdersByProduct.computeIfAbsent(item.getProductId(), k -> new LinkedHashSet<>())
                        .add(orderNoMap.getOrDefault(item.getOrderId(), String.valueOf(item.getOrderId())));
            }
        }

        // ========== 2. 订单产品 → 物料编码（缺失则报错列明，不静默跳过） ==========
        Map<String, BigDecimal> grossByCode = new LinkedHashMap<>();
        Map<String, Set<String>> sourceOrdersByCode = new HashMap<>();
        Map<Long, ErpProductDO> productMap = loadProductsByIds(grossByProduct.keySet());
        List<String> unmapped = new ArrayList<>();
        for (Map.Entry<Long, BigDecimal> entry : grossByProduct.entrySet()) {
            ErpProductDO product = productMap.get(entry.getKey());
            if (product == null || StrUtil.isBlank(product.getBarCode())) {
                unmapped.add(product != null ? product.getName() + "(" + entry.getKey() + ")"
                        : String.valueOf(entry.getKey()));
                continue;
            }
            grossByCode.merge(product.getBarCode(), entry.getValue(), BigDecimal::add);
            sourceOrdersByCode.computeIfAbsent(product.getBarCode(), k -> new LinkedHashSet<>())
                    .addAll(sourceOrdersByProduct.getOrDefault(entry.getKey(), Collections.emptySet()));
        }
        if (CollUtil.isNotEmpty(unmapped)) {
            throw exception(MRP_ORDER_PRODUCT_NOT_MAPPED, String.join("、", unmapped));
        }
        if (CollUtil.isNotEmpty(grossByCode.keySet())) {
            Set<String> existing = productBomProvider.getExistingItemCodes(grossByCode.keySet());
            List<String> notInMes = grossByCode.keySet().stream().filter(code -> !existing.contains(code)).toList();
            if (CollUtil.isNotEmpty(notInMes)) {
                throw exception(MRP_ORDER_PRODUCT_NOT_MAPPED, String.join("、", notInMes));
            }
        }

        // ========== 3. 批次与建议（单批次事务） ==========
        List<String> scopeOrderNos = orders.stream().map(ErpSaleOrderDO::getNo).distinct().sorted().toList();
        String demandScope = truncate(String.join(",", scopeOrderNos), DEMAND_SCOPE_MAX);
        ErpMrpRunDO run = ErpMrpRunDO.builder()
                .no(noRedisDAO.generate(ErpNoRedisDAO.MRP_NO_PREFIX))
                .status(ErpMrpRunStatusEnum.SUGGESTED.getStatus())
                .demandScope(demandScope)
                .runTime(LocalDateTime.now())
                .remark(reqVO.getRemark())
                .build();
        mrpRunMapper.insert(run);
        // 同一需求范围重复运算：先作废历史批次的待确认建议，避免重复下单
        // L165：按订单号集合判断重叠，覆盖「先按 A+B 算、再单独按 A 重算」等子集场景
        voidPreviousPendingSuggestions(run.getId(), scopeOrderNos);

        // ========== 4. BOM 图校验 + 逐层净算与展开 ==========
        Map<String, List<ErpProductBomComponentDTO>> bomCache = discoverBom(grossByCode.keySet());
        validateBom(bomCache, grossByCode.keySet());
        Map<Long, BigDecimal> transitMap = loadTransitMap();
        List<ErpMrpSuggestionDO> suggestions = expandAndNet(grossByCode, sourceOrdersByCode, bomCache,
                transitMap, run.getId());

        if (CollUtil.isNotEmpty(suggestions)) {
            mrpSuggestionMapper.insertBatch(suggestions);
        } else {
            // 无建议时批次状态回退为「已计算」，便于区分「算了但没有缺口」
            ErpMrpRunDO updateObj = new ErpMrpRunDO();
            updateObj.setId(run.getId());
            updateObj.setStatus(ErpMrpRunStatusEnum.CALCULATED.getStatus());
            mrpRunMapper.updateById(updateObj);
        }

        ErpMrpGenerateRespVO respVO = new ErpMrpGenerateRespVO();
        respVO.setRunId(run.getId());
        respVO.setNo(run.getNo());
        respVO.setSuggestionCount(suggestions.size());
        respVO.setPurchaseCount((int) suggestions.stream()
                .filter(s -> ErpMrpSuggestionTypeEnum.PURCHASE_REQUEST.getType().equals(s.getSuggestionType())).count());
        respVO.setWorkOrderCount((int) suggestions.stream()
                .filter(s -> ErpMrpSuggestionTypeEnum.WORK_ORDER.getType().equals(s.getSuggestionType())).count());
        return respVO;
    }

    /**
     * 归集参与运算的销售订单：已审核 + 未关闭（可按单号过滤）
     */
    private List<ErpSaleOrderDO> selectDemandOrders(List<String> orderNos) {
        return saleOrderMapper.selectList(new LambdaQueryWrapperX<ErpSaleOrderDO>()
                .eq(ErpSaleOrderDO::getStatus, ErpAuditStatus.APPROVE.getStatus())
                .inIfPresent(ErpSaleOrderDO::getNo, orderNos)
                .and(w -> w.isNull(ErpSaleOrderDO::getClosed).or().eq(ErpSaleOrderDO::getClosed, false))
                .orderByAsc(ErpSaleOrderDO::getId));
    }

    /**
     * 逐层发现 BOM 子图：每层一次批量查询，结果缓存供校验与展开复用
     */
    private Map<String, List<ErpProductBomComponentDTO>> discoverBom(Collection<String> rootCodes) {
        Map<String, List<ErpProductBomComponentDTO>> cache = new HashMap<>();
        if (CollUtil.isEmpty(rootCodes)) {
            return cache;
        }
        Set<String> discovered = new HashSet<>(rootCodes);
        List<String> frontier = new ArrayList<>(rootCodes);
        while (CollUtil.isNotEmpty(frontier)) {
            Map<String, List<ErpProductBomComponentDTO>> loaded = productBomProvider.getBomComponentMap(frontier);
            List<String> next = new ArrayList<>();
            for (String code : frontier) {
                List<ErpProductBomComponentDTO> components = loaded.getOrDefault(code, Collections.emptyList());
                cache.put(code, components);
                for (ErpProductBomComponentDTO component : components) {
                    if (discovered.add(component.getComponentItemCode())) {
                        next.add(component.getComponentItemCode());
                    }
                }
            }
            frontier = next;
        }
        return cache;
    }

    /**
     * BOM 图校验：环引用与层级上限，报错指明物料
     */
    private void validateBom(Map<String, List<ErpProductBomComponentDTO>> bomCache, Collection<String> rootCodes) {
        for (String root : rootCodes) {
            dfsValidate(bomCache, root, new LinkedHashSet<>(), 0);
        }
    }

    private void dfsValidate(Map<String, List<ErpProductBomComponentDTO>> bomCache, String code,
                             Set<String> path, int depth) {
        if (path.contains(code)) {
            throw exception(MRP_BOM_CYCLE, code);
        }
        if (depth > MAX_BOM_DEPTH) {
            throw exception(MRP_BOM_DEPTH_EXCEED, MAX_BOM_DEPTH, code);
        }
        List<ErpProductBomComponentDTO> components = bomCache.get(code);
        if (CollUtil.isEmpty(components)) {
            return;
        }
        path.add(code);
        for (ErpProductBomComponentDTO component : components) {
            dfsValidate(bomCache, component.getComponentItemCode(), path, depth + 1);
        }
        path.remove(code);
    }

    /**
     * 逐层净算并展开：本层需求一次性批量取条码映射与库存，净需求 > 0 才出建议并展开子件
     */
    private List<ErpMrpSuggestionDO> expandAndNet(Map<String, BigDecimal> grossByCode,
                                                  Map<String, Set<String>> sourceOrdersByCode,
                                                  Map<String, List<ErpProductBomComponentDTO>> bomCache,
                                                  Map<Long, BigDecimal> transitMap, Long runId) {
        Map<String, ErpMrpSuggestionDO> suggestionByCode = new LinkedHashMap<>();
        if (CollUtil.isEmpty(grossByCode)) {
            return new ArrayList<>();
        }
        Map<String, BigDecimal> frontier = new LinkedHashMap<>(grossByCode);
        Map<String, Set<String>> frontierSources = new HashMap<>();
        for (Map.Entry<String, Set<String>> entry : sourceOrdersByCode.entrySet()) {
            frontierSources.put(entry.getKey(), new LinkedHashSet<>(entry.getValue()));
        }
        int depth = 0;
        while (CollUtil.isNotEmpty(frontier)) {
            if (depth > MAX_BOM_DEPTH) {
                throw exception(MRP_BOM_DEPTH_EXCEED, MAX_BOM_DEPTH, frontier.keySet().iterator().next());
            }
            Map<String, Long> productIdByCode = loadProductIdByBarCode(frontier.keySet());
            Map<Long, BigDecimal> availableMap = loadAvailableMap(
                    productIdByCode.values().stream().filter(Objects::nonNull).toList());
            Map<String, BigDecimal> next = new LinkedHashMap<>();
            Map<String, Set<String>> nextSources = new HashMap<>();
            for (Map.Entry<String, BigDecimal> entry : frontier.entrySet()) {
                String code = entry.getKey();
                BigDecimal demand = entry.getValue();
                Long productId = productIdByCode.get(code);
                BigDecimal available = productId != null
                        ? availableMap.getOrDefault(productId, BigDecimal.ZERO) : BigDecimal.ZERO;
                BigDecimal transit = productId != null
                        ? transitMap.getOrDefault(productId, BigDecimal.ZERO) : BigDecimal.ZERO;
                BigDecimal net = demand.subtract(available).subtract(transit);
                if (net.compareTo(BigDecimal.ZERO) <= 0) {
                    // 可用 + 在途已覆盖：不出建议，也不再展开子件
                    continue;
                }
                List<ErpProductBomComponentDTO> components = bomCache.getOrDefault(code, Collections.emptyList());
                boolean hasBom = CollUtil.isNotEmpty(components);
                Set<String> sources = frontierSources.getOrDefault(code, Collections.emptySet());
                mergeSuggestion(suggestionByCode, runId, code, productId, demand, available, transit, net,
                        hasBom, sources);
                if (!hasBom) {
                    continue;
                }
                for (ErpProductBomComponentDTO component : components) {
                    // 子件需求按「净需求 × 单件用量」展开
                    next.merge(component.getComponentItemCode(),
                            net.multiply(component.getQuantity()), BigDecimal::add);
                    nextSources.computeIfAbsent(component.getComponentItemCode(), k -> new LinkedHashSet<>())
                            .addAll(sources);
                }
            }
            frontier = next;
            frontierSources = nextSources;
            depth++;
        }
        return new ArrayList<>(suggestionByCode.values());
    }

    /**
     * 同一物料由多条路径命中时累加需求（可用/在途只在本层净算时扣减一次）
     */
    private void mergeSuggestion(Map<String, ErpMrpSuggestionDO> map, Long runId, String code, Long productId,
                                 BigDecimal demand, BigDecimal available, BigDecimal transit, BigDecimal net,
                                 boolean hasBom, Set<String> sources) {
        ErpMrpSuggestionDO existed = map.get(code);
        if (existed != null) {
            existed.setGrossCount(existed.getGrossCount().add(demand));
            existed.setNetCount(existed.getNetCount().add(net));
            existed.setSuggestCount(existed.getNetCount());
            existed.setSourceOrderNos(truncate(joinOrders(existed.getSourceOrderNos(), sources), SOURCE_ORDER_NOS_MAX));
            return;
        }
        map.put(code, ErpMrpSuggestionDO.builder()
                .runId(runId)
                .suggestionType(hasBom ? ErpMrpSuggestionTypeEnum.WORK_ORDER.getType()
                        : ErpMrpSuggestionTypeEnum.PURCHASE_REQUEST.getType())
                .productId(productId)
                .itemCode(code)
                .grossCount(demand)
                .stockAvailable(available)
                .transitCount(transit)
                .netCount(net)
                .suggestCount(net)
                .sourceOrderNos(truncate(String.join(",", new TreeSet<>(sources)), SOURCE_ORDER_NOS_MAX))
                .status(ErpMrpSuggestionStatusEnum.PENDING.getStatus())
                .build());
    }

    private String joinOrders(String existed, Set<String> sources) {
        Set<String> all = new TreeSet<>();
        if (StrUtil.isNotEmpty(existed)) {
            all.addAll(Arrays.asList(existed.split(",")));
        }
        all.addAll(sources);
        return String.join(",", all);
    }

    private Map<Long, ErpProductDO> loadProductsByIds(Collection<Long> productIds) {
        if (CollUtil.isEmpty(productIds)) {
            return Collections.emptyMap();
        }
        return productMapper.selectBatchIds(productIds).stream()
                .collect(Collectors.toMap(ErpProductDO::getId, p -> p, (a, b) -> a));
    }

    private Map<String, Long> loadProductIdByBarCode(Collection<String> itemCodes) {
        if (CollUtil.isEmpty(itemCodes)) {
            return Collections.emptyMap();
        }
        List<ErpProductDO> products = productMapper.selectList(
                new LambdaQueryWrapperX<ErpProductDO>().in(ErpProductDO::getBarCode, itemCodes));
        return products.stream().filter(p -> StrUtil.isNotBlank(p.getBarCode()))
                .collect(Collectors.toMap(ErpProductDO::getBarCode, ErpProductDO::getId, (a, b) -> a));
    }

    /**
     * 可用量：Σ(count − reservedCount)，按产品聚合；负数按 0 处理（超预留异常不反向冲减需求）
     */
    private Map<Long, BigDecimal> loadAvailableMap(Collection<Long> productIds) {
        if (CollUtil.isEmpty(productIds)) {
            return Collections.emptyMap();
        }
        List<ErpStockDO> stocks = stockMapper.selectList(
                new LambdaQueryWrapperX<ErpStockDO>().in(ErpStockDO::getProductId, productIds));
        Map<Long, BigDecimal> result = new HashMap<>();
        for (ErpStockDO stock : stocks) {
            BigDecimal available = nz(stock.getCount()).subtract(nz(stock.getReservedCount()));
            result.merge(stock.getProductId(), available, BigDecimal::add);
        }
        result.replaceAll((k, v) -> v.compareTo(BigDecimal.ZERO) < 0 ? BigDecimal.ZERO : v);
        return result;
    }

    /**
     * 采购在途：复用第③项 ErpPurchaseOrderItemMapper 的聚合口径（已审核采购订单 count − in_count）
     */
    private Map<Long, BigDecimal> loadTransitMap() {
        List<ErpPurchaseOrderDO> approveOrders = purchaseOrderMapper
                .selectListByStatus(ErpAuditStatus.APPROVE.getStatus());
        if (CollUtil.isEmpty(approveOrders)) {
            return Collections.emptyMap();
        }
        return purchaseOrderItemMapper.selectTransitCountMapByOrderIdIn(
                approveOrders.stream().map(ErpPurchaseOrderDO::getId)
                        .collect(Collectors.toSet()));
    }

    private void voidPreviousPendingSuggestions(Long currentRunId, Collection<String> currentOrderNos) {
        if (CollUtil.isEmpty(currentOrderNos)) {
            return;
        }
        Set<String> scope = new HashSet<>(currentOrderNos);
        List<Long> pendingIds = mrpSuggestionMapper.selectListByStatus(
                        ErpMrpSuggestionStatusEnum.PENDING.getStatus()).stream()
                .filter(s -> !Objects.equals(s.getRunId(), currentRunId))
                .filter(s -> intersects(s.getSourceOrderNos(), scope))
                .map(ErpMrpSuggestionDO::getId)
                .toList();
        if (CollUtil.isNotEmpty(pendingIds)) {
            mrpSuggestionMapper.updateStatusToVoidedByIds(pendingIds);
        }
    }

    /** 判断建议的来源订单串是否与本次需求范围有交集 */
    private static boolean intersects(String sourceOrderNos, Set<String> currentOrderNos) {
        if (StrUtil.isBlank(sourceOrderNos)) {
            return false;
        }
        for (String orderNo : sourceOrderNos.split(",")) {
            if (currentOrderNos.contains(orderNo.trim())) {
                return true;
            }
        }
        return false;
    }

    @Override
    public ErpMrpRunDO getRun(Long id) {
        ErpMrpRunDO run = mrpRunMapper.selectById(id);
        if (run == null) {
            throw exception(MRP_RUN_NOT_EXISTS);
        }
        return run;
    }

    @Override
    public PageResult<ErpMrpRunDO> getRunPage(ErpMrpRunPageReqVO reqVO) {
        return mrpRunMapper.selectPage(reqVO);
    }

    @Override
    public ErpMrpSuggestionDO getSuggestion(Long id) {
        ErpMrpSuggestionDO suggestion = mrpSuggestionMapper.selectById(id);
        if (suggestion == null) {
            throw exception(MRP_SUGGESTION_NOT_EXISTS);
        }
        return suggestion;
    }

    @Override
    public PageResult<ErpMrpSuggestionDO> getSuggestionPage(ErpMrpSuggestionPageReqVO reqVO) {
        return mrpSuggestionMapper.selectPage(reqVO);
    }

    @Override
    public void updateSuggestionCount(ErpMrpSuggestionUpdateCountReqVO reqVO) {
        ErpMrpSuggestionDO suggestion = getSuggestion(reqVO.getId());
        if (!ErpMrpSuggestionStatusEnum.PENDING.getStatus().equals(suggestion.getStatus())) {
            throw exception(MRP_SUGGESTION_STATUS_INVALID, suggestion.getId());
        }
        ErpMrpSuggestionDO updateObj = new ErpMrpSuggestionDO();
        updateObj.setId(reqVO.getId());
        updateObj.setSuggestCount(reqVO.getSuggestCount());
        mrpSuggestionMapper.updateById(updateObj);
    }

    @Override
    public void voidSuggestion(Long id) {
        ErpMrpSuggestionDO suggestion = getSuggestion(id);
        if (!ErpMrpSuggestionStatusEnum.PENDING.getStatus().equals(suggestion.getStatus())) {
            throw exception(MRP_SUGGESTION_STATUS_INVALID, suggestion.getId());
        }
        int updated = mrpSuggestionMapper.updateStatusById(id, ErpMrpSuggestionStatusEnum.VOIDED.getStatus());
        if (updated == 0) {
            // 并发下已被他人转单或作废
            throw exception(MRP_SUGGESTION_STATUS_INVALID, id);
        }
    }


    // ==================== 阶段 C：建议转正式单 ====================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ErpMrpConvertPurchaseRespVO convertToPurchaseOrder(ErpMrpConvertPurchaseReqVO reqVO) {
        ErpMrpSuggestionDO suggestion = getSuggestion(reqVO.getSuggestionId());
        if (!ErpMrpSuggestionStatusEnum.PENDING.getStatus().equals(suggestion.getStatus())) {
            throw exception(MRP_SUGGESTION_STATUS_INVALID, suggestion.getId());
        }
        if (!ErpMrpSuggestionTypeEnum.PURCHASE_REQUEST.getType().equals(suggestion.getSuggestionType())) {
            throw exception(MRP_CONVERT_TYPE_INVALID, suggestion.getId());
        }
        if (suggestion.getProductId() == null) {
            throw exception(MRP_SUGGESTION_PRODUCT_MISSING, suggestion.getId());
        }
        ErpProductDO product = productMapper.selectById(suggestion.getProductId());
        if (product == null) {
            throw exception(MRP_SUGGESTION_PRODUCT_MISSING, suggestion.getId());
        }
        // 走既有建单路径：生成未审核（草稿）采购订单，价格取产品采购价，缺价则为空（不默认 0）
        ErpPurchaseOrderSaveReqVO saveReqVO = new ErpPurchaseOrderSaveReqVO();
        saveReqVO.setSupplierId(reqVO.getSupplierId());
        saveReqVO.setAccountId(reqVO.getAccountId());
        saveReqVO.setOrderTime(LocalDateTime.now());
        saveReqVO.setRemark(StrUtil.isBlank(reqVO.getRemark())
                ? "MRP 请购建议转单：" + suggestion.getItemCode() : reqVO.getRemark());
        ErpPurchaseOrderSaveReqVO.Item item = new ErpPurchaseOrderSaveReqVO.Item();
        item.setProductId(product.getId());
        item.setProductUnitId(product.getUnitId());
        item.setCount(suggestion.getSuggestCount());
        item.setProductPrice(product.getPurchasePrice());
        saveReqVO.setItems(List.of(item));
        Long orderId = purchaseOrderService.createPurchaseOrder(saveReqVO);

        ErpPurchaseOrderDO order = purchaseOrderMapper.selectById(orderId);
        String orderNo = order != null ? order.getNo() : null;
        // 条件更新兜底：并发下已被他人转单/作废则回滚刚创建的采购订单
        int updated = mrpSuggestionMapper.updateStatusToConverted(suggestion.getId(), truncate(orderNo, 32));
        if (updated == 0) {
            throw exception(MRP_SUGGESTION_STATUS_INVALID, suggestion.getId());
        }
        ErpMrpConvertPurchaseRespVO respVO = new ErpMrpConvertPurchaseRespVO();
        respVO.setOrderId(orderId);
        respVO.setOrderNo(orderNo);
        return respVO;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ErpMrpConvertWorkOrderRespVO convertToWorkOrder(ErpMrpConvertWorkOrderReqVO reqVO) {
        ErpMrpSuggestionDO suggestion = getSuggestion(reqVO.getSuggestionId());
        if (!ErpMrpSuggestionStatusEnum.PENDING.getStatus().equals(suggestion.getStatus())) {
            throw exception(MRP_SUGGESTION_STATUS_INVALID, suggestion.getId());
        }
        if (!ErpMrpSuggestionTypeEnum.WORK_ORDER.getType().equals(suggestion.getSuggestionType())) {
            throw exception(MRP_CONVERT_TYPE_INVALID, suggestion.getId());
        }
        // 来源订单必须在该建议的需求来源中，避免把别的订单的剩余需求一起下推
        ErpSaleOrderDO order = saleOrderMapper.selectById(reqVO.getOrderId());
        Set<String> sourceNos = new HashSet<>();
        if (StrUtil.isNotEmpty(suggestion.getSourceOrderNos())) {
            sourceNos.addAll(Arrays.asList(suggestion.getSourceOrderNos().split(",")));
        }
        if (order == null || !sourceNos.contains(order.getNo())) {
            throw exception(MRP_WORK_ORDER_ORDER_MISMATCH, order != null ? order.getNo() : reqVO.getOrderId());
        }
        // 复用 MES 既有桥接入口：行锁串行化 + 剩余量口径，天然防超推与重复下推
        ErpWorkOrderPushResultDTO pushResult = workOrderPushProvider.pushBySaleOrder(order.getId());
        if (CollUtil.isEmpty(pushResult.getWorkOrderCodes())) {
            throw exception(MRP_WORK_ORDER_PUSH_EMPTY);
        }
        String bizNo = truncate(pushResult.getWorkOrderCodes().get(0), 32);
        int updated = mrpSuggestionMapper.updateStatusToConverted(suggestion.getId(), bizNo);
        if (updated == 0) {
            throw exception(MRP_SUGGESTION_STATUS_INVALID, suggestion.getId());
        }
        ErpMrpConvertWorkOrderRespVO respVO = new ErpMrpConvertWorkOrderRespVO();
        respVO.setCreatedCount(pushResult.getCreatedCount());
        respVO.setSkippedCount(pushResult.getSkippedCount());
        respVO.setWorkOrderCodes(pushResult.getWorkOrderCodes());
        respVO.setBizNo(bizNo);
        return respVO;
    }

    private static BigDecimal nz(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

}
