package cn.iocoder.yudao.module.erp.service.stock;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.erp.controller.admin.stock.vo.recon.ErpStockReconDiffPageReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.stock.ErpStockReconDiffDO;

import java.util.List;

/**
 * ERP 库存对账巡检 Service（只读业务表，只写差异记录）
 */
public interface ErpStockReconService {

    /**
     * 生成批次并巡检全部启用租户
     */
    ReconSummary runOnce();

    /**
     * 指定批次巡检（供手动触发/测试）
     */
    ReconSummary run(String batchNo);

    PageResult<ErpStockReconDiffDO> getDiffPage(ErpStockReconDiffPageReqVO reqVO);

    /**
     * 处置差异记录：只能从「待处理」流转到「已确认/已忽略」，只改差异表本身。
     */
    void dispose(Long id, Integer status, String remark);

    /**
     * 巡检汇总
     */
    record ReconSummary(String batchNo, int tenantCount, int checkedCount, int diffCount,
                        List<Long> failedTenantIds) {
    }
}
