package cn.iocoder.yudao.module.ai.dal.mysql.model;

import cn.iocoder.yudao.framework.test.core.ut.BaseDbUnitTest;
import cn.iocoder.yudao.module.ai.controller.admin.model.vo.apikey.AiApiKeySaveReqVO;
import cn.iocoder.yudao.module.ai.dal.dataobject.model.AiApiKeyDO;
import cn.iocoder.yudao.module.ai.service.model.AiApiKeyService;
import cn.iocoder.yudao.module.ai.service.model.AiApiKeyServiceImpl;
import cn.iocoder.yudao.module.ai.util.AiApiKeyUtils;
import jakarta.annotation.Resource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * L153：AI 密钥落库加密（真实 H2 + MyBatis TypeHandler）
 */
@Import(AiApiKeyServiceImpl.class)
class AiApiKeyEncryptDatabaseTest extends BaseDbUnitTest {

    private static final String PLAIN_KEY = "TEST-L153-FAKE-KEY-0123456789";
    private static final String PLATFORM = "TongYi";

    @Resource
    private AiApiKeyMapper apiKeyMapper;
    @Resource
    private AiApiKeyService apiKeyService;
    @Resource
    private DataSource dataSource;

    private JdbcTemplate jdbcTemplate;

    @BeforeAll
    static void setUpKey() {
        // 测试主密钥运行时随机生成，不落入代码仓
        System.setProperty("ai.api-key.encrypt-key", UUID.randomUUID().toString().replace("-", ""));
        AiApiKeyEncryptTypeHandler.clearCache();
    }

    @AfterAll
    static void tearDownKey() {
        System.clearProperty("ai.api-key.encrypt-key");
        AiApiKeyEncryptTypeHandler.clearCache();
    }

    @BeforeEach
    void setUp() {
        jdbcTemplate = new JdbcTemplate(dataSource);
    }

    @Test
    @DisplayName("新建：库内为 ENC 密文，select/get/platform 查询均解密为明文")
    void testCreate_encryptAtRest_decryptOnRead() {
        Long id = apiKeyService.createApiKey(req("测试百炼", PLAIN_KEY));

        String raw = rawApiKey(id);
        assertTrue(raw.startsWith(AiApiKeyEncryptTypeHandler.PREFIX), raw);
        assertFalse(raw.contains(PLAIN_KEY), raw);
        assertEquals(PLAIN_KEY, apiKeyService.getApiKey(id).getApiKey());
        assertEquals(PLAIN_KEY, apiKeyService.getRequiredDefaultApiKey(PLATFORM, 0).getApiKey());
    }

    @Test
    @DisplayName("掩码回写：保存掩码不污染密文，仍可解密为原明文")
    void testUpdateWithMaskedValue_keepsCiphertext() {
        Long id = apiKeyService.createApiKey(req("测试百炼", PLAIN_KEY));
        String rawBefore = rawApiKey(id);

        AiApiKeySaveReqVO updateReqVO = req("测试百炼", AiApiKeyUtils.mask(PLAIN_KEY));
        updateReqVO.setId(id);
        apiKeyService.updateApiKey(updateReqVO);

        String rawAfter = rawApiKey(id);
        assertTrue(rawAfter.startsWith(AiApiKeyEncryptTypeHandler.PREFIX), rawAfter);
        assertFalse(rawAfter.contains(PLAIN_KEY), rawAfter);
        assertEquals(rawBefore, rawAfter); // 同一明文重加密结果稳定（AES/ECB），未被掩码覆盖
        assertEquals(PLAIN_KEY, apiKeyService.getApiKey(id).getApiKey());
    }

