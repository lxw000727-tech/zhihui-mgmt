package cn.iocoder.yudao.module.erp.dal.mysql.purchase;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.MPJLambdaWrapperX;
import cn.iocoder.yudao.framework.mybatis.core.util.LikePatternUtils;
import cn.iocoder.yudao.module.erp.controller.admin.purchase.vo.order.ErpPurchaseOrderPageReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.purchase.ErpPurchaseOrderDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.purchase.ErpSupplierDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.purchase.ErpPurchaseOrderItemDO;
import cn.iocoder.yudao.module.erp.enums.ErpAuditStatus;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/**
 * ERP 采购订单 Mapper
 *
 * @author 拓普 ERP
 */
@Mapper
public interface ErpPurchaseOrderMapper extends BaseMapperX<ErpPurchaseOrderDO> {

    default PageResult<ErpPurchaseOrderDO> selectPage(ErpPurchaseOrderPageReqVO reqVO) {
        MPJLambdaWrapperX<ErpPurchaseOrderDO> query = new MPJLambdaWrapperX<ErpPurchaseOrderDO>()
                .likeIfPresent(ErpPurchaseOrderDO::getNo, reqVO.getNo())
                .eqIfPresent(ErpPurchaseOrderDO::getSupplierId, reqVO.getSupplierId())
                .betweenIfPresent(ErpPurchaseOrderDO::getOrderTime, reqVO.getOrderTime())
                .eqIfPresent(ErpPurchaseOrderDO::getStatus, reqVO.getStatus())
                .likeIfPresent(ErpPurchaseOrderDO::getRemark, reqVO.getRemark())
                .eqIfPresent(ErpPurchaseOrderDO::getCreator, reqVO.getCreator())
                .orderByDesc(ErpPurchaseOrderDO::getCreateTime).orderByDesc(ErpPurchaseOrderDO::getId);
        // 单关键字（批 A1 / G1）：订单号 no、供应商名称，多字段 OR 后括号包裹，与其它条件 AND。
        // 供应商名称不在订单表（只有 supplier_id），需联表 erp_supplier；1:1 关联不放大行数，
        // 副表租户/逻辑删除条件由 MPJ 既有 join 机制处理。本 join 是本构造的第一个 join，固定别名 t1（主表 t）。
        // 片段形式：t.no LIKE {0} ESCAPE '!' / t1.name LIKE {0} ESCAPE '!'，pattern 走参数绑定
        String keywordPattern = LikePatternUtils.buildKeywordPattern(reqVO.getKeyword());
        if (keywordPattern != null) {
            query.leftJoin(ErpSupplierDO.class, ErpSupplierDO::getId, ErpPurchaseOrderDO::getSupplierId)
                    .and(w -> w.apply("t.no LIKE {0} ESCAPE '!'", keywordPattern)
                            .or().apply("t1.name LIKE {0} ESCAPE '!'", keywordPattern));
        }
        // 入库状态。为什么需要 t. 的原因，是因为联表查询时，需要指定表名，不然会报 in_count 错误
        if (Objects.equals(reqVO.getInStatus(), ErpPurchaseOrderPageReqVO.IN_STATUS_NONE)) {
            query.eq(ErpPurchaseOrderDO::getInCount, 0);
        } else if (Objects.equals(reqVO.getInStatus(), ErpPurchaseOrderPageReqVO.IN_STATUS_PART)) {
            query.gt(ErpPurchaseOrderDO::getInCount, 0).apply("t.in_count < t.total_count");
        } else if (Objects.equals(reqVO.getInStatus(), ErpPurchaseOrderPageReqVO.IN_STATUS_ALL)) {
            query.apply("t.in_count = t.total_count");
        }
        // 退货状态
        if (Objects.equals(reqVO.getReturnStatus(), ErpPurchaseOrderPageReqVO.RETURN_STATUS_NONE)) {
            query.eq(ErpPurchaseOrderDO::getReturnCount, 0);
        } else if (Objects.equals(reqVO.getReturnStatus(), ErpPurchaseOrderPageReqVO.RETURN_STATUS_PART)) {
            query.gt(ErpPurchaseOrderDO::getReturnCount, 0).apply("t.return_count < t.total_count");
        } else if (Objects.equals(reqVO.getReturnStatus(), ErpPurchaseOrderPageReqVO.RETURN_STATUS_ALL)) {
            query.apply("t.return_count = t.total_count");
        }
        // 可采购入库
        if (Boolean.TRUE.equals(reqVO.getInEnable())) {
            query.eq(ErpPurchaseOrderDO::getStatus, ErpAuditStatus.APPROVE.getStatus())
                    .apply("t.in_count < t.total_count");
        }
        // 可采购退货
        if (Boolean.TRUE.equals(reqVO.getReturnEnable())) {
            query.eq(ErpPurchaseOrderDO::getStatus, ErpAuditStatus.APPROVE.getStatus())
                    .apply("t.return_count < t.in_count");
        }
        if (reqVO.getProductId() != null) {
            query.leftJoin(ErpPurchaseOrderItemDO.class, ErpPurchaseOrderItemDO::getOrderId, ErpPurchaseOrderDO::getId)
                    .eq(reqVO.getProductId() != null, ErpPurchaseOrderItemDO::getProductId, reqVO.getProductId())
                    .groupBy(ErpPurchaseOrderDO::getId); // 避免 1 对多查询，产生相同的 1
        }
        return selectJoinPage(reqVO, ErpPurchaseOrderDO.class, query);
    }

    default int updateByIdAndStatus(Long id, Integer status, ErpPurchaseOrderDO updateObj) {
        return update(updateObj, new LambdaUpdateWrapper<ErpPurchaseOrderDO>()
                .eq(ErpPurchaseOrderDO::getId, id).eq(ErpPurchaseOrderDO::getStatus, status));
    }

    default ErpPurchaseOrderDO selectByNo(String no) {
        return selectOne(ErpPurchaseOrderDO::getNo, no);
    }

    /**
     * 按增量原子更新采购订单头的已入库数量（L115：替代快照聚合后的整值覆盖，杜绝并发丢更新）
     *
     * 直接以数据库行级原子运算写入，不读取旧值；多租户条件由租户插件自动追加
     *
     * @param id    采购订单编号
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
    @Update("UPDATE erp_purchase_order SET in_count = IFNULL(in_count, 0) + #{delta} " +
            "WHERE id = #{id} AND deleted = 0")
    int increaseInCount(@Param("id") Long id, @Param("delta") BigDecimal delta);

    /** L137：参数绑定负增量 + 下限守卫（in_count >= 本次冲减量才更新，0 行即拒绝，不做先查后改） */
    @Update("UPDATE erp_purchase_order SET in_count = IFNULL(in_count, 0) - #{delta} " +
            "WHERE id = #{id} AND deleted = 0 AND IFNULL(in_count, 0) >= #{delta}")
    int decreaseInCount(@Param("id") Long id, @Param("delta") BigDecimal delta);

    /**
     * 按状态查询采购订单列表（拓普定制：采购在途统计取已审核订单）
     *
     * 使用标准查询构造器，多租户条件由租户插件自动追加
     */
    default List<ErpPurchaseOrderDO> selectListByStatus(Integer status) {
        return selectList(new LambdaQueryWrapperX<ErpPurchaseOrderDO>()
                .eq(ErpPurchaseOrderDO::getStatus, status));
    }

}