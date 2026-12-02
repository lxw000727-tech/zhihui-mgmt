package cn.iocoder.yudao.module.ai.dal.mysql.model;

import cn.hutool.core.util.StrUtil;
import cn.hutool.crypto.SecureUtil;
import cn.hutool.crypto.symmetric.AES;
import lombok.extern.slf4j.Slf4j;
import org.apache.ibatis.type.BaseTypeHandler;
import org.apache.ibatis.type.JdbcType;

import java.nio.charset.StandardCharsets;
import java.sql.CallableStatement;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicLong;

/**
 * AI API 密钥字段加密 TypeHandler（L153）
 *
 * 设计：
 * 1. 写时加密：insert/update 自动 AES 加密，库内为 {@link #PREFIX} + Base64；
 * 2. 读时解密：select 自动解密，业务代码无感知；
 * 3. 存量兼容：无 {@link #PREFIX} 前缀的历史明文原样返回（不尝试解密），并做只读计数；
 * 4. 主密钥只从环境变量 {@code AI_API_KEY_ENCRYPT_KEY}（或系统属性 {@code ai.api-key.encrypt-key}）读取，
 *    不写入代码仓、不写数据库；缺失/长度非法时写操作直接失败，避免明文落库。
 *
 * 复用框架 {@link cn.iocoder.yudao.framework.mybatis.core.type.EncryptTypeHandler} 的 AES 机制，
 * 但使用独立主密钥与 {@code ENC:} 前缀，避免与数据源密码加密互相影响，也便于识别存量明文。
 */
@Slf4j
public class AiApiKeyEncryptTypeHandler extends BaseTypeHandler<String> {

    public static final String PREFIX = "ENC:";

    private static final String ENV_KEY = "AI_API_KEY_ENCRYPT_KEY";
    private static final String PROPERTY_KEY = "ai.api-key.encrypt-key";
    private static final AtomicLong LEGACY_PLAINTEXT_READS = new AtomicLong();

    private static volatile AES aes;
    private static volatile String cachedKey;

    @Override
    public void setNonNullParameter(PreparedStatement ps, int i, String parameter, JdbcType jdbcType) throws SQLException {
        ps.setString(i, encrypt(parameter));
    }

    @Override
    public String getNullableResult(ResultSet rs, String columnName) throws SQLException {
        return decrypt(rs.getString(columnName));
    }

    @Override
    public String getNullableResult(ResultSet rs, int columnIndex) throws SQLException {
        return decrypt(rs.getString(columnIndex));
    }

    @Override
    public String getNullableResult(CallableStatement cs, int columnIndex) throws SQLException {
        return decrypt(cs.getString(columnIndex));
    }

    /**
     * 加密：返回 {@code ENC:} + Base64；主密钥缺失时抛错，绝不回退明文
     */
    public static String encrypt(String rawValue) {
        if (rawValue == null) {
            return null;
        }
        return PREFIX + getEncryptor().encryptBase64(rawValue);
    }

    /**
     * 解密：带 {@code ENC:} 前缀才解密；无前缀视为存量明文原样返回并计数
     */
    public static String decrypt(String storedValue) {
        if (storedValue == null) {
            return null;
        }
        if (!storedValue.startsWith(PREFIX)) {
            long count = LEGACY_PLAINTEXT_READS.incrementAndGet();
            if (count == 1 || count % 100 == 0) {
                log.info("[decrypt][检测到存量明文 AI 密钥，按明文返回，累计({})次]", count);
            }
            return storedValue;
        }
        try {
            return getEncryptor().decryptStr(storedValue.substring(PREFIX.length()));
        } catch (Exception ex) {
            // 不记录密文/明文，仅提示检查主密钥
            log.error("[decrypt][AI 密钥解密失败，请检查主密钥配置]");
            throw new IllegalStateException("AI 密钥解密失败，请检查主密钥配置", ex);
        }
    }

    static long getLegacyPlaintextReadCount() {
        return LEGACY_PLAINTEXT_READS.get();
    }

    static void clearCache() {
        aes = null;
        cachedKey = null;
    }

    private static AES getEncryptor() {
        String key = resolveKey();
        if (aes == null || !key.equals(cachedKey)) {
            synchronized (AiApiKeyEncryptTypeHandler.class) {
                if (aes == null || !key.equals(cachedKey)) {
                    byte[] keyBytes = key.getBytes(StandardCharsets.UTF_8);
                    if (keyBytes.length != 16 && keyBytes.length != 24 && keyBytes.length != 32) {
                        throw new IllegalStateException("AI_API_KEY_ENCRYPT_KEY 长度必须为 16/24/32 字节");
                    }
                    aes = SecureUtil.aes(keyBytes);
                    cachedKey = key;
                }
            }
        }
        return aes;
    }

    private static String resolveKey() {
        String key = System.getenv(ENV_KEY);
        if (StrUtil.isBlank(key)) {
            key = System.getProperty(PROPERTY_KEY);
        }
        if (StrUtil.isBlank(key)) {
            throw new IllegalStateException("未配置 AI_API_KEY_ENCRYPT_KEY，禁止写入 AI 密钥");
        }
        return key;
    }
}