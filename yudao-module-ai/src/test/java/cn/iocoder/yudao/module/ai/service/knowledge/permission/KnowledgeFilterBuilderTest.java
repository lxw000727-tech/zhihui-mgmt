package cn.iocoder.yudao.module.ai.service.knowledge.permission;

import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDO;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class KnowledgeFilterBuilderTest {

    private final KnowledgeFilterBuilder builder = new KnowledgeFilterBuilder();

    private AiKnowledgeDO kb(String mode, long perm, long indexed) {
        return new AiKnowledgeDO().setId(10L).setDeptScopeMode(mode)
                .setPermVersion(perm).setIndexedPermVersion(indexed);
    }

    @Test
    void allMode_noDeptAllowed() {
        KnowledgeFilter f = builder.build(kb("ALL", 1, 1), 1L, null, Collections.emptySet());
        assertTrue(f.isDeptAll());
        assertTrue(f.getDeptIds().isEmpty());
        assertEquals(1L, f.getPermissionVersion());
    }

    @Test
    void customMode_deptIntersect() {
        KnowledgeFilter f = builder.build(kb("CUSTOM", 2, 2), 1L, 20004L, Set.of(20004L, 20005L));
        assertFalse(f.isDeptAll());
        assertTrue(f.getDeptIds().contains(20004L));
    }

    @Test
    void customMode_emptyScopeIsDataInconsistency() {
        // mode=CUSTOM 但 ai_knowledge_dept 无行：两张表自相矛盾，属不变量而非否定/配置
        KnowledgeFilterInvariantException ex = assertThrows(KnowledgeFilterInvariantException.class,
                () -> builder.build(kb("CUSTOM", 1, 1), 1L, 20004L, Collections.emptySet()));
        assertEquals(KnowledgeInvariantCode.DATA_INCONSISTENT, ex.getInvariantCode());
    }

    @Test
    void customMode_noDeptUserDenied() {
        KnowledgeFilterDeniedException ex = assertThrows(KnowledgeFilterDeniedException.class,
                () -> builder.build(kb("CUSTOM", 1, 1), 1L, null, Set.of(20004L)));
        assertEquals(KnowledgeFilterDeniedException.NO_DEPT, ex.getReasonCode());
    }

    @Test
    void customMode_deptNotInScopeDenied() {
        KnowledgeFilterDeniedException ex = assertThrows(KnowledgeFilterDeniedException.class,
                () -> builder.build(kb("CUSTOM", 1, 1), 1L, 20005L, Set.of(20004L)));
        assertEquals(KnowledgeFilterDeniedException.DEPT_NOT_IN_SCOPE, ex.getReasonCode());
    }

    @Test
    void versionMismatchSkipWholeKnowledge() {
        assertThrows(KnowledgeFilterVersionException.class,
                () -> builder.build(kb("ALL", 2, 1), 1L, 20004L, Collections.emptySet()));
    }

    @Test
    void nullModeConfigError() {
        assertThrows(KnowledgeFilterConfigException.class,
                () -> builder.build(new AiKnowledgeDO().setId(1L), 1L, null, Collections.emptySet()));
    }

    @Test
    void translatorsProduceStructuredConditions() {
        KnowledgeFilter all = builder.build(kb("ALL", 1, 1), 1L, null, Collections.emptySet());
        assertEquals("{\"bool\":{\"filter\":[{\"term\":{\"tenant_id\":1}},{\"term\":{\"knowledge_id\":10}},"
                        + "{\"term\":{\"permission_version\":1}},{\"term\":{\"dept_all\":true}}]}}",
                EsFilterTranslator.toJson(all));
        assertEquals("tenant == 1 and knowledge == 10 and perm == 1", MilvusFilterTranslator.toExpr(all));

        KnowledgeFilter custom = builder.build(kb("CUSTOM", 1, 1), 1L, 20004L, Set.of(20004L, 20005L));
        assertTrue(EsFilterTranslator.toJson(custom).contains("\"terms\":{\"dept_ids\":[20004,20005]}"));
        assertTrue(MilvusFilterTranslator.toExpr(custom).contains("ARRAY_CONTAINS(dept_ids, 20004)"));
    }

    @Test
    void crossTenantIsServiceLevel_butBuilderRequiresTenant() {
        assertThrows(KnowledgeFilterConfigException.class,
                () -> builder.build(kb("ALL", 1, 1), null, null, Collections.emptySet()));
    }
}