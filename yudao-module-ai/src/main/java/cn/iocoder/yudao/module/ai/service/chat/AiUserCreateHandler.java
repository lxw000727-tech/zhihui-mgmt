package cn.iocoder.yudao.module.ai.service.chat;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import net.sourceforge.pinyin4j.PinyinHelper;
import net.sourceforge.pinyin4j.format.HanyuPinyinCaseType;
import net.sourceforge.pinyin4j.format.HanyuPinyinOutputFormat;
import net.sourceforge.pinyin4j.format.HanyuPinyinToneType;
import net.sourceforge.pinyin4j.format.HanyuPinyinVCharType;
import cn.iocoder.yudao.module.ai.controller.admin.chat.vo.message.AiChatMessageCard;
import cn.iocoder.yudao.module.ai.dal.dataobject.model.AiModelDO;
import cn.iocoder.yudao.module.ai.enums.model.AiPlatformEnum;
import cn.iocoder.yudao.module.ai.service.model.AiModelService;
import cn.iocoder.yudao.module.ai.util.AiUtils;
import cn.iocoder.yudao.module.system.api.user.AdminUserApi;
import cn.iocoder.yudao.module.system.api.user.dto.AdminUserCreateReqDTO;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 小普智询 · 「新增用户」会话卡片处理器
 *
 * 当用户在会话中表达「新增/添加用户」意图时：
 * 1. 用对话模型把自然语言抽取为结构化字段（姓名、手机、职位、部门、籍贯/地址）
 * 2. 按「籍贯 vs 地址」规则归类地点字段
 * 3. 生成一张待确认的表单卡片（回显所有已识别信息）
 * 4. 由用户在卡片上点「确认」后，才真正调用 system 模块创建用户（高危操作人工确认）
 */
@Slf4j
@Service
public class AiUserCreateHandler {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** 触发表单卡片的意图关键词（快速预筛，避免每次都调模型） */
    private static final String[] INTENT_KEYWORDS = {
            "添加用户", "新增用户", "建用户", "创建用户", "加个用户", "加一个用户", "添加一个用户",
            "新增一个用户", "加一个账号", "新增员工", "添加员工", "录入员工", "新增人员", "添加人员"
    };

    /**
     * 多音字姓氏映射表：姓氏首字 -> 正确读音（无声调、小写）
     *
     * 用于修正 pinyin4j 取第一个读音导致的多音字姓氏错误，如「曾」应读 zeng、「单」应读 shan、「解」应读 xie
     */
    private static final Map<Character, String> SURNAME_PINYIN = new LinkedHashMap<>();
    static {
        SURNAME_PINYIN.put('曾', "zeng");
        SURNAME_PINYIN.put('单', "shan");
        SURNAME_PINYIN.put('解', "xie");
        SURNAME_PINYIN.put('查', "zha");
        SURNAME_PINYIN.put('区', "ou");
        SURNAME_PINYIN.put('仇', "qiu");
        SURNAME_PINYIN.put('秘', "bi");
        SURNAME_PINYIN.put('乐', "yue");
        SURNAME_PINYIN.put('覃', "qin");
        SURNAME_PINYIN.put('朴', "piao");
        SURNAME_PINYIN.put('盖', "ge");
        SURNAME_PINYIN.put('缪', "miao");
        SURNAME_PINYIN.put('折', "she");
        SURNAME_PINYIN.put('尉', "yu");
        SURNAME_PINYIN.put('句', "gou");
        SURNAME_PINYIN.put('过', "guo");
        SURNAME_PINYIN.put('员', "yun");
        SURNAME_PINYIN.put('能', "nai");
        SURNAME_PINYIN.put('阚', "kan");
        SURNAME_PINYIN.put('都', "du");
        SURNAME_PINYIN.put('乜', "nie");
        SURNAME_PINYIN.put('种', "chong");
        SURNAME_PINYIN.put('召', "shao");
        SURNAME_PINYIN.put('祭', "zhai");
        SURNAME_PINYIN.put('佛', "fu");
        SURNAME_PINYIN.put('郇', "huan");
        SURNAME_PINYIN.put('蕃', "pi");
        SURNAME_PINYIN.put('芈', "mi");
        SURNAME_PINYIN.put('长', "zhang");
        SURNAME_PINYIN.put('纪', "ji");
        SURNAME_PINYIN.put('任', "ren");
        SURNAME_PINYIN.put('燕', "yan");
        SURNAME_PINYIN.put('华', "hua");
        SURNAME_PINYIN.put('隗', "kui");
        SURNAME_PINYIN.put('郄', "qie");
        SURNAME_PINYIN.put('逄', "pang");
        SURNAME_PINYIN.put('万', "wan");
        SURNAME_PINYIN.put('睢', "sui");
        SURNAME_PINYIN.put('柏', "bai");
        SURNAME_PINYIN.put('洛', "luo");
        SURNAME_PINYIN.put('六', "lu");
        SURNAME_PINYIN.put('召', "shao");
        SURNAME_PINYIN.put('不', "fou");
        SURNAME_PINYIN.put('阿', "a");
        SURNAME_PINYIN.put('那', "na");
        SURNAME_PINYIN.put('佟', "tong");
    }

