package cn.iocoder.yudao.module.erp.service.raw;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.pojo.PageParam;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.common.util.number.MoneyUtils;
import cn.iocoder.yudao.framework.common.util.object.BeanUtils;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.module.erp.controller.admin.raw.vo.customeritem.ErpCustomerItemMapPageReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.raw.vo.customeritem.ErpCustomerItemMapRespVO;
import cn.iocoder.yudao.module.erp.controller.admin.raw.vo.customeritem.ErpCustomerItemMapSaveReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.raw.vo.order.*;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.order.ErpSaleOrderSaveReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.product.ErpProductDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.raw.ErpCustomerItemMapDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.raw.ErpRawOrderConvertMapDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.raw.ErpRawOrderDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.raw.ErpRawOrderItemDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpCustomerDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOrderDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOrderItemDO;
import cn.iocoder.yudao.module.erp.dal.mysql.product.ErpProductMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.raw.ErpCustomerItemMapMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.raw.ErpRawOrderConvertMapMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.raw.ErpRawOrderItemMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.raw.ErpRawOrderMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpCustomerMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleOrderItemMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleOrderMapper;
import cn.iocoder.yudao.module.erp.enums.raw.ErpRawOrderDocTypeEnum;
import cn.iocoder.yudao.module.erp.enums.raw.ErpRawOrderItemStatusEnum;
import cn.iocoder.yudao.module.erp.enums.raw.ErpRawOrderStatusEnum;
import cn.iocoder.yudao.module.erp.service.product.ErpProductService;
import cn.iocoder.yudao.module.erp.service.sale.ErpCustomerService;
import cn.iocoder.yudao.module.erp.service.sale.ErpSaleOrderService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.*;

/**
 * ERP 原始订单 Service 实现（C2）
 *
 * 关键约束：
 * 1. 守恒：原始行数量 = 已转有效量 + 未转可转量 + 已取消/关闭量；转换前用行级条件 UPDATE 做闸门（0 行即回滚）
 * 2. 幂等：映射表 idempotency_key 唯一索引兜底，重复提交返回首次生成的系统单
 * 3. 价格：客户参考价只提示，成交价必须显式传入且 > 0，缺价拦截
 * 4. 客户：转换前 validateCustomer（不存在/冻结拦截），不在转换里建客户
 * 5. 追溯：销售订单行 source_item_id 冗余原始行 id；系统单可反查原始单
 * 6. 版本：接收/受控修正均生成新版本快照；已转行不可直改；系统单只提示差异、不自动联动
 * 7. 信用：转换事务内先锁客户行（SELECT ... FOR UPDATE），再按“由原始单转出且已审核未关闭”的系统单累计已用额度；
 *    credit_limit 为 NULL 不控制，为 0 视为零额度（任何正金额转换都会被拦截）。
 *
 * @author 智慧管理平台
 */
@Service
@Validated
@Slf4j
public class ErpRawOrderServiceImpl implements ErpRawOrderService {

    private static final BigDecimal ZERO = BigDecimal.ZERO;

    @Resource
    private ErpRawOrderMapper rawOrderMapper;
    @Resource
    private ErpRawOrderItemMapper rawOrderItemMapper;
    @Resource
    private ErpRawOrderConvertMapMapper convertMapMapper;
    @Resource
    private ErpCustomerItemMapMapper customerItemMapMapper;

    @Resource
    private ErpCustomerService customerService;
    @Resource
    private ErpCustomerMapper customerMapper;
    @Resource
    private ErpProductService productService;
    @Resource
    private ErpProductMapper productMapper;
    @Resource
    private ErpSaleOrderService saleOrderService;
    @Resource
    private ErpSaleOrderMapper saleOrderMapper;
    @Resource
    private ErpSaleOrderItemMapper saleOrderItemMapper;

    // ==================== 接收 / 修正 ====================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long receiveRawOrder(ErpRawOrderSaveReqVO reqVO) {
        validateDocType(reqVO.getDocType());
        validateCustomerExistsOnly(reqVO.getCustomerId());
        String customerNo = StrUtil.trim(reqVO.getCustomerNo());
        validateItems(reqVO.getItems());
        ErpRawOrderDO latest = rawOrderMapper.selectLatestByBiz(reqVO.getCustomerId(), customerNo, reqVO.getDocType());
        int version = latest == null ? 1 : ObjectUtil.defaultIfNull(latest.getVersion(), 0) + 1;

        ErpRawOrderDO rawOrder = BeanUtils.toBean(reqVO, ErpRawOrderDO.class, o -> o
                .setId(null).setCustomerNo(customerNo).setVersion(version)
                .setStatus(ErpRawOrderStatusEnum.PENDING.getStatus())
                .setReceivedTime(reqVO.getReceivedTime() != null ? reqVO.getReceivedTime() : LocalDateTime.now()));
        rawOrderMapper.insert(rawOrder);
        insertItems(rawOrder.getId(), reqVO.getItems());
        return rawOrder.getId();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long reviseRawOrder(ErpRawOrderSaveReqVO reqVO) {
        ErpRawOrderDO old = validateRawOrderExists(reqVO.getId());
        if (!ErpRawOrderStatusEnum.PENDING.getStatus().equals(old.getStatus())) {
            throw exception(RAW_ORDER_STATUS_NOT_ALLOW, old.getCustomerNo() + " v" + old.getVersion());
        }
        if (reqVO.getExpectedVersion() != null && !reqVO.getExpectedVersion().equals(old.getVersion())) {
            throw exception(RAW_ORDER_VERSION_MISMATCH, reqVO.getExpectedVersion(), old.getVersion());
        }
        if (reqVO.getFileUrl() != null && !Objects.equals(reqVO.getFileUrl(), old.getFileUrl())) {
            throw exception(RAW_ORDER_FILE_IMMUTABLE);
        }
        if (!Objects.equals(reqVO.getCustomerId(), old.getCustomerId())
                || !Objects.equals(reqVO.getDocType(), old.getDocType())) {
            throw exception(RAW_ORDER_STATUS_NOT_ALLOW, "客户/单据类型不可变更");
        }
        ErpCustomerDO customer = validateCustomerExistsOnly(old.getCustomerId());
        validateItems(reqVO.getItems());

        ErpRawOrderDO latest = rawOrderMapper.selectLatestByBiz(old.getCustomerId(),
                old.getCustomerNo(), old.getDocType());
        int nextVersion = (latest != null ? ObjectUtil.defaultIfNull(latest.getVersion(), 0)
                : ObjectUtil.defaultIfNull(old.getVersion(), 0)) + 1;
        ErpRawOrderDO newVersion = BeanUtils.toBean(old, ErpRawOrderDO.class, o -> o
                .setId(null).setVersion(nextVersion)
                .setSourceChannel(reqVO.getSourceChannel())
                .setFileUrl(old.getFileUrl())
                .setReceivedTime(reqVO.getReceivedTime() != null ? reqVO.getReceivedTime() : LocalDateTime.now())
                .setRemark(reqVO.getRemark())
                .setStatus(ErpRawOrderStatusEnum.PENDING.getStatus()));
        rawOrderMapper.insert(newVersion);
        insertItems(newVersion.getId(), reqVO.getItems());
        log.info("[reviseRawOrder][客户({}) 单号({}) 由 v{} 修正为 v{}，操作人={}]",
                customer.getName(), old.getCustomerNo(), old.getVersion(), newVersion.getVersion(), getUserId());
        return newVersion.getId();
    }

