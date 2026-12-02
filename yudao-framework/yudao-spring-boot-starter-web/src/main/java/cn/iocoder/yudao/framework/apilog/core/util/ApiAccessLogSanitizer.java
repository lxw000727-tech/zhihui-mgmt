package cn.iocoder.yudao.framework.apilog.core.util;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * API 访问日志脱敏器（L121：登录日志明文密码，上线阻断级）
 *
 * 统一敏感键与脱敏实现，供以下出口共用，避免各处维护一份不一致的键列表：
 * 1. {@link cn.iocoder.yudao.framework.apilog.core.interceptor.ApiAccessLogInterceptor}：控制台/文件请求日志
 * 2. {@link cn.iocoder.yudao.framework.apilog.core.filter.ApiAccessLogFilter}：infra_api_access_log 入库
 * 3. {@link cn.iocoder.yudao.framework.web.core.handler.GlobalExceptionHandler}：infra_api_error_log 入库
 *
 * 脱敏语义（键名不区分大小写）：
 * - {@link #mask}：值替换为 {@link #MASK}，保留键名便于排障，用于日志输出
 * - {@link #removeKeys}：整键移除，沿用访问日志表既有语义
 *
 * 解析失败兜底：不用 {@code JsonUtils.parseTree}（其失败时会把原文打进 ERROR 日志），
 * 本类自带静默解析器；非 JSON 文本走正则掩码，保证「宁可多掩、不可漏掩」。
 */
public final class ApiAccessLogSanitizer {

    /** 脱敏替换值 */
    public static final String MASK = "***";

    /** 敏感键（统一小写）：密码类、令牌类、凭证类 */
    public static final Set<String> SENSITIVE_KEYS = Set.of(
            // 密码类：驼峰（lower 后为 oldpassword）与 snake_case 变体均覆盖（L136）
            "password", "oldpassword", "newpassword", "confirmpassword",
            "old_password", "new_password", "confirm_password",
            // 令牌类：同理补齐 snake_case（OAuth2/接口常见 access_token、refresh_token）
            "token", "accesstoken", "refreshtoken", "access_token", "refresh_token",
            // API 密钥类：AiApiKey 请求字段为 apiKey（lower 后 apikey），兼容 api_key 写法（L140）
            "apikey", "api_key",
            "authorization", "cookie", "secret");

    private static final String KEY_ALTERNATION = String.join("|", SENSITIVE_KEYS);

    /** 兜底正则一：JSON 形态 "password":"xxx" / "password": 123（键名部分为命名分组，替换时只回填键名前缀） */
    private static final Pattern JSON_VALUE_PATTERN = Pattern.compile(
            "(?<prefix>\"(?:" + KEY_ALTERNATION + ")\"\\s*:\\s*)(\"(?:[^\"\\\\]|\\\\.)*\"|[^,}\\]\\s]+)",
            Pattern.CASE_INSENSITIVE);
    /** 兜底正则二：表单形态 password=xxx */
    private static final Pattern FORM_VALUE_PATTERN = Pattern.compile(
            "\\b(?<key>" + KEY_ALTERNATION + ")=([^&\\s]+)", Pattern.CASE_INSENSITIVE);

    /** 静默解析器：解析失败不记日志、不抛出原文 */
    private static final ObjectMapper SILENT_MAPPER = new ObjectMapper();

    private ApiAccessLogSanitizer() {
    }

    // ========== 对外入口 ==========

    /**
     * 静默解析：失败时不记日志、不抛出原文，返回 null（调用方据此走正则兜底）
     */
    public static JsonNode parseSilently(String json) {
        if (StrUtil.isBlank(json)) {
            return null;
        }
        try {
            return SILENT_MAPPER.readTree(json);
        } catch (Exception ignore) {
            return null;
        }
    }

    /**
     * 脱敏 JSON 文本：可解析则按树掩码，否则按正则兜底；非对象/数组的标量文本亦走正则兜底
     *
     * @param json      原始文本，可为空
     * @param extraKeys 额外需要脱敏的键（如 {@code @ApiAccessLog#sanitizeKeys()}）
     * @return 脱敏后的文本；入参为空时原样返回
     */
    public static String sanitizeJson(String json, String... extraKeys) {
        if (StrUtil.isBlank(json)) {
            return json;
        }
        JsonNode root = parseSilently(json);
        if (root == null || !root.isContainerNode()) {
            return sanitizeRaw(json);
        }
        mask(root, extraKeys);
        return JsonUtils.toJsonString(root);
    }

    /**
     * 正则兜底掩码（用于非 JSON、解析失败、标量文本）
     */
    public static String sanitizeRaw(String text) {
        if (StrUtil.isBlank(text)) {
            return text;
        }
        String jsonMasked = JSON_VALUE_PATTERN.matcher(text).replaceAll("${prefix}\"" + MASK + "\"");
        return FORM_VALUE_PATTERN.matcher(jsonMasked).replaceAll("${key}=" + MASK);
    }

    /**
     * 脱敏 query 参数 Map：返回移除敏感键后的新 Map，不修改入参
     */
    public static Map<String, Object> sanitizeMap(Map<String, ?> map, String... extraKeys) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (map == null) {
            return result;
        }
        map.forEach((key, value) -> {
            if (!isSensitiveKey(key, extraKeys)) {
                result.put(key, value);
            }
        });
        return result;
    }

    /**
     * 脱敏 query 参数 Map 并序列化为 JSON；空 Map 返回 null（沿用访问日志表既有行为）
     */
    public static String sanitizeMapToJson(Map<String, ?> map, String... extraKeys) {
        if (map == null || map.isEmpty()) {
            return null;
        }
        return JsonUtils.toJsonString(sanitizeMap(map, extraKeys));
    }

    /**
     * 掩码：递归将敏感键的值替换为 {@link #MASK}（递归处理嵌套对象与数组）
     */
    public static void mask(JsonNode node, String... extraKeys) {
        if (node == null) {
            return;
        }
        if (node.isArray()) {
            for (JsonNode child : node) {
                mask(child, extraKeys);
            }
            return;
        }
        if (!node.isObject()) {
            return;
        }
        ObjectNode objectNode = (ObjectNode) node;
        Iterator<Map.Entry<String, JsonNode>> iterator = objectNode.properties().iterator();
        while (iterator.hasNext()) {
            Map.Entry<String, JsonNode> entry = iterator.next();
            if (isSensitiveKey(entry.getKey(), extraKeys)) {
                // 对既有键 put 仅替换值、不改变结构，迭代安全
                objectNode.put(entry.getKey(), MASK);
            } else {
                mask(entry.getValue(), extraKeys);
            }
        }
    }

    /**
     * 删键：递归移除敏感键（访问日志表既有语义）
     */
    public static void removeKeys(JsonNode node, String... extraKeys) {
        if (node == null) {
            return;
        }
        if (node.isArray()) {
            for (JsonNode child : node) {
                removeKeys(child, extraKeys);
            }
            return;
        }
        if (!node.isObject()) {
            return;
        }
        Iterator<Map.Entry<String, JsonNode>> iterator = node.properties().iterator();
        while (iterator.hasNext()) {
            Map.Entry<String, JsonNode> entry = iterator.next();
            if (isSensitiveKey(entry.getKey(), extraKeys)) {
                iterator.remove();
                continue;
            }
            removeKeys(entry.getValue(), extraKeys);
        }
    }

    // ========== 内部 ==========

    private static boolean isSensitiveKey(String key, String... extraKeys) {
        if (key == null) {
            return false;
        }
        String lower = key.toLowerCase();
        if (SENSITIVE_KEYS.contains(lower)) {
            return true;
        }
        if (extraKeys != null) {
            for (String extraKey : extraKeys) {
                if (extraKey != null && extraKey.toLowerCase().equals(lower)) {
                    return true;
                }
            }
        }
        return false;
    }

}
