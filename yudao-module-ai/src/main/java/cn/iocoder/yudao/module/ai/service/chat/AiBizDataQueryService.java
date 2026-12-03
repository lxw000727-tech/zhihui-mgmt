package cn.iocoder.yudao.module.ai.service.chat;

import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.ai.dal.mysql.biz.AiBizDataQueryMapper;
import cn.iocoder.yudao.module.ai.tool.function.ToolStatusUtils;
import cn.iocoder.yudao.module.system.api.dept.DeptApi;
import cn.iocoder.yudao.module.system.api.permission.PermissionApi;
import cn.iocoder.yudao.module.system.api.user.AdminUserApi;
import cn.iocoder.yudao.module.system.api.dept.dto.DeptRespDTO;
import cn.hutool.core.util.StrUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 小普智询 · 业务数据查询服务
 *
 * 按「业务上下游权限矩阵」决定当前登录用户可查询的业务模块：
 * - 命中且允许：执行只读查询，把结果格式化为 <BizData> 上下文注入 Prompt
 * - 命中但不允许：返回定向越权提示（含留痕声明）
 * - 未命中业务意图：返回 NONE，走原知识库问答
 *
 * 敏感口径（金额汇总/总账/利润/工资/单价等）由 AiSensitiveGuard 在本服务之前拦截。
 */
@Slf4j
@Service
public class AiBizDataQueryService {

    @Resource
    private AiBizDataQueryMapper bizMapper;
    @Resource
    private AdminUserApi adminUserApi;
    @Resource
    private DeptApi deptApi;
    @Resource
    private PermissionApi permissionApi;
    @Resource
    private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    /** 业务域定义 */
    private static final Map<String, String> DOMAIN_LABELS = new LinkedHashMap<>() {{
        put("STOCK", "库存");
        put("WORK_ORDER", "生产工单");
        put("QC", "质量检验");
        put("PURCHASE", "采购订单");
        put("SALE", "销售订单");
        put("EQUIPMENT", "设备");
    }};

    /** 业务域 → AI 数据查询工具名（拓普定制：工具调用与矩阵同源，防止工具绕过矩阵） */
    private static final Map<String, String> DOMAIN_TOOLS = new LinkedHashMap<>() {{
        put("STOCK", "erp_stock_query");
        put("WORK_ORDER", "mes_work_order_query");
        put("QC", "mes_iqc_query");
        put("PURCHASE", "erp_purchase_order_query");
        put("SALE", "erp_sale_order_query");
    }};

    /** 业务上下游矩阵：租户 1 真实部门 id（每条注释部门名） → 可查询业务域
     *
     * L169 硬化：以 dept_id 为键，部门改名不失效；同一套种子 id 在两租户同构，
     * 查询必须使用当前租户上下文的 DeptApi（MyBatis 租户拦截器保证不跨租户）。
     * 未直接命中的部门沿 parent_id 链向上继承最近祖先的域；全链未命中才 DENY。
     */
    private static final Map<Long, Set<String>> DEPT_MATRIX = new LinkedHashMap<>() {{
        // 20001 平湖拓普特种织物有限公司（根节点）：非业务实体，显式 NONE
        put(20001L, Set.of());
        // 20002 总经理室：全域
        put(20002L, Set.of("STOCK", "WORK_ORDER", "QC", "PURCHASE", "SALE", "EQUIPMENT"));
        // 20003 销售部及其子组
        put(20003L, Set.of("SALE"));
        put(20004L, Set.of("SALE")); // 20004 大客户组
        put(20005L, Set.of("SALE")); // 20005 内勤组
        // 20008 采购部
        put(20008L, Set.of("PURCHASE"));
        // 20017 仓储物流部及其子组
        put(20017L, Set.of("STOCK"));
        put(20018L, Set.of("STOCK")); // 20018 原料仓
        put(20019L, Set.of("STOCK")); // 20019 半成品仓
        put(20020L, Set.of("STOCK")); // 20020 成品仓
        put(20021L, Set.of("STOCK")); // 20021 发运组
        // 20009 生产部及车间
        put(20009L, Set.of("WORK_ORDER"));
        put(20010L, Set.of("WORK_ORDER")); // 20010 一车间
        put(20011L, Set.of("WORK_ORDER")); // 20011 二车间
        // 20012 设备维修组（直接命中优先于生产部祖先继承）
        put(20012L, Set.of("EQUIPMENT"));
        // 20013 质量部及检验组
        put(20013L, Set.of("QC"));
        put(20014L, Set.of("QC")); // 20014 来料检验组
        put(20015L, Set.of("QC")); // 20015 过程检验组
        put(20016L, Set.of("QC")); // 20016 成品检验组
        // 规则未覆盖部门：显式归域（D 批定版）
        put(20007L, Set.of("WORK_ORDER")); // 20007 计划部
        put(20006L, Set.of("WORK_ORDER")); // 20006 技术部
        // 无直接业务域部门：显式 NONE
        put(20022L, Set.of()); // 20022 财务部
        put(20023L, Set.of()); // 20023 人力资源部
        put(20024L, Set.of()); // 20024 信息部
        put(20025L, Set.of()); // 20025 安环部
    }};

