package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeDenyCode;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeInvariantCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 矩阵验收：矩阵文档由码表生成且字段齐全；命名空间不互用、码值不重复、已定码不漂移。
 */
class RetrievalErrorMatrixTest {

    @Test
    @DisplayName("矩阵字段齐全：每行 8 列（稳定码/触发条件/HTTP/retryable/消息键/审计/日志级别/副作用预算）")
    void matrixRowsCarryAllColumns() {
        String md = RetrievalErrorMatrix.render();
        List<String> rows = md.lines()
                .filter(line -> line.startsWith("| `"))
                .toList();
        assertEquals(RetrievalErrorMatrix.expectedRowCount(), rows.size(), "矩阵行数应等于三张码表行数之和");
        for (String row : rows) {
            assertEquals(10, row.split("\\|", -1).length,
                    "每行必须恰好 8 个字段（首尾竖线各产生一个空段，共 10 段）：" + row);
            assertFalse(row.contains("|  |"), "存在空字段：" + row);
        }
    }

    @Test
    @DisplayName("三张码表各自非空；命名空间内码值唯一，跨命名空间不重复")
    void namespacesAreDisjointAndUnique() {
        assertTrue(KnowledgeDenyCode.values().length >= 8);
        assertTrue(RetrievalInfraCode.values().length >= 7);
        assertTrue(KnowledgeInvariantCode.values().length >= 2);

        List<String> all = RetrievalErrorMatrix.allCodes();
        Set<String> unique = new HashSet<>(all);
        assertEquals(all.size(), unique.size(), "稳定码重复：" + all);

        Set<String> deny = new HashSet<>();
        for (KnowledgeDenyCode code : KnowledgeDenyCode.values()) {
            deny.add(code.code());
        }
        for (RetrievalInfraCode code : RetrievalInfraCode.values()) {
            assertFalse(deny.contains(String.valueOf(code.getErrorCode().getCode())),
                    "infra 码不得复用否定码值");
        }
    }

    @Test
    @DisplayName("已定码值锁定：不得改名、不得改号")
    void pinnedCodesAreStable() {
        // 否定码：续批十一起对外日志使用的码值（异常类常量必须与码表一致）
        assertEquals(KnowledgeDenyCode.KB_NOT_FOUND.code(),
                cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeFilterDeniedException.NOT_FOUND);
        assertEquals("KB_NOT_FOUND", KnowledgeDenyCode.KB_NOT_FOUND.code());
        assertEquals("TENANT_MISMATCH", KnowledgeDenyCode.TENANT_MISMATCH.code());
        assertEquals("ROLE_UNBOUND", KnowledgeDenyCode.ROLE_UNBOUND.code());
        assertEquals("NO_DEPT", KnowledgeDenyCode.NO_DEPT.code());
        assertEquals("DEPT_NOT_IN_SCOPE", KnowledgeDenyCode.DEPT_NOT_IN_SCOPE.code());
        assertEquals("PERM_VERSION_MISMATCH", KnowledgeDenyCode.PERM_VERSION_MISMATCH.code());
        assertEquals("NO_LOGIN_CONTEXT", KnowledgeDenyCode.NO_LOGIN_CONTEXT.code());
        assertEquals("NO_TENANT_CONTEXT", KnowledgeDenyCode.NO_TENANT_CONTEXT.code());
        // infra 码：续批十一已发布的 1_040_004_004 不得改号
        assertEquals(1_040_004_004, RetrievalInfraCode.INFRA_UNAVAILABLE.getErrorCode().getCode());
        assertEquals(1_040_004_005, RetrievalInfraCode.RETRIEVAL_TIMEOUT.getErrorCode().getCode());
        assertEquals(1_040_004_006, RetrievalInfraCode.ENGINE_RATE_LIMITED.getErrorCode().getCode());
        assertEquals(1_040_004_007, RetrievalInfraCode.ENGINE_AUTH_FAILED.getErrorCode().getCode());
        assertEquals(1_040_004_008, RetrievalInfraCode.ENGINE_EMPTY_RESPONSE.getErrorCode().getCode());
        assertEquals(1_040_004_009, RetrievalInfraCode.ENGINE_BAD_RESPONSE.getErrorCode().getCode());
        assertEquals(1_040_004_010, RetrievalInfraCode.RETRIEVAL_OVERLOADED.getErrorCode().getCode());
        // 不变量码：数值锁定
        assertEquals(1_040_004_011,
                cn.iocoder.yudao.module.ai.enums.ErrorCodeConstants.KB_DATA_INCONSISTENT.getCode());
        assertEquals(1_040_004_012,
                cn.iocoder.yudao.module.ai.enums.ErrorCodeConstants.KB_CONFIG_INVALID.getCode());
        assertEquals("DATA_INCONSISTENT", KnowledgeInvariantCode.DATA_INCONSISTENT.code());
        assertEquals("CONFIG_INVALID", KnowledgeInvariantCode.CONFIG_INVALID.code());
    }

    @Test
    @DisplayName("infra 家族统一 HTTP 503；否定/不变量不改 HTTP 200 语义")
    void httpStatusesAreFixed() {
        assertEquals(503, RetrievalInfraCode.HTTP_STATUS);
        // 码表必须直接引用 ErrorCodeConstants 常量（同一对象），防“同名不同号”
        assertSame(cn.iocoder.yudao.module.ai.enums.ErrorCodeConstants.KB_ENGINE_AUTH_FAILED,
                RetrievalInfraCode.ENGINE_AUTH_FAILED.getErrorCode());
        assertFalse(RetrievalInfraCode.ENGINE_AUTH_FAILED.isRetryable(), "下游鉴权失败不可重试");
        assertTrue(RetrievalInfraCode.RETRIEVAL_TIMEOUT.isRetryable());
        assertTrue(RetrievalInfraCode.ENGINE_RATE_LIMITED.isRetryable());
        assertTrue(RetrievalInfraCode.RETRIEVAL_OVERLOADED.isRetryable());
        assertTrue(RetrievalInfraCode.INFRA_UNAVAILABLE.isRetryable());
    }

    @Test
    @DisplayName("矩阵写入 out/overnight-work/kb-error-mapping-matrix.md，内容与渲染一致")
    void matrixWrittenToDisk() throws Exception {
        RetrievalErrorMatrix.writeTo(RetrievalErrorMatrix.OUTPUT);
        Path path = RetrievalErrorMatrix.OUTPUT;
        assertTrue(Files.exists(path), "矩阵文件未生成：" + path.toAbsolutePath());
        String onDisk = Files.readString(path);
        assertEquals(RetrievalErrorMatrix.render(), onDisk);
        assertTrue(onDisk.contains("三态模型（钉死）"));
        assertTrue(onDisk.contains("短路顺序"));
        assertTrue(onDisk.contains("已知边界"));
    }
}