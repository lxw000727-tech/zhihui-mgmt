package cn.iocoder.yudao.framework.web.core.convert;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

/** L196：全局日期时间参数转换器 */
class StringToLocalDateTimeConverterTest {

    private final StringToLocalDateTimeConverter converter = StringToLocalDateTimeConverter.INSTANCE;

    @Test
    @DisplayName("兼容前端常见日期时间/日期/ISO/时间戳格式")
    void testConvertCommonFormats() {
        assertEquals(LocalDateTime.of(2026, 12, 1, 0, 0),
                converter.convert("2026-12-01 00:00:00"));
        assertEquals(LocalDateTime.of(2026, 12, 1, 0, 0),
                converter.convert("2026-12-01T00:00:00"));
        assertEquals(LocalDateTime.of(2026, 12, 1, 0, 0),
                converter.convert("2026-12-01"));
        assertNotNull(converter.convert("2026-12-01T00:00:00.000Z"));
        assertNotNull(converter.convert("1764547200000"));
    }

    @Test
    @DisplayName("空值返回 null，非法值抛 IllegalArgumentException")
    void testInvalid() {
        assertNull(converter.convert(null));
        assertNull(converter.convert("  "));
        assertThrows(IllegalArgumentException.class, () -> converter.convert("not-a-date"));
    }
}