    /** 查询结果类型 */
    public enum Type { NONE, DENY, DATA }

    public record BizQueryResult(Type type, String domain, String text) {
    }

    /**
     * 判断问题是否为业务数据查询，并按矩阵执行
     */
    public BizQueryResult query(String content, Long userId) {
        if (StrUtil.isBlank(content)) {
            return new BizQueryResult(Type.NONE, null, null);
        }
        // 1. 意图识别（业务域）
        String domain = detectDomain(content);
        if (domain == null) {
            return new BizQueryResult(Type.NONE, null, null);
        }

        // 2. 用户身份与部门
        String deptName;
        String nickname;
        Long deptId = null;
        try {
            var user = adminUserApi.getUser(userId);
            if (user == null) {
                return new BizQueryResult(Type.NONE, null, null);
            }
            nickname = StrUtil.blankToDefault(user.getNickname(), String.valueOf(userId));
            deptId = user.getDeptId();
            DeptRespDTO dept = deptId != null ? deptApi.getDept(deptId) : null;
            deptName = dept != null ? dept.getName() : "未知部门";
        } catch (Exception ex) {
            log.warn("[query][获取用户({})信息失败]", userId, ex);
            return new BizQueryResult(Type.NONE, null, null);
        }

        // 3. 上下游矩阵校验（直接命中 → 祖先继承 → DENY）
        Set<String> allowed = allowedDomains(userId, deptName, deptId);
        if (!allowed.contains(domain)) {
            String allowDesc = allowed.isEmpty() ? "暂无" : String.join("、", allowed.stream().map(DOMAIN_LABELS::get).toList());
            String text = "**抱歉，您当前所属部门【" + deptName + "】不在【" + DOMAIN_LABELS.get(domain)
                    + "】数据的业务上下游范围内，本次查询未执行。**\n\n"
                    + "依据业务上下游数据权限矩阵，您可以查询的业务范围：" + allowDesc + "。\n\n"
                    + "📌 本次访问已记录：工号 " + userId + " · 姓名「" + nickname + "」· 部门「" + deptName
                    + "」· 时间 " + LocalDateTime.now().format(TIME_FMT) + "\n\n"
                    + "如确有业务需要，请联系系统管理员调整数据权限矩阵。";
            log.info("[query][业务越权拦截] 部门({}) 域({}) 用户({})", deptName, domain, userId);
            insertAuditInternal(userId, nickname, deptName, content, "AI_BIZ_DENY", domain);
            return new BizQueryResult(Type.DENY, domain, text);
        }

        // 4. 执行查询并格式化
        try {
            String text = execute(domain, content);
            log.info("[query][业务数据查询] 部门({}) 域({}) 用户({})", deptName, domain, userId);
            insertAuditInternal(userId, nickname, deptName, content, "AI_BIZ_QUERY", domain);
            return new BizQueryResult(Type.DATA, domain, text);
        } catch (Exception ex) {
            log.error("[query][业务查询执行失败] 域({})", domain, ex);
            return new BizQueryResult(Type.NONE, null, null);
        }
    }

