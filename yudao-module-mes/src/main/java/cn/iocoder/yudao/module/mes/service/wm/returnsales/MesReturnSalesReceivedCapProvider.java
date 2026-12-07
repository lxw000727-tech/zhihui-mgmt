package cn.iocoder.yudao.module.mes.service.wm.returnsales;

import cn.hutool.core.collection.CollUtil;
import cn.iocoder.yudao.framework.common.util.collection.CollectionUtils;
import cn.iocoder.yudao.module.erp.api.mes.ErpSaleReturnReceivedCapProvider;
import cn.iocoder.yudao.module.mes.dal.dataobject.md.item.MesMdItemDO;
import cn.iocoder.yudao.module.mes.dal.dataobject.wm.returnsales.MesWmReturnSalesDO;
import cn.iocoder.yudao.module.mes.dal.dataobject.wm.returnsales.MesWmReturnSalesDetailDO;
import cn.iocoder.yudao.module.mes.dal.dataobject.wm.returnsales.MesWmReturnSalesLineDO;
import cn.iocoder.yudao.module.mes.dal.mysql.wm.returnsales.MesWmReturnSalesDetailMapper;
import cn.iocoder.yudao.module.mes.dal.mysql.wm.returnsales.MesWmReturnSalesLineMapper;
import cn.iocoder.yudao.module.mes.dal.mysql.wm.returnsales.MesWmReturnSalesMapper;
import cn.iocoder.yudao.module.mes.enums.wm.MesWmQualityStatusEnum;
import cn.iocoder.yudao.module.mes.enums.wm.MesWmReturnSalesStatusEnum;
import cn.iocoder.yudao.module.mes.service.md.item.MesMdItemService;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * ERP 销售退货 → MES 退货实收合格数量汇总 Provider 实现类
 *
 * 只读查询，不改写 mes_wm_return_sales 及其打通字段（erpReturnNo/erpOutNo）
 *
 * @author 智慧管理平台
 */
@Component
@Validated
public class MesReturnSalesReceivedCapProvider implements ErpSaleReturnReceivedCapProvider {

    @Resource
    private MesWmReturnSalesMapper returnSalesMapper;
    @Resource
    private MesWmReturnSalesLineService returnSalesLineService;
    @Resource
    private MesWmReturnSalesDetailService returnSalesDetailService;
    @Resource
    private MesMdItemService itemService;
    @Resource
    private MesWmReturnSalesLineMapper returnSalesLineMapper;
    @Resource
    private MesWmReturnSalesDetailMapper returnSalesDetailMapper;

    @Override
    public Map<String, BigDecimal> getReceivedQualifiedQuantityMap(String erpReturnNo) {
        Map<String, BigDecimal> result = new HashMap<>();
        // 1. 查询关联该 ERP 退货单号的 MES 退货单，排除已取消
        List<MesWmReturnSalesDO> returnSalesList = filterActive(
                returnSalesMapper.selectListByErpReturnNo(erpReturnNo));
        if (CollUtil.isEmpty(returnSalesList)) {
            return result;
        }
        // 2. 行 / 实收明细 / 物料加载后，交给与批量版共用的聚合方法
        Map<Long, List<MesWmReturnSalesLineDO>> lineMap = new HashMap<>();
        Map<Long, List<MesWmReturnSalesDetailDO>> detailMap = new HashMap<>();
        for (MesWmReturnSalesDO returnSales : returnSalesList) {
            lineMap.put(returnSales.getId(), returnSalesLineService.getReturnSalesLineListByReturnId(returnSales.getId()));
            detailMap.putAll(CollectionUtils.convertMultiMap(
                    returnSalesDetailService.getReturnSalesDetailListByReturnId(returnSales.getId()),
                    MesWmReturnSalesDetailDO::getLineId));
        }
        return aggregate(returnSalesList, lineMap, detailMap, getItemMap(lineMap.values()));
    }

