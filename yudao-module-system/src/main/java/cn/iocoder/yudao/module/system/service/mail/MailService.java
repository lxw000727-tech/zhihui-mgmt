package cn.iocoder.yudao.module.system.service.mail;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.pojo.PageParam;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.module.system.controller.admin.mail.vo.MailDetailRespVO;
import cn.iocoder.yudao.module.system.controller.admin.mail.vo.MailSendReqVO;
import cn.iocoder.yudao.module.system.dal.dataobject.mail.MailMainDO;
import cn.iocoder.yudao.module.system.dal.dataobject.mail.MailRecipientDO;
import cn.iocoder.yudao.module.system.dal.dataobject.dept.DeptDO;
import cn.iocoder.yudao.module.system.dal.dataobject.notify.NotifyMessageDO;
import cn.iocoder.yudao.module.system.dal.dataobject.notify.NotifyTemplateDO;
import cn.iocoder.yudao.module.system.dal.dataobject.user.AdminUserDO;
import cn.iocoder.yudao.module.system.dal.mysql.dept.DeptMapper;
import cn.iocoder.yudao.module.system.dal.mysql.mail.MailMainMapper;
import cn.iocoder.yudao.module.system.dal.mysql.mail.MailRecipientMapper;
import cn.iocoder.yudao.module.system.dal.mysql.notify.NotifyMessageMapper;
import cn.iocoder.yudao.module.system.dal.mysql.notify.NotifyTemplateMapper;
import cn.iocoder.yudao.module.system.dal.mysql.user.AdminUserMapper;
import cn.iocoder.yudao.module.system.service.permission.PermissionService;
import cn.iocoder.yudao.module.system.service.user.AdminUserService;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import java.time.LocalDateTime;
import java.util.*;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.system.enums.ErrorCodeConstants.MAIL_SEND_SCOPE_NO_PERMISSION;

/**
 * 内部邮件服务（拓普定制：邮件中心）
 *
 * 两层结构：system_mail_main / system_mail_recipient 为业务主体；
 * 发送时同步写 system_notify_message（复用右上角铃铛通知通道）。
 */
@Service
@Validated
@Slf4j
public class MailService {

    /** 可发送"任意部门/全员"的角色（部门经理及以上 + IT） */
    private static final Set<String> FULL_SCOPE_ROLES = new HashSet<>(Arrays.asList(
            "super_admin", "gm", "prod_admin", "qc_admin", "wm_admin", "ps_admin",
            "dv_admin", "fin_admin", "hr_admin", "tech_admin", "it_admin"));

    private static final String NOTIFY_TEMPLATE_CODE = "mail_notice";
    private static final String[] TYPE_NAMES = {"", "邮件", "公告", "文档", "报表"};

    @Resource
    private MailMainMapper mailMainMapper;
    @Resource
    private MailRecipientMapper mailRecipientMapper;
    @Resource
    private AdminUserMapper userMapper;
    @Resource
    private DeptMapper deptMapper;
    @Resource
    private NotifyMessageMapper notifyMessageMapper;
    @Resource
    private NotifyTemplateMapper notifyTemplateMapper;
    @Resource
    private PermissionService permissionService;
    @Resource
    private AdminUserService adminUserService;

    // ========== 发送 / 草稿 ==========

    public Long sendMail(MailSendReqVO reqVO) {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        // 1. 权限校验：非管理层只能发给"指定人员/本部门"
        checkSendScope(userId, reqVO);
        // 2. 解析收件人
        List<Long> recipientIds = resolveRecipients(userId, reqVO);
        if (recipientIds.isEmpty()) {
            throw exception(MAIL_SEND_SCOPE_NO_PERMISSION, "收件人列表为空");
        }
        // 3. 写主表
        MailMainDO mail = new MailMainDO();
        mail.setType(reqVO.getType());
        mail.setSubject(reqVO.getSubject());
        mail.setContent(reqVO.getContent());
        mail.setAttachments(reqVO.getAttachments() == null ? null : String.join(",", reqVO.getAttachments()));
        mail.setSenderId(userId);
        AdminUserDO sender = userMapper.selectById(userId);
        mail.setSenderDeptId(sender != null ? sender.getDeptId() : null);
        mail.setSendTime(LocalDateTime.now());
        mail.setStatus(1);
        if (reqVO.getId() != null) {
            mail.setId(reqVO.getId()); // 草稿转发送
        }
        if (mail.getId() == null) {
            mailMainMapper.insert(mail);
        } else {
            mailMainMapper.updateById(mail);
        }
        // 4. 批量写收件行
        List<MailRecipientDO> recipients = new ArrayList<>();
        for (Long rid : recipientIds) {
            MailRecipientDO r = new MailRecipientDO();
            r.setMailId(mail.getId());
            r.setRecipientId(rid);
            r.setReadFlag(false);
            recipients.add(r);
        }
        mailRecipientMapper.insertBatch(recipients);
        // 5. 每人写一条站内信（铃铛通知通道）
        insertNotifyMessages(mail, recipientIds, sender);
        return mail.getId();
    }