    /** 供可观测/评测使用：返回命中的业务域，未命中返回 null */
    public String classifyDomain(String content) {
        return StrUtil.isBlank(content) ? null : detectDomain(content);
    }

    /** 意图识别：问题 → 业务域 */
    private String detectDomain(String content) {
        String lower = content.toLowerCase();
        if (content.contains("库存") || content.contains("现有量") || content.contains("存货")
                || content.contains("物料库存") || lower.contains("stock")) {
            return "STOCK";
        }
        if (content.contains("工单") || content.contains("生产进度") || content.contains("生产情况")
                || content.contains("生产任务")) {
            return "WORK_ORDER";
        }
        if (content.contains("检验") || content.contains("质检") || content.contains("合格率")
                || lower.contains("iqc") || lower.contains("ipqc") || lower.contains("oqc")) {
            return "QC";
        }
        if (content.contains("采购")) {
            return "PURCHASE";
        }
        if (content.contains("销售") || content.contains("发货") || content.contains("出库")
                || content.contains("退货") || content.contains("退款")
                || content.contains("发票") || content.contains("开票")) {
            return "SALE";
        }
        if (content.contains("设备") || content.contains("维修")) {
            return "EQUIPMENT";
        }
        return null;
    }

    private boolean isGM(Long userId, String deptName) {
        try {
            if (permissionApi.hasAnyRoles(userId, "super_admin", "gm")) {
                return true;
            }
        } catch (Exception ignore) {
        }
        return "总经理室".equals(deptName);
    }

    /**
     * L169：解析用户可查询域集合。总经理全域；否则从所在部门沿 parent 链向上找第一个矩阵命中项。
     * 全链未命中才 DENY，并输出部门 id+name 警告，便于发现漏映射。
     */
    private Set<String> allowedDomains(Long userId, String deptName, Long deptId) {
        if (isGM(userId, deptName)) {
            return DOMAIN_LABELS.keySet();
        }
        return resolveDeptDomains(deptId, deptName);
    }

    /**
     * 包级可见：完整矩阵部门 id 集合（完整性测试断言“矩阵 id 都能解析到真实部门”）。
     */
    static Set<Long> mappedDeptIds() {
        return java.util.Collections.unmodifiableSet(DEPT_MATRIX.keySet());
    }

    /**
     * 包级可见，供完整性测试遍历真实部门树；生产逻辑与测试共用同一解析器。
     * 部门数据统一经当前租户上下文的 DeptApi 获取（MyBatis 租户拦截器隔离）。
     */
    Set<String> resolveDeptDomains(Long deptId, String deptName) {
        if (deptId == null) {
            log.warn("[resolveDeptDomains][部门为空，按 DENY 处理] deptName={}", deptName);
            return Set.of();
        }
        java.util.Set<Long> visited = new java.util.HashSet<>();
        Long currentId = deptId;
        DeptRespDTO currentDept = null;
        for (int depth = 0; depth < 10 && currentId != null && visited.add(currentId); depth++) {
            try {
                currentDept = deptApi.getDept(currentId);
            } catch (Exception ex) {
                log.warn("[resolveDeptDomains][查询部门({})失败]", currentId, ex);
                break;
            }
            if (currentDept == null) {
                break;
            }
            Set<String> domains = DEPT_MATRIX.get(currentId);
            if (domains != null) {
                return domains;
            }
            Long parentId = currentDept.getParentId();
            if (parentId == null || parentId == 0L || parentId.equals(currentId)) {
                break;
            }
            currentId = parentId;
        }
        String resolvedName = currentDept != null ? currentDept.getName() : deptName;
        log.warn("[resolveDeptDomains][部门未映射，按 DENY 处理] deptId={} deptName={}", deptId, resolvedName);
        return Set.of();
    }

