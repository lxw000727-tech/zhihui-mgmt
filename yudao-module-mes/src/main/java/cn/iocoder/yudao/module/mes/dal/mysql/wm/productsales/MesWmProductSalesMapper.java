package cn.iocoder.yudao.module.mes.dal.mysql.wm.productsales;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.mes.controller.admin.wm.productsales.vo.MesWmProductSalesPageReqVO;
import cn.iocoder.yudao.module.mes.dal.dataobject.wm.productsales.MesWmProductSalesDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

/**
 * MES 销售出库单 Mapper
 *
 * @author 芋道源码
 */
@Mapper
public interface MesWmProductSalesMapper extends BaseMapperX<MesWmProductSalesDO> {

    default PageResult<MesWmProductSalesDO> selectPage(MesWmProductSalesPageReqVO reqVO) {
        return selectPage(reqVO, new LambdaQueryWrapperX<MesWmProductSalesDO>()
                .likeIfPresent(MesWmProductSalesDO::getCode, reqVO.getCode())
                .likeIfPresent(MesWmProductSalesDO::getName, reqVO.getName())
                .likeIfPresent(MesWmProductSalesDO::getSalesOrderCode, reqVO.getSalesOrderCode())
                .eqIfPresent(MesWmProductSalesDO::getClientId, reqVO.getClientId())
                .eqIfPresent(MesWmProductSalesDO::getStatus, reqVO.getStatus())
                .betweenIfPresent(MesWmProductSalesDO::getSalesDate, reqVO.getShipmentDate())
                .orderByDesc(MesWmProductSalesDO::getId));
    }

    default MesWmProductSalesDO selectByCode(String code) {
        return selectOne(MesWmProductSalesDO::getCode, code);
    }

    default List<MesWmProductSalesDO> selectListByClientId(Long clientId) {
        return selectList(MesWmProductSalesDO::getClientId, clientId);
    }

    default List<MesWmProductSalesDO> selectListByNoticeId(Long noticeId) {
        return selectList(new LambdaQueryWrapperX<MesWmProductSalesDO>()
                .eq(MesWmProductSalesDO::getNoticeId, noticeId));
    }

    /**
     * 按 ERP 出库单号查询产品销售单（拓普定制：发运承运回填的关联键）
     */
    default List<MesWmProductSalesDO> selectListByErpOutNo(String erpOutNo) {
        return selectList(new LambdaQueryWrapperX<MesWmProductSalesDO>()
                .eq(MesWmProductSalesDO::getErpOutNo, erpOutNo));
    }

    /**
     * 按 ERP 出库单号单向回填承运商与运单号（拓普定制：发运事件驱动，禁止反向同步）
     */
    default int updateCarrierByErpOutNo(String erpOutNo, String carrier, String shippingNumber) {
        // 两个回填值都为空时不生成 UPDATE（避免无 SET 子句的 SQL 语法错误，如方式1自有车无承运信息）
        if ((carrier == null || carrier.isEmpty()) && (shippingNumber == null || shippingNumber.isEmpty())) {
            return 0;
        }
        return update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<MesWmProductSalesDO>()
                .eq(MesWmProductSalesDO::getErpOutNo, erpOutNo)
                .set(carrier != null, MesWmProductSalesDO::getCarrier, carrier)
                .set(shippingNumber != null, MesWmProductSalesDO::getShippingNumber, shippingNumber));
    }

}
