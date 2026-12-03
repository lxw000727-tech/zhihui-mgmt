package cn.iocoder.yudao.module.erp.dal.mysql.stock;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.erp.controller.admin.stock.vo.recon.ErpStockReconDiffPageReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.stock.ErpStockReconDiffDO;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;

import java.time.LocalDateTime;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface ErpStockReconDiffMapper extends BaseMapperX<ErpStockReconDiffDO> {

    default PageResult<ErpStockReconDiffDO> selectPage(ErpStockReconDiffPageReqVO reqVO) {
        return selectPage(reqVO, new LambdaQueryWrapperX<ErpStockReconDiffDO>()
                .eqIfPresent(ErpStockReconDiffDO::getBatchNo, reqVO.getBatchNo())
                .eqIfPresent(ErpStockReconDiffDO::getCheckType, reqVO.getCheckType())
                .eqIfPresent(ErpStockReconDiffDO::getProductId, reqVO.getProductId())
                .eqIfPresent(ErpStockReconDiffDO::getWarehouseId, reqVO.getWarehouseId())
                .eqIfPresent(ErpStockReconDiffDO::getStatus, reqVO.getStatus())
                .orderByDesc(ErpStockReconDiffDO::getId));
    }

    /**
     * 条件处置：仅“待处理(0)”可流转，防止重复/越状态处置。
     */
    default int dispose(Long id, Integer status, Long handlerId, LocalDateTime handleTime, String remark) {
        ErpStockReconDiffDO updateObj = new ErpStockReconDiffDO();
        updateObj.setStatus(status);
        updateObj.setHandlerId(handlerId);
        updateObj.setHandleTime(handleTime);
        updateObj.setHandleRemark(remark);
        return update(updateObj, new UpdateWrapper<ErpStockReconDiffDO>()
                .eq("id", id).eq("status", 0));
    }

}
