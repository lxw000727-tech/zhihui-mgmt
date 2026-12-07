package cn.iocoder.yudao.module.erp.dal.mysql.sale;

import cn.hutool.core.collection.CollUtil;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.refund.ErpSaleRefundPageReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleRefundDO;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import org.apache.ibatis.annotations.Mapper;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static cn.iocoder.yudao.framework.common.util.collection.CollectionUtils.convertMap;

/**
 * ERP 售后退款单 Mapper
 *
 * @author 智慧管理平台
 */
@Mapper
public interface ErpSaleRefundMapper extends BaseMapperX<ErpSaleRefundDO> {

    default PageResult<ErpSaleRefundDO> selectPage(ErpSaleRefundPageReqVO reqVO) {
        return selectPage(reqVO, new LambdaQueryWrapperX<ErpSaleRefundDO>()
                .likeIfPresent(ErpSaleRefundDO::getNo, reqVO.getNo())
                .likeIfPresent(ErpSaleRefundDO::getReturnNo, reqVO.getReturnNo())
                .eqIfPresent(ErpSaleRefundDO::getCustomerId, reqVO.getCustomerId())
                .eqIfPresent(ErpSaleRefundDO::getRefundType, reqVO.getRefundType())
                .eqIfPresent(ErpSaleRefundDO::getStatus, reqVO.getStatus())
                .eqIfPresent(ErpSaleRefundDO::getInvoiceRedFlag, reqVO.getInvoiceRedFlag())
                .orderByDesc(ErpSaleRefundDO::getId));
    }

    default ErpSaleRefundDO selectByNo(String no) {
        return selectOne(ErpSaleRefundDO::getNo, no);
    }

    default List<ErpSaleRefundDO> selectListByReturnId(Long returnId) {
        return selectList(ErpSaleRefundDO::getReturnId, returnId);
    }

    /**
     * 统计退货单下状态在 statuses 内的退款单数量（L75：人工确认退款完成前校验无待退款/失败可重试单）
     */
    default Long selectCountByReturnIdAndStatusIn(Long returnId, Collection<Integer> statuses) {
        return selectCount(new LambdaQueryWrapperX<ErpSaleRefundDO>()
                .eq(ErpSaleRefundDO::getReturnId, returnId)
                .in(ErpSaleRefundDO::getStatus, statuses));
    }

    /**
     * 状态条件更新：仅当当前状态在 fromStatuses 内才推进，返回影响行数
     *
     * 并发防重复退款的关键：依赖数据库行锁串行化，后到事务更新 0 行即视为已被处理
     */
    default int updateStatusByStatusIn(Long id, Collection<Integer> fromStatuses, ErpSaleRefundDO updateObj) {
        return update(updateObj, new LambdaUpdateWrapper<ErpSaleRefundDO>()
                .eq(ErpSaleRefundDO::getId, id)
                .in(CollUtil.isNotEmpty(fromStatuses), ErpSaleRefundDO::getStatus, fromStatuses));
    }

    /**
     * 汇总该退货单下未取消（0待退款/1成功/2失败可重试）退款单的金额合计
     *
     * 待退款/失败可重试的记录同样占用退款额度（可能继续执行），取消后额度释放
     *
     * @param excludeRefundId 需排除的退款单编号（执行校验时排除自身，避免自己占用自己），可为 null
     */
    default BigDecimal selectRefundPriceSumByReturnId(Long returnId, Long excludeRefundId) {
        List<Map<String, Object>> result = selectMaps(new QueryWrapper<ErpSaleRefundDO>()
                .select("SUM(refund_price) AS refund_price_sum")
                .eq("return_id", returnId)
                .ne("status", ErpSaleRefundDO.STATUS_CANCELED)
                .ne(excludeRefundId != null, "id", excludeRefundId));
        if (CollUtil.isEmpty(result) || result.get(0) == null) {
            return BigDecimal.ZERO;
        }
        Object sum = result.get(0).get("refund_price_sum");
        return sum != null ? new BigDecimal(sum.toString()) : BigDecimal.ZERO;
    }


    /**
     * 订单维度占用中退款合计（待退款/失败可重试，type 1+2），执行校验可排除自身。
     */
    default BigDecimal selectPendingRefundPriceSumByOrderId(Long orderId, Long excludeRefundId) {
        List<Map<String, Object>> result = selectMaps(new QueryWrapper<ErpSaleRefundDO>()
                .select("SUM(refund_price) AS refund_price_sum")
                .eq("order_id", orderId)
                .in("status", List.of(ErpSaleRefundDO.STATUS_WAIT, ErpSaleRefundDO.STATUS_FAIL_RETRYABLE))
                .ne(excludeRefundId != null, "id", excludeRefundId));
        if (CollUtil.isEmpty(result) || result.get(0) == null) {
            return BigDecimal.ZERO;
        }
        Object sum = result.get(0).get("refund_price_sum");
        return sum != null ? new BigDecimal(sum.toString()) : BigDecimal.ZERO;
    }

    /**
     * 批量订单维度占用中退款合计（type 1+2，待退款/失败可重试）。
     */
    default Map<Long, BigDecimal> selectPendingRefundPriceSumMapByOrderIds(Collection<Long> orderIds) {
        if (CollUtil.isEmpty(orderIds)) {
            return Collections.emptyMap();
        }
        List<Map<String, Object>> rows = selectMaps(new QueryWrapper<ErpSaleRefundDO>()
                .select("order_id", "SUM(refund_price) AS refund_price_sum")
                .in("order_id", orderIds)
                .in("status", List.of(ErpSaleRefundDO.STATUS_WAIT, ErpSaleRefundDO.STATUS_FAIL_RETRYABLE))
                .groupBy("order_id"));
        return convertMap(rows, row -> Long.valueOf(row.get("order_id").toString()),
                row -> new BigDecimal(row.get("refund_price_sum").toString()));
    }
    /**
     * 批量汇总各退货单下未取消退款单的金额合计（L119 列表页占用额），一次 GROUP BY，查询次数与行数无关
     *
     * 口径与 {@link #selectRefundPriceSumByReturnId(Long, Long)} 一致：status != 已取消
     *
     * @param returnIds 退货单编号集合（须非空）
     * @return key 退货单编号，value 未取消退款单金额合计；无退款单的退货单不出现在 Map 中
     */
    default Map<Long, BigDecimal> selectRefundPriceSumMapByReturnIds(Collection<Long> returnIds) {
        if (CollUtil.isEmpty(returnIds)) {
            return Collections.emptyMap();
        }
        List<Map<String, Object>> rows = selectMaps(new QueryWrapper<ErpSaleRefundDO>()
                .select("return_id", "SUM(refund_price) AS refund_price_sum")
                .in("return_id", returnIds)
                .ne("status", ErpSaleRefundDO.STATUS_CANCELED)
                .groupBy("return_id"));
        return convertMap(rows, row -> Long.valueOf(row.get("return_id").toString()),
                row -> new BigDecimal(row.get("refund_price_sum").toString()));
    }

}
