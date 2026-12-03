package cn.iocoder.yudao.module.ai.service.chat.guard;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 护栏二：工具结果行数/字符数截断
 */
class AiToolResultTruncatorTest {

    private AiToolResultTruncator truncator;
    private final ObjectMapper mapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        AiGuardrailProperties properties = new AiGuardrailProperties();
        ReflectionTestUtils.setField(properties, "maxToolRows", 50);
        ReflectionTestUtils.setField(properties, "maxToolChars", 12000);
        truncator = new AiToolResultTruncator();
        ReflectionTestUtils.setField(truncator, "properties", properties);
    }

    @Test
    @DisplayName("行数截断：120 行 → 返回 50 行，标注“已截断，共 120 行”")
    void testRowTruncate() throws Exception {
        JsonNode node = mapper.readTree(truncator.truncate(buildOrdersJson(120)));

        assertTrue(node.get("truncated").asBoolean());
        assertEquals(50, node.get("orders").size());
        assertEquals(50, node.get("returnedRows").asInt());
        assertTrue(node.get("truncatedNote").asText().contains("已截断，共 120 行"));
    }

    @Test
    @DisplayName("未超限的过滤查询原样返回，不附加截断标记")
    void testNoTruncateForNormalFilteredQuery() throws Exception {
        String raw = "{\"total\":2,\"summary\":\"共 2 张\",\"orders\":[{\"orderNo\":\"A\"},{\"orderNo\":\"B\"}]}";
        JsonNode node = mapper.readTree(truncator.truncate(raw));

        assertNull(node.get("truncated"));
        assertEquals(2, node.get("orders").size());
        assertEquals("共 2 张", node.get("summary").asText());
    }

    @Test
    @DisplayName("字符截断：超 12000 字符时返回 preview + 截断标注，仍是合法 JSON")
    void testCharTruncate() throws Exception {
        String raw = "{\"total\":1,\"text\":\"" + "x".repeat(20000) + "\"}";
        String truncated = truncator.truncate(raw);
        JsonNode node = mapper.readTree(truncated);

        assertTrue(node.get("truncated").asBoolean());
        assertTrue(node.get("truncatedNote").asText().contains("字符上限 12000"));
        assertFalse(node.get("preview").asText().isEmpty());
        assertTrue(truncated.length() <= 12000);
    }

    private String buildOrdersJson(int rows) throws Exception {
        ObjectNode root = mapper.createObjectNode();
        root.put("total", rows);
        ArrayNode orders = root.putArray("orders");
        for (int i = 0; i < rows; i++) {
            ObjectNode row = orders.addObject();
            row.put("orderNo", "SO-" + i);
            row.put("customer", "客户" + i);
        }
        return mapper.writeValueAsString(root);
    }
}