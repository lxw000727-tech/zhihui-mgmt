package cn.iocoder.yudao.module.ai.enums;

import cn.iocoder.yudao.framework.common.exception.ErrorCode;

/**
 * AI 错误码枚举类
 * <p>
 * ai 系统，使用 1-040-000-000 段
 */
public interface ErrorCodeConstants {

    // ========== API 密钥 1-040-000-000 ==========
    ErrorCode API_KEY_NOT_EXISTS = new ErrorCode(1_040_000_000, "API 密钥不存在");
    ErrorCode API_KEY_DISABLE = new ErrorCode(1_040_000_001, "API 密钥已禁用！");
    ErrorCode API_CONFIG_PLACEHOLDER_NOT_RESOLVED = new ErrorCode(1_040_000_002, "AI 配置({})无法解析，请检查环境变量或配置项");

    // ========== API 模型 1-040-001-000 ==========
    ErrorCode MODEL_NOT_EXISTS = new ErrorCode(1_040_001_000, "模型不存在!");
    ErrorCode MODEL_DISABLE = new ErrorCode(1_040_001_001, "模型({})已禁用!");
    ErrorCode MODEL_DEFAULT_NOT_EXISTS = new ErrorCode(1_040_001_002, "操作失败，找不到默认模型");
    ErrorCode MODEL_USE_TYPE_ERROR = new ErrorCode(1_040_001_003, "操作失败，该模型的模型类型不正确");

    // ========== API 聊天角色 1-040-002-000 ==========
    ErrorCode CHAT_ROLE_NOT_EXISTS = new ErrorCode(1_040_002_000, "聊天角色不存在");
    ErrorCode CHAT_ROLE_DISABLE = new ErrorCode(1_040_001_001, "聊天角色({})已禁用!");

    // ========== API 聊天会话 1-040-003-000 ==========
    ErrorCode CHAT_CONVERSATION_NOT_EXISTS = new ErrorCode(1_040_003_000, "对话不存在!");
    ErrorCode CHAT_CONVERSATION_MODEL_ERROR = new ErrorCode(1_040_003_001, "操作失败，该聊天模型的配置不完整");

    // ========== API 聊天消息 1-040-004-000 ==========
    ErrorCode CHAT_MESSAGE_NOT_EXIST = new ErrorCode(1_040_004_000, "消息不存在!");
    ErrorCode CHAT_STREAM_ERROR = new ErrorCode(1_040_004_001, "对话生成异常!");
    // 护栏三：每用户每日问答配额
    ErrorCode CHAT_DAILY_QUOTA_EXCEED = new ErrorCode(1_040_004_002, "今日 AI 调用次数已达上限（{} 次），次日恢复");
    ErrorCode CHAT_QUOTA_UNAVAILABLE = new ErrorCode(1_040_004_003, "AI 配额校验暂不可用（Redis 异常），本次调用已拒绝，请稍后重试");
    // 知识库检索 ERROR(infra)：对外统一 HTTP 503 + 稳定业务码（码表见 RetrievalInfraCode）；码值不得改名、不得跨类复用
    ErrorCode KB_INFRA_UNAVAILABLE = new ErrorCode(1_040_004_004, "知识库检索暂不可用，请稍后重试");
    ErrorCode KB_RETRIEVAL_TIMEOUT = new ErrorCode(1_040_004_005, "知识库检索超时，请稍后重试");
    ErrorCode KB_ENGINE_RATE_LIMITED = new ErrorCode(1_040_004_006, "知识库检索繁忙，请稍后重试");
    ErrorCode KB_ENGINE_AUTH_FAILED = new ErrorCode(1_040_004_007, "知识库检索服务鉴权失败，请联系管理员");
    ErrorCode KB_ENGINE_EMPTY_RESPONSE = new ErrorCode(1_040_004_008, "知识库检索服务响应异常，请联系管理员");
    ErrorCode KB_ENGINE_BAD_RESPONSE = new ErrorCode(1_040_004_009, "知识库检索服务响应异常，请联系管理员");
    ErrorCode KB_RETRIEVAL_OVERLOADED = new ErrorCode(1_040_004_010, "知识库检索繁忙，请稍后重试");
    // 知识库权限不变量：对外 HTTP 500 + 稳定业务码
    ErrorCode KB_DATA_INCONSISTENT = new ErrorCode(1_040_004_011, "知识库权限数据不一致，请联系管理员");
    ErrorCode KB_CONFIG_INVALID = new ErrorCode(1_040_004_012, "知识库权限配置不合法，请联系管理员");

    // ========== API 绘画 1-040-005-000 ==========
    ErrorCode IMAGE_NOT_EXISTS = new ErrorCode(1_040_005_000, "图片不存在!");
    ErrorCode IMAGE_MIDJOURNEY_SUBMIT_FAIL = new ErrorCode(1_040_005_001, "Midjourney 提交失败!原因：{}");
    ErrorCode IMAGE_CUSTOM_ID_NOT_EXISTS = new ErrorCode(1_040_005_002, "Midjourney 按钮 customId 不存在! {}");