    @Test
    @DisplayName("存量明文兼容：无 ENC 前缀的行读取原样返回，并可编辑后转密文")
    void testLegacyPlaintext_fallbackThenEncryptOnUpdate() {
        jdbcTemplate.update("INSERT INTO ai_api_key (name, api_key, platform, status, deleted) VALUES (?,?,?,?,?)",
                "存量明文", "legacy-plain-key", PLATFORM, 0, false);
        Long id = jdbcTemplate.queryForObject("SELECT id FROM ai_api_key WHERE name = ?", Long.class, "存量明文");

        AiApiKeyDO legacy = apiKeyMapper.selectById(id);
        assertEquals("legacy-plain-key", legacy.getApiKey());

        AiApiKeySaveReqVO updateReqVO = req("存量明文", "legacy-plain-key-new");
        updateReqVO.setId(id);
        apiKeyService.updateApiKey(updateReqVO);

        assertTrue(rawApiKey(id).startsWith(AiApiKeyEncryptTypeHandler.PREFIX));
        assertEquals("legacy-plain-key-new", apiKeyService.getApiKey(id).getApiKey());
    }

    @Test
    @DisplayName("按 platform+status 取默认 key：解密后与录入值一致")
    void testGetRequiredDefaultApiKey_decrypts() {
        apiKeyService.createApiKey(req("百炼", PLAIN_KEY));
        AiApiKeySaveReqVO deepSeek = req("DeepSeek", "TEST-L153-DEEPSEEK-FAKE");
        deepSeek.setPlatform("DeepSeek");
        apiKeyService.createApiKey(deepSeek);

        assertEquals(PLAIN_KEY, apiKeyService.getRequiredDefaultApiKey(PLATFORM, 0).getApiKey());
        assertEquals("TEST-L153-DEEPSEEK-FAKE",
                apiKeyService.getRequiredDefaultApiKey("DeepSeek", 0).getApiKey());
    }

    @Test
    @DisplayName("存量明文默认 key：模型侧按 platform 读取可正常返回")
    void testLegacyDefaultKey_readable() {
        jdbcTemplate.update("INSERT INTO ai_api_key (name, api_key, platform, status, deleted) VALUES (?,?,?,?,?)",
                "存量默认", "legacy-default-key", "OpenAI", 0, false);

        assertEquals("legacy-default-key", apiKeyService.getRequiredDefaultApiKey("OpenAI", 0).getApiKey());
    }

    @Test
    @DisplayName("L155 reveal：加密行返回明文")
    void testReveal_encryptedRow() {
        Long id = apiKeyService.createApiKey(req("测试 reveal", PLAIN_KEY));

        assertEquals(PLAIN_KEY, apiKeyService.getApiKeyPlaintext(id));
    }

    @Test
    @DisplayName("L155 reveal：存量明文行原样返回")
    void testReveal_legacyPlaintextRow() {
        jdbcTemplate.update("INSERT INTO ai_api_key (name, api_key, platform, status, deleted) VALUES (?,?,?,?,?)",
                "存量 reveal", "legacy-reveal-key", PLATFORM, 0, false);
        Long id = jdbcTemplate.queryForObject("SELECT id FROM ai_api_key WHERE name = ?", Long.class, "存量 reveal");

        assertEquals("legacy-reveal-key", apiKeyService.getApiKeyPlaintext(id));
    }

    @Test
    @DisplayName("L155 reveal：不存在按 API_KEY_NOT_EXISTS 报错")
    void testReveal_notExists() {
        assertThrows(cn.iocoder.yudao.framework.common.exception.ServiceException.class,
                () -> apiKeyService.getApiKeyPlaintext(999999L));
    }

    private AiApiKeySaveReqVO req(String name, String apiKey) {
        AiApiKeySaveReqVO reqVO = new AiApiKeySaveReqVO();
        reqVO.setName(name);
        reqVO.setApiKey(apiKey);
        reqVO.setPlatform(PLATFORM);
        reqVO.setStatus(0);
        return reqVO;
    }

    private String rawApiKey(Long id) {
        return jdbcTemplate.queryForObject("SELECT api_key FROM ai_api_key WHERE id = ?", String.class, id);
    }
}