package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

import cn.iocoder.yudao.module.ai.framework.retrieval.RetrievalBudgetProperties;
import cn.iocoder.yudao.module.ai.framework.retrieval.RetrievalEngineProperties;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 第 1 部分 · ES 引擎替身（真实 HTTP 契约）：用本地 HttpServer 模拟 5xx/401/429/504/400、
 * 慢响应（触发内层读超时）、非法 JSON、缺 hits 节点、断连。
 *
 * <p>走真实 {@link ElasticsearchIndexService} + 真实 RestClient，因此验证的是“真实客户端行为下的分类”，
 * 不是 mock 出来的假象。
 */
class ElasticsearchFaultInjectionTest {

    private HttpServer server;
    private ElasticsearchIndexService service;
    private final AtomicReference<Responder> responder = new AtomicReference<>();
    private final AtomicInteger searchCalls = new AtomicInteger();

    /** 响应脚本：状态码 + body + 延迟 + 是否断连 */
    record Script(int status, String body, long delayMs, boolean disconnect) {
    }

    interface Responder {
        Script respond(HttpExchange exchange) throws IOException;
    }

    @BeforeEach
    void setUp() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            if ("HEAD".equalsIgnoreCase(exchange.getRequestMethod())) {
                // 别名为 404（本用例走旧索引路径），索引存在为 200
                exchange.sendResponseHeaders(path.contains("/_alias/") ? 404 : 200, -1);
                exchange.close();
                return;
            }
            if (path.endsWith("/tuopu_knowledge_segment")) {
                exchange.sendResponseHeaders(200, -1);
                exchange.close();
                return;
            }
            searchCalls.incrementAndGet();
            Script script = responder.get() == null
                    ? new Script(200, "{\"hits\":{\"hits\":[]}}", 0, false) : responder.get().respond(exchange);
            if (script.disconnect()) {
                exchange.close(); // 不写任何响应，客户端表现为断连/空响应
                return;
            }
            if (script.delayMs() > 0) {
                try {
                    Thread.sleep(script.delayMs());
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }
            byte[] body = script.body() == null ? new byte[0] : script.body().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(script.status(), body.length == 0 ? -1 : body.length);
            if (body.length > 0) {
                exchange.getResponseBody().write(body);
            }
            exchange.close();
        });
        server.start();

        RetrievalEngineProperties engine = new RetrievalEngineProperties();
        engine.setEsUrl("http://127.0.0.1:" + server.getAddress().getPort());
        engine.setEsIndex("tuopu_knowledge_segment");

        RetrievalBudgetProperties budget = new RetrievalBudgetProperties();
        budget.setInnerConnectTimeoutMs(300);
        budget.setInnerReadTimeoutMs(300); // 内层读超时：慢响应用例靠它触发
        budget.setPerKnowledgeMs(2000);
        budget.setTotalMs(4000);
        budget.validateAndClamp();

        service = new ElasticsearchIndexService();
        ReflectionTestUtils.setField(service, "properties", engine);
        ReflectionTestUtils.setField(service, "budgetProperties", budget);
        service.init();
        assertTrue(service.isAvailable(), "ES 客户端应就绪（HEAD 索引返回 200）");
    }

    @AfterEach
    void tearDown() {
        service.close();
        server.stop(0);
    }

    private void script(int status, String body) {
        responder.set(exchange -> new Script(status, body, 0, false));
    }

    private static cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeFilter filter() {
        return new cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeFilter(
                1L, 3L, java.util.Collections.emptySet(), true, 1L);
    }

    private RetrievalInfraCode searchAndClassify() {
        try {
            service.search("q", filter(), 5);
            return null;
        } catch (Exception ex) {
            Classification classification = RetrievalExceptionClassifier.classifyDetailed(ex);
            assertNotNull(classification, "ES 故障必须可分类，不得返回 null：" + ex);
            return classification.code();
        }
    }

    // ========== 例12：5xx / 401 / 429 / 504 / 400 / 非法 JSON / 缺 hits / 断连 ==========

    @Test
    @DisplayName("例12a：500/502/503 → INFRA_UNAVAILABLE（SERVER_ERROR）")
    void serverErrors() {
        for (int status : List.of(500, 502, 503)) {
            script(status, "{\"error\":\"boom\"}");
            try {
                service.search("q", filter(), 5);
                fail("应抛出异常，状态 " + status);
            } catch (Exception ex) {
                Classification classification = RetrievalExceptionClassifier.classifyDetailed(ex);
                assertNotNull(classification, "未分类：" + ex);
                assertEquals(RetrievalInfraCode.INFRA_UNAVAILABLE, classification.code(), "状态 " + status);
                assertEquals(InfraCause.SERVER_ERROR, classification.cause());
            }
        }
    }

    @Test
    @DisplayName("例12b：401 → ENGINE_AUTH_FAILED（下游鉴权，属 infra，不可重试）")
    void unauthorizedIsDownstreamAuthFailure() {
        script(401, "{\"error\":\"unauthorized\"}");
        try {
            service.search("q", filter(), 5);
            fail("应抛出异常");
        } catch (Exception ex) {
            Classification classification = RetrievalExceptionClassifier.classifyDetailed(ex);
            assertNotNull(classification);
            assertEquals(RetrievalInfraCode.ENGINE_AUTH_FAILED, classification.code());
            assertEquals(InfraCause.AUTH_FAILED, classification.cause());
            assertFalse(classification.retryable(), "下游鉴权失败不可重试");
        }
    }

    @Test
    @DisplayName("例12c：429 → ENGINE_RATE_LIMITED（可重试）")
    void rateLimited() {
        script(429, "{\"error\":\"too many requests\"}");
        try {
            service.search("q", filter(), 5);
            fail("应抛出异常");
        } catch (Exception ex) {
            Classification classification = RetrievalExceptionClassifier.classifyDetailed(ex);
            assertNotNull(classification);
            assertEquals(RetrievalInfraCode.ENGINE_RATE_LIMITED, classification.code());
            assertTrue(classification.retryable());
        }
    }

    @Test
    @DisplayName("例12d：504 → RETRIEVAL_TIMEOUT（网关超时归超时，不归不可用）")
    void gatewayTimeout() {
        script(504, "{\"error\":\"gateway timeout\"}");
        try {
            service.search("q", filter(), 5);
            fail("应抛出异常");
        } catch (Exception ex) {
            Classification classification = RetrievalExceptionClassifier.classifyDetailed(ex);
            assertNotNull(classification);
            assertEquals(RetrievalInfraCode.RETRIEVAL_TIMEOUT, classification.code());
            assertEquals(InfraCause.TIMEOUT, classification.cause());
        }
    }

    @Test
    @DisplayName("例12e：400 → ENGINE_BAD_RESPONSE（请求/格式类，不可重试）")
    void badRequest() {
        script(400, "{\"error\":\"bad query\"}");
        try {
            service.search("q", filter(), 5);
            fail("应抛出异常");
        } catch (Exception ex) {
            Classification classification = RetrievalExceptionClassifier.classifyDetailed(ex);
            assertNotNull(classification);
            assertEquals(RetrievalInfraCode.ENGINE_BAD_RESPONSE, classification.code());
            assertFalse(classification.retryable());
        }
    }

    @Test
    @DisplayName("例12f：200 但 JSON 非法 → ENGINE_BAD_RESPONSE")
    void malformedJson() {
        script(200, "not-a-json");
        try {
            service.search("q", filter(), 5);
            fail("应抛出异常");
        } catch (Exception ex) {
            Classification classification = RetrievalExceptionClassifier.classifyDetailed(ex);
            assertNotNull(classification, "解析失败必须可分类：" + ex);
            assertEquals(RetrievalInfraCode.ENGINE_BAD_RESPONSE, classification.code());
        }
    }

    @Test
    @DisplayName("例12g：200 但缺 hits.hits 节点 → ENGINE_EMPTY_RESPONSE（与“空数组”区分）")
    void missingHitsNode() {
        script(200, "{\"took\":1}");
        RetrievalEngineException ex = assertThrows(RetrievalEngineException.class,
                () -> service.search("q", filter(), 5));
        assertEquals(RetrievalInfraCode.ENGINE_EMPTY_RESPONSE, ex.getInfraCode());
    }

    @Test
    @DisplayName("例12h：200 + hits.hits=[] → 正常空结果（不是 error，不置 incomplete）")
    void emptyHitsIsNormalEmpty() throws Exception {
        script(200, "{\"hits\":{\"hits\":[]}}");
        assertTrue(service.search("q", filter(), 5).isEmpty());
    }

    @Test
    @DisplayName("例12i：断连/无响应 → IO 类 infra（不转空）")
    void disconnect() {
        responder.set(exchange -> new Script(200, null, 0, true));
        try {
            service.search("q", filter(), 5);
            fail("断连必须抛异常，不得返回空列表");
        } catch (Exception ex) {
            Classification classification = RetrievalExceptionClassifier.classifyDetailed(ex);
            assertNotNull(classification, "断连必须可分类：" + ex);
            assertEquals(RetrievalInfraCode.INFRA_UNAVAILABLE, classification.code());
        }
    }

    // ========== 例6：慢响应触发内层读超时 ==========

    @Test
    @DisplayName("例6：引擎延迟 > 内层读超时 → RETRIEVAL_TIMEOUT（内层先于外层生效）")
    void slowResponseHitsInnerReadTimeout() {
        responder.set(exchange -> new Script(200, "{\"hits\":{\"hits\":[]}}", 1500, false));

        long start = System.nanoTime();
        try {
            service.search("q", filter(), 5);
            fail("慢响应必须超时");
        } catch (Exception ex) {
            long elapsedMs = (System.nanoTime() - start) / 1_000_000L;
            Classification classification = RetrievalExceptionClassifier.classifyDetailed(ex);
            assertNotNull(classification, "超时必须可分类：" + ex);
            assertEquals(RetrievalInfraCode.RETRIEVAL_TIMEOUT, classification.code());
            assertTrue(elapsedMs < 1200, "应被内层读超时（300ms）截断，实际 " + elapsedMs + "ms");
        }
    }
}