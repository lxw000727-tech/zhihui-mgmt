package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeDenyCode;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeInvariantCode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 知识库检索错误映射矩阵生成器：唯一事实来源是三个码表枚举，禁止手写文档导致漂移。
 *
 * 输出：out/overnight-work/kb-error-mapping-matrix.md（由测试生成并断言字段齐全）
 */
public final class RetrievalErrorMatrix {

    public static final Path OUTPUT = Path.of("..", "out", "overnight-work", "kb-error-mapping-matrix.md");

    /** 否定码 HTTP 语义：正常检索路径不返回错误体，对外表现为空数组 */
    private static final int DENY_HTTP = 200;
    /** 否定码外溢（正常路径不应出现）：统一 403，不区分 reason */
    private static final int DENY_ESCAPED_HTTP = 403;

    private RetrievalErrorMatrix() {
    }

    public static String render() {
        StringBuilder md = new StringBuilder();
        md.append("# 知识库检索错误映射矩阵\n\n");
        md.append("> 本文件由 `RetrievalErrorMatrix.render()` 生成，禁止手改；改码表即改矩阵。\n\n");
        md.append("## 三态模型（钉死）\n\n");
        md.append("| 状态 | 含义 | 对外表现 | incomplete |\n|---|---|---|---|\n");
        md.append("| ALLOW | 检索成功（部分路 infra 失败但仍有结果也算 ALLOW） | 200 + 命中列表 | 有 infra 失败时为 true，否则 false |\n");
        md.append("| DENY | 业务否定：权限/版本排除、正常无命中 | 200 + 空数组（reason 只进日志） | false |\n");
        md.append("| ERROR | infra 故障（全候选失败，或部分失败且无结果）或不变量被破坏 | 503 或 500 + 稳定业务码 | 不返回结果 |\n\n");
        md.append("基础设施错误不得降级成业务拒绝；未知异常走框架稳定 INTERNAL（HTTP 500），不落任何否定码。\n\n");

        md.append("## 短路顺序\n\n");
        md.append("读路径：无登录上下文 → 无租户上下文 → KB 存在性（查询自带 tenant_id）→ 角色绑定 → 部门范围"
                + "（版本未索引完成 / 无部门 / 部门不在范围）。\n\n");
        md.append("写路径：无租户上下文（零查库）→ 入口租户错配（零查库）→ 入参/配置 → KB 存在性（查询自带 tenant_id）"
                + "→ 部门合法性 → 值未变即止（零写入）→ 写入；UPDATE 影响行数 ≠ 1 或审计写失败整笔回滚。\n\n");
        md.append("`KB_NOT_FOUND` 短路不查绑定的前提：上下文租户已建立，且存在性查询本身带 `tenant_id` 条件。\n\n");

        md.append("## DENY（否定码命名空间）\n\n");
        md.append("| 稳定码 | 触发条件 | HTTP | retryable | 消息键 | 审计动作 | 日志级别 | 副作用预算 |\n");
        md.append("|---|---|---|---|---|---|---|---|\n");
        for (KnowledgeDenyCode code : KnowledgeDenyCode.values()) {
            md.append(row(code.code(), code.trigger(), String.valueOf(DENY_HTTP), "否",
                    denyMessageKey(code), "不写操作日志；召回计数不增；零写入（reason 仅进日志）",
                    code.logLevel(), code.sideEffectBudget()));
        }
        md.append("\n否定码外溢（正常检索路径不会出现，兜底映射）：HTTP ").append(DENY_ESCAPED_HTTP)
                .append(" + 通用 FORBIDDEN，不回显 reason。\n\n");

        md.append("## ERROR · infra（infra 码命名空间）\n\n");
        md.append("| 稳定码 | 触发条件 | HTTP | retryable | 消息键 | 审计动作 | 日志级别 | 副作用预算 |\n");
        md.append("|---|---|---|---|---|---|---|---|\n");
        for (RetrievalInfraCode code : RetrievalInfraCode.values()) {
            md.append(row(String.valueOf(code.getErrorCode().getCode()), code.getTrigger(),
                    String.valueOf(RetrievalInfraCode.HTTP_STATUS), code.isRetryable() ? "是" : "否",
                    code.messageKey(), RetrievalInfraCode.AUDIT_ACTION, code.getLogLevel(),
                    "零业务写入；召回计数不增；仅框架 api-access-log 记 code≠0"));
        }

        md.append("\n## ERROR · 不变量（不变量码命名空间）\n\n");
        md.append("| 稳定码 | 触发条件 | HTTP | retryable | 消息键 | 审计动作 | 日志级别 | 副作用预算 |\n");
        md.append("|---|---|---|---|---|---|---|---|\n");
        for (KnowledgeInvariantCode code : KnowledgeInvariantCode.values()) {
            md.append(row(code.code(), code.trigger(), "500", "否",
                    invariantMessageKey(code), "不写操作日志；零业务写入（写路径整笔回滚）",
                    code.logLevel(), "读：零写入；写：整笔回滚，审计不落"));
        }

        md.append("\n## 互斥性（分类器验收口径）\n\n");
        md.append("- 超时：`InterruptedIOException` / `HttpTimeoutException` / `TimeoutException` / `QueryTimeoutException` / "
                + "`SQLTimeoutException` ∪ HTTP 408/504 ∪ gRPC `DEADLINE_EXCEEDED` ∪ 预算耗尽\n");
        md.append("- 限流：HTTP 429 ∪ gRPC `RESOURCE_EXHAUSTED` ∪ Milvus `RateLimit(49)`\n");
        md.append("- 下游鉴权失败：HTTP 401/403 ∪ gRPC `UNAUTHENTICATED`/`PERMISSION_DENIED` ∪ Milvus `PermissionDenied(3)`"
                + "（**是 infra**；调用方自身未认证/无权限由 Spring Security 前置处理，不是 infra）\n");
        md.append("- 空响应：HTTP 2xx 但缺结果节点、引擎返回 null、结果节点存在但为空（空数组属正常空，不在此列）\n");
        md.append("- 格式错：JSON 解析失败 ∪ 其它 4xx ∪ 请求类 gRPC 码 ∪ Milvus `Illegal*` 类 ∪ 结果缺合法 segmentId\n");
        md.append("- 不可用：连接/IO/资源失败 ∪ HTTP 5xx（504 归超时）∪ 其它 gRPC 码\n");
        md.append("- 过载：本服务检索线程池拒绝\n");
        md.append("- 分类只按异常类型 / HTTP 状态 / gRPC Code / Milvus 状态枚举，**不读 message 字符串**；"
                + "无法判定返回 null → 上抛走 INTERNAL，不默认落否定码。\n");

        md.append("\n## 已知边界\n\n");
        md.append("- Spring AI `MilvusVectorStore` 在 search 失败时抛 `RuntimeException(\"Search failed!\", cause)`，"
                + "SDK 把服务端错误包成裸 `java.lang.Exception` 且只把状态号放在 `R.status`："
                + "经 `SimpleVectorStore`/`MilvusVectorStore` 的 Milvus 限流与鉴权失败在异常链上**无类型信号**，"
                + "当前只能归 `INFRA_UNAVAILABLE`。任务 4 的原生读路径将直接读 `R.getStatus()` 细分"
                + "（登记 ISSUE-110）。\n");
        md.append("- ISSUE-106 记录的“code 8”是 Milvus 服务端 merr 码（文本），SDK 枚举里 `RateLimit = 49`；"
                + "分类器按枚举判定，不解析文本。\n");
        return md.toString();
    }

