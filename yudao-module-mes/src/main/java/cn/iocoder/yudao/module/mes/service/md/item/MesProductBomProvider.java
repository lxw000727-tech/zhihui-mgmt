package cn.iocoder.yudao.module.mes.service.md.item;

import cn.hutool.core.collection.CollUtil;
import cn.iocoder.yudao.framework.common.enums.CommonStatusEnum;
import cn.iocoder.yudao.module.erp.api.mes.ErpProductBomProvider;
import cn.iocoder.yudao.module.erp.api.mes.dto.ErpProductBomComponentDTO;
import cn.iocoder.yudao.module.mes.dal.dataobject.md.item.MesMdItemDO;
import cn.iocoder.yudao.module.mes.dal.dataobject.md.item.MesMdProductBomDO;
import cn.iocoder.yudao.module.mes.dal.mysql.md.item.MesMdItemMapper;
import cn.iocoder.yudao.module.mes.dal.mysql.md.item.MesMdProductBomMapper;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;
import java.util.*;
import java.util.stream.Collectors;

/**
 * ERP MRP → MES BOM Provider 实现
 *
 * 口径与 {@link cn.iocoder.yudao.module.mes.service.pro.workorder.MesProWorkOrderErpBridge} 一致：
 * erp_product.bar_code = mes_md_item.code 两套主数据靠编码对齐。
 *
 * 只读：不写 MES 任何表，也不改写 erp_return_no / erp_out_no 打通字段。
 *
 * @author 智慧管理平台
 */
@Service
@Validated
public class MesProductBomProvider implements ErpProductBomProvider {

    @Resource
    private MesMdItemMapper itemMapper;
    @Resource
    private MesMdProductBomMapper productBomMapper;

    @Override
    public Map<String, List<ErpProductBomComponentDTO>> getBomComponentMap(Collection<String> parentItemCodes) {
        if (CollUtil.isEmpty(parentItemCodes)) {
            return Collections.emptyMap();
        }
        // 1. 父件物料：编码 → id
        List<MesMdItemDO> parents = itemMapper.selectListByCodes(parentItemCodes);
        if (CollUtil.isEmpty(parents)) {
            return Collections.emptyMap();
        }
        Map<Long, String> parentIdToCode = parents.stream()
                .collect(Collectors.toMap(MesMdItemDO::getId, MesMdItemDO::getCode, (a, b) -> a));
        // 2. BOM：一次 IN 查询，仅取启用且用量为正的行
        List<MesMdProductBomDO> boms = productBomMapper.selectByItemIds(parentIdToCode.keySet()).stream()
                .filter(bom -> CommonStatusEnum.ENABLE.getStatus().equals(bom.getStatus()))
                .filter(bom -> bom.getQuantity() != null && bom.getQuantity().compareTo(BigDecimal.ZERO) > 0)
                .toList();
        if (CollUtil.isEmpty(boms)) {
            return Collections.emptyMap();
        }
        // 3. 子件物料：一次 IN 查询，补齐子件编码
        Set<Long> childIds = boms.stream().map(MesMdProductBomDO::getBomItemId).collect(Collectors.toSet());
        Map<Long, String> childIdToCode = itemMapper.selectBatchIds(childIds).stream()
                .collect(Collectors.toMap(MesMdItemDO::getId, MesMdItemDO::getCode, (a, b) -> a));
        // 4. 按父件分组
        Map<String, List<ErpProductBomComponentDTO>> result = new LinkedHashMap<>();
        for (MesMdProductBomDO bom : boms) {
            String parentCode = parentIdToCode.get(bom.getItemId());
            String childCode = childIdToCode.get(bom.getBomItemId());
            if (parentCode == null || childCode == null) {
                continue;
            }
            result.computeIfAbsent(parentCode, k -> new ArrayList<>())
                    .add(new ErpProductBomComponentDTO(childCode, bom.getQuantity()));
        }
        return result;
    }

    @Override
    public Set<String> getExistingItemCodes(Collection<String> itemCodes) {
        if (CollUtil.isEmpty(itemCodes)) {
            return Collections.emptySet();
        }
        return itemMapper.selectListByCodes(itemCodes).stream()
                .map(MesMdItemDO::getCode).collect(Collectors.toSet());
    }

}
