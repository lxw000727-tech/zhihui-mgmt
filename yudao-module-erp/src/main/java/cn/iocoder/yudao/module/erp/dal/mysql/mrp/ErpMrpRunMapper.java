package cn.iocoder.yudao.module.erp.dal.mysql.mrp;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.erp.controller.admin.mrp.vo.run.ErpMrpRunPageReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.mrp.ErpMrpRunDO;
import cn.iocoder.yudao.module.erp.enums.mrp.ErpMrpRunStatusEnum;
import org.apache.ibatis.annotations.Mapper;

import java.util.Collection;
import java.util.List;

/**
 * ERP MRP 运算批次 Mapper
 *
 * @author 智慧管理平台
 */
@Mapper
public interface ErpMrpRunMapper extends BaseMapperX<ErpMrpRunDO> {

    default PageResult<ErpMrpRunDO> selectPage(ErpMrpRunPageReqVO reqVO) {
        return selectPage(reqVO, new LambdaQueryWrapperX<ErpMrpRunDO>()
                .likeIfPresent(ErpMrpRunDO::getNo, reqVO.getNo())
                .eqIfPresent(ErpMrpRunDO::getStatus, reqVO.getStatus())
                .betweenIfPresent(ErpMrpRunDO::getRunTime, reqVO.getRunTime())
                .orderByDesc(ErpMrpRunDO::getId));
    }

    /**
     * 按需求范围查询未被作废的运算批次（用于「同一批次重复生成建议，先作废旧建议行」）
     *
     * @param demandScope 需求范围快照
     * @return 批次列表
     */
    default List<ErpMrpRunDO> selectListByDemandScope(String demandScope) {
        return selectList(new LambdaQueryWrapperX<ErpMrpRunDO>()
                .eq(ErpMrpRunDO::getDemandScope, demandScope)
                .ne(ErpMrpRunDO::getStatus, ErpMrpRunStatusEnum.VOIDED.getStatus()));
    }

    default int updateStatusByIds(Collection<Long> ids, Integer status) {
        ErpMrpRunDO updateObj = new ErpMrpRunDO();
        updateObj.setStatus(status);
        return update(updateObj, new LambdaQueryWrapperX<ErpMrpRunDO>().in(ErpMrpRunDO::getId, ids));
    }

}
