package cn.iocoder.yudao.module.erp.dal.mysql.stock;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.module.erp.dal.dataobject.stock.ErpStockReservationReleaseDO;
import org.apache.ibatis.annotations.Mapper;

/**
 * 预占释放审计 Mapper。
 *
 * @author 智慧管理平台
 */
@Mapper
public interface ErpStockReservationReleaseMapper extends BaseMapperX<ErpStockReservationReleaseDO> {

}