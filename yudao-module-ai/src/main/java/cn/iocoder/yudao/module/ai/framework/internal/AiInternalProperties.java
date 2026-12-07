package cn.iocoder.yudao.module.ai.framework.internal;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 内部端点配置（阶段三第 9 部分，方案 A）。
 *
 * <p>令牌与 HMAC 密钥**只从环境变量注入**，缺项时内部端点直接不可用（启动告警、请求一律 401），
 * 绝无默认值、绝不入仓。
 *
 * @author 智慧管理平台
 */
@ConfigurationProperties(prefix = "yudao.ai.internal")
@Data
public class AiInternalProperties {

    /** 服务令牌：与 Python 侧 TUOPU_AI_SHARED_TOKEN 同源 */
    private String token = "";

    /** HMAC-SHA256 密钥：与 Python 侧 TUOPU_AI_INTERNAL_HMAC_SECRET 同源 */
    private String hmacSecret = "";

    /** 签名有效期（秒）：短时效，默认 60 秒 */
    private long signTtlSeconds = 60L;

    /** 允许的时钟偏差（秒） */
    private long clockSkewSeconds = 5L;

    /** 单路召回 topK（Python 侧同值） */
    private int perRouteTopK = 20;

    public boolean usable() {
        return token != null && !token.isBlank() && hmacSecret != null && !hmacSecret.isBlank();
    }

}