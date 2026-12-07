package cn.iocoder.yudao.module.erp.controller.admin.sale;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.common.util.object.BeanUtils;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.shipment.ErpShipmentNotifyPageReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.shipment.ErpShipmentNotifyRespVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpShipmentNotifyDO;
import cn.iocoder.yudao.module.erp.service.sale.ErpShipmentNotifyService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

/**
 * 发运通知 Controller（我的通知）。
 *
 * <p>作用域由**服务端**按当前登录用户判定，不接受前端传 userId。
 *
 * @author 智慧管理平台
 */
@Tag(name = "管理后台 - ERP 发运通知")
@RestController
@RequestMapping("/erp/shipment-notify")
@Validated
public class ErpShipmentNotifyController {

    @Resource
    private ErpShipmentNotifyService notifyService;

    @GetMapping("/my-page")
    @Operation(summary = "获得我的发运通知分页（按时间倒序）")
    @PreAuthorize("@ss.hasPermission('erp:shipment-notify:query')")
    public CommonResult<PageResult<ErpShipmentNotifyRespVO>> getMyPage(@Valid ErpShipmentNotifyPageReqVO reqVO) {
        PageResult<ErpShipmentNotifyDO> page = notifyService.getMyPage(reqVO, getLoginUserId());
        return success(BeanUtils.toBean(page, ErpShipmentNotifyRespVO.class));
    }

    @GetMapping("/unread-count")
    @Operation(summary = "获得我的未读发运通知数")
    @PreAuthorize("@ss.hasPermission('erp:shipment-notify:query')")
    public CommonResult<Long> getUnreadCount() {
        return success(notifyService.getUnreadCount(getLoginUserId()));
    }

    @PutMapping("/read")
    @Operation(summary = "标记单条已读")
    @Parameter(name = "id", description = "通知编号", required = true, example = "1024")
    @PreAuthorize("@ss.hasPermission('erp:shipment-notify:update')")
    public CommonResult<Boolean> markRead(@RequestParam("id") Long id) {
        notifyService.markRead(id, getLoginUserId());
        return success(true);
    }

    @PutMapping("/read-all")
    @Operation(summary = "标记我的全部通知为已读")
    @PreAuthorize("@ss.hasPermission('erp:shipment-notify:update')")
    public CommonResult<Integer> markAllRead() {
        return success(notifyService.markAllRead(getLoginUserId()));
    }

    private Long getLoginUserId() {
        return SecurityFrameworkUtils.getLoginUserId();
    }

}