    public Long saveDraft(MailSendReqVO reqVO) {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        MailMainDO mail = new MailMainDO();
        mail.setType(reqVO.getType());
        mail.setSubject(reqVO.getSubject());
        mail.setContent(reqVO.getContent());
        mail.setAttachments(reqVO.getAttachments() == null ? null : String.join(",", reqVO.getAttachments()));
        mail.setSenderId(userId);
        mail.setStatus(0);
        // 草稿保存收件范围快照，发送时回显
        Map<String, Object> scope = new LinkedHashMap<>();
        scope.put("userIds", reqVO.getUserIds());
        scope.put("deptIds", reqVO.getDeptIds());
        scope.put("sendAll", reqVO.getSendAll());
        mail.setScopeJson(cn.iocoder.yudao.framework.common.util.json.JsonUtils.toJsonString(scope));
        if (reqVO.getId() != null) {
            MailMainDO exist = mailMainMapper.selectById(reqVO.getId());
            if (exist == null || !Objects.equals(exist.getSenderId(), userId)) {
                throw exception(MAIL_SEND_SCOPE_NO_PERMISSION, "草稿不存在或无权操作");
            }
            mail.setId(reqVO.getId());
            mailMainMapper.updateById(mail);
            return mail.getId();
        }
        mailMainMapper.insert(mail);
        return mail.getId();
    }

    // ========== 查询 ==========

    public PageResult<Map<String, Object>> getInboxPage(Long page, Long size, Integer type) {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        // 类型过滤：先取该类型邮件 id 集合（演示规模下可控）
        List<Long> typeMailIds = null;
        if (type != null) {
            typeMailIds = mailMainMapper.selectList(Wrappers.<MailMainDO>lambdaQuery()
                            .eq(MailMainDO::getType, type).select(MailMainDO::getId))
                    .stream().map(MailMainDO::getId).toList();
            if (typeMailIds.isEmpty()) {
                return new PageResult<>(new ArrayList<>(), 0L);
            }
        }
        PageParam param = new PageParam();
        param.setPageNo(page.intValue());
        param.setPageSize(size.intValue());
        PageResult<MailRecipientDO> rPage = mailRecipientMapper.selectPage(param,
                new cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX<MailRecipientDO>()
                        .eq(MailRecipientDO::getRecipientId, userId)
                        .inIfPresent(MailRecipientDO::getMailId, typeMailIds)
                        .orderByDesc(MailRecipientDO::getId));
        return buildMailPage(rPage, null);
    }

    public PageResult<Map<String, Object>> getSentPage(Long page, Long size, Integer type) {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        PageParam param = new PageParam();
        param.setPageNo(page.intValue());
        param.setPageSize(size.intValue());
        PageResult<MailMainDO> mPage = mailMainMapper.selectPageBySender(userId, type, page, size);
        // 收件/已读统计
        List<Map<String, Object>> list = new ArrayList<>();
        for (MailMainDO mail : mPage.getList()) {
            Map<String, Object> row = baseRow(mail);
            List<MailRecipientDO> rs = mailRecipientMapper.selectListByMailId(mail.getId());
            row.put("totalRecipients", rs.size());
            row.put("readCount", rs.stream().filter(r -> Boolean.TRUE.equals(r.getReadFlag())).count());
            list.add(row);
        }
        return new PageResult<>(list, mPage.getTotal());
    }