    /** 执行指定域的查询并格式化为文本 */
    private String execute(String domain, String content) {
        StringBuilder sb = new StringBuilder();
        String time = LocalDateTime.now().format(TIME_FMT);
        sb.append("【").append(DOMAIN_LABELS.get(domain)).append("】业务数据 · 统计时间 ").append(time).append("\n");
        switch (domain) {
            case "STOCK" -> {
                var sum = bizMapper.stockSummary();
                if (!sum.isEmpty()) {
                    sb.append("物料种类：").append(sum.get(0).get("物料种类"))
                      .append("，总数量：").append(sum.get(0).get("总数量")).append("\n\n");
                }
                sb.append("库存数量 Top 15：\n");
                appendRows(sb, bizMapper.stockTopItems());
            }
            case "WORK_ORDER" -> {
                sb.append("工单状态分布：\n");
                for (Map<String, Object> row : bizMapper.workOrderCountByStatus()) {
                    sb.append("  ").append(ToolStatusUtils.workOrderStatusName(row.get("status"))).append("：")
                      .append(row.get("cnt")).append(" 张\n");
                }
                sb.append("\n最近工单：\n");
                appendRows(sb, bizMapper.workOrderRecent());
            }
            case "QC" -> {
                var sum = bizMapper.iqcSummary();
                if (!sum.isEmpty()) {
                    Object total = sum.get(0).get("检验单总数");
                    Object qualified = sum.get(0).get("合格数");
                    Object unqualified = sum.get(0).get("不良数");
                    sb.append("检验单总数：").append(total)
                      .append("，合格数：").append(qualified)
                      .append("，不良数：").append(unqualified).append("\n\n");
                }
                sb.append("最近检验单：\n");
                appendRows(sb, bizMapper.iqcRecent());
            }
            case "PURCHASE" -> {
                sb.append("采购单状态分布：\n");
                for (Map<String, Object> row : bizMapper.purchaseCountByStatus()) {
                    sb.append("  ").append(erpStatusName(row.get("status"))).append("：")
                      .append(row.get("cnt")).append(" 单\n");
                }
                sb.append("\n最近采购单：\n");
                appendRows(sb, bizMapper.purchaseRecent());
            }
            case "SALE" -> {
                switch (detectSaleIntent(content)) {
                    case "OUT" -> {
                        sb.append("最近销售出库：\n");
                        appendRows(sb, bizMapper.saleOutRecent());
                        appendSource(sb, "erp_sale_out（出库单号/客户/数量/状态/签收）");
                    }
                    case "RETURN" -> {
                        sb.append("最近销售退货：\n");
                        appendRows(sb, bizMapper.saleReturnRecent());
                        appendSource(sb, "erp_sale_return（退货单号/客户/数量/状态/关闭）");
                    }
                    case "REFUND" -> {
                        sb.append("最近售后退款：\n");
                        appendRows(sb, bizMapper.saleRefundRecent());
                        appendSource(sb, "erp_sale_refund（退款单号/退货单号/状态/退款时间）");
                    }
                    case "INVOICE" -> {
                        sb.append("最近销售发票：\n");
                        appendRows(sb, bizMapper.saleInvoiceRecent());
                        appendSource(sb, "erp_finance_invoice（发票号码/单据号/状态/开票日期）");
                    }
                    default -> {
                        sb.append("销售单状态分布：\n");
                        for (Map<String, Object> row : bizMapper.saleCountByStatus()) {
                            sb.append("  ").append(erpStatusName(row.get("status"))).append("：")
                              .append(row.get("cnt")).append(" 单\n");
                        }
                        sb.append("\n最近销售单：\n");
                        appendRows(sb, bizMapper.saleRecent());
                        appendSource(sb, "erp_sale_order（销售单号/客户/数量/状态）");
                    }
                }
            }
            case "EQUIPMENT" -> {
                appendRows(sb, bizMapper.equipmentSummary());
            }
            default -> {
            }
        }
        return sb.toString();
    }

    /** 销售域子意图：出库 / 退货 / 退款 / 发票，默认订单（包内可见，便于单测） */
    String detectSaleIntent(String content) {
        if (StrUtil.isBlank(content)) {
            return "ORDER";
        }
        if (content.contains("出库") || content.contains("发货")) {
            return "OUT";
        }
        if (content.contains("退货")) {
            return "RETURN";
        }
        if (content.contains("退款")) {
            return "REFUND";
        }
        if (content.contains("发票") || content.contains("开票")) {
            return "INVOICE";
        }
        return "ORDER";
    }

