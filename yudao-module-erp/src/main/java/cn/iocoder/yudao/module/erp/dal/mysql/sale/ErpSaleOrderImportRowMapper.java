package cn.iocoder.yudao.module.erp.dal.mysql.sale;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOrderImportRowDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

/**
 * 销售订单导入明细行 Mapper。
 *
 * @author 智慧管理平台
 */
@Mapper
public interface ErpSaleOrderImportRowMapper extends BaseMapperX<ErpSaleOrderImportRowDO> {

    default List<ErpSaleOrderImportRowDO> selectListByTaskId(Long taskId) {
        return selectList(new LambdaQueryWrapperX<ErpSaleOrderImportRowDO>()
                .eq(ErpSaleOrderImportRowDO::getTaskId, taskId)
                .orderByAsc(ErpSaleOrderImportRowDO::getRowNo));
    }

    default List<ErpSaleOrderImportRowDO> selectTodoByTaskId(Long taskId) {
        return selectList(new LambdaQueryWrapperX<ErpSaleOrderImportRowDO>()
                .eq(ErpSaleOrderImportRowDO::getTaskId, taskId)
                .eq(ErpSaleOrderImportRowDO::getStatus, ErpSaleOrderImportRowDO.STATUS_TODO)
                .orderByAsc(ErpSaleOrderImportRowDO::getRowNo));
    }

    default long countByTaskIdAndStatus(Long taskId, String status) {
        return selectCount(new LambdaQueryWrapperX<ErpSaleOrderImportRowDO>()
                .eq(ErpSaleOrderImportRowDO::getTaskId, taskId)
                .eq(ErpSaleOrderImportRowDO::getStatus, status));
    }

}