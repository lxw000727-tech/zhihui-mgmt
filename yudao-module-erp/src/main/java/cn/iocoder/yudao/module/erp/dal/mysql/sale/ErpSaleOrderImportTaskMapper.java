package cn.iocoder.yudao.module.erp.dal.mysql.sale;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.order.ErpSaleOrderImportPageReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOrderImportTaskDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

/**
 * 销售订单导入任务 Mapper。
 *
 * @author 智慧管理平台
 */
@Mapper
public interface ErpSaleOrderImportTaskMapper extends BaseMapperX<ErpSaleOrderImportTaskDO> {

    default ErpSaleOrderImportTaskDO selectByHashAndOperator(String fileHash, Long operatorId) {
        return selectOne(new LambdaQueryWrapperX<ErpSaleOrderImportTaskDO>()
                .eq(ErpSaleOrderImportTaskDO::getFileHash, fileHash)
                .eq(ErpSaleOrderImportTaskDO::getOperatorId, operatorId));
    }

    default PageResult<ErpSaleOrderImportTaskDO> selectPage(ErpSaleOrderImportPageReqVO reqVO, Long operatorId) {
        return selectPage(reqVO, new LambdaQueryWrapperX<ErpSaleOrderImportTaskDO>()
                .eq(ErpSaleOrderImportTaskDO::getOperatorId, operatorId)
                .eqIfPresent(ErpSaleOrderImportTaskDO::getStatus, reqVO.getStatus())
                .likeIfPresent(ErpSaleOrderImportTaskDO::getFileName, reqVO.getFileName())
                .orderByDesc(ErpSaleOrderImportTaskDO::getId));
    }

    default List<ErpSaleOrderImportTaskDO> selectListByIds(java.util.Collection<Long> ids) {
        return selectByIds(ids);
    }

}