    /** 统一标注只读数据出处（表名 + 口径），满足“答案带出处”要求 */
    private void appendSource(StringBuilder sb, String source) {
        sb.append("\n数据出处：只读 SQL · ").append(source).append("\n");
    }

    /** ERP 单据状态名 */
    private String erpStatusName(Object status) {
        if (status == null) return "未知";
        return switch (String.valueOf(status)) {
            case "10" -> "未审核"; // ErpAuditStatus.PROCESS
            case "20" -> "已审核"; // ErpAuditStatus.APPROVE
            default -> "状态" + status + "(UNKNOWN)";
        };
    }

    /** 追加行数据 */
    private void appendRows(StringBuilder sb, List<Map<String, Object>> rows) {
        if (rows == null || rows.isEmpty()) {
            sb.append("  （暂无数据）\n");
            return;
        }
        for (Map<String, Object> row : rows) {
            List<String> parts = new ArrayList<>();
            row.forEach((k, v) -> parts.add(k + "：" + (v == null ? "-" : v)));
            sb.append("  ").append(String.join(" | ", parts)).append("\n");
        }
    }

    /**
     * 拓普定制：计算登录用户可用的 AI 业务查询工具名集合（与上下游矩阵同源）
     * 矩阵未覆盖的部门（如专员/班组长所在无业务域岗位）只保留"本人考勤"工具
     */
    public Set<String> getAllowedToolNames(Long userId) {
        Set<String> result = new java.util.HashSet<>();
        result.add("attendance_my_query"); // 本人考勤，人人可用
        try {
            var user = adminUserApi.getUser(userId);
            if (user == null) {
                return result;
            }
            String deptName = "";
            Long deptId = user.getDeptId();
            if (deptId != null) {
                DeptRespDTO dept = deptApi.getDept(deptId);
                deptName = dept != null ? dept.getName() : "";
            }
            Set<String> allowed = allowedDomains(userId, deptName, deptId);
            for (String d : allowed) {
                String tool = DOMAIN_TOOLS.get(d);
                if (tool != null) {
                    result.add(tool);
                }
            }
        } catch (Exception ex) {
            log.warn("[getAllowedToolNames][用户({})计算失败，回退为无业务工具]", userId, ex);
        }
        return result;
    }

    /**
     * 拓普定制：AI 敏感/业务查询审计（后台留痕，含越权拒绝与正常查询）
     */
    public void insertAudit(Long userId, String question, String auditType, String domain) {
        String nickname = String.valueOf(userId);
        String deptName = "未知部门";
        try {
            var user = adminUserApi.getUser(userId);
            if (user != null) {
                nickname = StrUtil.blankToDefault(user.getNickname(), nickname);
                if (user.getDeptId() != null) {
                    DeptRespDTO dept = deptApi.getDept(user.getDeptId());
                    deptName = dept != null ? dept.getName() : deptName;
                }
            }
        } catch (Exception ignore) {
        }
        insertAuditInternal(userId, nickname, deptName, question, auditType, domain);
    }

    private void insertAuditInternal(Long userId, String nickname, String deptName,
                                     String question, String auditType, String domain) {
        try {
            String q = question == null ? null
                    : question.substring(0, Math.min(question.length(), 500));
            // L170：审计租户取当前登录租户，禁止写死 1（JdbcTemplate 绕过租户拦截器）
            Long tenantId = TenantContextHolder.getRequiredTenantId();
            jdbcTemplate.update(
                    "INSERT INTO ai_query_audit(user_id, username, dept_name, domain, audit_type, question, creator, updater, deleted, tenant_id) " +
                    "VALUES (?, ?, ?, ?, ?, ?, 'system', 'system', 0, ?)",
                    userId, nickname, deptName, domain, auditType, q, tenantId);
        } catch (Exception ex) {
            log.warn("[insertAudit][AI查询审计写入失败 userId({})]", userId, ex);
        }
    }
}