    /** 复姓映射表：前两字 -> 全拼（无声调、小写） */
    private static final Map<String, String> COMPOUND_SURNAME_PINYIN = new LinkedHashMap<>();
    static {
        COMPOUND_SURNAME_PINYIN.put("尉迟", "yuchi");
        COMPOUND_SURNAME_PINYIN.put("万俟", "moqi");
        COMPOUND_SURNAME_PINYIN.put("单于", "chanyu");
        COMPOUND_SURNAME_PINYIN.put("澹台", "tantai");
        COMPOUND_SURNAME_PINYIN.put("拓跋", "tuoba");
        COMPOUND_SURNAME_PINYIN.put("皇甫", "huangfu");
        COMPOUND_SURNAME_PINYIN.put("公孙", "gongsun");
        COMPOUND_SURNAME_PINYIN.put("欧阳", "ouyang");
        COMPOUND_SURNAME_PINYIN.put("司马", "sima");
        COMPOUND_SURNAME_PINYIN.put("上官", "shangguan");
        COMPOUND_SURNAME_PINYIN.put("诸葛", "zhuge");
        COMPOUND_SURNAME_PINYIN.put("东方", "dongfang");
        COMPOUND_SURNAME_PINYIN.put("独孤", "dugu");
        COMPOUND_SURNAME_PINYIN.put("南宫", "nangong");
        COMPOUND_SURNAME_PINYIN.put("慕容", "murong");
        COMPOUND_SURNAME_PINYIN.put("长孙", "zhangsun");
        COMPOUND_SURNAME_PINYIN.put("宇文", "yuwen");
        COMPOUND_SURNAME_PINYIN.put("令狐", "linghu");
        COMPOUND_SURNAME_PINYIN.put("夏侯", "xiahou");
        COMPOUND_SURNAME_PINYIN.put("轩辕", "xuanyuan");
        COMPOUND_SURNAME_PINYIN.put("钟离", "zhongli");
        COMPOUND_SURNAME_PINYIN.put("闾丘", "lvqiu");
        COMPOUND_SURNAME_PINYIN.put("壤驷", "rangsi");
        COMPOUND_SURNAME_PINYIN.put("夹谷", "jiagu");
    }

    @Resource
    private AiModelService modalService;

    @Resource
    private AdminUserApi adminUserApi;

    @Resource
    private JdbcTemplate jdbcTemplate;

