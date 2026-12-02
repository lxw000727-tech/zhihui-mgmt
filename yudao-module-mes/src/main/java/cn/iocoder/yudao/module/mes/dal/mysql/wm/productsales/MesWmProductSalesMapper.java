package cn.iocoder.yudao.module.mes.dal.mysql.wm.productsales;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.MPJLambdaWrapperX;
import cn.iocoder.yudao.framework.mybatis.core.util.LikePatternUtils;
import cn.iocoder.yudao.module.mes.controller.admin.wm.productsales.vo.MesWmProductSalesPageReqVO;
import cn.iocoder.yudao.module.mes.dal.dataobject.wm.productsales.MesWmProductSalesDO;
import cn.iocoder.yudao.module.mes.dal.dataobject.wm.salesnotice.MesWmSalesNoticeDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

/**
 * MES 销售出库单 Mapper
 *
 * @author 拓普 ERP
 */
@Mapper
public interface MesWmProductSalesMapper extends BaseMapperX<MesWmProductSalesDO> {

    /**
     * 销售出库单分页（批 A1：改 MPJ 联表，支撑「发货通知单号」检索）
     *
     * 关联：mes_wm_product_sales.notice_id = mes_wm_sales_notice.id，N:1（一张出库单至多引用一张通知单），
     * LEFT JOIN 不放大行数、不丢主行；副表租户 / 逻辑删除条件由 MPJ 既有 join 机制处理
     * （sub-table-logic=true，logic-del-type=on → 写在 ON 子句：通知单已逻辑删除时主行仍在、通知单号为空）。
     *
     * 显式 select：主表 selectAll；通知表只取 code 并用 selectAs 起别名 notice_code
     * （MesWmProductSalesDO 无 noticeCode 属性，该列不改变返回的 DO，页面上的 noticeCode 仍由 Controller 回填）。
     * 通知表是本构造唯一的 join，固定别名 t1（主表 t）。
     */
    default PageResult<MesWmProductSalesDO> selectPage(MesWmProductSalesPageReqVO reqVO) {
        return selectJoinPage(reqVO, MesWmProductSalesDO.class, buildPageQuery(reqVO));
    }

    /**
     * 构造分页查询条件（独立成方法，便于测试断言显式 select 与 join 形态；与导出共用）
     */
    default MPJLambdaWrapperX<MesWmProductSalesDO> buildPageQuery(MesWmProductSalesPageReqVO reqVO) {
        MPJLambdaWrapperX<MesWmProductSalesDO> query = new MPJLambdaWrapperX<MesWmProductSalesDO>()
                .selectAll(MesWmProductSalesDO.class)
                .leftJoin(MesWmSalesNoticeDO.class, MesWmSalesNoticeDO::getId, MesWmProductSalesDO::getNoticeId)
                .selectAs(MesWmSalesNoticeDO::getCode, "notice_code")
                .likeIfPresent(MesWmProductSalesDO::getCode, reqVO.getCode())
                .likeIfPresent(MesWmProductSalesDO::getName, reqVO.getName())
                .likeIfPresent(MesWmProductSalesDO::getSalesOrderCode, reqVO.getSalesOrderCode())
                .likeIfPresent(MesWmProductSalesDO::getErpOutNo, reqVO.getErpOutNo())
                .likeIfPresent(MesWmSalesNoticeDO::getCode, reqVO.getNoticeCode())
                .eqIfPresent(MesWmProductSalesDO::getClientId, reqVO.getClientId())
                .eqIfPresent(MesWmProductSalesDO::getStatus, reqVO.getStatus())
                .betweenIfPresent(MesWmProductSalesDO::getSalesDate, reqVO.getShipmentDate())
                .orderByDesc(MesWmProductSalesDO::getCreateTime).orderByDesc(MesWmProductSalesDO::getId);
        // 单关键字（批 A1 / G1）：出库单号 code、ERP 出库单号 erp_out_no、发货通知单号 notice.code，多字段 OR 后括号包裹，与其它条件 AND。
        // MPJ 片段形式（主表别名 t，通知表别名 t1）：t.code LIKE {0} ESCAPE '!' / t.erp_out_no LIKE {0} ESCAPE '!' / t1.code LIKE {0} ESCAPE '!'
        String keywordPattern = LikePatternUtils.buildKeywordPattern(reqVO.getKeyword());
        if (keywordPattern != null) {
            query.and(w -> w.apply("t.code LIKE {0} ESCAPE '!'", keywordPattern)
                    .or().apply("t.erp_out_no LIKE {0} ESCAPE '!'", keywordPattern)
                    .or().apply("t1.code LIKE {0} ESCAPE '!'", keywordPattern));
        }
        return query;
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
