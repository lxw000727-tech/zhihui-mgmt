package cn.iocoder.yudao.module.ai.util;

import cn.hutool.core.util.StrUtil;

/**
 * AI API 密钥脱敏工具
 *
 * 掩码口径：
 * - null / 空串：原样返回（避免把 null 变成 ****）；
 * - 长度 <= 4：全部掩码 ****；
 * - 长度 5~8：**** + 后 4 位；
 * - 长度 > 8：前 4 位 + **** + 后 4 位。
 *
 * 真实值只保留在库内与服务端调用链（AiModelServiceImpl 调用模型工厂）中，接口返回一律掩码。
 */
public final class AiApiKeyUtils {

    public static final String MASK = "****";

    private AiApiKeyUtils() {
    }

    /**
     * 生成掩码
     */
    public static String mask(String apiKey) {
        if (StrUtil.isBlank(apiKey)) {
            return apiKey;
        }
        int length = apiKey.length();
        if (length <= 4) {
            return MASK;
        }
        if (length <= 8) {
            return MASK + apiKey.substring(length - 4);
        }
        return apiKey.substring(0, 4) + MASK + apiKey.substring(length - 4);
    }

    /**
     * 判断是否为掩码串（前端把列表/详情中的掩码原样回传的场景）
     */
    public static boolean isMasked(String apiKey) {
        return apiKey != null && apiKey.contains(MASK);
    }

}