    private Map<String, Object> baseRow(MailMainDO mail) {
        Map<String, Object> row = new HashMap<>();
        row.put("id", mail.getId());
        row.put("type", mail.getType());
        row.put("typeName", TYPE_NAMES[mail.getType() == null || mail.getType() < 1 || mail.getType() > 4 ? 1 : mail.getType()]);
        row.put("subject", mail.getSubject());
        row.put("sendTime", mail.getSendTime());
        row.put("status", mail.getStatus());
        return row;
    }

    private PageResult<Map<String, Object>> buildMailPage(PageResult<MailRecipientDO> rPage, Integer ignore) {
        if (rPage.getList().isEmpty()) {
            return new PageResult<>(new ArrayList<>(), 0L);
        }
        List<Long> mailIds = rPage.getList().stream().map(MailRecipientDO::getMailId).toList();
        Map<Long, MailMainDO> mains = new HashMap<>();
        for (MailMainDO m : mailMainMapper.selectListByIds(mailIds)) {
            mains.put(m.getId(), m);
        }
        Set<Long> senderIds = mains.values().stream().map(MailMainDO::getSenderId).collect(java.util.stream.Collectors.toSet());
        Map<Long, String> nameMap = new HashMap<>();
        for (AdminUserDO u : adminUserService.getUserList(senderIds)) {
            nameMap.put(u.getId(), u.getNickname());
        }
        List<Map<String, Object>> list = new ArrayList<>();
        for (MailRecipientDO r : rPage.getList()) {
            MailMainDO mail = mains.get(r.getMailId());
            if (mail == null) continue;
            Map<String, Object> row = baseRow(mail);
            row.put("senderName", nameMap.getOrDefault(mail.getSenderId(), "未知"));
            row.put("readFlag", Boolean.TRUE.equals(r.getReadFlag()));
            list.add(row);
        }
        return new PageResult<>(list, rPage.getTotal());
    }

    public Map<String, Object> getDetail(Long id) {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        MailMainDO mail = mailMainMapper.selectById(id);
        if (mail == null) {
            throw exception(MAIL_SEND_SCOPE_NO_PERMISSION, "邮件不存在");
        }
        boolean isSender = Objects.equals(mail.getSenderId(), userId);
        MailRecipientDO my = mailRecipientMapper.selectByMailAndRecipient(id, userId);
        if (!isSender && my == null) {
            throw exception(MAIL_SEND_SCOPE_NO_PERMISSION, "无权查看该邮件");
        }
        // 收件人打开即标记已读
        if (my != null && !Boolean.TRUE.equals(my.getReadFlag())) {
            MailRecipientDO update = new MailRecipientDO();
            update.setId(my.getId());
            update.setReadFlag(true);
            update.setReadTime(LocalDateTime.now());
            mailRecipientMapper.updateById(update);
        }
        Map<String, Object> result = baseRow(mail);
        result.put("content", mail.getContent());
        result.put("attachments", StrUtil.isBlank(mail.getAttachments())
                ? new ArrayList<>() : Arrays.asList(mail.getAttachments().split(",")));
        result.put("senderName", Optional.ofNullable(userMapper.selectById(mail.getSenderId()))
                .map(AdminUserDO::getNickname).orElse("未知"));
        result.put("readFlag", my != null ? Boolean.TRUE.equals(my.getReadFlag()) || isSender : isSender);
        // 发件人可见已读回执
        if (isSender) {
            List<MailRecipientDO> rs = mailRecipientMapper.selectListByMailId(id);
            Map<Long, MailRecipientDO> rMap = new HashMap<>();
            rs.forEach(r -> rMap.put(r.getRecipientId(), r));
            List<MailDetailRespVO.RecipientStat> receipt = new ArrayList<>();
            for (AdminUserDO u : adminUserService.getUserList(rMap.keySet())) {
                MailRecipientDO r = rMap.get(u.getId());
                MailDetailRespVO.RecipientStat stat = new MailDetailRespVO.RecipientStat();
                stat.setName(u.getNickname());
                stat.setReadFlag(Boolean.TRUE.equals(r.getReadFlag()));
                stat.setReadTime(r.getReadTime());
                receipt.add(stat);
            }
            result.put("receiptList", receipt);
            result.put("totalRecipients", rs.size());
            result.put("readCount", receipt.stream().filter(MailDetailRespVO.RecipientStat::getReadFlag).count());
        }
        return result;
    }