    public static void writeTo(Path path) throws IOException {
        Files.createDirectories(path.getParent());
        Files.writeString(path, render(), StandardCharsets.UTF_8);
    }

    private static String denyMessageKey(KnowledgeDenyCode code) {
        return switch (code) {
            case NO_LOGIN_CONTEXT -> "NOT_LOGIN（框架 401）";
            case NO_TENANT_CONTEXT -> "KB_NO_TENANT_CONTEXT（新增常量）";
            case KB_NOT_FOUND, TENANT_MISMATCH, ROLE_UNBOUND, PERM_VERSION_MISMATCH, NO_DEPT, DEPT_NOT_IN_SCOPE ->
                    "空数组（DENY 不外显消息）";
        };
    }

    private static String invariantMessageKey(KnowledgeInvariantCode code) {
        return switch (code) {
            case DATA_INCONSISTENT, CONCURRENT_MODIFICATION -> "ErrorCodeConstants.KB_DATA_INCONSISTENT";
            case CONFIG_INVALID -> "ErrorCodeConstants.KB_CONFIG_INVALID";
        };
    }

    private static String row(String code, String trigger, String http, String retryable, String messageKey,
                              String audit, String logLevel, String budget) {
        return "| `" + code + "` | " + escape(trigger) + " | " + http + " | " + retryable + " | `" + messageKey
                + "` | " + escape(audit) + " | " + logLevel + " | " + escape(budget) + " |\n";
    }

    private static String escape(String text) {
        return text == null ? "" : text.replace("|", "\\|");
    }

    /** 供测试断言：矩阵行数 = 三张码表的行数之和 */
    public static int expectedRowCount() {
        return KnowledgeDenyCode.values().length + RetrievalInfraCode.values().length
                + KnowledgeInvariantCode.values().length;
    }

    /** 全部稳定码（跨命名空间），用于断言不重复 */
    public static List<String> allCodes() {
        List<String> codes = new ArrayList<>();
        for (KnowledgeDenyCode code : KnowledgeDenyCode.values()) {
            codes.add(code.code());
        }
        for (RetrievalInfraCode code : RetrievalInfraCode.values()) {
            codes.add(String.valueOf(code.getErrorCode().getCode()));
        }
        for (KnowledgeInvariantCode code : KnowledgeInvariantCode.values()) {
            codes.add(code.code());
        }
        return codes;
    }
}