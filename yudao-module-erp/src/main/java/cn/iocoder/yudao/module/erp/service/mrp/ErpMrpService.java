package cn.iocoder.yudao.module.erp.service.mrp;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.erp.controller.admin.mrp.vo.run.ErpMrpGenerateReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.mrp.vo.run.ErpMrpGenerateRespVO;
import cn.iocoder.yudao.module.erp.controller.admin.mrp.vo.run.ErpMrpRunPageReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.mrp.vo.suggestion.ErpMrpSuggestionPageReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.mrp.vo.suggestion.ErpMrpSuggestionUpdateCountReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.mrp.ErpMrpRunDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.mrp.ErpMrpSuggestionDO;

/**
 * ERP MRP Service 接口
 *
 * 第一步：归集已审核未关闭销售订单的未交付量，作为毛需求
 * 第二步：BOM 递归展开 + 净需求计算，落建议表（保留毛需求/可用/在途/净需求四个快照）
 *
 * @author 拓普定制
 */
public interface ErpMrpService {

    /**
     * 执行 MRP 运算并生成建议（同步执行，单批次事务）
     *
     * @param reqVO 运算参数（可指定订单号范围）
     * @return 运算结果摘要
     */
    ErpMrpGenerateRespVO generate(ErpMrpGenerateReqVO reqVO);

    ErpMrpRunDO getRun(Long id);

    PageResult<ErpMrpRunDO> getRunPage(ErpMrpRunPageReqVO reqVO);

    ErpMrpSuggestionDO getSuggestion(Long id);

    PageResult<ErpMrpSuggestionDO> getSuggestionPage(ErpMrpSuggestionPageReqVO reqVO);

    /**
     * 修改建议量（仅待确认状态可改）
     *
     * @param reqVO 修改参数
     */
    void updateSuggestionCount(ErpMrpSuggestionUpdateCountReqVO reqVO);

    /**
     * 作废建议（仅待确认状态可作废）
     *
     * @param id 建议编号
     */
    void voidSuggestion(Long id);

}
