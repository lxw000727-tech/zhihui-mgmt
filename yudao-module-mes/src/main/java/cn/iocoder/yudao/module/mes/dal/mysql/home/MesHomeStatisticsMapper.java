package cn.iocoder.yudao.module.mes.dal.mysql.home;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * MES 首页统计 Mapper
 *
 * @author 拓普 ERP
 */
@Mapper
public interface MesHomeStatisticsMapper {

    /**
     * 按状态统计工单数量
     *
     * @return 状态与数量列表
     */
    List<Map<String, Object>> selectWorkOrderCountGroupByStatus();

    /**
     * 统计报工产量合计
     *
     * @param beginTime >= 开始时间
     * @param endTime   < 结束时间
     * @return [feedbackQuantity, qualifiedQuantity, unqualifiedQuantity]
     */
    Map<String, BigDecimal> selectFeedbackSummary(@Param("beginTime") LocalDateTime beginTime,
                                                  @Param("endTime") LocalDateTime endTime);

    /**
     * 按设备状态统计设备台数
     */
    List<Map<String, Object>> selectMachineryCountGroupByStatus();

    /**
     * 统计未处置安灯记录数
     */
    Long selectAndonActiveCount();

    /**
     * 统计未完成维修工单数（草稿 + 维修中 + 待验收）
     */
    Long selectRepairActiveCount();

    /**
     * 按天聚合报工产量（近 N 天）
     */
    List<Map<String, Object>> selectDailyFeedbackTrend(@Param("beginTime") LocalDateTime beginTime,
                                                       @Param("endTime") LocalDateTime endTime);

    /**
     * 按部门统计工单数量（全厂口径）
     */
    List<Map<String, Object>> selectWorkOrderCountByDept();

    /**
     * 质量检验汇总（IQC/IPQC/OQC/RQC）
     */
    List<Map<String, Object>> selectQualitySummary();

    /**
     * 库存数量 Top10
     */
    List<Map<String, Object>> selectStockTop10();

    /**
     * 按天出入库趋势
     */
    List<Map<String, Object>> selectDailyIoTrend(@Param("beginTime") LocalDateTime beginTime);

    /**
     * 主数据与在途订单汇总数
     */
    Map<String, Object> selectMasterDataCounts();

}
