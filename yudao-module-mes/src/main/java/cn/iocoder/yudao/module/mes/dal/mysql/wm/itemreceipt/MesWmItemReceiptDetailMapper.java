package cn.iocoder.yudao.module.mes.dal.mysql.wm.itemreceipt;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.module.mes.dal.dataobject.wm.itemreceipt.MesWmItemReceiptDetailDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

/**
 * MES 采购入库明细 Mapper
 */
@Mapper
public interface MesWmItemReceiptDetailMapper extends BaseMapperX<MesWmItemReceiptDetailDO> {

    default List<MesWmItemReceiptDetailDO> selectListByReceiptId(Long receiptId) {
        return selectList(MesWmItemReceiptDetailDO::getReceiptId, receiptId);
    }

    default List<MesWmItemReceiptDetailDO> selectListByLineId(Long lineId) {
        return selectList(MesWmItemReceiptDetailDO::getLineId, lineId);
    }

    /**
     * L168：批量查询收货单明细（按收货单 id 集合）
     */
    default List<MesWmItemReceiptDetailDO> selectListByReceiptIds(java.util.Collection<Long> receiptIds) {
        return selectList(MesWmItemReceiptDetailDO::getReceiptId, receiptIds);
    }

    default void deleteByReceiptId(Long receiptId) {
        delete(MesWmItemReceiptDetailDO::getReceiptId, receiptId);
    }

    default void deleteByLineId(Long lineId) {
        delete(MesWmItemReceiptDetailDO::getLineId, lineId);
    }

}
