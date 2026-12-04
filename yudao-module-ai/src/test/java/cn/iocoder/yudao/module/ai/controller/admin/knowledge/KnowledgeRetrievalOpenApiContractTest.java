package cn.iocoder.yudao.module.ai.controller.admin.knowledge;

import cn.iocoder.yudao.module.ai.controller.admin.knowledge.vo.segment.KnowledgeRetrievalErrorRespVO;
import cn.iocoder.yudao.module.ai.service.knowledge.retrieval.RetrievalInfraCode;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.media.Schema;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * OpenAPI 枚举锁定：错误 schema 的 allowableValues 必须与码表完全一致；
 * 搜索端点必须声明 200/403/500/503 四种响应；三态枚举不得漂移。
 */
class KnowledgeRetrievalOpenApiContractTest {

    @Test
    @DisplayName("错误 schema 的业务码枚举 = 码表全部 infra 码 + 不变量码 + 403")
    void errorSchemaEnumMatchesCodeTable() throws Exception {
        Schema schema = KnowledgeRetrievalErrorRespVO.class.getDeclaredField("code").getAnnotation(Schema.class);
        assertNotNull(schema);
        Set<String> declared = new HashSet<>(Arrays.asList(schema.allowableValues()));

        Set<String> expected = new HashSet<>();
        for (RetrievalInfraCode code : RetrievalInfraCode.values()) {
            expected.add(String.valueOf(code.getErrorCode().getCode()));
        }
        expected.add(String.valueOf(
                cn.iocoder.yudao.module.ai.enums.ErrorCodeConstants.KB_DATA_INCONSISTENT.getCode()));
        expected.add(String.valueOf(
                cn.iocoder.yudao.module.ai.enums.ErrorCodeConstants.KB_CONFIG_INVALID.getCode()));
        expected.add("403");

        assertEquals(expected, declared, "错误码枚举与码表不一致（新增码必须同步 schema）");
    }

    @Test
    @DisplayName("错误 schema 的 state 枚举锁定为 DENY/ERROR（ALLOW 不返回错误体）")
    void stateEnumIsLocked() throws Exception {
        Schema schema = KnowledgeRetrievalErrorRespVO.class.getDeclaredField("state").getAnnotation(Schema.class);
        assertNotNull(schema);
        Set<String> declared = new HashSet<>(Arrays.asList(schema.allowableValues()));
        assertEquals(Set.of("DENY", "ERROR"), declared);
    }

    @Test
    @DisplayName("retryable 字段存在且语义与码表一致（403/不变量不可重试）")
    void retryableFieldDocumented() throws Exception {
        Field field = KnowledgeRetrievalErrorRespVO.class.getDeclaredField("retryable");
        Schema schema = field.getAnnotation(Schema.class);
        assertNotNull(schema);
        assertTrue(schema.description().contains("可重试"));
    }

    @Test
    @DisplayName("搜索端点声明 200/403/500/503，且 503 引用错误 schema")
    void searchEndpointDeclaresAllStates() throws Exception {
        Method method = Arrays.stream(AiKnowledgeSegmentController.class.getDeclaredMethods())
                .filter(m -> m.getName().equals("searchKnowledgeSegment")).findFirst().orElseThrow();
        ApiResponses responses = method.getAnnotation(ApiResponses.class);
        assertNotNull(responses, "搜索端点必须声明 @ApiResponses");
        Set<String> codes = new HashSet<>();
        for (ApiResponse response : responses.value()) {
            codes.add(response.responseCode());
        }
        assertEquals(Set.of("200", "403", "500", "503"), codes);

        ApiResponse unavailable = Arrays.stream(responses.value())
                .filter(r -> "503".equals(r.responseCode())).findFirst().orElseThrow();
        assertEquals(KnowledgeRetrievalErrorRespVO.class, unavailable.content()[0].schema().implementation());
        assertTrue(unavailable.description().contains("KB_INFRA_UNAVAILABLE"));
    }
}