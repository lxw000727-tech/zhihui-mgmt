package cn.iocoder.yudao.module.erp.service.raw;

import cn.iocoder.yudao.framework.common.pojo.PageParam;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.erp.controller.admin.raw.vo.customeritem.ErpCustomerItemMapPageReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.raw.vo.customeritem.ErpCustomerItemMapRespVO;
import cn.iocoder.yudao.module.erp.controller.admin.raw.vo.customeritem.ErpCustomerItemMapSaveReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.raw.vo.order.*;

import java.util.List;
import java.util.Map;

/**
 * ERP 原始订单 Service（C2：留痕 + 行级追溯）
 *
 * @author 智慧管理平台
 */
public interface ErpRawOrderService {

    /** 接收原始订单：同一业务键生成新版本快照 */
    Long receiveRawOrder(ErpRawOrderSaveReqVO reqVO);

    /** 受控修正：仅未转版本可修正，生成新版本快照（旧版本保留审计） */
    Long reviseRawOrder(ErpRawOrderSaveReqVO reqVO);

    ErpRawOrderRespVO getRawOrder(Long id);

    PageResult<ErpRawOrderRespVO> getRawOrderPage(ErpRawOrderPageReqVO pageReqVO);

    /** 超期未转清单（received_time 早于 now-days，状态未转/部分转） */
    PageResult<ErpRawOrderRespVO> getOverdueRawOrderPage(Integer days, PageParam pageParam);

    /** 行级条件更新转换：拆转 1:N、幂等键、守恒/缺价/客户冻结校验 */
    Long convertRawOrder(ErpRawOrderConvertReqVO reqVO);

    /** 关闭：剩余不再转，返回已生成未执行的系统单提示 */
    ErpRawOrderCloseRespVO closeRawOrder(Long id);

    /** 作废：仅已转有效量为 0 可作废，需原因；不物理删除 */
    void voidRawOrder(Long id, String reason);

    /** 重新打开（审计留痕） */
    void reopenRawOrder(Long id);

    /** 同一业务键的全部版本快照 */
    List<ErpRawOrderRespVO> getVersionList(Long customerId, String customerNo, Integer docType);

    /** 两个版本快照的差异（类型/原值/新值/来源） */
    ErpRawOrderVersionDiffRespVO getVersionDiff(Long oldId, Long newId);

    /** 系统单 → 原始单追溯 */
    List<Map<String, Object>> getTraceBySaleOrderId(Long saleOrderId);

    /** 系统单作废/减量：生成反向映射回退余量 */
    void reverseBySaleOrderId(Long saleOrderId, String reason);

    /** 客户料号匹配建议（归一化结果仅辅助，须人工确认） */
    List<ErpRawOrderMatchSuggestionRespVO> getMatchSuggestions(Long customerId, String customerItemCode);

    Long createCustomerItemMap(ErpCustomerItemMapSaveReqVO reqVO);

    void updateCustomerItemMap(ErpCustomerItemMapSaveReqVO reqVO);

    void deleteCustomerItemMap(Long id);

    PageResult<ErpCustomerItemMapRespVO> getCustomerItemMapPage(ErpCustomerItemMapPageReqVO pageReqVO);

}