    /** 读取草稿（回显收件范围） */
    public Map<String, Object> getDraft(Long id) {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        MailMainDO mail = mailMainMapper.selectById(id);
        if (mail == null || !Objects.equals(mail.getSenderId(), userId)) {
            throw exception(MAIL_SEND_SCOPE_NO_PERMISSION, "草稿不存在或无权操作");
        }
        Map<String, Object> result = baseRow(mail);
        result.put("content", mail.getContent());
        result.put("attachments", StrUtil.isBlank(mail.getAttachments())
                ? new ArrayList<>() : Arrays.asList(mail.getAttachments().split(",")));
        if (StrUtil.isNotBlank(mail.getScopeJson())) {
            Map<String, Object> scope = cn.iocoder.yudao.framework.common.util.json.JsonUtils.parseObject(
                    mail.getScopeJson(), new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {});
            result.put("scope", scope);
        }
        return result;
    }

    // ========== 已读 / 删除 / 未读汇总 ==========

    public void markRead(Long id) {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        MailRecipientDO my = mailRecipientMapper.selectByMailAndRecipient(id, userId);
        if (my != null && !Boolean.TRUE.equals(my.getReadFlag())) {
            MailRecipientDO update = new MailRecipientDO();
            update.setId(my.getId());
            update.setReadFlag(true);
            update.setReadTime(LocalDateTime.now());
            mailRecipientMapper.updateById(update);
        }
    }

    public void deleteMail(Long id) {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        MailMainDO mail = mailMainMapper.selectById(id);
        if (mail == null) return;
        if (Objects.equals(mail.getSenderId(), userId)) {
            mailMainMapper.deleteById(id); // 发件人删除 = 撤回（收发双方均不再显示）
            mailRecipientMapper.delete(Wrappers.<MailRecipientDO>lambdaQuery()
                    .eq(MailRecipientDO::getMailId, id));
        } else {
            MailRecipientDO my = mailRecipientMapper.selectByMailAndRecipient(id, userId);
            if (my != null) mailRecipientMapper.deleteById(my.getId());
        }
    }

    public Map<String, Object> getUnreadSummary() {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        Long count = mailRecipientMapper.selectCountByRecipientAndRead(userId, false);
        Map<String, Object> result = new HashMap<>();
        result.put("count", count);
        MailRecipientDO latest = mailRecipientMapper.selectLatestByRecipient(userId);
        if (latest != null) {
            MailMainDO mail = mailMainMapper.selectById(latest.getMailId());
            if (mail != null && mail.getStatus() != null && mail.getStatus() == 1) {
                result.put("latestId", mail.getId());
                result.put("latestSubject", mail.getSubject());
                result.put("latestType", mail.getType());
                result.put("latestTypeName", TYPE_NAMES[mail.getType() == null || mail.getType() < 1 || mail.getType() > 4 ? 1 : mail.getType()]);
                result.put("latestTime", mail.getSendTime());
                result.put("latestRead", Boolean.TRUE.equals(latest.getReadFlag()));
            }
        }
        return result;
    }

    // ========== 内部方法 ==========

    /** 发送范围权限：非管理层只能发给"指定人员/本部门" */
    private void checkSendScope(Long userId, MailSendReqVO reqVO) {
        Set<Long> roleIds = permissionService.getUserRoleIdListByUserId(userId);
        boolean fullScope = false;
        if (!roleIds.isEmpty()) {
            for (var role : new HashSet<>(roleService_getRoles(roleIds))) {
                if (role != null && FULL_SCOPE_ROLES.contains(role)) {
                    fullScope = true; break;
                }
            }
        }
        if (fullScope) return;
        // 非管理层：不允许全员、不允许跨部门
        if (Boolean.TRUE.equals(reqVO.getSendAll())) {
            throw exception(MAIL_SEND_SCOPE_NO_PERMISSION, "仅部门经理及以上可发送全员邮件");
        }
        AdminUserDO self = userMapper.selectById(userId);
        Long myDept = self != null ? self.getDeptId() : null;
        if (reqVO.getDeptIds() != null) {
            for (Long d : reqVO.getDeptIds()) {
                if (!Objects.equals(d, myDept)) {
                    throw exception(MAIL_SEND_SCOPE_NO_PERMISSION, "仅部门经理及以上可发送给其他部门");
                }
            }
        }
    }

    
    private cn.iocoder.yudao.module.system.service.permission.RoleService roleService;