    /**
     * 判断是否为「新增用户」意图，是则生成表单卡片；否则返回 null
     *
     * @param content 用户提问
     * @param model   当前会话使用的模型
     * @return 表单卡片或 null
     */
    public AiChatMessageCard detectForm(String content, AiModelDO model) {
        if (StrUtil.isBlank(content) || !hitIntent(content)) {
            return null;
        }
        // 1. 模型抽取结构化字段
        ExtractResult extract = extract(content, model);
        if (extract == null) {
            return null;
        }
        // 2. 组装表单卡片
        return buildCard(extract);
    }

    /** 意图快速预筛：命中「新增用户」关键词 */
    private boolean hitIntent(String content) {
        for (String kw : INTENT_KEYWORDS) {
            if (content.contains(kw)) {
                return true;
            }
        }
        // 兜底：同时出现 新增/添加/录入 + 用户/员工/账号
        boolean hasAction = content.contains("新增") || content.contains("添加") || content.contains("录入") || content.contains("创建");
        boolean hasTarget = content.contains("用户") || content.contains("员工") || content.contains("账号") || content.contains("人员");
        return hasAction && hasTarget;
    }

    /** 用对话模型抽取结构化字段 */
    private ExtractResult extract(String content, AiModelDO model) {
        try {
            ChatModel chatModel = modalService.getChatModel(model.getId());
            String promptText = "你是信息抽取器。请从用户的这句话中抽取「新增用户」所需的字段，严格只输出 JSON，不要输出任何解释。\n"
                    + "JSON 格式（缺失字段留空字符串）：\n"
                    + "{\"isCreateUser\":true,\"nickname\":\"姓名\",\"mobile\":\"手机号\",\"postName\":\"职位/岗位\","
                    + "\"deptName\":\"部门\",\"locationText\":\"籍贯或地址原文\",\"sex\":\"男或女或空\"}\n"
                    + "说明：\n"
                    + "- nickname：人员姓名\n"
                    + "- mobile：11 位手机号\n"
                    + "- postName：职位/岗位名称，如「车间主管」「工艺工程师」\n"
                    + "- deptName：部门名称，如「生产部」「质检部」\n"
                    + "- locationText：原文中的地点信息，如「陕西安康」「浙江省安康市汉滨区xx街道xx小区」\n"
                    + "- sex：性别，未提及为空\n"
                    + "用户原话：" + content;
            AiPlatformEnum platform = AiPlatformEnum.validatePlatform(model.getPlatform());
            ChatOptions chatOptions = AiUtils.buildChatOptions(platform, model.getModel(), 0.0, 512);
            ChatResponse response = chatModel.call(new Prompt(promptText, chatOptions));
            String text = AiUtils.getChatResponseContent(response);
            if (StrUtil.isBlank(text)) {
                return null;
            }
            return parseJson(text);
        } catch (Exception ex) {
            log.warn("[extract][新增用户字段抽取失败: {}]", ex.getMessage());
            return null;
        }
    }

    /** 解析模型输出的 JSON（容忍 ```json 包裹） */
    private ExtractResult parseJson(String text) {
        try {
            String json = text.trim();
            int start = json.indexOf('{');
            int end = json.lastIndexOf('}');
            if (start < 0 || end <= start) {
                return null;
            }
            json = json.substring(start, end + 1);
            JsonNode node = MAPPER.readTree(json);
            ExtractResult r = new ExtractResult();
            r.nickname = text(node, "nickname");
            r.mobile = text(node, "mobile");
            r.postName = text(node, "postName");
            r.deptName = text(node, "deptName");
            r.locationText = text(node, "locationText");
            r.sex = text(node, "sex");
            return r;
        } catch (Exception ex) {
            log.warn("[parseJson][解析失败: {}]", ex.getMessage());
            return null;
        }
    }

    private String text(JsonNode node, String field) {
        JsonNode v = node.get(field);
        return v == null || v.isNull() ? "" : v.asText("").trim();
    }

