package cn.iocoder.yudao.framework.apilog.core.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * L121：登录日志明文密码脱敏（上线阻断级）
 *
 * 覆盖：密码类 / 令牌类 / 凭证类敏感键、键名大小写、嵌套与数组、非 JSON 兜底、Map 脱敏、额外键。
 * 断言口径与验收一致——脱敏结果中「不得出现原始敏感值」。
 */
class ApiAccessLogSanitizerTest {

    private static final String PASSWORD = "P@ssw0rd-New-2026";

    @Test
    @DisplayName("登录请求体：password 被替换为 ***，username 保留")
    void testLoginBody_passwordMasked() {
        String body = "{\"username\":\"admin\",\"password\":\"" + PASSWORD + "\"}";

        String result = ApiAccessLogSanitizer.sanitizeJson(body);

        assertFalse(result.contains(PASSWORD), result);
        assertTrue(result.contains("\"password\":\"***\""), result);
        assertTrue(result.contains("\"username\":\"admin\""), result);
    }

    @ParameterizedTest(name = "[{index}] 键 {0}")
    @ValueSource(strings = {"password", "oldPassword", "newPassword", "confirmPassword",
            "old_password", "new_password", "confirm_password",
            "token", "accessToken", "refreshToken", "access_token", "refresh_token",
            "apiKey", "api_key", "API_KEY",
            "authorization", "cookie", "secret", "PASSWORD"})
    @DisplayName("敏感键清单逐项脱敏，键名不区分大小写")
    void testSensitiveKeys_eachMasked(String key) {
        String result = ApiAccessLogSanitizer.sanitizeJson("{\"" + key + "\":\"" + PASSWORD + "\"}");

        assertFalse(result.contains(PASSWORD), result);
    }

    @Test
    @DisplayName("清单外相似键（如 password_hint）仍不脱敏：证明断言不是无论如何都通过")
    void testKeyOutsideList_notMasked() {
        String result = ApiAccessLogSanitizer.sanitizeJson("{\"password_hint\":\"" + PASSWORD + "\"}");

        assertTrue(result.contains(PASSWORD), result);
    }

    @Test
    @DisplayName("L136：snake_case 敏感键在正则兜底（JSON 缺括号/表单）同样脱敏")
    void testSnakeCase_rawFallback_masked() {
        String brokenJson = "{\"username\":\"admin\",\"old_password\":\"" + PASSWORD + "\"";
        String form = "username=admin&new_password=" + PASSWORD + "&confirm_password=" + PASSWORD;

        String r1 = ApiAccessLogSanitizer.sanitizeJson(brokenJson);
        String r2 = ApiAccessLogSanitizer.sanitizeJson(form);

        assertFalse(r1.contains(PASSWORD), r1);
        assertFalse(r2.contains(PASSWORD), r2);
    }

    @Test
    @DisplayName("L140：apiKey / api_key 在树掩码与正则兜底（JSON 缺括号/表单）均脱敏")
    void testApiKey_rawFallback_masked() {
        String body = "{\"name\":\"百炼\",\"apiKey\":\"" + PASSWORD + "\"}";
        String brokenJson = "{\"name\":\"百炼\",\"api_key\":\"" + PASSWORD + "\"";
        String form = "name=bailian&api_key=" + PASSWORD + "&platform=TongYi";

        String tree = ApiAccessLogSanitizer.sanitizeJson(body);
        String r1 = ApiAccessLogSanitizer.sanitizeJson(brokenJson);
        String r2 = ApiAccessLogSanitizer.sanitizeJson(form);

        assertFalse(tree.contains(PASSWORD), tree);
        assertTrue(tree.contains("\"apiKey\":\"***\""), tree);
        assertFalse(r1.contains(PASSWORD), r1);
        assertFalse(r2.contains(PASSWORD), r2);
    }

    @Test
    @DisplayName("嵌套对象与数组内的敏感值同样脱敏")
    void testNested_andArray_masked() {
        String body = "{\"user\":{\"password\":\"" + PASSWORD + "\",\"profile\":{\"oldPassword\":\"" + PASSWORD + "\"}},"
                + "\"items\":[{\"newPassword\":\"" + PASSWORD + "\"},{\"name\":\"x\"}]}";

        String result = ApiAccessLogSanitizer.sanitizeJson(body);

        assertFalse(result.contains(PASSWORD), result);
        assertTrue(result.contains("\"name\":\"x\""), result);
    }

    @Test
    @DisplayName("非 JSON 文本走正则兜底：JSON 形态与表单形态的敏感值都被掩码")
    void testRawFallback_masked() {
        String brokenJson = "{\"username\":\"admin\",\"password\":\"" + PASSWORD + "\""; // 缺右括号，解析失败
        String form = "username=admin&password=" + PASSWORD + "&captcha=x";

        String r1 = ApiAccessLogSanitizer.sanitizeJson(brokenJson);
        String r2 = ApiAccessLogSanitizer.sanitizeJson(form);

        assertFalse(r1.contains(PASSWORD), r1);
        assertFalse(r2.contains(PASSWORD), r2);
        assertTrue(r1.contains("\"password\":\"***\""), r1);
        assertTrue(r2.contains("password=***"), r2);
    }

    @Test
    @DisplayName("Map 脱敏：移除敏感键、不修改入参；额外键同样生效")
    void testMap_sensitiveKeysRemoved() {
        Map<String, Object> query = new LinkedHashMap<>();
        query.put("username", "admin");
        query.put("Password", "x"); // 大小写不敏感
        query.put("token", "t");
        query.put("old_password", "o");
        query.put("apiKey", "k");
        query.put("api_key", "k2");
        query.put("myField", "f");

        Map<String, Object> result = ApiAccessLogSanitizer.sanitizeMap(query, "myField");

        assertEquals(java.util.Set.of("username"), result.keySet());
        assertEquals(7, query.size(), "入参不应被修改");
    }

    @Test
    @DisplayName("删键语义（访问日志表）：敏感键被移除而非掩码")
    void testRemoveKeys_removed() {
        var node = ApiAccessLogSanitizer.parseSilently("{\"a\":1,\"password\":\"" + PASSWORD + "\",\"list\":[{\"secret\":\"s\"}]}");

        ApiAccessLogSanitizer.removeKeys(node);

        assertFalse(node.toString().contains(PASSWORD));
        assertFalse(node.toString().contains("secret"));
        assertEquals(1, node.get("a").asInt());
        assertEquals(0, node.get("list").get(0).size());
    }

    @Test
    @DisplayName("空值与标量：不抛异常、不输出敏感值")
    void testBlankAndScalar_safe() {
        assertNull(ApiAccessLogSanitizer.sanitizeJson(null));
        assertEquals("", ApiAccessLogSanitizer.sanitizeJson(""));
        String scalar = ApiAccessLogSanitizer.sanitizeJson("\"password=" + PASSWORD + "\"");

        assertFalse(scalar.contains(PASSWORD), scalar);
        assertTrue(List.of("", "a").contains(ApiAccessLogSanitizer.sanitizeJson("a"))); // 标量文本无敏感键时原样
    }

}
