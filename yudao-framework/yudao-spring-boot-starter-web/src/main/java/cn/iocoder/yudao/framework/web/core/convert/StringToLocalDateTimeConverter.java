package cn.iocoder.yudao.framework.web.core.convert;

import org.springframework.core.convert.converter.Converter;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;

/**
 * 全局 String → LocalDateTime 转换器（L196）
 *
 * 背景：PageReqVO 的 LocalDateTime[] 日期范围由前端以 createTime[0]/[1] 传入，
 * 不同控件/请求库可能序列化为日期、日期时间、ISO（Z/偏移）或毫秒时间戳；
 * 仅在 VO 字段上标注单一 @DateTimeFormat(pattern) 无法覆盖这些格式，导致 400。
 *
 * 该转换器作为全局兜底，兼容项目常见前端格式；无法解析时抛 IllegalArgumentException，
 * 由 Spring MVC 统一返回 400，避免静默吞错。
 */
public class StringToLocalDateTimeConverter implements Converter<String, LocalDateTime> {

    public static final StringToLocalDateTimeConverter INSTANCE = new StringToLocalDateTimeConverter();

    private static final ZoneId ZONE = ZoneId.systemDefault();
    private static final List<DateTimeFormatter> FORMATTERS = List.of(
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS")
    );

    @Override
    public LocalDateTime convert(String source) {
        if (source == null) {
            return null;
        }
        String value = source.trim();
        if (value.isEmpty()) {
            return null;
        }
        // 1. 毫秒/秒时间戳（前端 Date 经部分序列化器会变成数字）
        if (value.chars().allMatch(Character::isDigit) && (value.length() == 10 || value.length() == 13)) {
            long timestamp = Long.parseLong(value);
            Instant instant = value.length() == 10 ? Instant.ofEpochSecond(timestamp) : Instant.ofEpochMilli(timestamp);
            return LocalDateTime.ofInstant(instant, ZONE);
        }
        // 2. 带 Z / 时区偏移的 ISO-8601
        if (value.indexOf('Z') >= 0 || value.matches(".*[+-]\\d{2}:?\\d{2}$")) {
            try {
                return OffsetDateTime.parse(value).atZoneSameInstant(ZONE).toLocalDateTime();
            } catch (DateTimeParseException ignored) {
                // 继续尝试其它格式
            }
        }
        // 3. 纯日期（按当天 00:00:00 处理）
        if (value.length() == 10) {
            try {
                return LocalDate.parse(value).atStartOfDay();
            } catch (DateTimeParseException ignored) {
                // 继续尝试其它格式
            }
        }
        // 4. 项目既有日期时间格式
        for (DateTimeFormatter formatter : FORMATTERS) {
            try {
                return LocalDateTime.parse(value, formatter);
            } catch (DateTimeParseException ignored) {
                // 尝试下一个
            }
        }
        throw new IllegalArgumentException("无法解析日期时间：" + source);
    }
}