    /**
     * 判定地点字段：籍贯 还是 地址
     *
     * 规则（按用户口径）：
     * - 只有省/市，如「陕西安康」「浙江平湖」 => 籍贯
     * - 详细到 区/县/街道/镇/村/路/号/小区/组/巷/栋/单元/室 => 地址
     */
    public static String classifyLocation(String text) {
        if (StrUtil.isBlank(text)) {
            return "籍贯";
        }
        String[] detailKeys = {"区", "县", "街道", "镇", "村", "路", "号", "小区", "组", "巷", "栋", "单元", "室", "旗", "盟", "乡"};
        for (String k : detailKeys) {
            if (text.contains(k)) {
                return "地址";
            }
        }
        return "籍贯";
    }

    /** 组装表单卡片 */
    private AiChatMessageCard buildCard(ExtractResult extract) {
        AiChatMessageCard card = new AiChatMessageCard();
        card.setCardType(AiChatMessageCard.TYPE_USER_CREATE_FORM);
        card.setStatus(AiChatMessageCard.STATUS_PENDING);
        card.setTitle("新增用户信息确认");
        String locType = classifyLocation(extract.locationText);
        card.setDescription("已识别到您要新增一名用户，请确认以下信息后提交（确认后将正式创建账号）。");
        List<AiChatMessageCard.Field> fields = new ArrayList<>();
        fields.add(field("nickname", "姓名", extract.nickname, "text", true, true, null, "请输入姓名"));
        fields.add(field("mobile", "手机号码", extract.mobile, "text", true, true, null, "请输入 11 位手机号"));
        fields.add(field("sex", "性别", normalizeSex(extract.sex), "select", false, true,
                List.of(new AiChatMessageCard.Option("男", "1"), new AiChatMessageCard.Option("女", "2"),
                        new AiChatMessageCard.Option("未知", "0")), "请选择性别"));
        fields.add(field("username", "用户账号", suggestUsername(extract), "text", true, true, null, "字母或数字，4-30 位"));
        fields.add(field("password", "初始密码", "123456", "password", true, true, null, "默认 123456，首次登录后请修改"));
        // 职位（岗位）下拉
        List<AiChatMessageCard.Option> postOptions = loadPostOptions();
        fields.add(field("postName", "职位/岗位", extract.postName, "select", false, true, postOptions, "请选择岗位"));
        // 部门下拉
        List<AiChatMessageCard.Option> deptOptions = loadDeptOptions();
        fields.add(field("deptName", "部门", extract.deptName, "select", false, true, deptOptions, "请选择部门"));
        // 地点：籍贯 / 地址
        fields.add(field("locationType", "地点类型", locType, "select", false, true,
                List.of(new AiChatMessageCard.Option("籍贯", "籍贯"), new AiChatMessageCard.Option("地址", "地址")), "籍贯或地址"));
        fields.add(field("locationText", locType, extract.locationText, "text", false, true, null, "如：陕西安康 / 浙江省安康市汉滨区xx街道"));
        card.setFields(fields);
        return card;
    }

    private AiChatMessageCard.Field field(String key, String label, String value, String type,
                                          boolean required, boolean editable, List<AiChatMessageCard.Option> options, String placeholder) {
        AiChatMessageCard.Field f = new AiChatMessageCard.Field();
        f.setKey(key);
        f.setLabel(label);
        f.setValue(value == null ? "" : value);
        f.setType(type);
        f.setRequired(required);
        f.setEditable(editable);
        f.setOptions(options);
        f.setPlaceholder(placeholder);
        return f;
    }

    private String normalizeSex(String sex) {
        if (StrUtil.isBlank(sex)) {
            return "";
        }
        if (sex.contains("男")) {
            return "1";
        }
        if (sex.contains("女")) {
            return "2";
        }
        return "";
    }

    /** 根据姓名生成拼音账号（全拼小写，如「李二狗」-> "liergou"），并保证不重复 */
    private String suggestUsername(ExtractResult extract) {
        String pinyin = toPinyin(extract.nickname, extract.mobile);
        if (StrUtil.isBlank(pinyin)) {
            // 姓名为空时兜底：按手机号生成
            if (StrUtil.isNotBlank(extract.mobile) && extract.mobile.length() >= 8) {
                pinyin = "u" + extract.mobile;
            }
        }
        return ensureUniqueUsername(pinyin);
    }

