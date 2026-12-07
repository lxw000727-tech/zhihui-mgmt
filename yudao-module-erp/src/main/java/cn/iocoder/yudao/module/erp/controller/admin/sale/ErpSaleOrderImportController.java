package cn.iocoder.yudao.module.erp.controller.admin.sale;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.common.util.object.BeanUtils;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.order.ErpSaleOrderImportPageReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.order.ErpSaleOrderImportRowRespVO;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.order.ErpSaleOrderImportTaskRespVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOrderImportRowDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOrderImportTaskDO;
import cn.iocoder.yudao.module.erp.service.sale.ErpSaleOrderImportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

/**
 * 销售订单批量导入 Controller（阶段二第 4 部分）。
 *
 * <p>作用域由服务端按登录用户判定（任务列表/结果下载只能看自己的）。
 *
 * @author 智慧管理平台
 */
@Tag(name = "管理后台 - ERP 销售订单批量导入")
@RestController
@RequestMapping("/erp/sale-order/import")
@Validated
public class ErpSaleOrderImportController {

    @Resource
    private ErpSaleOrderImportService importService;

    @GetMapping("/template")
    @Operation(summary = "下载导入模板")
    @PreAuthorize("@ss.hasPermission('erp:sale-order:import')")
    public void downloadTemplate(HttpServletResponse response) throws IOException {
        importService.writeTemplate(response);
    }

    @PostMapping("/upload")
    @Operation(summary = "上传文件创建导入任务（同人同文件幂等）")
    @PreAuthorize("@ss.hasPermission('erp:sale-order:import')")
    public CommonResult<Long> upload(@RequestParam("file") MultipartFile file) throws IOException {
        return success(importService.createTask(file, getLoginUserId()));
    }

    @GetMapping("/task/page")
    @Operation(summary = "获得我的导入任务分页")
    @PreAuthorize("@ss.hasPermission('erp:sale-order:import')")
    public CommonResult<PageResult<ErpSaleOrderImportTaskRespVO>> getTaskPage(
            @Valid ErpSaleOrderImportPageReqVO reqVO) {
        PageResult<ErpSaleOrderImportTaskDO> page = importService.getTaskPage(reqVO, getLoginUserId());
        return success(BeanUtils.toBean(page, ErpSaleOrderImportTaskRespVO.class));
    }

    @GetMapping("/task/get")
    @Operation(summary = "获得导入任务详情")
    @Parameter(name = "id", description = "任务编号", required = true, example = "1")
    @PreAuthorize("@ss.hasPermission('erp:sale-order:import')")
    public CommonResult<ErpSaleOrderImportTaskRespVO> getTask(@RequestParam("id") Long id) {
        return success(BeanUtils.toBean(importService.getTask(id, getLoginUserId()),
                ErpSaleOrderImportTaskRespVO.class));
    }

    @GetMapping("/task/rows")
    @Operation(summary = "获得任务的行级结果")
    @Parameter(name = "taskId", description = "任务编号", required = true, example = "1")
    @PreAuthorize("@ss.hasPermission('erp:sale-order:import')")
    public CommonResult<List<ErpSaleOrderImportRowRespVO>> getTaskRows(@RequestParam("taskId") Long taskId) {
        List<ErpSaleOrderImportRowDO> rows = importService.getTaskRows(taskId, getLoginUserId());
        return success(BeanUtils.toBean(rows, ErpSaleOrderImportRowRespVO.class));
    }

    @GetMapping("/task/result")
    @Operation(summary = "下载导入结果文件（逐行成败与原因）")
    @Parameter(name = "taskId", description = "任务编号", required = true, example = "1")
    @PreAuthorize("@ss.hasPermission('erp:sale-order:import')")
    public void downloadResult(@RequestParam("taskId") Long taskId, HttpServletResponse response)
            throws IOException {
        importService.writeResultFile(taskId, getLoginUserId(), response);
    }

    private Long getLoginUserId() {
        return SecurityFrameworkUtils.getLoginUserId();
    }

}