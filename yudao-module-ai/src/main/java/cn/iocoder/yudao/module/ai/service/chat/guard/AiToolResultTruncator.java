package cn.iocoder.yudao.module.ai.service.chat.guard;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;

/**
 * 护栏二：工具结果行数/字符数截断。
 *
 * 单工具结果数组最多保留 maxToolRows 行，整体字符数最多 maxToolChars；
 * 超限时在 JSON 中增加 `truncated=true`、`truncatedNote=已截断，共 N 行`、`returnedRows`，
 * 明确告知模型数据已截断，不冒充全量。
 */
@Service
public class AiToolResultTruncator {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Resource
    private AiGuardrailProperties properties;

    /**
     * 行数 + 字符数截断；非 JSON 结果按字符上限截断并附提示。
     */
    public String truncate(String raw) {
        if (raw == null) {
            return null;
        }
        int maxRows = properties.getMaxToolRows();
        int maxChars = properties.getMaxToolChars();
        JsonNode root;
        try {
            root = MAPPER.readTree(raw);
        } catch (Exception ex) {
            if (raw.length() <= maxChars) {
                return raw;
            }
            String note = "已截断，共 " + raw.length() + " 字符（字符上限 " + maxChars + "）";
            return "{\"truncated\":true,\"truncatedNote\":\"" + note + "\",\"preview\":\""
                    + escape(raw.substring(0, Math.min(raw.length(), maxChars))) + "\"}";
        }
        int arrayRows = maxArraySize(root);
        int declaredTotal = readTotal(root);
        int totalRows = Math.max(arrayRows, declaredTotal);
        boolean truncateRows = arrayRows > maxRows || declaredTotal > maxRows;
        if (truncateRows) {
            truncateArrays(root, maxRows);
            int returned = Math.min(arrayRows, maxRows);
            addTruncateNote(root, totalRows, returned, null);
        }
        String serialized;
        try {
            serialized = MAPPER.writeValueAsString(root);
        } catch (Exception ex) {
            serialized = raw;
        }
        if (serialized.length() > maxChars) {
            String note = "已截断，共 " + totalRows + " 行（字符上限 " + maxChars + "）";
            String preview = serialized.substring(0, Math.min(serialized.length(), Math.max(0, maxChars - 300)));
            return "{\"truncated\":true,\"truncatedNote\":\"" + escape(note) + "\",\"returnedRows\":"
                    + Math.min(arrayRows, maxRows) + ",\"preview\":\"" + escape(preview) + "\"}";
        }
        return serialized;
    }

    private static int maxArraySize(JsonNode node) {
        if (node == null) {
            return 0;
        }
        if (node.isArray()) {
            return node.size();
        }
        int max = 0;
        for (JsonNode child : node) {
            if (child.isArray()) {
                max = Math.max(max, child.size());
            }
        }
        return max;
    }

    private static int readTotal(JsonNode node) {
        if (node == null || !node.isObject()) {
            return 0;
        }
        for (String field : new String[]{"total", "totalCount", "totalRows", "count"}) {
            JsonNode value = node.get(field);
            if (value != null && value.isNumber()) {
                return value.asInt();
            }
        }
        return 0;
    }

    private static void truncateArrays(JsonNode node, int maxRows) {
        if (node == null) {
            return;
        }
        if (node.isArray()) {
            ArrayNode array = (ArrayNode) node;
            while (array.size() > maxRows) {
                array.remove(array.size() - 1);
            }
            return;
        }
        for (JsonNode child : node) {
            if (child.isArray()) {
                ArrayNode array = (ArrayNode) child;
                while (array.size() > maxRows) {
                    array.remove(array.size() - 1);
                }
            }
        }
    }

    private static void addTruncateNote(JsonNode node, int totalRows, int returnedRows, String extra) {
        if (!node.isObject()) {
            return;
        }
        ObjectNode object = (ObjectNode) node;
        object.put("truncated", true);
        object.put("returnedRows", returnedRows);
        object.put("truncatedNote", "已截断，共 " + totalRows + " 行，返回前 " + returnedRows + " 行"
                + (extra != null ? "；" + extra : ""));
    }

    private static String escape(String text) {
        return text.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", "\\n").replace("\r", "\\r");
    }
}