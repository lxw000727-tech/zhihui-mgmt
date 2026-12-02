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
 * L169：租户 1 真实部门树 × 业务域矩阵完整性测试
 *
 * 部门树取自 2026-12-02 租户 1 的 system_dept 实测数据（25 个节点）。
 */
class AiDeptMatrixCompletenessTest extends BaseMockitoUnitTest {

    private static final Set<String> ALL = Set.of("STOCK", "WORK_ORDER", "QC", "PURCHASE", "SALE", "EQUIPMENT");
    private static final Set<String> NONE = Set.of();

    /** id,parentId,name（与租户 1 实测部门树完全一致） */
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

    private static final Map<String, Set<String>> EXPECTED = new LinkedHashMap<>() {{
        put("平湖拓普特种织物有限公司", NONE);
        put("总经理室", ALL);
        put("销售部", Set.of("SALE"));
        put("大客户组", Set.of("SALE"));
        put("内勤组", Set.of("SALE"));
        put("采购部", Set.of("PURCHASE"));
        put("仓储物流部", Set.of("STOCK"));
        put("原料仓", Set.of("STOCK"));
        put("半成品仓", Set.of("STOCK"));
        put("成品仓", Set.of("STOCK"));
        put("发运组", Set.of("STOCK"));
        put("生产部", Set.of("WORK_ORDER"));
        put("一车间", Set.of("WORK_ORDER"));
        put("二车间", Set.of("WORK_ORDER"));
        put("设备维修组", Set.of("EQUIPMENT"));
        put("质量部", Set.of("QC"));
        put("来料检验组", Set.of("QC"));
        put("过程检验组", Set.of("QC"));
        put("成品检验组", Set.of("QC"));
        put("计划部", Set.of("WORK_ORDER"));
        put("技术部", Set.of("WORK_ORDER"));
        put("财务部", NONE);
        put("人力资源部", NONE);
        put("信息部", NONE);
        put("安环部", NONE);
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
    @DisplayName("真实部门树 25 个节点全部显式列名且域集合符合定版")
    void testAllRealDeptsMapped() {
        assertEquals(NAME.size(), AiBizDataQueryService.mappedDeptNames().size());
        assertEquals(new java.util.LinkedHashSet<>(NAME.values()),
                new java.util.LinkedHashSet<>(AiBizDataQueryService.mappedDeptNames()));

        for (Map.Entry<Long, String> entry : NAME.entrySet()) {
            Set<String> actual = service.resolveDeptDomains(entry.getKey(), entry.getValue());
            assertEquals(EXPECTED.get(entry.getValue()), actual, "部门: " + entry.getValue());
        }
    }

    @Test
    @DisplayName("NONE 部门显式列名且解析为空集")
    void testNoneDeptsExplicit() {
        Set<String> noneDepts = Set.of("平湖拓普特种织物有限公司", "财务部", "人力资源部", "信息部", "安环部");
        assertTrue(AiBizDataQueryService.mappedDeptNames().containsAll(noneDepts));
        for (String name : noneDepts) {
            Long id = NAME.entrySet().stream().filter(e -> e.getValue().equals(name))
                    .findFirst().orElseThrow().getKey();
            assertTrue(service.resolveDeptDomains(id, name).isEmpty(), name);
        }
    }

    @Test
    @DisplayName("未直接命中的子部门沿 parent 链继承第一个命中祖先的域")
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