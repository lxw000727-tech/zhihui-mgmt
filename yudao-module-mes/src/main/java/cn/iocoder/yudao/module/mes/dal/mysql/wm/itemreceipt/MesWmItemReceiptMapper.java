package cn.iocoder.yudao.module.mes.dal.mysql.wm.itemreceipt;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.framework.mybatis.core.util.LikePatternUtils;
import cn.iocoder.yudao.module.mes.controller.admin.wm.itemreceipt.vo.MesWmItemReceiptPageReqVO;
import cn.iocoder.yudao.module.mes.dal.dataobject.wm.itemreceipt.MesWmItemReceiptDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

/**
 * MES 采购入库单 Mapper
 */
@Mapper
public interface MesWmItemReceiptMapper extends BaseMapperX<MesWmItemReceiptDO> {

    default PageResult<MesWmItemReceiptDO> selectPage(MesWmItemReceiptPageReqVO reqVO) {
        LambdaQueryWrapperX<MesWmItemReceiptDO> query = new LambdaQueryWrapperX<MesWmItemReceiptDO>()
                .likeIfPresent(MesWmItemReceiptDO::getCode, reqVO.getCode())
                .likeIfPresent(MesWmItemReceiptDO::getName, reqVO.getName())
                .eqIfPresent(MesWmItemReceiptDO::getVendorId, reqVO.getVendorId())
                .eqIfPresent(MesWmItemReceiptDO::getStatus, reqVO.getStatus())
                .likeIfPresent(MesWmItemReceiptDO::getPurchaseOrderCode, reqVO.getPurchaseOrderCode())
                .betweenIfPresent(MesWmItemReceiptDO::getReceiptDate, reqVO.getReceiptDate())
                .orderByDesc(MesWmItemReceiptDO::getCreateTime).orderByDesc(MesWmItemReceiptDO::getId);
        // 单关键字（批 A1 / G1）：入库单编码 code、采购订单号 purchase_order_code，多字段 OR 后括号包裹，与其它条件 AND。
        // 单表页，片段用无别名列名：code LIKE {0} ESCAPE '!' / purchase_order_code LIKE {0} ESCAPE '!'
        String keywordPattern = LikePatternUtils.buildKeywordPattern(reqVO.getKeyword());
        if (keywordPattern != null) {
            query.and(w -> w.apply("code LIKE {0} ESCAPE '!'", keywordPattern)
                    .or().apply("purchase_order_code LIKE {0} ESCAPE '!'", keywordPattern));
        }
        return selectPage(reqVO, query);
    }

    default MesWmItemReceiptDO selectByCode(String code) {
        return selectOne(MesWmItemReceiptDO::getCode, code);
    }

    default Long selectCountByVendorId(Long vendorId) {
        return selectCount(MesWmItemReceiptDO::getVendorId, vendorId);
    }

    default List<MesWmItemReceiptDO> selectListByVendorId(Long vendorId) {
        return selectList(MesWmItemReceiptDO::getVendorId, vendorId);
    }

    /**
     * L168：到货通知单下的全部收货单（用于在通知行锁内汇总已收量）
     */
    default List<MesWmItemReceiptDO> selectListByNoticeId(Long noticeId) {
        return selectList(MesWmItemReceiptDO::getNoticeId, noticeId);
    }

}