    /** 账号唯一化：若已存在，则追加数字后缀（如 liergou2） */
    private String ensureUniqueUsername(String base) {
        if (StrUtil.isBlank(base)) {
            return base;
        }
        if (!usernameExists(base)) {
            return base;
        }
        for (int i = 2; i < 100; i++) {
            String candidate = base + i;
            if (!usernameExists(candidate)) {
                return candidate;
            }
        }
        return base;
    }

    private boolean usernameExists(String username) {
        Long tenantId = TenantContextHolder.getRequiredTenantId();
        try {
            Long count = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM system_users WHERE deleted = 0 AND tenant_id = ? AND username = ?",
                    Long.class, tenantId, username);
            return count != null && count > 0;
        } catch (Exception ex) {
            return false;
        }
    }

    /**
     * 姓名转拼音账号：全拼、小写、仅保留字母数字，长度不足补手机号后 4 位，保证 4-30 位
     *
     * 多音字处理：
     * 1. 优先匹配复姓表（如「尉迟」-> yuchi）
     * 2. 姓氏首字命中姓氏多音字表，则用表中读音（如「曾」-> zeng）
     * 3. 其余字符走 pinyin4j，取第一个读音
     */
    private String toPinyin(String name, String mobile) {
        if (StrUtil.isBlank(name)) {
            return "";
        }
        String trimmed = name.trim();
        StringBuilder sb = new StringBuilder();
        HanyuPinyinOutputFormat format = new HanyuPinyinOutputFormat();
        format.setCaseType(HanyuPinyinCaseType.LOWERCASE);
        format.setToneType(HanyuPinyinToneType.WITHOUT_TONE);
        format.setVCharType(HanyuPinyinVCharType.WITH_V);

        // 1. 优先处理复姓（前两字）
        String remainder = trimmed;
        if (trimmed.length() >= 2) {
            String firstTwo = trimmed.substring(0, 2);
            String compound = COMPOUND_SURNAME_PINYIN.get(firstTwo);
            if (compound != null) {
                sb.append(compound);
                remainder = trimmed.substring(2);
            }
        }

        // 2. 逐字转换（单姓首字优先查多音字姓氏表）
        char[] chars = remainder.toCharArray();
        for (int i = 0; i < chars.length; i++) {
            char c = chars[i];
            if (Character.isLetterOrDigit(c) && c < 128) {
                sb.append(Character.toLowerCase(c));
                continue;
            }
            // 仅当「单姓首字」（即整名的第一个字、且未匹配复姓）才套用姓氏多音字表
            if (i == 0 && sb.length() == 0) {
                String surnamePinyin = SURNAME_PINYIN.get(c);
                if (surnamePinyin != null) {
                    sb.append(surnamePinyin);
                    continue;
                }
            }
            try {
                String[] arr = PinyinHelper.toHanyuPinyinStringArray(c, format);
                if (arr != null && arr.length > 0) {
                    sb.append(arr[0]);
                }
            } catch (Exception ignore) {
                // 忽略无法转换的字符
            }
        }

        String result = sb.toString().replaceAll("[^a-z0-9]", "");
        // 长度兜底，保证满足 4-30 位
        if (result.length() > 0 && result.length() < 4) {
            if (StrUtil.isNotBlank(mobile) && mobile.length() >= 4) {
                result = result + mobile.substring(mobile.length() - 4);
            } else {
                result = result + "001";
            }
        }
        return result;
    }

    /** 加载岗位下拉选项 */
    private List<AiChatMessageCard.Option> loadPostOptions() {
        List<AiChatMessageCard.Option> options = new ArrayList<>();
        Long tenantId = TenantContextHolder.getRequiredTenantId();
        try {
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                    "SELECT name FROM system_post WHERE deleted = 0 AND tenant_id = ? AND status = 0 ORDER BY sort ASC, id ASC",
                    tenantId);
            for (Map<String, Object> row : rows) {
                String name = String.valueOf(row.get("name"));
                options.add(new AiChatMessageCard.Option(name, name));
            }
        } catch (Exception ex) {
            log.warn("[loadPostOptions][加载岗位失败: {}]", ex.getMessage());
        }
        return options;
    }

    /** 加载部门下拉选项 */
    private List<AiChatMessageCard.Option> loadDeptOptions() {
        List<AiChatMessageCard.Option> options = new ArrayList<>();
        Long tenantId = TenantContextHolder.getRequiredTenantId();
        try {
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                    "SELECT name FROM system_dept WHERE deleted = 0 AND tenant_id = ? AND status = 0 ORDER BY sort ASC, id ASC",
                    tenantId);
            for (Map<String, Object> row : rows) {
                String name = String.valueOf(row.get("name"));
                options.add(new AiChatMessageCard.Option(name, name));
            }
        } catch (Exception ex) {
            log.warn("[loadDeptOptions][加载部门失败: {}]", ex.getMessage());
        }
        return options;
    }

    /** 名称 → 部门编号 */
    public Long resolveDeptId(String deptName) {
        if (StrUtil.isBlank(deptName)) {
            return null;
        }
        Long tenantId = TenantContextHolder.getRequiredTenantId();
        try {
            List<Long> ids = jdbcTemplate.queryForList(
                    "SELECT id FROM system_dept WHERE deleted = 0 AND tenant_id = ? AND name = ? LIMIT 1",
                    Long.class, tenantId, deptName.trim());
            return ids.isEmpty() ? null : ids.get(0);
        } catch (Exception ex) {
            return null;
        }
    }

    /** 名称 → 岗位编号 */
    public Long resolvePostId(String postName) {
        if (StrUtil.isBlank(postName)) {
            return null;
        }
        Long tenantId = TenantContextHolder.getRequiredTenantId();
        try {
            List<Long> ids = jdbcTemplate.queryForList(
                    "SELECT id FROM system_post WHERE deleted = 0 AND tenant_id = ? AND name = ? LIMIT 1",
                    Long.class, tenantId, postName.trim());
            return ids.isEmpty() ? null : ids.get(0);
        } catch (Exception ex) {
            return null;
        }
    }

    /**
     * 用户确认后，正式创建用户
     *
     * @param fieldValues 卡片上用户编辑后的字段（key -> value）
     * @return 新建用户编号
     */
    public Long confirmCreate(Map<String, String> fieldValues) {
        AdminUserCreateReqDTO dto = new AdminUserCreateReqDTO();
        dto.setNickname(fieldValues.get("nickname"));
        dto.setMobile(fieldValues.get("mobile"));
        dto.setUsername(fieldValues.get("username"));
        dto.setPassword(StrUtil.blankToDefault(fieldValues.get("password"), "123456"));
        String sex = fieldValues.get("sex");
        dto.setSex(StrUtil.isBlank(sex) ? null : Integer.valueOf(sex));
        dto.setDeptId(resolveDeptId(fieldValues.get("deptName")));
        Long postId = resolvePostId(fieldValues.get("postName"));
        dto.setPostIds(postId == null ? null : Set.of(postId));
        // 籍贯/地址 → 备注（system_users 无独立字段，按用户要求不做表结构变更）
        String locType = StrUtil.blankToDefault(fieldValues.get("locationType"), "籍贯");
        String locText = fieldValues.get("locationText");
        if (StrUtil.isNotBlank(locText)) {
            dto.setRemark(locType + "：" + locText);
        }
        return adminUserApi.createUser(dto);
    }

    /** 抽取结果 */
    private static class ExtractResult {
        String nickname = "";
        String mobile = "";
        String postName = "";
        String deptName = "";
        String locationText = "";
        String sex = "";
    }

}