    private void insertItems(Long rawOrderId, List<ErpRawOrderSaveReqVO.Item> items) {
        List<ErpRawOrderItemDO> list = new ArrayList<>(items.size());
        int index = 0;
        for (ErpRawOrderSaveReqVO.Item item : items) {
            index++;
            list.add(ErpRawOrderItemDO.builder()
                    .rawOrderId(rawOrderId)
                    .lineNo(item.getLineNo() != null ? item.getLineNo() : index)
                    .customerItemCode(StrUtil.trim(item.getCustomerItemCode()))
                    .productId(item.getProductId())
                    .quantity(item.getQuantity())
                    .customerPrice(item.getCustomerPrice())
                    .deliveryDate(item.getDeliveryDate())
                    .status(ErpRawOrderItemStatusEnum.PENDING.getStatus())
                    .build());
        }
        rawOrderItemMapper.insertBatch(list);
    }

    private void validateItems(List<ErpRawOrderSaveReqVO.Item> items) {
        if (CollUtil.isEmpty(items)) {
            throw exception(RAW_ORDER_STATUS_NOT_ALLOW, "明细为空");
        }
        Set<Long> productIds = items.stream().map(ErpRawOrderSaveReqVO.Item::getProductId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        if (!productIds.isEmpty()) {
            productService.validProductList(productIds);
        }
        for (ErpRawOrderSaveReqVO.Item item : items) {
            if (item.getQuantity() == null || item.getQuantity().compareTo(ZERO) <= 0) {
                throw exception(RAW_ORDER_QUANTITY_POSITIVE, StrUtil.blankToDefault(item.getCustomerItemCode(), "?"));
            }
        }
    }

    private void validateDocType(Integer docType) {
        if (!ErpRawOrderDocTypeEnum.isValid(docType)) {
            throw exception(RAW_ORDER_DOCTYPE_INVALID, docType);
        }
    }

    // ==================== 查询 ====================

    @Override
    public ErpRawOrderRespVO getRawOrder(Long id) {
        ErpRawOrderDO rawOrder = validateRawOrderExists(id);
        return buildRespList(Collections.singletonList(rawOrder)).get(0);
    }

    @Override
    public PageResult<ErpRawOrderRespVO> getRawOrderPage(ErpRawOrderPageReqVO pageReqVO) {
        PageResult<ErpRawOrderDO> pageResult = rawOrderMapper.selectPage(pageReqVO);
        if (CollUtil.isEmpty(pageResult.getList())) {
            return PageResult.empty(pageResult.getTotal());
        }
        return new PageResult<>(buildRespList(pageResult.getList()), pageResult.getTotal());
    }

    @Override
    public PageResult<ErpRawOrderRespVO> getOverdueRawOrderPage(Integer days, PageParam pageParam) {
        int overdueDays = days == null || days < 1 ? 7 : days;
        LocalDateTime deadline = LocalDateTime.now().minusDays(overdueDays);
        PageResult<ErpRawOrderDO> pageResult = rawOrderMapper.selectPage(pageParam,
                new cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX<ErpRawOrderDO>()
                        .in(ErpRawOrderDO::getStatus, ErpRawOrderStatusEnum.PENDING.getStatus(),
                                ErpRawOrderStatusEnum.PARTIAL.getStatus())
                        .le(ErpRawOrderDO::getReceivedTime, deadline)
                        .orderByAsc(ErpRawOrderDO::getReceivedTime));
        if (CollUtil.isEmpty(pageResult.getList())) {
            return PageResult.empty(pageResult.getTotal());
        }
        return new PageResult<>(buildRespList(pageResult.getList()), pageResult.getTotal());
    }

    private List<ErpRawOrderRespVO> buildRespList(List<ErpRawOrderDO> rawOrders) {
        List<Long> orderIds = rawOrders.stream().map(ErpRawOrderDO::getId).collect(Collectors.toList());
        List<ErpRawOrderItemDO> allItems = rawOrderItemMapper.selectListByRawOrderIds(orderIds);
        List<Long> itemIds = allItems.stream().map(ErpRawOrderItemDO::getId).collect(Collectors.toList());
        Map<Long, BigDecimal> convertedMap = getConvertedQuantityMap(itemIds);
        List<ErpRawOrderConvertMapDO> allMaps = itemIds.isEmpty() ? Collections.emptyList()
                : convertMapMapper.selectListByRawItemIds(itemIds);
        Map<Long, List<ErpRawOrderConvertMapDO>> mapsByItem = allMaps.stream()
                .collect(Collectors.groupingBy(ErpRawOrderConvertMapDO::getRawItemId));
        Map<Long, String> orderNoMap = getSaleOrderNoMap(allMaps);
        Map<Long, List<ErpRawOrderItemDO>> itemsByOrder = allItems.stream()
                .collect(Collectors.groupingBy(ErpRawOrderItemDO::getRawOrderId));
        Set<Long> productIds = allItems.stream().map(ErpRawOrderItemDO::getProductId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> productNameMap = productIds.isEmpty() ? Collections.emptyMap()
                : productService.getProductVOMap(productIds).entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, e -> e.getValue().getName()));
        Map<Long, String> productBarCodeMap = productIds.isEmpty() ? Collections.emptyMap()
                : productService.getProductVOMap(productIds).entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, e -> StrUtil.nullToEmpty(e.getValue().getBarCode())));
        Map<Long, ErpCustomerDO> customerMap = customerService.getCustomerMap(
                rawOrders.stream().map(ErpRawOrderDO::getCustomerId).collect(Collectors.toSet()));

        List<ErpRawOrderRespVO> result = new ArrayList<>(rawOrders.size());
        for (ErpRawOrderDO rawOrder : rawOrders) {
            ErpRawOrderRespVO vo = BeanUtils.toBean(rawOrder, ErpRawOrderRespVO.class);
            ErpCustomerDO customer = customerMap.get(rawOrder.getCustomerId());
            vo.setCustomerName(customer != null ? customer.getName() : null);
            List<ErpRawOrderRespVO.Item> itemVOs = new ArrayList<>();
            for (ErpRawOrderItemDO item : itemsByOrder.getOrDefault(rawOrder.getId(), Collections.emptyList())) {
                ErpRawOrderRespVO.Item itemVO = BeanUtils.toBean(item, ErpRawOrderRespVO.Item.class);
                itemVO.setProductName(productNameMap.get(item.getProductId()));
                itemVO.setProductBarCode(productBarCodeMap.get(item.getProductId()));
                BigDecimal converted = convertedMap.getOrDefault(item.getId(), ZERO);
                itemVO.setConvertedQuantity(converted);
                itemVO.setRemainingQuantity(item.getQuantity().subtract(converted).max(ZERO));
                List<ErpRawOrderConvertMapDO> maps = mapsByItem.getOrDefault(item.getId(), Collections.emptyList())
                        .stream().filter(m -> m.getSaleOrderId() != null && m.getConvertedCount().compareTo(ZERO) > 0)
                        .collect(Collectors.toList());
                itemVO.setConvertedOrderCount((int) maps.stream().map(ErpRawOrderConvertMapDO::getSaleOrderId).distinct().count());
                itemVO.setConvertedOrderNos(maps.stream().map(ErpRawOrderConvertMapDO::getSaleOrderId).distinct()
                        .map(orderNoMap::get).filter(Objects::nonNull).collect(Collectors.joining(",")));
                itemVOs.add(itemVO);
            }
            vo.setItems(itemVOs);
            result.add(vo);
        }
        return result;
    }

    private Map<Long, BigDecimal> getConvertedQuantityMap(Collection<Long> itemIds) {
        if (CollUtil.isEmpty(itemIds)) {
            return Collections.emptyMap();
        }
        Map<Long, BigDecimal> result = new HashMap<>();
        for (Map<String, Object> row : rawOrderItemMapper.sumConvertedByRawItemIds(itemIds)) {
            Object id = row.get("rawItemId");
            Object converted = row.get("converted");
            if (id != null && converted != null) {
                result.put(Long.valueOf(id.toString()), new BigDecimal(converted.toString()));
            }
        }
        return result;
    }

    private Map<Long, String> getSaleOrderNoMap(List<ErpRawOrderConvertMapDO> maps) {
        Set<Long> orderIds = maps.stream().map(ErpRawOrderConvertMapDO::getSaleOrderId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        if (orderIds.isEmpty()) {
            return Collections.emptyMap();
        }
        return saleOrderMapper.selectByIds(orderIds).stream()
                .collect(Collectors.toMap(ErpSaleOrderDO::getId, ErpSaleOrderDO::getNo));
    }

    // ==================== 转换 ====================

    @Override
    @Transactional(rollbackFor = Exception.class, isolation = Isolation.READ_COMMITTED)
    public Long convertRawOrder(ErpRawOrderConvertReqVO reqVO) {
        if (StrUtil.isBlank(reqVO.getIdempotencyKey())) {
            throw exception(RAW_ORDER_IDEMPOTENCY_REQUIRED);
        }
        String key = reqVO.getIdempotencyKey().trim();
        // 快速幂等：已完成则直接返回首次结果
        ErpRawOrderConvertMapDO firstMap = convertMapMapper.selectByIdempotencyKey(key);
        if (firstMap != null && firstMap.getSaleOrderId() != null) {
            return firstMap.getSaleOrderId();
        }

        ErpRawOrderDO rawOrder = validateRawOrderExists(reqVO.getRawOrderId());
        if (!ErpRawOrderStatusEnum.PENDING.getStatus().equals(rawOrder.getStatus())
                && !ErpRawOrderStatusEnum.PARTIAL.getStatus().equals(rawOrder.getStatus())) {
            throw exception(RAW_ORDER_STATUS_NOT_ALLOW, rawOrder.getCustomerNo() + " v" + rawOrder.getVersion());
        }
        // 客户不存在/冻结在此拦截；不在转换里建客户
        customerService.validateCustomer(rawOrder.getCustomerId());

        Map<Long, ErpRawOrderItemDO> rawItemMap = rawOrderItemMapper.selectListByRawOrderId(rawOrder.getId())
                .stream().collect(Collectors.toMap(ErpRawOrderItemDO::getId, Function.identity()));
        if (CollUtil.isEmpty(reqVO.getItems())) {
            throw exception(RAW_ORDER_STATUS_NOT_ALLOW, "转换明细为空");
        }
        // L134：同一请求内禁止同一原始行重复出现。守恒闸门 lockForConvert 只统计已落库映射行，
        // 本请求的映射行到步骤 5 才插入（预留 converted_count=0），重复行会让两遍闸门都读到已转=0 而超转。
        Set<Long> requestRawItemIds = new HashSet<>();
        for (ErpRawOrderConvertReqVO.Item item : reqVO.getItems()) {
            if (!requestRawItemIds.add(item.getRawItemId())) {
                throw exception(RAW_ORDER_DUPLICATE_ITEM, item.getRawItemId());
            }
        }
        // 1. 逐行校验：归属 / 数量 / 物料匹配 / 成交价
        for (ErpRawOrderConvertReqVO.Item item : reqVO.getItems()) {
            ErpRawOrderItemDO rawItem = rawItemMap.get(item.getRawItemId());
            if (rawItem == null) {
                throw exception(RAW_ORDER_ITEM_ORDER_MISMATCH, item.getRawItemId(), rawOrder.getId());
            }
            if (item.getQuantity() == null || item.getQuantity().compareTo(ZERO) <= 0) {
                throw exception(RAW_ORDER_QUANTITY_POSITIVE, rawItem.getCustomerItemCode());
            }
            if (rawItem.getProductId() == null) {
                throw exception(RAW_ORDER_CUSTOMER_ITEM_UNMATCHED, rawItem.getCustomerItemCode());
            }
            if (item.getProductPrice() == null || item.getProductPrice().compareTo(ZERO) <= 0) {
                throw exception(RAW_ORDER_PRICE_REQUIRED, rawItem.getCustomerItemCode());
            }
        }

        // 1.5 信用额度：先锁客户行（串行化并发转换），再校验“已用 + 本次”是否超额
        ErpCustomerDO lockedCustomer = customerMapper.selectByIdForUpdate(rawOrder.getCustomerId());
        if (lockedCustomer == null) {
            throw exception(CUSTOMER_NOT_EXISTS);
        }
        validateCreditLimit(lockedCustomer, calculateConvertAmount(reqVO));

        // 2. 幂等预留：先占唯一键，重复提交在这里被唯一索引挡下，避免重复建系统单
        ErpRawOrderConvertReqVO.Item firstItem = reqVO.getItems().get(0);
        ErpRawOrderConvertMapDO reservation = ErpRawOrderConvertMapDO.builder()
                .rawItemId(firstItem.getRawItemId()).convertedCount(ZERO)
                .idempotencyKey(key).convertTime(LocalDateTime.now()).convertUserId(getUserId())
                .build();
        try {
            convertMapMapper.insert(reservation);
        } catch (DuplicateKeyException e) {
            ErpRawOrderConvertMapDO existing = convertMapMapper.selectByIdempotencyKey(key);
            if (existing != null && existing.getSaleOrderId() != null) {
                log.warn("[convertRawOrder][幂等键({})重复提交，返回首次结果 {}]", key, existing.getSaleOrderId());
                return existing.getSaleOrderId();
            }
            throw exception(RAW_ORDER_CONVERT_DUPLICATE, key);
        }

        // 3. 行级条件更新闸门（已转 + 本次 <= 原始量），0 行即回滚
        for (ErpRawOrderConvertReqVO.Item item : reqVO.getItems()) {
            int updated = rawOrderItemMapper.lockForConvert(item.getRawItemId(), item.getQuantity());
            if (updated == 0) {
                ErpRawOrderItemDO rawItem = rawItemMap.get(item.getRawItemId());
                BigDecimal converted = nz(rawOrderItemMapper.sumConvertedByRawItemId(item.getRawItemId()));
                throw exception(RAW_ORDER_OVER_CONVERT, rawItem.getCustomerItemCode(),
                        rawItem.getQuantity(), converted, item.getQuantity());
            }
        }

        // 4. 生成系统销售订单（成交价显式传入，客户参考价不作默认）
        ErpSaleOrderSaveReqVO saleOrderReq = new ErpSaleOrderSaveReqVO();
        saleOrderReq.setCustomerId(rawOrder.getCustomerId());
        saleOrderReq.setOrderTime(reqVO.getOrderTime());
        saleOrderReq.setAccountId(reqVO.getAccountId());
        saleOrderReq.setSaleUserId(reqVO.getSaleUserId());
        saleOrderReq.setDiscountPercent(reqVO.getDiscountPercent() != null ? reqVO.getDiscountPercent() : ZERO);
        saleOrderReq.setRemark(StrUtil.isBlank(reqVO.getRemark()) ? "原始单转换 " + rawOrder.getCustomerNo() : reqVO.getRemark());
        saleOrderReq.setItems(new ArrayList<>());
        for (ErpRawOrderConvertReqVO.Item item : reqVO.getItems()) {
            ErpRawOrderItemDO rawItem = rawItemMap.get(item.getRawItemId());
            ErpSaleOrderSaveReqVO.Item saleItem = new ErpSaleOrderSaveReqVO.Item();
            saleItem.setProductId(rawItem.getProductId());
            saleItem.setProductPrice(item.getProductPrice());
            saleItem.setCount(item.getQuantity());
            saleItem.setTaxPercent(item.getTaxPercent());
            saleItem.setRemark(item.getRemark());
            saleItem.setSourceItemId(rawItem.getId());
            saleOrderReq.getItems().add(saleItem);
        }
        Long saleOrderId = saleOrderService.createSaleOrder(saleOrderReq);

        // 5. 回填映射（首行复用幂等预留行，其余行 key 追加行号）
        Map<Long, Long> sourceToSaleItemId = saleOrderItemMapper.selectListByOrderId(saleOrderId).stream()
                .filter(o -> o.getSourceItemId() != null)
                .collect(Collectors.toMap(ErpSaleOrderItemDO::getSourceItemId, ErpSaleOrderItemDO::getId, (a, b) -> a));
        LocalDateTime now = LocalDateTime.now();
        Long userId = getUserId();
        reservation.setRawItemId(firstItem.getRawItemId())
                .setSaleOrderId(saleOrderId)
                .setSaleOrderItemId(sourceToSaleItemId.get(firstItem.getRawItemId()))
                .setConvertedCount(firstItem.getQuantity())
                .setConvertTime(now).setConvertUserId(userId);
        convertMapMapper.updateById(reservation);
        for (int i = 1; i < reqVO.getItems().size(); i++) {
            ErpRawOrderConvertReqVO.Item item = reqVO.getItems().get(i);
            convertMapMapper.insert(ErpRawOrderConvertMapDO.builder()
                    .rawItemId(item.getRawItemId()).saleOrderId(saleOrderId)
                    .saleOrderItemId(sourceToSaleItemId.get(item.getRawItemId()))
                    .convertedCount(item.getQuantity()).convertTime(now).convertUserId(userId)
                    .idempotencyKey(key + "#" + item.getRawItemId())
                    .build());
        }

        // 6. 回写行/单状态
        recalcItemStatuses(reqVO.getItems().stream().map(ErpRawOrderConvertReqVO.Item::getRawItemId)
                .collect(Collectors.toSet()));
        recalcRawOrderStatus(rawOrder.getId());
        return saleOrderId;
    }

    /**
     * 计算本次转换生成的系统销售订单金额（与 ErpSaleOrderServiceImpl#calculateTotalPrice 同口径）：
     * Σ(单价×数量) + Σ 税额 - 优惠金额；优惠率默认 0。
     */
    BigDecimal calculateConvertAmount(ErpRawOrderConvertReqVO reqVO) {
        BigDecimal productTotal = ZERO;
        BigDecimal taxTotal = ZERO;
        for (ErpRawOrderConvertReqVO.Item item : reqVO.getItems()) {
            BigDecimal line = MoneyUtils.priceMultiply(item.getProductPrice(), item.getQuantity());
            if (line == null) {
                continue;
            }
            productTotal = productTotal.add(line);
            if (item.getTaxPercent() != null) {
                BigDecimal tax = MoneyUtils.priceMultiplyPercent(line, item.getTaxPercent());
                if (tax != null) {
                    taxTotal = taxTotal.add(tax);
                }
            }
        }
        BigDecimal total = productTotal.add(taxTotal);
        BigDecimal discountPercent = reqVO.getDiscountPercent() != null ? reqVO.getDiscountPercent() : ZERO;
        BigDecimal discount = MoneyUtils.priceMultiplyPercent(total, discountPercent);
        return discount != null ? total.subtract(discount) : total;
    }

    /**
     * 校验客户信用额度（转换事务内调用，客户行已 FOR UPDATE 锁定）。
     * - credit_limit 为 NULL：不控制（放行）
     * - credit_limit 为 0：零额度，任何正金额转换都会被拦截
     * 已用 = 该客户由原始订单转出、且已审核未关闭的系统销售订单 total_price 累计。
     */
    void validateCreditLimit(ErpCustomerDO customer, BigDecimal currentAmount) {
        BigDecimal limit = customer.getCreditLimit();
        if (limit == null) {
            return;
        }
        BigDecimal used = nz(rawOrderMapper.selectConvertedSaleOrderTotalByCustomer(customer.getId()));
        BigDecimal after = used.add(currentAmount);
        if (after.compareTo(limit) > 0) {
            throw exception(RAW_ORDER_CREDIT_LIMIT_EXCEEDED, customer.getName(), limit, used, currentAmount);
        }
    }

    private void recalcItemStatuses(Collection<Long> rawItemIds) {
        for (Long rawItemId : rawItemIds) {
            ErpRawOrderItemDO item = rawOrderItemMapper.selectById(rawItemId);
            if (item == null) {
                continue;
            }
            BigDecimal converted = nz(rawOrderItemMapper.sumConvertedByRawItemId(rawItemId));
            Integer status;
            if (converted.compareTo(ZERO) <= 0) {
                status = ErpRawOrderItemStatusEnum.PENDING.getStatus();
            } else if (converted.compareTo(item.getQuantity()) >= 0) {
                status = ErpRawOrderItemStatusEnum.CONVERTED.getStatus();
            } else {
                status = ErpRawOrderItemStatusEnum.PARTIAL.getStatus();
            }
            rawOrderItemMapper.updateStatusById(rawItemId, status);
        }
    }

    private void recalcRawOrderStatus(Long rawOrderId) {
        ErpRawOrderDO rawOrder = rawOrderMapper.selectById(rawOrderId);
        if (rawOrder == null || ErpRawOrderStatusEnum.CLOSED.getStatus().equals(rawOrder.getStatus())
                || ErpRawOrderStatusEnum.VOIDED.getStatus().equals(rawOrder.getStatus())) {
            return;
        }
        rawOrderMapper.updateById(new ErpRawOrderDO().setId(rawOrderId)
                .setStatus(calculateRawOrderStatus(rawOrderItemMapper.selectListByRawOrderId(rawOrderId))));
    }

    private Integer calculateRawOrderStatus(List<ErpRawOrderItemDO> items) {
        if (CollUtil.isEmpty(items)) {
            return ErpRawOrderStatusEnum.PENDING.getStatus();
        }
        boolean allConverted = items.stream().allMatch(i ->
                ErpRawOrderItemStatusEnum.CONVERTED.getStatus().equals(i.getStatus()));
        if (allConverted) {
            return ErpRawOrderStatusEnum.CONVERTED.getStatus();
        }
        boolean anyConverted = items.stream().anyMatch(i ->
                ErpRawOrderItemStatusEnum.PARTIAL.getStatus().equals(i.getStatus())
                        || ErpRawOrderItemStatusEnum.CONVERTED.getStatus().equals(i.getStatus()));
        return anyConverted ? ErpRawOrderStatusEnum.PARTIAL.getStatus() : ErpRawOrderStatusEnum.PENDING.getStatus();
    }

    // ==================== 关闭 / 作废 / 重开 ====================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ErpRawOrderCloseRespVO closeRawOrder(Long id) {
        ErpRawOrderDO rawOrder = validateRawOrderExists(id);
        if (ErpRawOrderStatusEnum.VOIDED.getStatus().equals(rawOrder.getStatus())) {
            throw exception(RAW_ORDER_STATUS_NOT_ALLOW, rawOrder.getCustomerNo() + " v" + rawOrder.getVersion());
        }
        if (!ErpRawOrderStatusEnum.CLOSED.getStatus().equals(rawOrder.getStatus())) {
            rawOrderMapper.updateById(new ErpRawOrderDO().setId(id)
                    .setStatus(ErpRawOrderStatusEnum.CLOSED.getStatus()));
        }
        ErpRawOrderCloseRespVO resp = new ErpRawOrderCloseRespVO();
        resp.setId(rawOrder.getId()).setCustomerNo(rawOrder.getCustomerNo())
                .setVersion(rawOrder.getVersion()).setStatus(ErpRawOrderStatusEnum.CLOSED.getStatus());
        resp.setPendingSaleOrders(getPendingSaleOrders(id));
        return resp;
    }

    private List<ErpRawOrderCloseRespVO.PendingSaleOrder> getPendingSaleOrders(Long rawOrderId) {
        List<ErpRawOrderItemDO> items = rawOrderItemMapper.selectListByRawOrderId(rawOrderId);
        if (CollUtil.isEmpty(items)) {
            return Collections.emptyList();
        }
        List<ErpRawOrderConvertMapDO> maps = convertMapMapper.selectListByRawItemIds(
                items.stream().map(ErpRawOrderItemDO::getId).collect(Collectors.toSet()));
        Set<Long> orderIds = maps.stream().filter(m -> m.getSaleOrderId() != null
                        && m.getConvertedCount().compareTo(ZERO) > 0)
                .map(ErpRawOrderConvertMapDO::getSaleOrderId).collect(Collectors.toSet());
        if (orderIds.isEmpty()) {
            return Collections.emptyList();
        }
        List<ErpRawOrderCloseRespVO.PendingSaleOrder> result = new ArrayList<>();
        for (ErpSaleOrderDO order : saleOrderMapper.selectByIds(orderIds)) {
            boolean unexecuted = !Integer.valueOf(20).equals(order.getStatus())
                    || nz(order.getOutCount()).compareTo(ZERO) <= 0;
            if (unexecuted) {
                ErpRawOrderCloseRespVO.PendingSaleOrder pending = new ErpRawOrderCloseRespVO.PendingSaleOrder();
                pending.setId(order.getId()).setNo(order.getNo()).setStatus(order.getStatus())
                        .setOutCount(nz(order.getOutCount()));
                result.add(pending);
            }
        }
        return result;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void voidRawOrder(Long id, String reason) {
        ErpRawOrderDO rawOrder = validateRawOrderExists(id);
        if (StrUtil.isBlank(reason)) {
            throw exception(RAW_ORDER_VOID_REASON_REQUIRED);
        }
        if (ErpRawOrderStatusEnum.VOIDED.getStatus().equals(rawOrder.getStatus())) {
            return;
        }
        List<ErpRawOrderItemDO> items = rawOrderItemMapper.selectListByRawOrderId(id);
        for (ErpRawOrderItemDO item : items) {
            if (nz(rawOrderItemMapper.sumConvertedByRawItemId(item.getId())).compareTo(ZERO) > 0) {
                throw exception(RAW_ORDER_VOID_CONVERTED);
            }
        }
        rawOrderMapper.updateById(new ErpRawOrderDO().setId(id)
                .setStatus(ErpRawOrderStatusEnum.VOIDED.getStatus())
                .setRemark(appendAudit(rawOrder.getRemark(), "作废", reason)));
        log.info("[voidRawOrder][原始单({}) 作废，原因={}，操作人={}]",
                rawOrder.getCustomerNo(), reason, getUserId());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void reopenRawOrder(Long id) {
        ErpRawOrderDO rawOrder = validateRawOrderExists(id);
        if (!ErpRawOrderStatusEnum.CLOSED.getStatus().equals(rawOrder.getStatus())
                && !ErpRawOrderStatusEnum.VOIDED.getStatus().equals(rawOrder.getStatus())) {
            throw exception(RAW_ORDER_STATUS_NOT_ALLOW, rawOrder.getCustomerNo() + " v" + rawOrder.getVersion());
        }
        Integer status = calculateRawOrderStatus(rawOrderItemMapper.selectListByRawOrderId(id));
        rawOrderMapper.updateById(new ErpRawOrderDO().setId(id).setStatus(status)
                .setRemark(appendAudit(rawOrder.getRemark(), "重开", "状态恢复为 " + status)));
        log.info("[reopenRawOrder][原始单({}) 重开，操作人={}]", rawOrder.getCustomerNo(), getUserId());
    }

    private String appendAudit(String remark, String action, String detail) {
        String entry = "[" + action + " " + LocalDateTime.now() + " by " + getUserId() + "] " + detail;
        return StrUtil.isBlank(remark) ? entry : remark + " | " + entry;
    }

    // ==================== 版本 / 追溯 / 反向 ====================

    @Override
    public List<ErpRawOrderRespVO> getVersionList(Long customerId, String customerNo, Integer docType) {
        validateDocType(docType);
        List<ErpRawOrderDO> list = rawOrderMapper.selectListByBiz(customerId, StrUtil.trim(customerNo), docType);
        return list.isEmpty() ? Collections.emptyList() : buildRespList(list);
    }

    @Override
    public ErpRawOrderVersionDiffRespVO getVersionDiff(Long oldId, Long newId) {
        ErpRawOrderDO oldOrder = validateRawOrderExists(oldId);
        ErpRawOrderDO newOrder = validateRawOrderExists(newId);
        if (!Objects.equals(oldOrder.getCustomerId(), newOrder.getCustomerId())
                || !Objects.equals(oldOrder.getCustomerNo(), newOrder.getCustomerNo())
                || !Objects.equals(oldOrder.getDocType(), newOrder.getDocType())) {
            throw exception(RAW_ORDER_STATUS_NOT_ALLOW, "两个版本不属于同一客户单号");
        }
        ErpRawOrderVersionDiffRespVO resp = new ErpRawOrderVersionDiffRespVO();
        resp.setOldId(oldId).setNewId(newId).setOldVersion(oldOrder.getVersion()).setNewVersion(newOrder.getVersion());
        List<ErpRawOrderVersionDiffRespVO.Change> changes = new ArrayList<>();
        addHeaderChange(changes, "sourceChannel", oldOrder.getSourceChannel(), newOrder.getSourceChannel());
        addHeaderChange(changes, "receivedTime", str(oldOrder.getReceivedTime()), str(newOrder.getReceivedTime()));
        addHeaderChange(changes, "remark", oldOrder.getRemark(), newOrder.getRemark());
        Map<Integer, ErpRawOrderItemDO> oldItems = toItemMap(rawOrderItemMapper.selectListByRawOrderId(oldId));
        Map<Integer, ErpRawOrderItemDO> newItems = toItemMap(rawOrderItemMapper.selectListByRawOrderId(newId));
        Set<Integer> lineNos = new TreeSet<>(oldItems.keySet());
        lineNos.addAll(newItems.keySet());
        for (Integer lineNo : lineNos) {
            ErpRawOrderItemDO o = oldItems.get(lineNo);
            ErpRawOrderItemDO n = newItems.get(lineNo);
            if (o == null) {
                changes.add(change("ITEM_ADD", lineNo, n.getCustomerItemCode(), null,
                        n.getCustomerItemCode() + " x " + n.getQuantity(), "版本快照"));
                continue;
            }
            if (n == null) {
                changes.add(change("ITEM_REMOVE", lineNo, o.getCustomerItemCode(),
                        o.getCustomerItemCode() + " x " + o.getQuantity(), null, "版本快照"));
                continue;
            }
            addItemChange(changes, lineNo, o, n, "customerItemCode", o.getCustomerItemCode(), n.getCustomerItemCode());
            addItemChange(changes, lineNo, o, n, "productId", str(o.getProductId()), str(n.getProductId()));
            addItemChange(changes, lineNo, o, n, "quantity", str(o.getQuantity()), str(n.getQuantity()));
            addItemChange(changes, lineNo, o, n, "customerPrice", str(o.getCustomerPrice()), str(n.getCustomerPrice()));
            addItemChange(changes, lineNo, o, n, "deliveryDate", str(o.getDeliveryDate()), str(n.getDeliveryDate()));
        }
        resp.setChanges(changes);
        return resp;
    }

    private void addHeaderChange(List<ErpRawOrderVersionDiffRespVO.Change> changes,
                                 String field, String oldValue, String newValue) {
        if (!Objects.equals(oldValue, newValue)) {
            changes.add(change("HEADER", null, null, oldValue, newValue, field, "版本快照"));
        }
    }

    private void addItemChange(List<ErpRawOrderVersionDiffRespVO.Change> changes, Integer lineNo,
                               ErpRawOrderItemDO o, ErpRawOrderItemDO n, String field,
                               String oldValue, String newValue) {
        if (!Objects.equals(oldValue, newValue)) {
            changes.add(change("ITEM_CHANGE", lineNo, n.getCustomerItemCode(), oldValue, newValue, field, "版本快照"));
        }
    }

    private ErpRawOrderVersionDiffRespVO.Change change(String type, Integer lineNo, String code,
                                                       String oldValue, String newValue, String field, String source) {
        ErpRawOrderVersionDiffRespVO.Change change = new ErpRawOrderVersionDiffRespVO.Change();
        change.setType(type).setLineNo(lineNo).setCustomerItemCode(code)
                .setField(field).setOldValue(oldValue).setNewValue(newValue).setSource(source);
        return change;
    }

    private ErpRawOrderVersionDiffRespVO.Change change(String type, Integer lineNo, String code,
                                                       String oldValue, String newValue, String source) {
        return change(type, lineNo, code, oldValue, newValue, null, source);
    }

    private Map<Integer, ErpRawOrderItemDO> toItemMap(List<ErpRawOrderItemDO> items) {
        Map<Integer, ErpRawOrderItemDO> result = new LinkedHashMap<>();
        for (ErpRawOrderItemDO item : items) {
            result.put(item.getLineNo() != null ? item.getLineNo() : item.getId().intValue(), item);
        }
        return result;
    }

    @Override
    public List<Map<String, Object>> getTraceBySaleOrderId(Long saleOrderId) {
        List<ErpRawOrderConvertMapDO> maps = convertMapMapper.selectListBySaleOrderId(saleOrderId);
        if (CollUtil.isEmpty(maps)) {
            return Collections.emptyList();
        }
        Set<Long> rawItemIds = maps.stream().map(ErpRawOrderConvertMapDO::getRawItemId).collect(Collectors.toSet());
        Map<Long, ErpRawOrderItemDO> itemMap = rawOrderItemMapper.selectByIds(rawItemIds).stream()
                .collect(Collectors.toMap(ErpRawOrderItemDO::getId, Function.identity()));
        Map<Long, ErpRawOrderDO> orderMap = rawOrderMapper.selectByIds(itemMap.values().stream()
                .map(ErpRawOrderItemDO::getRawOrderId).collect(Collectors.toSet())).stream()
                .collect(Collectors.toMap(ErpRawOrderDO::getId, Function.identity()));
        List<Map<String, Object>> result = new ArrayList<>();
        for (ErpRawOrderConvertMapDO map : maps) {
            ErpRawOrderItemDO item = itemMap.get(map.getRawItemId());
            if (item == null) {
                continue;
            }
            ErpRawOrderDO rawOrder = orderMap.get(item.getRawOrderId());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("rawOrderId", item.getRawOrderId());
            row.put("customerNo", rawOrder != null ? rawOrder.getCustomerNo() : null);
            row.put("version", rawOrder != null ? rawOrder.getVersion() : null);
            row.put("rawItemId", item.getId());
            row.put("lineNo", item.getLineNo());
            row.put("customerItemCode", item.getCustomerItemCode());
            row.put("saleOrderId", map.getSaleOrderId());
            row.put("saleOrderItemId", map.getSaleOrderItemId());
            row.put("convertedCount", map.getConvertedCount());
            result.add(row);
        }
        return result;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void reverseBySaleOrderId(Long saleOrderId, String reason) {
        List<ErpRawOrderConvertMapDO> maps = convertMapMapper.selectListBySaleOrderId(saleOrderId);
        if (CollUtil.isEmpty(maps)) {
            return;
        }
        List<ErpRawOrderConvertMapDO> positives = maps.stream()
                .filter(m -> m.getConvertedCount() != null && m.getConvertedCount().compareTo(ZERO) > 0)
                .collect(Collectors.toList());
        if (positives.isEmpty()) {
            return;
        }
        Set<Long> rawItemIds = new HashSet<>();
        for (ErpRawOrderConvertMapDO map : positives) {
            String key = "REV:" + saleOrderId + ":" + map.getId();
            if (convertMapMapper.selectByIdempotencyKey(key) != null) {
                continue;
            }
            convertMapMapper.insert(ErpRawOrderConvertMapDO.builder()
                    .rawItemId(map.getRawItemId()).saleOrderId(saleOrderId)
                    .saleOrderItemId(map.getSaleOrderItemId())
                    .convertedCount(map.getConvertedCount().negate())
                    .convertTime(LocalDateTime.now()).convertUserId(getUserId())
                    .idempotencyKey(key).build());
            rawItemIds.add(map.getRawItemId());
        }
        if (rawItemIds.isEmpty()) {
            return;
        }
        recalcItemStatuses(rawItemIds);
        Set<Long> rawOrderIds = rawOrderItemMapper.selectByIds(rawItemIds).stream()
                .map(ErpRawOrderItemDO::getRawOrderId).collect(Collectors.toSet());
        rawOrderIds.forEach(this::recalcRawOrderStatus);
        log.info("[reverseBySaleOrderId][系统单({}) 反向映射回退 {} 行，原因={}]", saleOrderId, rawItemIds.size(), reason);
    }

    // ==================== 客户料号匹配 ====================

    @Override
    public List<ErpRawOrderMatchSuggestionRespVO> getMatchSuggestions(Long customerId, String customerItemCode) {
        if (customerId == null || StrUtil.isBlank(customerItemCode)) {
            return Collections.emptyList();
        }
        List<ErpRawOrderMatchSuggestionRespVO> result = new ArrayList<>();
        Set<Long> productIds = new HashSet<>();
        ErpCustomerItemMapDO mapping = customerItemMapMapper.selectEffective(customerId,
                customerItemCode.trim(), LocalDate.now());
        if (mapping != null) {
            ErpProductDO product = productMapper.selectById(mapping.getProductId());
            if (product != null) {
                result.add(suggestion(product, "EXACT"));
                productIds.add(product.getId());
            }
        }
        // 归一化辅助匹配：仅按条码/名称归一化后完全相等，结果必须人工确认
        String normalized = normalize(customerItemCode);
        if (StrUtil.isNotEmpty(normalized)) {
            for (ErpProductDO product : productMapper.selectList()) {
                if (productIds.contains(product.getId())) {
                    continue;
                }
                if (normalized.equals(normalize(product.getBarCode()))
                        || normalized.equals(normalize(product.getName()))) {
                    result.add(suggestion(product, "NORMALIZED"));
                    productIds.add(product.getId());
                    if (result.size() >= 10) {
                        break;
                    }
                }
            }
        }
        return result;
    }

    private ErpRawOrderMatchSuggestionRespVO suggestion(ErpProductDO product, String matchType) {
        ErpRawOrderMatchSuggestionRespVO vo = new ErpRawOrderMatchSuggestionRespVO();
        vo.setProductId(product.getId()).setProductName(product.getName())
                .setProductBarCode(product.getBarCode()).setMatchType(matchType);
        return vo;
    }

    private String normalize(String value) {
        if (value == null) {
            return "";
        }
        return value.toUpperCase().replaceAll("[^0-9A-Z\\u4E00-\\u9FA5]", "");
    }

    // ==================== 客户物料对照 ====================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long createCustomerItemMap(ErpCustomerItemMapSaveReqVO reqVO) {
        customerService.validateCustomer(reqVO.getCustomerId());
        productService.validProductList(Collections.singleton(reqVO.getProductId()));
        ErpCustomerItemMapDO mapping = BeanUtils.toBean(reqVO, ErpCustomerItemMapDO.class, o -> o
                .setId(null).setCustomerItemCode(reqVO.getCustomerItemCode().trim())
                .setStatus(reqVO.getStatus() != null ? reqVO.getStatus() : 0));
        try {
            customerItemMapMapper.insert(mapping);
        } catch (DuplicateKeyException e) {
            throw exception(CUSTOMER_ITEM_MAP_DUPLICATE, reqVO.getCustomerItemCode());
        }
        return mapping.getId();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateCustomerItemMap(ErpCustomerItemMapSaveReqVO reqVO) {
        if (reqVO.getId() == null || customerItemMapMapper.selectById(reqVO.getId()) == null) {
            throw exception(CUSTOMER_ITEM_MAP_NOT_EXISTS);
        }
        customerService.validateCustomer(reqVO.getCustomerId());
        productService.validProductList(Collections.singleton(reqVO.getProductId()));
        ErpCustomerItemMapDO updateObj = BeanUtils.toBean(reqVO, ErpCustomerItemMapDO.class);
        updateObj.setCustomerItemCode(reqVO.getCustomerItemCode().trim());
        try {
            customerItemMapMapper.updateById(updateObj);
        } catch (DuplicateKeyException e) {
            throw exception(CUSTOMER_ITEM_MAP_DUPLICATE, reqVO.getCustomerItemCode());
        }
    }

    @Override
    public void deleteCustomerItemMap(Long id) {
        if (customerItemMapMapper.selectById(id) == null) {
            throw exception(CUSTOMER_ITEM_MAP_NOT_EXISTS);
        }
        customerItemMapMapper.deleteById(id);
    }

    @Override
    public PageResult<ErpCustomerItemMapRespVO> getCustomerItemMapPage(ErpCustomerItemMapPageReqVO pageReqVO) {
        PageResult<ErpCustomerItemMapDO> pageResult = customerItemMapMapper.selectPage(pageReqVO);
        if (CollUtil.isEmpty(pageResult.getList())) {
            return PageResult.empty(pageResult.getTotal());
        }
        Set<Long> customerIds = pageResult.getList().stream().map(ErpCustomerItemMapDO::getCustomerId)
                .collect(Collectors.toSet());
        Set<Long> productIds = pageResult.getList().stream().map(ErpCustomerItemMapDO::getProductId)
                .collect(Collectors.toSet());
        Map<Long, ErpCustomerDO> customerMap = customerService.getCustomerMap(customerIds);
        Map<Long, String> productNameMap = productService.getProductVOMap(productIds).entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, e -> e.getValue().getName()));
        List<ErpCustomerItemMapRespVO> list = new ArrayList<>();
        for (ErpCustomerItemMapDO mapping : pageResult.getList()) {
            ErpCustomerItemMapRespVO vo = BeanUtils.toBean(mapping, ErpCustomerItemMapRespVO.class);
            ErpCustomerDO customer = customerMap.get(mapping.getCustomerId());
            vo.setCustomerName(customer != null ? customer.getName() : null);
            vo.setProductName(productNameMap.get(mapping.getProductId()));
            list.add(vo);
        }
        return new PageResult<>(list, pageResult.getTotal());
    }

    // ==================== 工具 ====================

    private ErpRawOrderDO validateRawOrderExists(Long id) {
        ErpRawOrderDO rawOrder = id != null ? rawOrderMapper.selectById(id) : null;
        if (rawOrder == null) {
            throw exception(RAW_ORDER_NOT_EXISTS);
        }
        return rawOrder;
    }

    /**
     * 接收/修正只校验客户存在；冻结/停用留到转换前拦截（规则 ④：转换前校验客户）
     */
    private ErpCustomerDO validateCustomerExistsOnly(Long customerId) {
        ErpCustomerDO customer = customerId != null ? customerService.getCustomer(customerId) : null;
        if (customer == null) {
            throw exception(CUSTOMER_NOT_EXISTS);
        }
        return customer;
    }

    private BigDecimal nz(BigDecimal value) {
        return value != null ? value : ZERO;
    }

    private Long getUserId() {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        return userId != null ? userId : 0L;
    }

    private String str(Object value) {
        return value != null ? value.toString() : null;
    }

}