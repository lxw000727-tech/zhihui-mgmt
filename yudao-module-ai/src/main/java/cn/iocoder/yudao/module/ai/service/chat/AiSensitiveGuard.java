package cn.iocoder.yudao.module.ai.service.chat;

import cn.iocoder.yudao.module.system.api.dept.DeptApi;
import cn.iocoder.yudao.module.system.api.permission.PermissionApi;
import cn.iocoder.yudao.module.system.api.user.AdminUserApi;
import cn.iocoder.yudao.module.system.api.dept.dto.DeptRespDTO;
import cn.iocoder.yudao.module.system.api.user.dto.AdminUserRespDTO;
import cn.hutool.core.util.StrUtil;
import cn.hutool.dfa.WordTree;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.text.Normalizer;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 小普智询 · 敏感会话守卫
 *
 * 依据《公司数据安全管理制度》，对以下 9 类敏感口径的问题进行拦截，并返回定向提示：
 * 1. 资金总账类　2. 利润类　3. 金额汇总类　4. 薪酬类　5. 个人隐私类
 * 6. 价格成本类　7. 他人考勤明细
 *
 * 规则：
 * - 总经理（super_admin / gm 角色、总经理室）拥有全部口径
 * - 其余按类别限定允许角色 / 部门（如：金额与利润仅财务部，薪酬与个人隐私仅人力资源部）
 * - 每次命中都会在回答中明确告知「本次访问已记录」，同时输出审计日志
 */
@Slf4j
@Service
public class AiSensitiveGuard {

    @Resource
    private AdminUserApi adminUserApi;
    @Resource
    private DeptApi deptApi;
    @Resource
    private PermissionApi permissionApi;

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    /** 总经理相关角色：全口径放行 */
    private static final Set<String> GM_ROLES = Set.of("super_admin", "gm");

    /** 敏感词表版本（DFA 热加载整表替换） */
    private static final String WORD_TREE_VERSION = "2026-12-03-v1";

    /** 类别 → DFA 词树 */
    private static final Map<String, WordTree> CATEGORY_TREES = new LinkedHashMap<>();

    /** 敏感类别定义（按顺序匹配，先专后泛） */
    private static final Map<String, Category> CATEGORIES = new LinkedHashMap<>();

    static {
        // 1. 资金总账类：仅总经理 + 财务部
        CATEGORIES.put("FUND", new Category("资金与总账",
                new String[]{"总账", "资金余额", "公司账上", "银行余额", "账上还有", "账户余额", "资金流水", "转账记录"},
                Set.of("fin_manager"), Set.of(),
                "财务部", "仅限总经理与财务部查询",
                "涉及单据明细可在您权限范围内的【ERP 系统】中查看，资金报表请联系财务部。"));
        // 2. 利润类：仅总经理 + 财务部
        CATEGORIES.put("PROFIT", new Category("利润与毛利",
                new String[]{"利润", "毛利", "净利", "毛利率"},
                Set.of("fin_manager"), Set.of(),
                "财务部", "仅限总经理与财务部查询",
                "成本与毛利分析请联系财务部走专项审批。"));
        // 3. 金额汇总类：仅总经理 + 财务部
        CATEGORIES.put("AMOUNT", new Category("金额汇总",
                new String[]{"估值", "总值", "总金额", "总额", "金额合计", "合计金额", "库存金额", "销售额", "采购总额", "营业额", "总成本", "金额额度"},
                Set.of("fin_manager"), Set.of(),
                "财务部", "仅限总经理与财务部查询",
                "您可以在权限范围内查询数量、批次、状态等明细信息；金额汇总请联系财务部。"));
        // 4. 薪酬类：仅总经理 + 人力资源部
        CATEGORIES.put("SALARY", new Category("员工薪酬",
                new String[]{"工资", "薪酬", "薪资", "待遇", "月薪", "年薪", "绩效奖金"},
                Set.of("hr_staff"), Set.of("人力资源部"),
                "人力资源部", "仅限总经理与人力资源部查询",
                "您本人的薪资问题可联系人力资源部一对一咨询。"));
        // 5. 个人隐私类：仅总经理 + 人力资源部
        CATEGORIES.put("PERSONAL", new Category("员工个人隐私",
                new String[]{"身份证", "家庭住址", "家庭地址", "手机号"},
                Set.of("hr_staff"), Set.of("人力资源部"),
                "人力资源部", "仅限总经理与人力资源部查询",
                "如需联系同事，可通过企业通讯录查看办公联系方式。"));
        // 6. 价格成本类：总经理 + 财务 + 销售/采购（业务归属部门）
        CATEGORIES.put("PRICE", new Category("价格与成本",
                new String[]{"报价", "成交价", "单价", "成本价", "采购价", "进价", "标准成本", "结算价"},
                Set.of("fin_manager", "plan_manager"), Set.of("销售部", "采购部"),
                "销售部或采购部", "仅限总经理、财务部及价格归属业务部门查询",
                "跨部门价格信息请向销售部/采购部发起正式协作申请。"));
        // 7. 他人考勤明细：仅总经理 + 人力资源部
        CATEGORIES.put("ATTENDANCE", new Category("考勤明细",
                new String[]{"考勤明细", "打卡记录"},
                Set.of("hr_staff"), Set.of("人力资源部"),
                "人力资源部", "仅限总经理与人力资源部查询",
                "您本人的考勤可在【考勤打卡 / 考勤月报】中查看。"));
        // 词表版本化 + 整表构建（原子替换由静态初始化保证）
        CATEGORIES.forEach((key, category) -> {
            WordTree tree = new WordTree();
            for (String keyword : category.keywords) {
                tree.addWord(normalize(keyword));
            }
            CATEGORY_TREES.put(key, tree);
        });
    }

