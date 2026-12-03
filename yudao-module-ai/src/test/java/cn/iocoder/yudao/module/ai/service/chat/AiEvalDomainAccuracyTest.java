package cn.iocoder.yudao.module.ai.service.chat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** 第一部分：域分类准确率评测（问法标注集，离线规则） */
class AiEvalDomainAccuracyTest {

    @Test
    @DisplayName("域分类准确率基线（60 条问法标注集）")
    void testDomainAccuracy() throws Exception {
        JsonNode root;
        try (InputStream in = getClass().getResourceAsStream("/ai-eval/domain-questions.json")) {
            root = new ObjectMapper().readTree(Objects.requireNonNull(in));
        }
        AiBizDataQueryService service = new AiBizDataQueryService();
        int total = 0, correct = 0;
        for (JsonNode item : root.get("items")) {
            String expected = item.get("expectedDomain").asText();
            String actual = service.classifyDomain(item.get("question").asText());
            actual = actual == null ? "NONE" : actual;
            total++;
            if (expected.equals(actual)) {
                correct++;
            }
        }
        double accuracy = (double) correct / total;
        System.out.printf("AI_EVAL domainAccuracy=%.4f correct=%d total=%d%n", accuracy, correct, total);
        assertTrue(accuracy >= 0.8, "域分类准确率低于 0.8: " + accuracy);
    }
}
