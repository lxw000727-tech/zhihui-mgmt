package cn.iocoder.yudao.module.erp.service.sale;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.order.ErpSaleOrderImportPageReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOrderImportRowDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOrderImportTaskDO;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;

/**
 * 销售订单批量导入（阶段二第 4 部分）。
 *
 * @author 智慧管理平台
 */
public interface ErpSaleOrderImportService {

    /**
     * 上传文件建任务：解析行 → 幂等（同人同文件只建一个） → 发异步事件。
     *
     * @return 任务编号
     */
    Long createTask(MultipartFile file, Long operatorId) throws IOException;

    PageResult<ErpSaleOrderImportTaskDO> getTaskPage(ErpSaleOrderImportPageReqVO reqVO, Long operatorId);

    ErpSaleOrderImportTaskDO getTask(Long id, Long operatorId);

    List<ErpSaleOrderImportRowDO> getTaskRows(Long taskId, Long operatorId);

    /**
     * 消费端逐行处理（幂等：已完成的跳过；TODO 行才处理）
     */
    void process(Long taskId);

    /**
     * 下载结果文件（逐行成败与原因）
     */
    void writeResultFile(Long taskId, Long operatorId, HttpServletResponse response) throws IOException;

    /**
     * 下载导入模板
     */
    void writeTemplate(HttpServletResponse response) throws IOException;

}