    /** 归一化：全角/半角统一、大小写统一、去除空白/标点/零宽字符，防分隔符绕过 */
    static String normalize(String content) {
        if (content == null) {
            return "";
        }
        String normalized = Normalizer.normalize(content, Normalizer.Form.NFKC).toLowerCase();
        return normalized.replaceAll("[\\s\\p{P}\\u200B-\\u200D\\uFEFF]", "");
    }

    /** 命中结果 */
    public record SensitiveNotice(String category, String content) {
    }

    /**
     * 校验问题是否命中敏感口径
     *
     * @param content 用户提问
     * @param userId  登录用户编号
     * @return 命中则返回定向提示文案；未命中返回 null
     */
    public SensitiveNotice check(String content, Long userId) {
        if (StrUtil.isBlank(content)) {
            return null;
        }
        String normalized = normalize(content);
        for (Map.Entry<String, Category> entry : CATEGORIES.entrySet()) {
            List<String> matched = CATEGORY_TREES.get(entry.getKey()).matchAll(normalized);
            if (!matched.isEmpty()) {
                SensitiveNotice notice = buildNotice(entry.getKey(), entry.getValue(), userId);
                log.info("[check][敏感会话拦截] version({}) 类别({}) 用户({}) 命中({}) 问题: {}",
                        WORD_TREE_VERSION, entry.getKey(), userId, matched, content);
                return notice;
            }
        }
        return null;
    }

    private SensitiveNotice buildNotice(String key, Category category, Long userId) {
        // 1. 用户身份
        String username = String.valueOf(userId);
        String deptName = "未知部门";
        String nickname = String.valueOf(userId);
        try {
            AdminUserRespDTO user = adminUserApi.getUser(userId);
            if (user != null) {
                username = StrUtil.blankToDefault(user.getNickname(), username);
                nickname = StrUtil.blankToDefault(user.getNickname(), username);
                DeptRespDTO dept = user.getDeptId() != null ? deptApi.getDept(user.getDeptId()) : null;
                deptName = dept != null ? dept.getName() : deptName;
            }
        } catch (Exception ex) {
            log.warn("[buildNotice][获取用户({})信息失败]", userId, ex);
        }

        // 2. 判定是否放行：总经理全口径；其余按类别允许的角色/部门
        boolean allowed;
        try {
            allowed = permissionApi.hasAnyRoles(userId, GM_ROLES.toArray(new String[0]));
        } catch (Exception ex) {
            allowed = false;
        }
        if (!allowed) {
            allowed = category.allowedDeptNames.contains(deptName)
                    || category.allowedRoleCodes.stream().anyMatch(code -> {
                        try {
                            return permissionApi.hasAnyRoles(userId, code);
                        } catch (Exception ex) {
                            return false;
                        }
                    });
        }
        if (allowed) {
            return null;
        }

        // 3. 生成定向提示（含留痕声明）
        String time = LocalDateTime.now().format(TIME_FMT);
        String text = "**抱歉，您的问题涉及【" + category.label + "】，属于公司敏感数据，本次查询未执行。**\n\n"
                + "依据《公司数据安全管理制度》，此类信息" + category.scopeDesc + "。\n\n"
                + "📌 依据安全要求，**本次访问已记录**：工号 " + userId + " · 姓名「" + nickname
                + "」· 部门「" + deptName + "」· 时间 " + time + "\n\n"
                + "如确有业务需要，请联系" + category.owner + "走数据使用审批流程。" + category.advice;
        return new SensitiveNotice(key, text);
    }

    /** 敏感类别定义 */
    private record Category(String label, String[] keywords, Set<String> allowedRoleCodes,
                            Set<String> allowedDeptNames, String owner, String scopeDesc, String advice) {
    }
}
