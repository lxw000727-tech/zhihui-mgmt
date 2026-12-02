package cn.iocoder.yudao.module.ai.service.model;

import cn.iocoder.yudao.framework.test.core.ut.BaseMockitoUnitTest;
import cn.iocoder.yudao.module.ai.controller.admin.model.vo.apikey.AiApiKeySaveReqVO;
import cn.iocoder.yudao.module.ai.dal.dataobject.model.AiApiKeyDO;
import cn.iocoder.yudao.module.ai.dal.mysql.model.AiApiKeyMapper;
import cn.iocoder.yudao.module.ai.util.AiApiKeyUtils;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * API 密钥脱敏与防回写污染
 */
class AiApiKeyMaskTest extends BaseMockitoUnitTest {

    private static final Long ID = 1L;
    private static final String REAL_KEY = "TEST-FIX-20261202-FAKE-KEY-ABCD1234";

    @InjectMocks
    private AiApiKeyServiceImpl apiKeyService;

    @Mock
    private AiApiKeyMapper apiKeyMapper;

    @Test
    @DisplayName("掩码口径：>8 前4+****+后4；5~8 ****+后4；<=4 全掩码；空值原样")
    void testMask() {
        assertEquals("TEST****1234", AiApiKeyUtils.mask(REAL_KEY));
        assertEquals("abcd****wxyz", AiApiKeyUtils.mask("abcdefghwxyz"));
        assertEquals("****5678", AiApiKeyUtils.mask("12345678"));
        assertEquals("****", AiApiKeyUtils.mask("abc"));
        assertEquals("", AiApiKeyUtils.mask(""));
        assertEquals(null, AiApiKeyUtils.mask(null));
        assertTrue(AiApiKeyUtils.isMasked("TEST****1234"));
        assertFalse(AiApiKeyUtils.isMasked(REAL_KEY));
    }

    @Test
    @DisplayName("更新提交掩码：保留库内真实密钥，不把掩码写回")
    void testUpdateMaskedKeepsOriginal() {
        when(apiKeyMapper.selectById(ID)).thenReturn(existing());
        AiApiKeySaveReqVO reqVO = updateReq(AiApiKeyUtils.mask(REAL_KEY));

        apiKeyService.updateApiKey(reqVO);

        assertEquals(REAL_KEY, captureUpdated().getApiKey());
    }

    @Test
    @DisplayName("更新提交空值：保留库内真实密钥")
    void testUpdateBlankKeepsOriginal() {
        when(apiKeyMapper.selectById(ID)).thenReturn(existing());
        AiApiKeySaveReqVO reqVO = updateReq("");

        apiKeyService.updateApiKey(reqVO);

        assertEquals(REAL_KEY, captureUpdated().getApiKey());
    }

    @Test
    @DisplayName("更新提交新密钥：按新值保存")
    void testUpdateNewKeySavesNewValue() {
        when(apiKeyMapper.selectById(ID)).thenReturn(existing());
        AiApiKeySaveReqVO reqVO = updateReq("TEST-FIX-20261202-NEW-KEY-WXYZ9876");

        apiKeyService.updateApiKey(reqVO);

        assertEquals("TEST-FIX-20261202-NEW-KEY-WXYZ9876", captureUpdated().getApiKey());
    }

    // ==================== 夹具 ====================

    private AiApiKeyDO existing() {
        AiApiKeyDO apiKey = new AiApiKeyDO();
        apiKey.setId(ID);
        apiKey.setName("测试密钥");
        apiKey.setApiKey(REAL_KEY);
        apiKey.setPlatform("OpenAI");
        apiKey.setStatus(0);
        return apiKey;
    }

    private AiApiKeySaveReqVO updateReq(String apiKey) {
        AiApiKeySaveReqVO reqVO = new AiApiKeySaveReqVO();
        reqVO.setId(ID);
        reqVO.setName("测试密钥");
        reqVO.setApiKey(apiKey);
        reqVO.setPlatform("OpenAI");
        reqVO.setStatus(0);
        return reqVO;
    }

    private AiApiKeyDO captureUpdated() {
        ArgumentCaptor<AiApiKeyDO> captor = ArgumentCaptor.forClass(AiApiKeyDO.class);
        verify(apiKeyMapper).updateById(captor.capture());
        return captor.getValue();
    }

}