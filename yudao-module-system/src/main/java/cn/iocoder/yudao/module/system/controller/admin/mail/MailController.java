package cn.iocoder.yudao.module.system.controller.admin.mail;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.system.controller.admin.mail.vo.MailDetailRespVO;
import cn.iocoder.yudao.module.system.controller.admin.mail.vo.MailSendReqVO;
import cn.iocoder.yudao.module.system.service.mail.MailService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

/**
 * 内部邮件中心（平台定制）
 * 一对一 / 一对多 / 按部门 / 全员发送，支持公告、文档、报表转发与已读回执
 */
@Tag(name = "管理后台 - 邮件中心")
@RestController
@RequestMapping("/system/mail")
public class MailController {

    @Resource
    private MailService mailService;

    @PostMapping("/send")
    @Operation(summary = "发送邮件/公告")
    @PreAuthorize("@ss.hasPermission('system:mail:send')")
    public CommonResult<Long> sendMail(@Valid @RequestBody MailSendReqVO reqVO) {
        return success(mailService.sendMail(reqVO));
    }

    @PostMapping("/save-draft")
    @Operation(summary = "保存草稿")
    @PreAuthorize("@ss.hasPermission('system:mail:create')")
    public CommonResult<Long> saveDraft(@Valid @RequestBody MailSendReqVO reqVO) {
        return success(mailService.saveDraft(reqVO));
    }

    @GetMapping("/inbox-page")
    @Operation(summary = "收件箱分页")
    @Parameter(name = "type", description = "类型:1邮件 2公告 3文档 4报表", example = "1")
    @PreAuthorize("@ss.hasPermission('system:mail:query')")
    public CommonResult<PageResult<Map<String, Object>>> getInboxPage(
            @RequestParam(value = "pageNo", defaultValue = "1") Long pageNo,
            @RequestParam(value = "pageSize", defaultValue = "10") Long pageSize,
            @RequestParam(value = "type", required = false) Integer type) {
        return success(mailService.getInboxPage(pageNo, pageSize, type));
    }

    @GetMapping("/sent-page")
    @Operation(summary = "已发送分页（含已读回执统计）")
    @PreAuthorize("@ss.hasPermission('system:mail:query')")
    public CommonResult<PageResult<Map<String, Object>>> getSentPage(
            @RequestParam(value = "pageNo", defaultValue = "1") Long pageNo,
            @RequestParam(value = "pageSize", defaultValue = "10") Long pageSize,
            @RequestParam(value = "type", required = false) Integer type) {
        return success(mailService.getSentPage(pageNo, pageSize, type));
    }

    @GetMapping("/detail")
    @Operation(summary = "邮件详情（收件人打开自动标记已读；发件人可见已读回执）")
    @PreAuthorize("@ss.hasPermission('system:mail:query')")
    public CommonResult<Map<String, Object>> getDetail(@RequestParam("id") Long id) {
        return success(mailService.getDetail(id));
    }

    @GetMapping("/draft")
    @Operation(summary = "读取草稿（回显收件范围）")
    @PreAuthorize("@ss.hasPermission('system:mail:query')")
    public CommonResult<Map<String, Object>> getDraft(@RequestParam("id") Long id) {
        return success(mailService.getDraft(id));
    }

    @PutMapping("/mark-read")
    @Operation(summary = "标记已读")
    @PreAuthorize("@ss.hasPermission('system:mail:query')")
    public CommonResult<Boolean> markRead(@RequestParam("id") Long id) {
        mailService.markRead(id);
        return success(true);
    }

    @DeleteMapping("/delete")
    @Operation(summary = "删除邮件（收件人删自己的；发件人删=撤回）")
    @PreAuthorize("@ss.hasPermission('system:mail:delete')")
    public CommonResult<Boolean> deleteMail(@RequestParam("id") Long id) {
        mailService.deleteMail(id);
        return success(true);
    }

    @GetMapping("/unread-summary")
    @Operation(summary = "未读汇总（铃铛徽标 + 右上角悬浮提示轮询）")
    @PreAuthorize("@ss.hasPermission('system:mail:query')")
    public CommonResult<Map<String, Object>> getUnreadSummary() {
        return success(mailService.getUnreadSummary());
    }

}
