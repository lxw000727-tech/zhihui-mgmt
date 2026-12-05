package cn.iocoder.yudao.module.erp.dal.mysql.sale;


import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.MPJLambdaWrapperX;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.out.ErpSaleOutPageReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOutDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOutItemDO;
import cn.iocoder.yudao.module.erp.enums.ErpAuditStatus;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;
import java.util.Objects;

/**
 * ERP 销售出库 Mapper
 *
 * @author 拓普 ERP
 */
@Mapper
public interface ErpSaleOutMapper extends BaseMapperX<ErpSaleOutDO> {

    default PageResult<ErpSaleOutDO> selectPage(ErpSaleOutPageReqVO reqVO) {
        MPJLambdaWrapperX<ErpSaleOutDO> query = new MPJLambdaWrapperX<ErpSaleOutDO>()
                .likeIfPresent(ErpSaleOutDO::getNo, reqVO.getNo())
                .eqIfPresent(ErpSaleOutDO::getCustomerId, reqVO.getCustomerId())
                .betweenIfPresent(ErpSaleOutDO::getOutTime, reqVO.getOutTime())
                .eqIfPresent(ErpSaleOutDO::getStatus, reqVO.getStatus())
                .likeIfPresent(ErpSaleOutDO::getRemark, reqVO.getRemark())
                .eqIfPresent(ErpSaleOutDO::getCreator, reqVO.getCreator())
                .eqIfPresent(ErpSaleOutDO::getAccountId, reqVO.getAccountId())
                .likeIfPresent(ErpSaleOutDO::getOrderNo, reqVO.getOrderNo())
                .orderByDesc(ErpSaleOutDO::getId);
        // 收款状态。为什么需要 t. 的原因，是因为联表查询时，需要指定表名，不然会报字段不存在的错误
        if (Objects.equals(reqVO.getReceiptStatus(), ErpSaleOutPageReqVO.RECEIPT_STATUS_NONE)) {
            query.eq(ErpSaleOutDO::getReceiptPrice, 0);
        } else if (Objects.equals(reqVO.getReceiptStatus(), ErpSaleOutPageReqVO.RECEIPT_STATUS_PART)) {
            query.gt(ErpSaleOutDO::getReceiptPrice, 0).apply("t.receipt_price < t.total_price");
        } else if (Objects.equals(reqVO.getReceiptStatus(), ErpSaleOutPageReqVO.RECEIPT_STATUS_ALL)) {
            query.apply("t.receipt_price = t.total_price");
        }
        if (Boolean.TRUE.equals(reqVO.getReceiptEnable())) {
            query.eq(ErpSaleOutDO::getStatus, ErpAuditStatus.APPROVE.getStatus())
                    .apply("t.receipt_price < t.total_price");
        }
        if (reqVO.getWarehouseId() != null || reqVO.getProductId() != null) {
            query.leftJoin(ErpSaleOutItemDO.class, ErpSaleOutItemDO::getOutId, ErpSaleOutDO::getId)
                    .eq(reqVO.getWarehouseId() != null, ErpSaleOutItemDO::getWarehouseId, reqVO.getWarehouseId())
                    .eq(reqVO.getProductId() != null, ErpSaleOutItemDO::getProductId, reqVO.getProductId())
                    .groupBy(ErpSaleOutDO::getId); // 避免 1 对多查询，产生相同的 1
        }
        return selectJoinPage(reqVO, ErpSaleOutDO.class, query);
    }

    default int updateByIdAndStatus(Long id, Integer status, ErpSaleOutDO updateObj) {
        return update(updateObj, new LambdaUpdateWrapper<ErpSaleOutDO>()
                .eq(ErpSaleOutDO::getId, id).eq(ErpSaleOutDO::getStatus, status));
    }

    /**
     * 条件推进预占状态（阶段二第 5 部分）。
     *
     * <p>超时释放与审核释放靠这条语句竞争：只有把 {@code reserved_released}
     * 从期望值改成目标值的那一方，才允许动库存预占；另一方行数为 0，直接让行。
     * 手写 SQL 显式带 {@code tenant_id} 与 {@code deleted=0}。
     *
     * @param expectFrom 期望原状态（0 有效 / 1 超时释放 / 2 随审核释放）
     * @return 影响行数：1 = 抢到，0 = 已被对方处理
     */
    @org.apache.ibatis.annotations.Update("UPDATE erp_sale_out SET reserved_released = #{to}, "
            + "update_time = NOW() WHERE id = #{id} AND tenant_id = #{tenantId} "
            + "AND reserved_released = #{from} AND deleted = 0")
    int casReservationReleased(@org.apache.ibatis.annotations.Param("id") Long id,
                               @org.apache.ibatis.annotations.Param("tenantId") Long tenantId,
                               @org.apache.ibatis.annotations.Param("from") int expectFrom,
                               @org.apache.ibatis.annotations.Param("to") int to);

    /**
     * 扫描「未审核且仍持有预占」的超时出库单（跨租户，调用方需在 executeIgnore 内使用）
     */
    default List<ErpSaleOutDO> selectTimeoutReservations(java.time.LocalDateTime deadline, int limit) {
        return selectList(new com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<ErpSaleOutDO>()
                .eq("status", 10)
                .eq("reserved_released", 0)
                .lt("create_time", deadline)
                .orderByAsc("id")
                .last("LIMIT " + Math.max(1, limit)));
    }

    default ErpSaleOutDO selectByNo(String no) {
        return selectOne(ErpSaleOutDO::getNo, no);
    }

    default Integer selectMaxBatchNo(Long orderId) {
        List<ErpSaleOutDO> outs = selectListByOrderId(orderId);
        return outs.stream()
                .map(ErpSaleOutDO::getBatchNo)
                .filter(java.util.Objects::nonNull)
                .max(Integer::compareTo)
                .orElse(0);
    }

    default List<ErpSaleOutDO> selectListByOrderId(Long orderId) {
        return selectList(ErpSaleOutDO::getOrderId, orderId);
    }

    default List<ErpSaleOutDO> selectListByStatus(Integer status) {
        return selectList(ErpSaleOutDO::getStatus, status);
    }

    /**
     * 按编号查询出库单，并对订单行加 FOR UPDATE 行锁（拓普定制：发运建单守恒复查串行化用）
     */
    default ErpSaleOutDO selectByIdForUpdate(Long id) {
        return selectOne(new LambdaQueryWrapperX<ErpSaleOutDO>()
                .eq(ErpSaleOutDO::getId, id)
                .last("FOR UPDATE"));
    }

}