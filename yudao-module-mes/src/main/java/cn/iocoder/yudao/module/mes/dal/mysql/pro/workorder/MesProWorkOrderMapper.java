package cn.iocoder.yudao.module.mes.dal.mysql.pro.workorder;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.framework.mybatis.core.util.LikePatternUtils;
import cn.iocoder.yudao.module.mes.controller.admin.pro.workorder.vo.MesProWorkOrderPageReqVO;
import cn.iocoder.yudao.module.mes.dal.dataobject.pro.workorder.MesProWorkOrderDO;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import org.apache.ibatis.annotations.Mapper;

import java.math.BigDecimal;
import java.util.List;

/**
 * MES 生产工单 Mapper
 *
 * @author 智慧管理平台
 */
@Mapper
public interface MesProWorkOrderMapper extends BaseMapperX<MesProWorkOrderDO> {

    default PageResult<MesProWorkOrderDO> selectPage(MesProWorkOrderPageReqVO reqVO) {
        LambdaQueryWrapperX<MesProWorkOrderDO> query = new LambdaQueryWrapperX<MesProWorkOrderDO>()
                .likeIfPresent(MesProWorkOrderDO::getCode, reqVO.getCode())
                .likeIfPresent(MesProWorkOrderDO::getName, reqVO.getName())
                .eqIfPresent(MesProWorkOrderDO::getType, reqVO.getType())
                .likeIfPresent(MesProWorkOrderDO::getOrderSourceCode, reqVO.getOrderSourceCode())
                .eqIfPresent(MesProWorkOrderDO::getProductId, reqVO.getProductId())
                .eqIfPresent(MesProWorkOrderDO::getClientId, reqVO.getClientId())
                .eqIfPresent(MesProWorkOrderDO::getStatus, reqVO.getStatus())
                .betweenIfPresent(MesProWorkOrderDO::getRequestDate, reqVO.getRequestDate())
                .orderByDesc(MesProWorkOrderDO::getCreateTime).orderByDesc(MesProWorkOrderDO::getId);
        // 单关键字（批 A1 / G1）：工单编码 code、工单名称 name、来源单号 order_source_code，多字段 OR 后括号包裹，与其它条件 AND。
        // 单表页，片段用无别名列名：code LIKE {0} ESCAPE '!' / name LIKE {0} ESCAPE '!' / order_source_code LIKE {0} ESCAPE '!'
        String keywordPattern = LikePatternUtils.buildKeywordPattern(reqVO.getKeyword());
        if (keywordPattern != null) {
            query.and(w -> w.apply("code LIKE {0} ESCAPE '!'", keywordPattern)
                    .or().apply("name LIKE {0} ESCAPE '!'", keywordPattern)
                    .or().apply("order_source_code LIKE {0} ESCAPE '!'", keywordPattern));
        }
        return selectPage(reqVO, query);
    }

    default MesProWorkOrderDO selectByCode(String code) {
        return selectOne(MesProWorkOrderDO::getCode, code);
    }

    default List<MesProWorkOrderDO> selectListByOrderSourceCode(String orderSourceCode) {
        return selectList(MesProWorkOrderDO::getOrderSourceCode, orderSourceCode);
    }

    /**
     * 按来源单据查询工单（当前读，加 FOR UPDATE 行锁）
     *
     * 用于销售订单关闭/反审核前的否决校验：监听器与发布方处于同一事务，普通 SELECT 读的是事务快照，
     * 看不到并发下推事务在锁等待期间已提交的工单，校验会失效。此处必须用当前读，才能读到最新已提交数据。
     *
     * 锁顺序：调用方（发布方）已持有销售订单行锁，本查询的工单行锁排在其后，顺序为「订单行 → 工单」，
     * 与下推路径一致，不得反转；调用方必须在事务内调用（无事务则 FOR UPDATE 立即释放，锁失效）。
     *
     * 已知风险：order_source_code / order_source_type 目前无索引，本查询会全表扫描并锁定扫描到的行及间隙；
     * 当前数据量小可接受，后续应补 (order_source_code, order_source_type) 索引。
     *
     * @param orderSourceCode 来源单据编号
     * @param orderSourceType 来源类型
     * @return 工单列表
     */
    default List<MesProWorkOrderDO> selectListByOrderSourceCodeForUpdate(String orderSourceCode,
                                                                        Integer orderSourceType) {
        return selectList(new LambdaQueryWrapperX<MesProWorkOrderDO>()
                .eq(MesProWorkOrderDO::getOrderSourceCode, orderSourceCode)
                .eq(MesProWorkOrderDO::getOrderSourceType, orderSourceType)
                .last("FOR UPDATE"));
    }

    default void updateProducedQuantity(Long id, BigDecimal incrQuantityProduced) {
        update(null, new LambdaUpdateWrapper<MesProWorkOrderDO>()
                .eq(MesProWorkOrderDO::getId, id)
                .setSql("quantity_produced = IFNULL(quantity_produced, 0) + " + incrQuantityProduced));
    }

    default Long selectCountByVendorId(Long vendorId) {
        return selectCount(MesProWorkOrderDO::getVendorId, vendorId);
    }

}
