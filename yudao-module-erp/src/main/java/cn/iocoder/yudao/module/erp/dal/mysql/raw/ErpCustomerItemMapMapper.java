package cn.iocoder.yudao.module.erp.dal.mysql.raw;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.erp.controller.admin.raw.vo.customeritem.ErpCustomerItemMapPageReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.raw.ErpCustomerItemMapDO;
import org.apache.ibatis.annotations.Mapper;

import java.time.LocalDate;
import java.util.List;

/**
 * ERP 客户物料对照表 Mapper
 *
 * @author 智慧管理平台
 */
@Mapper
public interface ErpCustomerItemMapMapper extends BaseMapperX<ErpCustomerItemMapDO> {

    default PageResult<ErpCustomerItemMapDO> selectPage(ErpCustomerItemMapPageReqVO reqVO) {
        return selectPage(reqVO, new LambdaQueryWrapperX<ErpCustomerItemMapDO>()
                .eqIfPresent(ErpCustomerItemMapDO::getCustomerId, reqVO.getCustomerId())
                .likeIfPresent(ErpCustomerItemMapDO::getCustomerItemCode, reqVO.getCustomerItemCode())
                .eqIfPresent(ErpCustomerItemMapDO::getProductId, reqVO.getProductId())
                .eqIfPresent(ErpCustomerItemMapDO::getStatus, reqVO.getStatus())
                .orderByDesc(ErpCustomerItemMapDO::getId));
    }

    /**
     * 取客户料号在指定日期生效的对照（状态启用、生效期覆盖）
     */
    default ErpCustomerItemMapDO selectEffective(Long customerId, String customerItemCode, LocalDate date) {
        return selectOne(new LambdaQueryWrapperX<ErpCustomerItemMapDO>()
                .eq(ErpCustomerItemMapDO::getCustomerId, customerId)
                .eq(ErpCustomerItemMapDO::getCustomerItemCode, customerItemCode)
                .eq(ErpCustomerItemMapDO::getStatus, 0)
                .le(ErpCustomerItemMapDO::getEffectiveStart, date)
                .and(w -> w.isNull(ErpCustomerItemMapDO::getEffectiveEnd)
                        .or().ge(ErpCustomerItemMapDO::getEffectiveEnd, date))
                .orderByDesc(ErpCustomerItemMapDO::getEffectiveStart)
                .last("LIMIT 1"));
    }

    default List<ErpCustomerItemMapDO> selectListByCustomerId(Long customerId) {
        return selectList(ErpCustomerItemMapDO::getCustomerId, customerId);
    }

}