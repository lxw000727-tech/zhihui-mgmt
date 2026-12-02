package cn.iocoder.yudao.module.ai.tool.function;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** AI-3：工单状态名六值与 MES 定版对齐 */
class ToolStatusUtilsTest {

    @Test
    @DisplayName("工单状态 0-3 四值映射（与 MesProWorkOrderStatusEnum 一致）")
    void testWorkOrderStatusSixValues() {
        assertEquals("草稿", ToolStatusUtils.workOrderStatusName(0));
        assertEquals("已确认", ToolStatusUtils.workOrderStatusName(1));
        assertEquals("已完成", ToolStatusUtils.workOrderStatusName(2));
        assertEquals("已取消", ToolStatusUtils.workOrderStatusName(3));
    }

    @Test
    @DisplayName("未知工单状态返回「未知状态（N）」")
    void testWorkOrderStatusUnknown() {
        assertEquals("未知状态（9）", ToolStatusUtils.workOrderStatusName(9));
        assertEquals("未知状态（null）", ToolStatusUtils.workOrderStatusName(null));
    }
}