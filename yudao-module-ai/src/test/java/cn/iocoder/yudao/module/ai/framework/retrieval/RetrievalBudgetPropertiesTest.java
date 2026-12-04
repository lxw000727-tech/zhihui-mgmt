package cn.iocoder.yudao.module.ai.framework.retrieval;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 预算配置：非法值一律钳制（不阻断启动），并保证内层 < 外层、总预算 ≥ 单库预算。
 */
class RetrievalBudgetPropertiesTest {

    @Test
    @DisplayName("默认值：内层读超时 < 单库预算 < 总预算")
    void defaultsAreConsistent() {
        RetrievalBudgetProperties properties = new RetrievalBudgetProperties();
        properties.validateAndClamp();

        assertEquals(1500, properties.getPerKnowledgeMs());
        assertEquals(4000, properties.getTotalMs());
        assertTrue(properties.getInnerReadTimeoutMs() < properties.getPerKnowledgeMs());
        assertTrue(properties.getInnerConnectTimeoutMs() < properties.getInnerReadTimeoutMs());
        assertTrue(properties.getPerKnowledgeMs() <= properties.getTotalMs());
    }

    @Test
    @DisplayName("≤0 的预算/池参数被钳到默认值")
    void nonPositiveValuesAreClamped() {
        RetrievalBudgetProperties properties = new RetrievalBudgetProperties();
        properties.setPerKnowledgeMs(0);
        properties.setTotalMs(-1);
        properties.setInnerConnectTimeoutMs(0);
        properties.setInnerReadTimeoutMs(-5);
        properties.setPoolSize(0);
        properties.setQueueCapacity(-1);
        properties.setKeepAliveSeconds(0);

        properties.validateAndClamp();

        assertEquals(1500, properties.getPerKnowledgeMs());
        assertEquals(4000, properties.getTotalMs());
        assertEquals(500, properties.getInnerConnectTimeoutMs());
        assertTrue(properties.getInnerReadTimeoutMs() > 0);
        assertEquals(8, properties.getPoolSize());
        assertEquals(64, properties.getQueueCapacity());
        assertEquals(60, properties.getKeepAliveSeconds());
    }

    @Test
    @DisplayName("内层读超时 ≥ 单库预算时被压到 单库预算-100（保证外层先到）")
    void innerTimeoutMustBeLessThanOuter() {
        RetrievalBudgetProperties properties = new RetrievalBudgetProperties();
        properties.setPerKnowledgeMs(1000);
        properties.setInnerReadTimeoutMs(5000);

        properties.validateAndClamp();

        assertEquals(900, properties.getInnerReadTimeoutMs());
        assertTrue(properties.getInnerReadTimeoutMs() < properties.getPerKnowledgeMs());
    }

    @Test
    @DisplayName("总预算 < 单库预算时抬到单库预算")
    void totalMustCoverSingleKnowledge() {
        RetrievalBudgetProperties properties = new RetrievalBudgetProperties();
        properties.setPerKnowledgeMs(3000);
        properties.setTotalMs(1000);

        properties.validateAndClamp();

        assertEquals(3000, properties.getTotalMs());
    }

    @Test
    @DisplayName("极小单库预算（100ms）也不产生 ≤0 的内层超时")
    void tinyBudgetStaysPositive() {
        RetrievalBudgetProperties properties = new RetrievalBudgetProperties();
        properties.setPerKnowledgeMs(50);
        properties.setInnerReadTimeoutMs(80);

        properties.validateAndClamp();

        assertTrue(properties.getInnerReadTimeoutMs() >= 1);
        assertTrue(properties.getInnerReadTimeoutMs() < properties.getPerKnowledgeMs());
    }

    @Test
    @DisplayName("纳秒换算：避免 Future.get 传毫秒导致的 1000 倍放大")
    void nanosConversion() {
        RetrievalBudgetProperties properties = new RetrievalBudgetProperties();
        properties.validateAndClamp();
        assertEquals(1500L * 1_000_000L, properties.perKnowledgeNanos());
        assertEquals(4000L * 1_000_000L, properties.totalNanos());
    }
}