    @Override
    public Map<String, Map<String, BigDecimal>> getReceivedQualifiedQuantityMapByReturnNos(Collection<String> erpReturnNos) {
        Map<String, Map<String, BigDecimal>> result = new HashMap<>();
        if (CollUtil.isEmpty(erpReturnNos)) {
            return result;
        }
        // 1. 退货单 / 行 / 实收明细 / 物料各一次 IN 查询，查询次数与单数无关
        List<MesWmReturnSalesDO> returnSalesList = filterActive(
                returnSalesMapper.selectList(MesWmReturnSalesDO::getErpReturnNo, erpReturnNos));
        if (CollUtil.isEmpty(returnSalesList)) {
            return result;
        }
        List<MesWmReturnSalesLineDO> lines = returnSalesLineMapper.selectList(
                MesWmReturnSalesLineDO::getReturnId, CollectionUtils.convertSet(returnSalesList, MesWmReturnSalesDO::getId));
        Map<Long, List<MesWmReturnSalesLineDO>> lineMap = CollectionUtils.convertMultiMap(lines, MesWmReturnSalesLineDO::getReturnId);
        Map<Long, List<MesWmReturnSalesDetailDO>> detailMap = CollectionUtils.convertMultiMap(
                returnSalesDetailMapper.selectList(MesWmReturnSalesDetailDO::getReturnId,
                        CollectionUtils.convertSet(returnSalesList, MesWmReturnSalesDO::getId)),
                MesWmReturnSalesDetailDO::getLineId);
        Map<Long, MesMdItemDO> itemMap = getItemMap(lineMap.values());
        // 2. 按 ERP 退货单号分组，逐组套同一聚合方法
        CollectionUtils.convertMultiMap(returnSalesList, MesWmReturnSalesDO::getErpReturnNo)
                .forEach((erpReturnNo, salesOfOneNo) -> result.put(erpReturnNo, aggregate(salesOfOneNo, lineMap, detailMap, itemMap)));
        return result;
    }

    /** 按行上出现的物料编号批量取物料；无行时不发查询 */
    private Map<Long, MesMdItemDO> getItemMap(Collection<List<MesWmReturnSalesLineDO>> lineGroups) {
        Set<Long> itemIds = new HashSet<>();
        lineGroups.forEach(lines -> itemIds.addAll(
                CollectionUtils.convertSet(lines, MesWmReturnSalesLineDO::getItemId)));
        return itemIds.isEmpty() ? Collections.emptyMap() : itemService.getItemMap(itemIds);
    }

    private List<MesWmReturnSalesDO> filterActive(List<MesWmReturnSalesDO> returnSalesList) {
        return returnSalesList.stream()
                .filter(returnSales -> !MesWmReturnSalesStatusEnum.CANCELED.getStatus().equals(returnSales.getStatus()))
                .toList();
    }

    /**
     * 聚合实收合格数量（单查与批量共用的唯一口径）
     *
     * 行级质检口径：需要质检且质检未合格的行不计入；按物料汇总实收明细数量
     */
    private Map<String, BigDecimal> aggregate(List<MesWmReturnSalesDO> returnSalesList,
                                              Map<Long, List<MesWmReturnSalesLineDO>> lineMap,
                                              Map<Long, List<MesWmReturnSalesDetailDO>> detailMap,
                                              Map<Long, MesMdItemDO> itemMap) {
        Map<String, BigDecimal> result = new HashMap<>();
        for (MesWmReturnSalesDO returnSales : returnSalesList) {
            List<MesWmReturnSalesLineDO> lines = lineMap.get(returnSales.getId());
            if (CollUtil.isEmpty(lines)) {
                continue;
            }
            List<MesWmReturnSalesLineDO> countedLines = lines.stream()
                    .filter(line -> !Boolean.TRUE.equals(line.getRqcCheckFlag())
                            || MesWmQualityStatusEnum.PASS.getStatus().equals(line.getQualityStatus()))
                    .toList();
            for (MesWmReturnSalesLineDO line : countedLines) {
                BigDecimal receivedQuantity = CollectionUtils.getSumValue(
                        detailMap.getOrDefault(line.getId(), Collections.emptyList()),
                        MesWmReturnSalesDetailDO::getQuantity, BigDecimal::add, BigDecimal.ZERO);
                if (receivedQuantity.compareTo(BigDecimal.ZERO) <= 0) {
                    continue;
                }
                MesMdItemDO item = itemMap.get(line.getItemId());
                if (item == null) {
                    continue;
                }
                result.merge(item.getCode(), receivedQuantity, BigDecimal::add);
            }
        }
        return result;
    }

}
