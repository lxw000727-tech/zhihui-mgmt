package cn.iocoder.yudao.module.mes.service.wm.returnsales;

import cn.hutool.core.collection.CollUtil;
import cn.iocoder.yudao.framework.common.util.collection.CollectionUtils;
import cn.iocoder.yudao.module.erp.api.mes.ErpSaleReturnReceivedCapProvider;
import cn.iocoder.yudao.module.mes.dal.dataobject.md.item.MesMdItemDO;
import cn.iocoder.yudao.module.mes.dal.dataobject.wm.returnsales.MesWmReturnSalesDO;
import cn.iocoder.yudao.module.mes.dal.dataobject.wm.returnsales.MesWmReturnSalesDetailDO;
import cn.iocoder.yudao.module.mes.dal.dataobject.wm.returnsales.MesWmReturnSalesLineDO;
import cn.iocoder.yudao.module.mes.dal.mysql.wm.returnsales.MesWmReturnSalesMapper;
import cn.iocoder.yudao.module.mes.enums.wm.MesWmQualityStatusEnum;
import cn.iocoder.yudao.module.mes.enums.wm.MesWmReturnSalesStatusEnum;
import cn.iocoder.yudao.module.mes.service.md.item.MesMdItemService;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * ERP 销售退货 → MES 退货实收合格数量汇总 Provider 实现类
 *
 * 只读查询，不改写 mes_wm_return_sales 及其打通字段（erpReturnNo/erpOutNo）
 *
 * @author 拓普定制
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

    @Override
    public Map<String, BigDecimal> getReceivedQualifiedQuantityMap(String erpReturnNo) {
        Map<String, BigDecimal> result = new HashMap<>();
        // 1. 查询关联该 ERP 退货单号的 MES 退货单，排除已取消
        List<MesWmReturnSalesDO> returnSalesList = returnSalesMapper.selectListByErpReturnNo(erpReturnNo).stream()
                .filter(returnSales -> !MesWmReturnSalesStatusEnum.CANCELED.getStatus().equals(returnSales.getStatus()))
                .toList();
        if (CollUtil.isEmpty(returnSalesList)) {
            return result;
        }
        for (MesWmReturnSalesDO returnSales : returnSalesList) {
            // 2. 行级质检口径：需要质检且质检未合格的行不计入
            List<MesWmReturnSalesLineDO> lines = returnSalesLineService.getReturnSalesLineListByReturnId(returnSales.getId());
            if (CollUtil.isEmpty(lines)) {
                continue;
            }
            Map<Long, List<MesWmReturnSalesDetailDO>> detailMap = CollectionUtils.convertMultiMap(
                    returnSalesDetailService.getReturnSalesDetailListByReturnId(returnSales.getId()),
                    MesWmReturnSalesDetailDO::getLineId);
            List<MesWmReturnSalesLineDO> countedLines = lines.stream()
                    .filter(line -> !Boolean.TRUE.equals(line.getRqcCheckFlag())
                            || MesWmQualityStatusEnum.PASS.getStatus().equals(line.getQualityStatus()))
                    .toList();
            // 3. 按物料汇总实收明细数量
            Map<Long, MesMdItemDO> itemMap = itemService.getItemMap(
                    CollectionUtils.convertSet(countedLines, MesWmReturnSalesLineDO::getItemId));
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
