package cn.iocoder.yudao.module.erp.dal.mysql.sale;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.aftersale.ErpSaleAfterSalePageReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleAfterSaleDO;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface ErpSaleAfterSaleMapper extends BaseMapperX<ErpSaleAfterSaleDO> {

    default PageResult<ErpSaleAfterSaleDO> selectPage(ErpSaleAfterSalePageReqVO reqVO) {
        return selectPage(reqVO, new LambdaQueryWrapperX<ErpSaleAfterSaleDO>()
                .eqIfPresent(ErpSaleAfterSaleDO::getOrderId, reqVO.getOrderId())
                .eqIfPresent(ErpSaleAfterSaleDO::getCustomerId, reqVO.getCustomerId())
                .eqIfPresent(ErpSaleAfterSaleDO::getStatus, reqVO.getStatus())
                .orderByDesc(ErpSaleAfterSaleDO::getId));
    }

    default int updateStatus(Long id, Integer from, Integer to, String result) {
        ErpSaleAfterSaleDO update = new ErpSaleAfterSaleDO();
        update.setStatus(to);
        update.setResult(result);
        return update(update, new UpdateWrapper<ErpSaleAfterSaleDO>()
                .eq("id", id).eq("status", from));
    }
}