    private List<cn.iocoder.yudao.module.system.dal.dataobject.permission.RoleDO> roleService_getRoles(Set<Long> roleIds) {
        if (roleIds.isEmpty()) return Collections.emptyList();
        return roleService.getRoleList(roleIds);
    }

    /** 解析收件人：指定人员 + 部门(含下级) + 全员，去重 */
    private List<Long> resolveRecipients(Long userId, MailSendReqVO reqVO) {
        Set<Long> ids = new LinkedHashSet<>();
        if (reqVO.getUserIds() != null) {
            ids.addAll(reqVO.getUserIds());
        }
        if (reqVO.getDeptIds() != null && !reqVO.getDeptIds().isEmpty()) {
            // 展开部门树（含下级）
            Map<Long, List<Long>> children = new HashMap<>();
            for (DeptDO d : deptMapper.selectList(Wrappers.<DeptDO>lambdaQuery().eq(DeptDO::getDeleted, 0))) {
                children.computeIfAbsent(d.getParentId(), k -> new ArrayList<>()).add(d.getId());
            }
            Set<Long> deptSet = new LinkedHashSet<>(reqVO.getDeptIds());
            Deque<Long> queue = new ArrayDeque<>(reqVO.getDeptIds());
            while (!queue.isEmpty()) {
                Long d = queue.poll();
                for (Long c : children.getOrDefault(d, Collections.emptyList())) {
                    if (deptSet.add(c)) queue.add(c);
                }
            }
            for (AdminUserDO u : adminUserService.getUserListByDeptIds(deptSet)) {
                ids.add(u.getId());
            }
        }
        if (Boolean.TRUE.equals(reqVO.getSendAll())) {
            for (AdminUserDO u : adminUserService.getUserListAll()) {
                if (u.getStatus() != null && u.getStatus() == 0) ids.add(u.getId());
            }
        }
        // 仅保留启用用户
        List<Long> result = new ArrayList<>();
        for (Long id : ids) {
            AdminUserDO u = userMapper.selectById(id);
            if (u != null && u.getStatus() != null && u.getStatus() == 0 && (u.getDeleted() == null || !u.getDeleted())) {
                result.add(id);
            }
        }
        return result;
    }

    /** 每个收件人写一条站内信，联动右上角铃铛 */
    private void insertNotifyMessages(MailMainDO mail, List<Long> recipientIds, AdminUserDO sender) {
        NotifyTemplateDO template = notifyTemplateMapper.selectOne(
                Wrappers.<NotifyTemplateDO>lambdaQuery().eq(NotifyTemplateDO::getCode, NOTIFY_TEMPLATE_CODE));
        if (template == null) {
            log.warn("[insertNotifyMessages][未找到邮件通知模板({})，跳过站内信通知]", NOTIFY_TEMPLATE_CODE);
            return;
        }
        String typeName = TYPE_NAMES[mail.getType() == null || mail.getType() < 1 || mail.getType() > 4 ? 1 : mail.getType()];
        String senderName = sender != null ? StrUtil.blankToDefault(sender.getNickname(), "系统") : "系统";
        List<NotifyMessageDO> messages = new ArrayList<>();
        for (Long rid : recipientIds) {
            NotifyMessageDO msg = new NotifyMessageDO();
            msg.setUserId(rid);
            msg.setUserType(2); // ADMIN
            msg.setTemplateId(template.getId());
            msg.setTemplateCode(template.getCode());
            msg.setTemplateNickname(senderName);
            msg.setTemplateContent("您收到一封" + typeName + "：「" + mail.getSubject() + "」（来自 " + senderName + "），请进入邮件中心查看。");
            msg.setTemplateType(2);
            msg.setTemplateParams(Collections.emptyMap());
            msg.setReadStatus(false);
            messages.add(msg);
        }
        notifyMessageMapper.insertBatch(messages);
    }

}
