package cn.iocoder.yudao.module.erp.dal.mysql.sale;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.framework.mybatis.core.util.LikePatternUtils;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.shipment.ErpSaleShipmentPageReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleShipmentDO;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import org.apache.ibatis.annotations.Mapper;

import java.util.Collection;
import java.util.List;

/**
 * ERP 销售发运单 Mapper（平台定制）
 *
 * @author 智慧管理平台
 */
@Mapper
public interface ErpSaleShipmentMapper extends BaseMapperX<ErpSaleShipmentDO> {

    default PageResult<ErpSaleShipmentDO> selectPage(ErpSaleShipmentPageReqVO reqVO) {
        LambdaQueryWrapperX<ErpSaleShipmentDO> query = new LambdaQueryWrapperX<ErpSaleShipmentDO>()
                .likeIfPresent(ErpSaleShipmentDO::getNo, reqVO.getNo())
                .eqIfPresent(ErpSaleShipmentDO::getOutId, reqVO.getOutId())
                .likeIfPresent(ErpSaleShipmentDO::getOutNo, reqVO.getOutNo())
                .likeIfPresent(ErpSaleShipmentDO::getOrderNo, reqVO.getOrderNo())
                .eqIfPresent(ErpSaleShipmentDO::getDeliveryMethod, reqVO.getDeliveryMethod())
                .eqIfPresent(ErpSaleShipmentDO::getStatus, reqVO.getStatus())
                .likeIfPresent(ErpSaleShipmentDO::getWaybillNo, reqVO.getWaybillNo())
                // 创建时间范围（D5）：betweenIfPresent 对 [v] / [v,null] / [null,v] / [] 分别生成 ge / ge / le / 不加条件
                .betweenIfPresent(ErpSaleShipmentDO::getCreateTime, reqVO.getCreateTime())
                .orderByDesc(ErpSaleShipmentDO::getCreateTime).orderByDesc(ErpSaleShipmentDO::getId);
        // 单关键字（批 A1 / G1，D1 冻结）：只新增 no / outNo / orderNo 三字段 OR 组，括号包裹后与其它条件 AND；
        // 原三个独立参数的 likeIfPresent 原样保留、语义不变。单表页，片段用无别名列名。
        String keywordPattern = LikePatternUtils.buildKeywordPattern(reqVO.getKeyword());
        if (keywordPattern != null) {
            query.and(w -> w.apply("no LIKE {0} ESCAPE '!'", keywordPattern)
                    .or().apply("out_no LIKE {0} ESCAPE '!'", keywordPattern)
                    .or().apply("order_no LIKE {0} ESCAPE '!'", keywordPattern));
        }
        return selectPage(reqVO, query);
    }

    default ErpSaleShipmentDO selectByIdForUpdate(Long id) {
        return selectOne(new LambdaQueryWrapperX<ErpSaleShipmentDO>()
                .eq(ErpSaleShipmentDO::getId, id).last("FOR UPDATE"));
    }

    default ErpSaleShipmentDO selectByNo(String no) {
        return selectOne(ErpSaleShipmentDO::getNo, no);
    }

    /**
     * 查询出库单下的发运单
     *
     * @param outId 出库单编号
     * @param excludeStatuses 排除的status集合（可 null：查全部；如排除 4已取消 = 查未取消）
     */
    default List<ErpSaleShipmentDO> selectListByOutId(Long outId, Collection<Integer> excludeStatuses) {
        return selectList(new LambdaQueryWrapperX<ErpSaleShipmentDO>()
                .eq(ErpSaleShipmentDO::getOutId, outId)
                .notIn(excludeStatuses != null && !excludeStatuses.isEmpty(),
                        ErpSaleShipmentDO::getStatus, excludeStatuses));
    }

    /**
     * 状态条件更新（平台定制：所有状态推进的防重复与并发兜底，后到事务更新 0 行即被拒）
     */
    default int updateStatusByStatus(Long id, Integer fromStatus, ErpSaleShipmentDO updateObj) {
        return update(updateObj, new LambdaUpdateWrapper<ErpSaleShipmentDO>()
                .eq(ErpSaleShipmentDO::getId, id)
                .eq(ErpSaleShipmentDO::getStatus, fromStatus));
    }

    /**
     * 状态条件更新（多来源状态，如取消：仅 0待装车/1已装车 可取消）
     */
    default int updateStatusByStatusIn(Long id, Collection<Integer> fromStatuses, ErpSaleShipmentDO updateObj) {
        return update(updateObj, new LambdaUpdateWrapper<ErpSaleShipmentDO>()
                .eq(ErpSaleShipmentDO::getId, id)
                .in(ErpSaleShipmentDO::getStatus, fromStatuses));
    }

    /**
     * 统计出库单下指定状态的发运单数量（平台定制：反审核拦截用，未取消 = 排除已取消）
     */
    default Long selectCountByOutIdExcludeStatuses(Long outId, Collection<Integer> excludeStatuses) {
        return selectCount(new LambdaQueryWrapperX<ErpSaleShipmentDO>()
                .eq(ErpSaleShipmentDO::getOutId, outId)
                .notIn(excludeStatuses != null && !excludeStatuses.isEmpty(),
                        ErpSaleShipmentDO::getStatus, excludeStatuses));
    }

    /**
     * 待补录运单号清单：方式2 且 status ∈ {1已装车, 2在途} 且运单号为空（平台定制）
     */
    default List<ErpSaleShipmentDO> selectWaybillPendingList() {
        return selectList(new LambdaQueryWrapperX<ErpSaleShipmentDO>()
                .eq(ErpSaleShipmentDO::getDeliveryMethod, 2)
                .in(ErpSaleShipmentDO::getStatus,
                        ErpSaleShipmentDO.STATUS_LOADED, ErpSaleShipmentDO.STATUS_TRANSIT)
                .isNull(ErpSaleShipmentDO::getWaybillNo)
                .orderByDesc(ErpSaleShipmentDO::getId));
    }

}