    // ========== API 音乐 1-040-006-000 ==========
    ErrorCode MUSIC_NOT_EXISTS = new ErrorCode(1_040_006_000, "音乐不存在!");

    // ========== API 写作 1-040-007-000 ==========
    ErrorCode WRITE_NOT_EXISTS = new ErrorCode(1_040_007_000, "作文不存在!");
    ErrorCode WRITE_STREAM_ERROR = new ErrorCode(1_040_07_001, "写作生成异常!");

    // ========== API 思维导图 1-040-008-000 ==========
    ErrorCode MIND_MAP_NOT_EXISTS = new ErrorCode(1_040_008_000, "思维导图不存在!");

    // ========== API 知识库 1-040-009-000 ==========
    ErrorCode KNOWLEDGE_NOT_EXISTS = new ErrorCode(1_040_009_000, "知识库不存在!");

    ErrorCode KNOWLEDGE_DOCUMENT_NOT_EXISTS = new ErrorCode(1_040_009_101, "文档不存在!");
    ErrorCode KNOWLEDGE_DOCUMENT_FILE_EMPTY = new ErrorCode(1_040_009_102, "文档内容为空!");
    ErrorCode KNOWLEDGE_DOCUMENT_FILE_DOWNLOAD_FAIL = new ErrorCode(1_040_009_102, "文件下载失败!");
    ErrorCode KNOWLEDGE_DOCUMENT_FILE_READ_FAIL = new ErrorCode(1_040_009_102, "文档加载失败!");

    ErrorCode KNOWLEDGE_SEGMENT_NOT_EXISTS = new ErrorCode(1_040_009_202, "段落不存在!");
    ErrorCode KNOWLEDGE_SEGMENT_CONTENT_TOO_LONG = new ErrorCode(1_040_009_203, "内容 Token 数为 {}，超过最大限制 {}");

    // ========== AI 工具 1-040-010-000 ==========
    ErrorCode TOOL_NOT_EXISTS = new ErrorCode(1_040_010_000, "工具不存在");
    ErrorCode TOOL_NAME_NOT_EXISTS = new ErrorCode(1_040_010_001, "工具({})找不到 Bean");
    // L195：原生 SQL 工具缺少租户上下文时拒绝执行，禁止静默回退租户 1
    ErrorCode TOOL_TENANT_CONTEXT_MISSING = new ErrorCode(1_040_010_002, "AI 工具缺少租户上下文，已拒绝执行");

    // ========== AI 工作流 1-040-011-000 ==========
    ErrorCode WORKFLOW_NOT_EXISTS = new ErrorCode(1_040_011_000, "工作流不存在");
    ErrorCode WORKFLOW_CODE_EXISTS = new ErrorCode(1_040_011_001, "工作流标识已存在");

    // ========== AI 销售订单草稿 1-040-012-000 ==========
    ErrorCode AI_DRAFT_CUSTOMER_NOT_FOUND = new ErrorCode(1_040_012_000, "客户({})在系统中不存在，请先维护客户");
    ErrorCode AI_DRAFT_CUSTOMER_AMBIGUOUS = new ErrorCode(1_040_012_001, "客户({})匹配到多条记录，请提供更精确的名称");
    ErrorCode AI_DRAFT_PRODUCT_NOT_FOUND = new ErrorCode(1_040_012_002, "产品({})在系统中不存在，请先维护产品");
    ErrorCode AI_DRAFT_PRODUCT_AMBIGUOUS = new ErrorCode(1_040_012_003, "产品({})匹配到多条记录，请提供更精确的名称");
    ErrorCode AI_DRAFT_EMPTY_ITEMS = new ErrorCode(1_040_012_004, "AI 未识别到产品明细，请补充产品、数量和单价");
    ErrorCode AI_DRAFT_EXTRACT_FAIL = new ErrorCode(1_040_012_005, "AI 草稿解析失败，请换一种说法重试");
    ErrorCode AI_DRAFT_NOT_EXISTS = new ErrorCode(1_040_012_006, "AI 销售订单草稿不存在");
    ErrorCode AI_DRAFT_FORBIDDEN = new ErrorCode(1_040_012_007, "无权访问他人的 AI 销售订单草稿");
    ErrorCode AI_DRAFT_ALREADY_SUBMITTING = new ErrorCode(1_040_012_008, "草稿正在提交中，请勿重复操作");
    ErrorCode AI_DRAFT_DELETE_SUBMITTED = new ErrorCode(1_040_012_009, "已提交的 AI 销售订单草稿不能删除");

    // ========== AI 审计 1-040-013-000 ==========
    ErrorCode AUDIT_DATE_RANGE_INVALID = new ErrorCode(1_040_013_000, "审计日期区间不合法，跨度不能超过 {} 天");

}
