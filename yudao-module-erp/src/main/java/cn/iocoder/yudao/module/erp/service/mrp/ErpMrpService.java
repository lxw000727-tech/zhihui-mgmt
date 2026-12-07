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
 * @author 智慧管理平台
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

    /**
     * 请购建议转采购订单草稿（未审核态）
     *
     * @param reqVO 转单参数（供应商必填，由调用方指定）
     * @return 采购订单编号与单号
     */
    cn.iocoder.yudao.module.erp.controller.admin.mrp.vo.convert.ErpMrpConvertPurchaseRespVO convertToPurchaseOrder(
            cn.iocoder.yudao.module.erp.controller.admin.mrp.vo.convert.ErpMrpConvertPurchaseReqVO reqVO);

    /**
     * 工单建议转生产工单（复用 MES 既有下推桥接入口与防超推口径）
     *
     * @param reqVO 转单参数（来源销售订单必填）
     * @return 下推结果与回填单号
     */
    cn.iocoder.yudao.module.erp.controller.admin.mrp.vo.convert.ErpMrpConvertWorkOrderRespVO convertToWorkOrder(
            cn.iocoder.yudao.module.erp.controller.admin.mrp.vo.convert.ErpMrpConvertWorkOrderReqVO reqVO);

}
