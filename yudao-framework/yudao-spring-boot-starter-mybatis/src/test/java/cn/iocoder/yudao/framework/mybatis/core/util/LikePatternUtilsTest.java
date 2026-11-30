package cn.iocoder.yudao.framework.mybatis.core.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * {@link LikePatternUtils} 的单元测试：LIKE 转义与 keyword 规范化（批 A1 / D3、D4）
 */
public class LikePatternUtilsTest {

    // ==================== escapeLike：只做转义与拼 % ====================

    @ParameterizedTest(name = "escapeLike([{0}]) → [{1}]")
    @CsvSource(value = {
            "%|%!%%",
            "_|%!_%",
            "!|%!!%",
            "中文|%中文%",
            "a%!b|%a!%!!b%",
            "!%|%!!!%%",
            "\\|%\\%",
            "a_b%!|%a!_b!%!!%",
    }, delimiter = '|')
    @DisplayName("escapeLike：逐字符转义顺序 ! → % → _")
    void testEscapeLike(String input, String expected) {
        assertEquals(expected, LikePatternUtils.escapeLike(input));
    }

    @Test
    @DisplayName("escapeLike：空串 → %%（只拼前后通配，不加字符）")
    void testEscapeLike_empty() {
        assertEquals("%%", LikePatternUtils.escapeLike(""));
    }

    @Test
    @DisplayName("escapeLike：null → null")
    void testEscapeLike_null() {
        assertNull(LikePatternUtils.escapeLike(null));
    }

    // ==================== buildKeywordPattern：strip → 截 100 → 转义 ====================

    @Test
    @DisplayName("keyword：null / 空串 / 纯空白 → null（不加条件）")
    void testBuildKeywordPattern_blank() {
        assertNull(LikePatternUtils.buildKeywordPattern(null));
        assertNull(LikePatternUtils.buildKeywordPattern(""));
        assertNull(LikePatternUtils.buildKeywordPattern("   "));
        assertNull(LikePatternUtils.buildKeywordPattern("\t\n "));
        // 全角空格属于 Unicode 空白，strip() 同样剔除
        assertNull(LikePatternUtils.buildKeywordPattern("\u3000"));
    }

    @Test
    @DisplayName("keyword：先 strip 再转义；首尾的半角 / 全角空白都剔除，中间的保留")
    void testBuildKeywordPattern_strip() {
        assertEquals("%ab%", LikePatternUtils.buildKeywordPattern("  ab  "));
        assertEquals("%a%", LikePatternUtils.buildKeywordPattern("\u3000 \u3000a\u3000 \u3000"));
        assertEquals("%a\u3000b%", LikePatternUtils.buildKeywordPattern("\u3000 \u3000a\u3000b\u3000 \u3000"));
    }

    @Test
    @DisplayName("keyword：恰好 100 个 code point 不截断")
    void testBuildKeywordPattern_exactly100() {
        String kw = "a".repeat(LikePatternUtils.KEYWORD_MAX_LENGTH);
        assertEquals("%" + kw + "%", LikePatternUtils.buildKeywordPattern(kw));
    }

    @Test
    @DisplayName("keyword：101 个 code point 截到 100")
    void testBuildKeywordPattern_101() {
        String kw = "a".repeat(LikePatternUtils.KEYWORD_MAX_LENGTH) + "b";
        assertEquals("%" + "a".repeat(LikePatternUtils.KEYWORD_MAX_LENGTH) + "%",
                LikePatternUtils.buildKeywordPattern(kw));
    }

    @Test
    @DisplayName("keyword：截断按 code point 计，不截断代理对（emoji）")
    void testBuildKeywordPattern_emoji() {
        String emoji = "\uD83D\uDE00"; // 😀，1 个 code point、2 个 char
        // 60 个 emoji：不截断
        assertEquals("%" + emoji.repeat(60) + "%", LikePatternUtils.buildKeywordPattern(emoji.repeat(60)));
        // 101 个 emoji：截到 100 个，末尾仍是完整代理对
        String pattern = LikePatternUtils.buildKeywordPattern(emoji.repeat(101));
        assertEquals("%" + emoji.repeat(100) + "%", pattern);
        assertEquals(true, !Character.isHighSurrogate(pattern.charAt(pattern.length() - 2)));
    }

    @Test
    @DisplayName("keyword：截断发生在转义之前，不对转义后的 pattern 二次截断")
    void testBuildKeywordPattern_truncateBeforeEscape() {
        // 第 100 位是 !：若对转义后的 pattern 截断，!! 会被截成单个 !，留下悬空转义符
        String kw = "a".repeat(99) + "!";
        assertEquals("%" + "a".repeat(99) + "!!%", LikePatternUtils.buildKeywordPattern(kw));
        // 第 101 位是 %：先截断丢掉它，再转义，pattern 中不出现 !%
        String kw2 = "a".repeat(100) + "%";
        assertEquals("%" + "a".repeat(100) + "%", LikePatternUtils.buildKeywordPattern(kw2));
    }

}
