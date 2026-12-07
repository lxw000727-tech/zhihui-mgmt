package cn.iocoder.yudao.module.erp.dal.mysql.raw;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.erp.controller.admin.raw.vo.order.ErpRawOrderPageReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.raw.ErpRawOrderDO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.math.BigDecimal;
import java.util.List;

/**
 * ERP 原始订单主单 Mapper
 *
 * @author 智慧管理平台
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

    /**
     * 客户已用信用额度：由原始订单转出的系统销售订单中，已审核且未关闭的 total_price 累计。
     *
     * 说明：以 convert_map 存在为“由原始订单转出”的判据；EXISTS 保证一张系统单只计一次
     * （拆转 1:N 会有多条映射行）。草稿/已关闭/已取消不计入。
     */
    @Select("SELECT COALESCE(SUM(o.total_price), 0) FROM erp_sale_order o "
            + "WHERE o.deleted = 0 AND o.customer_id = #{customerId} AND o.status = 20 AND o.closed = 0 "
            + "AND EXISTS (SELECT 1 FROM erp_raw_order_convert_map m "
            + "WHERE m.sale_order_id = o.id AND m.deleted = 0 AND m.tenant_id = o.tenant_id)")
    BigDecimal selectConvertedSaleOrderTotalByCustomer(@Param("customerId") Long customerId);

}