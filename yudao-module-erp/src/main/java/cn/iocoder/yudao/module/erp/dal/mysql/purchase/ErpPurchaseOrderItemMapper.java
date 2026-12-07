package cn.iocoder.yudao.module.erp.dal.mysql.purchase;

import cn.hutool.core.collection.CollUtil;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.erp.dal.dataobject.purchase.ErpPurchaseOrderItemDO;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * ERP 采购订单明项目 Mapper
 *
 * @author 智慧管理平台
 */
@Mapper
public interface ErpPurchaseOrderItemMapper extends BaseMapperX<ErpPurchaseOrderItemDO> {

    default List<ErpPurchaseOrderItemDO> selectListByOrderId(Long orderId) {
        return selectList(ErpPurchaseOrderItemDO::getOrderId, orderId);
    }

    default List<ErpPurchaseOrderItemDO> selectListByOrderIds(Collection<Long> orderIds) {
        return selectList(ErpPurchaseOrderItemDO::getOrderId, orderIds);
    }

    /**
     * 按订单编号锁定订单行（L150：退货超退并发加固，按主键升序加锁，避免死锁）
     */
    @Select("SELECT * FROM erp_purchase_order_items WHERE order_id = #{orderId} AND deleted = 0 " +
            "ORDER BY id ASC FOR UPDATE")
    List<ErpPurchaseOrderItemDO> selectListByOrderIdForUpdate(@Param("orderId") Long orderId);

    /**
     * 按增量原子更新采购订单行的已入库数量（L115：替代快照聚合后的整值覆盖，杜绝并发丢更新）
     *
     * 直接以数据库行级原子运算写入，不读取旧值；多租户条件由租户插件自动追加
     *
     * @param id    采购订单行编号
     * @param delta 入库数量增量：审核为正、反审核为负、无变化为 0（0 时不执行任何 SQL）
     * @return 影响行数（未变化时为 0）
     */
    default int updateInCountDelta(Long id, BigDecimal delta) {
        if (delta == null || delta.compareTo(BigDecimal.ZERO) == 0) {
            return 0;
        }
        return delta.compareTo(BigDecimal.ZERO) > 0
                ? increaseInCount(id, delta)
                : decreaseInCount(id, delta.abs());
    }

    /** L137：参数绑定正增量（禁止字符串拼接） */
    @Update("UPDATE erp_purchase_order_items SET in_count = IFNULL(in_count, 0) + #{delta} " +
            "WHERE id = #{id} AND deleted = 0")
    int increaseInCount(@Param("id") Long id, @Param("delta") BigDecimal delta);

    /** L137：参数绑定负增量 + 下限守卫（in_count >= 本次冲减量才更新，0 行即拒绝，不做先查后改） */
    @Update("UPDATE erp_purchase_order_items SET in_count = IFNULL(in_count, 0) - #{delta} " +
            "WHERE id = #{id} AND deleted = 0 AND IFNULL(in_count, 0) >= #{delta}")
    int decreaseInCount(@Param("id") Long id, @Param("delta") BigDecimal delta);

    default int deleteByOrderId(Long orderId) {
        return delete(ErpPurchaseOrderItemDO::getOrderId, orderId);
    }

    /**
     * 按产品聚合"采购在途"未到数量：SUM(count - IFNULL(in_count, 0))
     *
     * 平台定制：采购在途统计口径 = 已审核采购订单行的 (count - in_count) 按产品聚合；
     * IFNULL 兜底新建订单行 in_count 为 NULL 的场景（与 MesProWorkOrderMapper 的 IFNULL 先例一致）；
     * 负数（超收异常）不在此处截断，由上层 Service 统一截断 0
     *
     * 注意：使用标准 QueryWrapper，多租户条件由 MyBatis-Plus 租户插件自动追加，禁止手写 SQL 绕过
     *
     * @param orderIds 已审核采购订单编号集合（须非空）
     * @return key = 产品编号，value = SUM(count - in_count)，无匹配产品时不出现在 Map 中
     */
    default Map<Long, BigDecimal> selectTransitCountMapByOrderIdIn(Collection<Long> orderIds) {
        List<Map<String, Object>> rows = selectMaps(new QueryWrapper<ErpPurchaseOrderItemDO>()
                .select("product_id", "SUM(count - IFNULL(in_count, 0)) AS transit_count")
                .in("order_id", orderIds)
                .groupBy("product_id"));
        return rows.stream().collect(Collectors.toMap(
                row -> Long.valueOf(row.get("product_id").toString()),
                row -> row.get("transit_count") != null ? new BigDecimal(row.get("transit_count").toString())
                        : BigDecimal.ZERO,
                (a, b) -> b));
    }

    /**
     * 查询已审核采购订单下指定产品（可缺省为全部产品）的订单行，用于在途明细
     *
     * 未到数量的正数过滤（count - IFNULL(in_count,0) > 0）由上层 Service 在 Java 端完成，
     * 避免与 NULL 比较导致新建订单行被漏掉
     *
     * 注意：使用标准查询构造器，多租户条件由租户插件自动追加
     *
     * @param orderIds  已审核采购订单编号集合（须非空）
     * @param productId 产品编号，可为 null（不过滤）
     */
    default List<ErpPurchaseOrderItemDO> selectTransitItemListByOrderIdIn(Collection<Long> orderIds, Long productId) {
        return selectList(new LambdaQueryWrapperX<ErpPurchaseOrderItemDO>()
                .in(ErpPurchaseOrderItemDO::getOrderId, orderIds)
                .eq(productId != null, ErpPurchaseOrderItemDO::getProductId, productId));
    }

}
