package cn.iocoder.yudao.module.erp.dal.mysql.mrp;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.erp.controller.admin.mrp.vo.suggestion.ErpMrpSuggestionPageReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.mrp.ErpMrpSuggestionDO;
import cn.iocoder.yudao.module.erp.enums.mrp.ErpMrpSuggestionStatusEnum;
import org.apache.ibatis.annotations.Mapper;

import java.util.Collection;
import java.util.List;

/**
 * ERP MRP 建议 Mapper
 *
 * @author 智慧管理平台
 */
@Mapper
public interface ErpMrpSuggestionMapper extends BaseMapperX<ErpMrpSuggestionDO> {

    default PageResult<ErpMrpSuggestionDO> selectPage(ErpMrpSuggestionPageReqVO reqVO) {
        return selectPage(reqVO, new LambdaQueryWrapperX<ErpMrpSuggestionDO>()
                .eqIfPresent(ErpMrpSuggestionDO::getRunId, reqVO.getRunId())
                .eqIfPresent(ErpMrpSuggestionDO::getSuggestionType, reqVO.getSuggestionType())
                .eqIfPresent(ErpMrpSuggestionDO::getStatus, reqVO.getStatus())
                .likeIfPresent(ErpMrpSuggestionDO::getItemCode, reqVO.getItemCode())
                .orderByAsc(ErpMrpSuggestionDO::getId));
    }

    default List<ErpMrpSuggestionDO> selectListByRunId(Long runId) {
        return selectList(ErpMrpSuggestionDO::getRunId, runId);
    }

    /**
     * 按状态查询建议（L165：重算前按需求范围重叠作废旧待确认建议）
     */
    default List<ErpMrpSuggestionDO> selectListByStatus(Integer status) {
        return selectList(ErpMrpSuggestionDO::getStatus, status);
    }

    /**
     * 按建议编号批量作废「待确认」建议（条件更新，已转单/已作废的行不动）
     */
    default int updateStatusToVoidedByIds(Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return 0;
        }
        ErpMrpSuggestionDO updateObj = new ErpMrpSuggestionDO();
        updateObj.setStatus(ErpMrpSuggestionStatusEnum.VOIDED.getStatus());
        return update(updateObj, new LambdaQueryWrapperX<ErpMrpSuggestionDO>()
                .in(ErpMrpSuggestionDO::getId, ids)
                .eq(ErpMrpSuggestionDO::getStatus, ErpMrpSuggestionStatusEnum.PENDING.getStatus()));
    }

    /**
     * 将指定批次的「待确认」建议作废（不动作废已转正式单的行）
     *
     * @param runIds 批次编号集合
     * @return 影响行数
     */
    default int updateStatusToVoidedByRunIds(Collection<Long> runIds) {
        ErpMrpSuggestionDO updateObj = new ErpMrpSuggestionDO();
        updateObj.setStatus(ErpMrpSuggestionStatusEnum.VOIDED.getStatus());
        return update(updateObj, new LambdaQueryWrapperX<ErpMrpSuggestionDO>()
                .in(ErpMrpSuggestionDO::getRunId, runIds)
                .eq(ErpMrpSuggestionDO::getStatus, ErpMrpSuggestionStatusEnum.PENDING.getStatus()));
    }

    /**
     * 转正式单：仅当状态仍为「待确认」时更新为「已转正式单」并回填单号（条件更新，防并发重复转单）
     *
     * @param id    建议编号
     * @param bizNo 正式单号
     * @return 影响行数，0 表示已被转单或已作废
     */
    default int updateStatusToConverted(Long id, String bizNo) {
        ErpMrpSuggestionDO updateObj = new ErpMrpSuggestionDO();
        updateObj.setStatus(ErpMrpSuggestionStatusEnum.CONVERTED.getStatus());
        updateObj.setBizNo(bizNo);
        return update(updateObj, new LambdaQueryWrapperX<ErpMrpSuggestionDO>()
                .eq(ErpMrpSuggestionDO::getId, id)
                .eq(ErpMrpSuggestionDO::getStatus, ErpMrpSuggestionStatusEnum.PENDING.getStatus()));
    }

    default int updateStatusById(Long id, Integer status) {
        ErpMrpSuggestionDO updateObj = new ErpMrpSuggestionDO();
        updateObj.setStatus(status);
        return update(updateObj, new LambdaQueryWrapperX<ErpMrpSuggestionDO>()
                .eq(ErpMrpSuggestionDO::getId, id)
                .eq(ErpMrpSuggestionDO::getStatus, ErpMrpSuggestionStatusEnum.PENDING.getStatus()));
    }

}
