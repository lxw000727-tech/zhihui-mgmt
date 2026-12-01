package cn.iocoder.yudao.module.erp.dal.mysql.raw;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.erp.controller.admin.raw.vo.order.ErpRawOrderPageReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.raw.ErpRawOrderDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

/**
 * ERP 原始订单主单 Mapper
 *
 * @author 拓普定制
 */
@Mapper
public interface ErpRawOrderMapper extends BaseMapperX<ErpRawOrderDO> {

    default PageResult<ErpRawOrderDO> selectPage(ErpRawOrderPageReqVO reqVO) {
        return selectPage(reqVO, new LambdaQueryWrapperX<ErpRawOrderDO>()
                .likeIfPresent(ErpRawOrderDO::getCustomerNo, reqVO.getCustomerNo())
                .eqIfPresent(ErpRawOrderDO::getCustomerId, reqVO.getCustomerId())
                .eqIfPresent(ErpRawOrderDO::getDocType, reqVO.getDocType())
                .eqIfPresent(ErpRawOrderDO::getStatus, reqVO.getStatus())
                .likeIfPresent(ErpRawOrderDO::getSourceChannel, reqVO.getSourceChannel())
                .betweenIfPresent(ErpRawOrderDO::getReceivedTime, reqVO.getReceivedTime())
                .orderByDesc(ErpRawOrderDO::getId));
    }

    default ErpRawOrderDO selectLatestByBiz(Long customerId, String customerNo, Integer docType) {
        return selectOne(new LambdaQueryWrapperX<ErpRawOrderDO>()
                .eq(ErpRawOrderDO::getCustomerId, customerId)
                .eq(ErpRawOrderDO::getCustomerNo, customerNo)
                .eq(ErpRawOrderDO::getDocType, docType)
                .orderByDesc(ErpRawOrderDO::getVersion)
                .last("LIMIT 1"));
    }

    default List<ErpRawOrderDO> selectListByBiz(Long customerId, String customerNo, Integer docType) {
        return selectList(new LambdaQueryWrapperX<ErpRawOrderDO>()
                .eq(ErpRawOrderDO::getCustomerId, customerId)
                .eq(ErpRawOrderDO::getCustomerNo, customerNo)
                .eq(ErpRawOrderDO::getDocType, docType)
                .orderByDesc(ErpRawOrderDO::getVersion));
    }

    default List<ErpRawOrderDO> selectListByStatus(Integer status) {
        return selectList(ErpRawOrderDO::getStatus, status);
    }

}