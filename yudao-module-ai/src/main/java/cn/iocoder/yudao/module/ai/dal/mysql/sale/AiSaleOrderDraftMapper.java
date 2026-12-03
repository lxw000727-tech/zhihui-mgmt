package cn.iocoder.yudao.module.ai.dal.mysql.sale;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.ai.controller.admin.sale.vo.AiSaleOrderDraftPageReqVO;
import cn.iocoder.yudao.module.ai.dal.dataobject.sale.AiSaleOrderDraftDO;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * AI 销售订单草稿 Mapper。
 */
@Mapper
public interface AiSaleOrderDraftMapper extends BaseMapperX<AiSaleOrderDraftDO> {

    default PageResult<AiSaleOrderDraftDO> selectPage(AiSaleOrderDraftPageReqVO reqVO, Long scopeUserId) {
        return selectPage(reqVO, new LambdaQueryWrapperX<AiSaleOrderDraftDO>()
                .eq(AiSaleOrderDraftDO::getUserId, scopeUserId)
                .eqIfPresent(AiSaleOrderDraftDO::getStatus, reqVO.getStatus())
                .betweenIfPresent(AiSaleOrderDraftDO::getCreateTime, reqVO.getCreateTime())
                .orderByDesc(AiSaleOrderDraftDO::getCreateTime));
    }

    default PageResult<AiSaleOrderDraftDO> selectPageAdmin(AiSaleOrderDraftPageReqVO reqVO) {
        return selectPage(reqVO, new LambdaQueryWrapperX<AiSaleOrderDraftDO>()
                .eqIfPresent(AiSaleOrderDraftDO::getUserId, reqVO.getUserId())
                .eqIfPresent(AiSaleOrderDraftDO::getStatus, reqVO.getStatus())
                .betweenIfPresent(AiSaleOrderDraftDO::getCreateTime, reqVO.getCreateTime())
                .orderByDesc(AiSaleOrderDraftDO::getCreateTime));
    }

    /**
     * 抢占提交：0 草稿 -> 2 提交中，防并发重复建单。
     */
    default int claimSubmit(Long id) {
        AiSaleOrderDraftDO updateObj = new AiSaleOrderDraftDO();
        updateObj.setStatus(2);
        return update(updateObj, new UpdateWrapper<AiSaleOrderDraftDO>()
                .eq("id", id).eq("status", 0));
    }

    /**
     * 标记已提交并回填正式单号。
     */
    default int markSubmitted(Long id, Long orderId, String submitDiff) {
        AiSaleOrderDraftDO updateObj = new AiSaleOrderDraftDO();
        updateObj.setStatus(1);
        updateObj.setSubmittedOrderId(orderId);
        updateObj.setSubmitDiff(submitDiff);
        return update(updateObj, new UpdateWrapper<AiSaleOrderDraftDO>()
                .eq("id", id).eq("status", 2));
    }

    /**
     * 提交失败时释放抢占（事务回滚也会覆盖，这里用于非事务兜底）。
     */
    default int releaseSubmit(Long id) {
        AiSaleOrderDraftDO updateObj = new AiSaleOrderDraftDO();
        updateObj.setStatus(0);
        return update(updateObj, new UpdateWrapper<AiSaleOrderDraftDO>()
                .eq("id", id).eq("status", 2));
    }
}