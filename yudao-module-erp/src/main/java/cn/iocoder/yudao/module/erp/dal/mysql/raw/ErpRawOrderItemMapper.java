package cn.iocoder.yudao.module.erp.dal.mysql.raw;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.erp.dal.dataobject.raw.ErpRawOrderItemDO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * ERP 原始订单子单 Mapper
 *
 * @author 智慧管理平台
 */
@Mapper
public interface ErpRawOrderItemMapper extends BaseMapperX<ErpRawOrderItemDO> {

    default List<ErpRawOrderItemDO> selectListByRawOrderId(Long rawOrderId) {
        return selectList(new LambdaQueryWrapperX<ErpRawOrderItemDO>()
                .eq(ErpRawOrderItemDO::getRawOrderId, rawOrderId)
                .orderByAsc(ErpRawOrderItemDO::getLineNo)
                .orderByAsc(ErpRawOrderItemDO::getId));
    }

    default List<ErpRawOrderItemDO> selectListByRawOrderIds(Collection<Long> rawOrderIds) {
        return selectList(new LambdaQueryWrapperX<ErpRawOrderItemDO>()
                .in(ErpRawOrderItemDO::getRawOrderId, rawOrderIds)
                .orderByAsc(ErpRawOrderItemDO::getLineNo));
    }

    /**
     * 转换前的行级条件更新（守恒闸门）：已转有效量 + 本次 <= 原始数量才返回 1，否则 0。
     *
     * 已转有效量 = 映射表 converted_count 之和（反向映射为负数自动回退）。
     * 该 UPDATE 会锁定原始行，配合 READ_COMMITTED 使并发转换在同一行上串行；
     * 不用先查后写。
     */
    @Update("UPDATE erp_raw_order_item SET update_time = NOW() " +
            "WHERE id = #{rawItemId} AND deleted = 0 AND status IN (0, 1) " +
            "AND quantity - COALESCE((SELECT SUM(m.converted_count) FROM erp_raw_order_convert_map m " +
            "  WHERE m.raw_item_id = #{rawItemId} AND m.deleted = 0), 0) >= #{quantity}")
    int lockForConvert(@Param("rawItemId") Long rawItemId, @Param("quantity") BigDecimal quantity);

    @Select("SELECT COALESCE(SUM(converted_count), 0) FROM erp_raw_order_convert_map " +
            "WHERE raw_item_id = #{rawItemId} AND deleted = 0")
    BigDecimal sumConvertedByRawItemId(@Param("rawItemId") Long rawItemId);

    default int updateStatusById(Long id, Integer status) {
        ErpRawOrderItemDO updateObj = new ErpRawOrderItemDO();
        updateObj.setId(id);
        updateObj.setStatus(status);
        return updateById(updateObj);
    }

    default List<ErpRawOrderItemDO> selectListByProductIds(Collection<Long> productIds) {
        return selectList(new LambdaQueryWrapperX<ErpRawOrderItemDO>()
                .in(ErpRawOrderItemDO::getProductId, productIds));
    }

    @Select("<script>SELECT raw_item_id AS rawItemId, COALESCE(SUM(converted_count), 0) AS converted " +
            "FROM erp_raw_order_convert_map WHERE deleted = 0 AND raw_item_id IN " +
            "<foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach> " +
            "GROUP BY raw_item_id</script>")
    List<Map<String, Object>> sumConvertedByRawItemIds(@Param("ids") Collection<Long> ids);

}