package cn.iocoder.yudao.module.ai.tool.function;

/**
 * 小普智询业务工具的状态名 / LIKE 参数工具（L159）
 *
 * 说明：AI 模块依赖 system/infra，不依赖 erp/mes 模块（业务工具使用裸 JdbcTemplate 查询），
 * 因此无法直接 import ErpAuditStatus / MesProWorkOrderStatusEnum / MesQcStatusEnum。
 * 这里集中维护与枚举原文一致的状态名（单点，不散落到各工具）；未知值返回原码并标 UNKNOWN。
 */
public final class ToolStatusUtils {

    private ToolStatusUtils() {
    }

    static String erpAuditStatusName(Object status) {
        Integer value = toInteger(status);
        if (value == null) {
            return "UNKNOWN";
        }
        return switch (value) {
            case 10 -> "未审核"; // ErpAuditStatus.PROCESS
            case 20 -> "已审核"; // ErpAuditStatus.APPROVE
            default -> value + "(UNKNOWN)";
        };
    }

    public static String workOrderStatusName(Object status) {
        Integer value = toInteger(status);
        if (value == null) {
            return "未知状态（" + status + "）";
        }
        // 与 MES 定版 MesOrderStatusConstants 六值对齐：0草稿/1已确认/2审批中/3已审批/4已完成/5已取消
        return switch (value) {
            case 0 -> "草稿";
            case 1 -> "已确认";
            case 2 -> "审批中";
            case 3 -> "已审批";
            case 4 -> "已完成";
            case 5 -> "已取消";
            default -> "未知状态（" + value + "）";
        };
    }

    static String qcStatusName(Object status) {
        Integer value = toInteger(status);
        if (value == null) {
            return "UNKNOWN";
        }
        return switch (value) {
            case 0 -> "草稿"; // MesQcStatusEnum.DRAFT
            case 4 -> "已完成"; // MesQcStatusEnum.FINISHED
            default -> value + "(UNKNOWN)";
        };
    }

    /**
     * LIKE %keyword% 参数：转义 %、_、\，再包通配符；由调用方用占位符传参
     */
    static String likeContains(String value) {
        if (value == null) {
            return null;
        }
        return "%" + value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
    }

    private static Integer toInteger(Object status) {
        return status instanceof Number number ? number.intValue() : null;
    }
}