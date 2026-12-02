package cn.iocoder.yudao.module.erp.dal.mysql.stock;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.erp.controller.admin.stock.vo.recon.ErpStockReconDiffPageReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.stock.ErpStockReconDiffDO;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface ErpStockReconDiffMapper extends BaseMapperX<ErpStockReconDiffDO> {

    default PageResult<ErpStockReconDiffDO> selectPage(ErpStockReconDiffPageReqVO reqVO) {
        return selectPage(reqVO, new LambdaQueryWrapperX<ErpStockReconDiffDO>()
                .eqIfPresent(ErpStockReconDiffDO::getBatchNo, reqVO.getBatchNo())
                .eqIfPresent(ErpStockReconDiffDO::getCheckType, reqVO.getCheckType())
                .eqIfPresent(ErpStockReconDiffDO::getProductId, reqVO.getProductId())
                .eqIfPresent(ErpStockReconDiffDO::getWarehouseId, reqVO.getWarehouseId())
                .orderByDesc(ErpStockReconDiffDO::getId));
    }

}
