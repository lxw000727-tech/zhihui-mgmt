package cn.iocoder.yudao.module.ai.tool.function;

import cn.iocoder.yudao.module.ai.util.AiUtils;
import org.springframework.ai.chat.model.ToolContext;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.ai.enums.ErrorCodeConstants.TOOL_TENANT_CONTEXT_MISSING;

/**
 * L195：AI 工具租户上下文工具
 *
 * 原生 JdbcTemplate 不走 MyBatis 租户拦截器，必须显式使用该租户 id 过滤；
 * 取不到上下文时直接抛错，禁止静默回退默认租户。
 */
public final class ToolTenantUtils {

    private ToolTenantUtils() {
    }

    public static long requireTenantId(ToolContext toolContext) {
        Object value = toolContext != null && toolContext.getContext() != null
                ? toolContext.getContext().get(AiUtils.TOOL_CONTEXT_TENANT_ID) : null;
        if (!(value instanceof Number number)) {
            throw exception(TOOL_TENANT_CONTEXT_MISSING);
        }
        return number.longValue();
    }
}