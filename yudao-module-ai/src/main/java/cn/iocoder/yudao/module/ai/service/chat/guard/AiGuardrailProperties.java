package cn.iocoder.yudao.module.ai.service.chat.guard;

import lombok.Getter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * AI 工具调用四项护栏配置。
 *
 * 配置项（application.yaml / 启动参数均可覆盖，启动时读取，不支持热更新）：
 * - yudao.ai.guardrails.max-tool-rounds：单次问答工具调用上限，默认 5
 * - yudao.ai.guardrails.max-tool-rows：单个工具返回行数上限，默认 50
 * - yudao.ai.guardrails.max-tool-chars：单个工具返回字符数上限，默认 12000
 * - yudao.ai.guardrails.daily-quota：每用户每自然日问答次数上限，默认 200
 */
@Component
@Getter
public class AiGuardrailProperties {

    @Value("${yudao.ai.guardrails.max-tool-rounds:5}")
    private int maxToolRounds;

    @Value("${yudao.ai.guardrails.max-tool-rows:50}")
    private int maxToolRows;

    @Value("${yudao.ai.guardrails.max-tool-chars:12000}")
    private int maxToolChars;

    @Value("${yudao.ai.guardrails.daily-quota:200}")
    private int dailyQuota;
}