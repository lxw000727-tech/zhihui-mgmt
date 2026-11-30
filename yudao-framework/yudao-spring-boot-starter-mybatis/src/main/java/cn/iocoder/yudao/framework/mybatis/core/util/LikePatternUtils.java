package cn.iocoder.yudao.framework.mybatis.core.util;

/**
 * LIKE 模式转义工具（检索区单关键字框 keyword 的通用口径）
 *
 * <p>本类只做字符串层面的转义与拼接，不碰任何 Wrapper / SQL 片段：
 * 转义后的模式串一律作为绑定参数传入 SQL，ESCAPE 字面量由各 Mapper 自己的查询构造写在自己的 apply 片段里。</p>
 *
 * <p>转义符定为 {@code !}（不用反斜杠，避开 sql_mode 的 NO_BACKSLASH_ESCAPES 差异）。
 * 配套 SQL 片段必须写成 {@code col LIKE {0} ESCAPE '!'}。</p>
 */
public final class LikePatternUtils {

    /**
     * keyword 的长度上限（按 Unicode code point 计），超出部分截断
     */
    public static final int KEYWORD_MAX_LENGTH = 100;

    private static final String ESCAPE = "!";

    private LikePatternUtils() {
    }

    /**
     * 把用户输入转义成 LIKE 模式串：先把 {@code !} 替换为 {@code !!}，再把 {@code %} 替换为 {@code !%}、
     * {@code _} 替换为 {@code !_}，最后拼成 {@code %keyword%}。
     *
     * <p>调用方必须保证 SQL 中带 {@code ESCAPE '!'}，否则转义不生效。</p>
     *
     * @param keyword 原始关键字，不做 trim、不截断（这些在 {@link #buildKeywordPattern(String)} 里做）
     * @return 转义并拼接后的 LIKE 模式串；入参为 null 时返回 null
     */
    public static String escapeLike(String keyword) {
        if (keyword == null) {
            return null;
        }
        String escaped = keyword.replace(ESCAPE, ESCAPE + ESCAPE)
                .replace("%", ESCAPE + "%")
                .replace("_", ESCAPE + "_");
        return "%" + escaped + "%";
    }

    /**
     * keyword 的规范化 + 转义，工序固定为：
     * strip → 按 Unicode code point 截到 {@link #KEYWORD_MAX_LENGTH} → 转义拼 {@code %}。
     * 截断发生在转义之前，禁止对转义后的 pattern 截断（会把转义序列截成半个）。
     *
     * @param keyword 原始关键字
     * @return LIKE 模式串；入参为 null 或 strip 后为空时返回 null（调用方据此不加条件）
     */
    public static String buildKeywordPattern(String keyword) {
        if (keyword == null) {
            return null;
        }
        String stripped = keyword.strip();
        if (stripped.isEmpty()) {
            return null;
        }
        if (stripped.codePointCount(0, stripped.length()) > KEYWORD_MAX_LENGTH) {
            stripped = stripped.substring(0, stripped.offsetByCodePoints(0, KEYWORD_MAX_LENGTH));
        }
        return escapeLike(stripped);
    }

}
