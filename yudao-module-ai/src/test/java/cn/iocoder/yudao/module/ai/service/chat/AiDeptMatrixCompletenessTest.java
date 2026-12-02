package cn.iocoder.yudao.module.ai.service.chat;

import cn.iocoder.yudao.framework.test.core.ut.BaseMockitoUnitTest;
import cn.iocoder.yudao.module.system.api.dept.DeptApi;
import cn.iocoder.yudao.module.system.api.dept.dto.DeptRespDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

/**
 * AI 小修批：租户 1 真实部门树 × dept_id 矩阵完整性测试
 *
 * 部门树取自 2026-12-02 租户 1 的 system_dept 实测数据（25 个节点）。
 */
class AiDeptMatrixCompletenessTest extends BaseMockitoUnitTest {

    private static final Set<String> ALL = Set.of("STOCK", "WORK_ORDER", "QC", "PURCHASE", "SALE", "EQUIPMENT");
    private static final Set<String> NONE = Set.of();

    /** id,parentId（与租户 1 实测部门树完全一致） */
    private static final long[][] TREE = {
            {20001, 0}, {20002, 20001}, {20003, 20001}, {20006, 20001}, {20007, 20001},
            {20008, 20001}, {20009, 20001}, {20013, 20001}, {20017, 20001}, {20022, 20001},
            {20023, 20001}, {20024, 20001}, {20025, 20001}, {20004, 20003}, {20005, 20003},
            {20010, 20009}, {20011, 20009}, {20012, 20009}, {20014, 20013}, {20015, 20013},
            {20016, 20013}, {20018, 20017}, {20019, 20017}, {20020, 20017}, {20021, 20017}
    };

    private static final Map<Long, String> NAME = new LinkedHashMap<>() {{
        put(20001L, "平湖拓普特种织物有限公司");
        put(20002L, "总经理室");
        put(20003L, "销售部");
        put(20004L, "大客户组");
        put(20005L, "内勤组");
        put(20006L, "技术部");
        put(20007L, "计划部");
        put(20008L, "采购部");
        put(20009L, "生产部");
        put(20010L, "一车间");
        put(20011L, "二车间");
        put(20012L, "设备维修组");
        put(20013L, "质量部");
        put(20014L, "来料检验组");
        put(20015L, "过程检验组");
        put(20016L, "成品检验组");
        put(20017L, "仓储物流部");
        put(20018L, "原料仓");
        put(20019L, "半成品仓");
        put(20020L, "成品仓");
        put(20021L, "发运组");
        put(20022L, "财务部");
        put(20023L, "人力资源部");
        put(20024L, "信息部");
        put(20025L, "安环部");
    }};

    private static final Map<Long, Set<String>> EXPECTED = new LinkedHashMap<>() {{
        put(20001L, NONE); // 根节点
        put(20002L, ALL); // 总经理室
        put(20003L, Set.of("SALE")); // 销售部
        put(20004L, Set.of("SALE")); // 大客户组
        put(20005L, Set.of("SALE")); // 内勤组
        put(20008L, Set.of("PURCHASE")); // 采购部
        put(20017L, Set.of("STOCK")); // 仓储物流部
        put(20018L, Set.of("STOCK")); // 原料仓
        put(20019L, Set.of("STOCK")); // 半成品仓
        put(20020L, Set.of("STOCK")); // 成品仓
        put(20021L, Set.of("STOCK")); // 发运组
        put(20009L, Set.of("WORK_ORDER")); // 生产部
        put(20010L, Set.of("WORK_ORDER")); // 一车间
        put(20011L, Set.of("WORK_ORDER")); // 二车间
        put(20012L, Set.of("EQUIPMENT")); // 设备维修组
        put(20013L, Set.of("QC")); // 质量部
        put(20014L, Set.of("QC")); // 来料检验组
        put(20015L, Set.of("QC")); // 过程检验组
        put(20016L, Set.of("QC")); // 成品检验组
        put(20007L, Set.of("WORK_ORDER")); // 计划部
        put(20006L, Set.of("WORK_ORDER")); // 技术部
        put(20022L, NONE); // 财务部
        put(20023L, NONE); // 人力资源部
        put(20024L, NONE); // 信息部
        put(20025L, NONE); // 安环部
    }};

    @InjectMocks
    private AiBizDataQueryService service;

    @Mock
    private DeptApi deptApi;

    @BeforeEach
    void setUp() {
        lenient().when(deptApi.getDept(anyLong())).thenAnswer(invocation -> {
            Long id = invocation.getArgument(0);
            String name = NAME.get(id);
            if (name == null) {
                return null;
            }
            DeptRespDTO dto = new DeptRespDTO();
            dto.setId(id);
            dto.setName(name);
            for (long[] row : TREE) {
                if (row[0] == id) {
                    dto.setParentId(row[1]);
                    break;
                }
            }
            return dto;
        });
    }

    @Test
    @DisplayName("真实部门树 25 个节点全部按 dept_id 命中且域集合符合定版")
    void testAllRealDeptsMapped() {
        assertEquals(NAME.keySet(), AiBizDataQueryService.mappedDeptIds());
        for (Map.Entry<Long, String> entry : NAME.entrySet()) {
            Set<String> actual = service.resolveDeptDomains(entry.getKey(), entry.getValue());
            assertEquals(EXPECTED.get(entry.getKey()), actual, "部门: " + entry.getKey() + "/" + entry.getValue());
        }
    }

    @Test
    @DisplayName("矩阵每个 dept_id 都能在部门树解析到真实部门")
    void testMatrixIdsResolveToRealDept() {
        for (Long id : AiBizDataQueryService.mappedDeptIds()) {
            assertTrue(NAME.containsKey(id), "矩阵 id 不在真实部门树: " + id);
            assertNotNull(deptApi.getDept(id), "矩阵 id 无法解析: " + id);
        }
    }

    @Test
    @DisplayName("NONE 部门显式配置且解析为空集")
    void testNoneDeptsExplicit() {
        Set<Long> noneDepts = Set.of(20001L, 20022L, 20023L, 20024L, 20025L);
        assertTrue(AiBizDataQueryService.mappedDeptIds().containsAll(noneDepts));
        for (Long id : noneDepts) {
            assertTrue(service.resolveDeptDomains(id, NAME.get(id)).isEmpty(), String.valueOf(id));
        }
    }

    @Test
    @DisplayName("未直接命中的子部门沿 parent_id 链继承第一个命中祖先的域，深度上限 10")
    void testAncestorInheritance() {
        mockSyntheticDept(99991L, 20003L, "销售一组");
        mockSyntheticDept(99992L, 20017L, "成品仓B区");
        mockSyntheticDept(99993L, 20010L, "一车间夜班");
        assertEquals(Set.of("SALE"), service.resolveDeptDomains(99991L, "销售一组"));
        assertEquals(Set.of("STOCK"), service.resolveDeptDomains(99992L, "成品仓B区"));
        assertEquals(Set.of("WORK_ORDER"), service.resolveDeptDomains(99993L, "一车间夜班"));
    }

    @Test
    @DisplayName("全链未命中：DENY 空集")
    void testUnmappedDeptDenied() {
        mockSyntheticDept(99999L, 0L, "临时未映射部门");
        assertTrue(service.resolveDeptDomains(99999L, "临时未映射部门").isEmpty());
    }

    private void mockSyntheticDept(Long id, Long parentId, String name) {
        DeptRespDTO dto = new DeptRespDTO();
        dto.setId(id);
        dto.setParentId(parentId);
        dto.setName(name);
        when(deptApi.getDept(id)).thenReturn(dto);
    }
}