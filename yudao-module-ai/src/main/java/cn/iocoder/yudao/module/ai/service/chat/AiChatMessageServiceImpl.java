package cn.iocoder.yudao.module.ai.service.chat;

import cn.hutool.core.codec.Base64;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.io.file.FileNameUtil;
import cn.hutool.core.util.ObjUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.http.HttpUtil;
import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.common.util.object.BeanUtils;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.framework.tenant.core.util.TenantUtils;
import cn.iocoder.yudao.module.ai.controller.admin.chat.vo.message.AiChatMessageCard;
import cn.iocoder.yudao.module.ai.controller.admin.chat.vo.message.AiChatMessagePageReqVO;
import cn.iocoder.yudao.module.ai.controller.admin.chat.vo.message.AiChatMessageRespVO;
import cn.iocoder.yudao.module.ai.controller.admin.chat.vo.message.AiChatMessageSendReqVO;
import cn.iocoder.yudao.module.ai.controller.admin.chat.vo.message.AiChatMessageSendRespVO;
import cn.iocoder.yudao.module.ai.dal.dataobject.chat.AiChatConversationDO;
import cn.iocoder.yudao.module.ai.dal.dataobject.chat.AiChatMessageDO;
import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDocumentDO;
import cn.iocoder.yudao.module.ai.dal.dataobject.model.AiChatRoleDO;
import cn.iocoder.yudao.module.ai.dal.dataobject.model.AiModelDO;
import cn.iocoder.yudao.module.ai.dal.dataobject.model.AiToolDO;
import cn.iocoder.yudao.module.ai.dal.mysql.chat.AiChatConversationMapper;
import cn.iocoder.yudao.module.ai.dal.mysql.chat.AiChatMessageMapper;
import cn.iocoder.yudao.module.ai.enums.ErrorCodeConstants;
import cn.iocoder.yudao.module.ai.enums.model.AiPlatformEnum;
import cn.iocoder.yudao.module.ai.framework.ai.core.webserch.AiWebSearchClient;
import cn.iocoder.yudao.module.ai.framework.ai.core.webserch.AiWebSearchRequest;
import cn.iocoder.yudao.module.ai.framework.ai.core.webserch.AiWebSearchResponse;
import cn.iocoder.yudao.module.ai.service.chat.guard.AiChatQuotaService;
import cn.iocoder.yudao.module.ai.service.chat.guard.AiToolCallGuard;
import cn.iocoder.yudao.module.ai.service.knowledge.AiKnowledgeDocumentService;
import cn.iocoder.yudao.module.ai.service.knowledge.AiKnowledgeSegmentService;
import cn.iocoder.yudao.module.ai.service.knowledge.bo.AiKnowledgeSegmentRecallRespBO;
import cn.iocoder.yudao.module.ai.service.knowledge.bo.AiKnowledgeSegmentSearchRespBO;
import cn.iocoder.yudao.module.ai.service.model.AiChatRoleService;
import cn.iocoder.yudao.module.ai.service.model.AiModelService;
import cn.iocoder.yudao.module.ai.service.model.AiToolService;
import cn.iocoder.yudao.module.ai.util.AiUtils;
import cn.iocoder.yudao.module.ai.util.FileTypeUtils;
import com.google.common.collect.Maps;
import io.modelcontextprotocol.client.McpSyncClient;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.StreamingChatModel;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.mcp.SyncMcpToolCallbackProvider;
import org.springframework.ai.mcp.client.common.autoconfigure.properties.McpClientCommonProperties;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.resolution.ToolCallbackResolver;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;

import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.framework.common.pojo.CommonResult.error;
import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;
import static cn.iocoder.yudao.framework.common.util.collection.CollectionUtils.convertList;
import static cn.iocoder.yudao.framework.common.util.collection.CollectionUtils.convertSet;
import static cn.iocoder.yudao.module.ai.enums.ErrorCodeConstants.CHAT_CONVERSATION_NOT_EXISTS;
import static cn.iocoder.yudao.module.ai.enums.ErrorCodeConstants.CHAT_MESSAGE_NOT_EXIST;

/**
 * AI 聊天消息 Service 实现类
 *
 * @author fansili
 */
@Service
@Slf4j
public class AiChatMessageServiceImpl implements AiChatMessageService {

    /**
     * 联网搜索的结束数
     */
    private static final Integer WEB_SEARCH_COUNT = 10;

    // TODO @芋艿：后续优化下对话的 Prompt 整体结构

    /**
     * 知识库转 {@link UserMessage} 的内容模版
     */
    private static final String KNOWLEDGE_USER_MESSAGE_TEMPLATE = "使用 <Reference></Reference> 标记中的内容作为本次对话的参考:\n\n" +
            "%s\n\n" + // 多个 <Reference></Reference> 的拼接
            "回答要求：\n- 避免提及你是从 <Reference></Reference> 获取的知识。";

    private static final String WEB_SEARCH_USER_MESSAGE_TEMPLATE = "使用 <WebSearch></WebSearch> 标记中的内容作为本次对话的参考:\n\n" +
            "%s\n\n" + // 多个 <WebSearch></WebSearch> 的拼接
            "回答要求：\n- 避免提及你是从 <WebSearch></WebSearch> 获取的知识。";

    /**
     * 附件转 ${@link UserMessage} 的内容模版
     */
    @SuppressWarnings("TextBlockMigration")
    private static final String Attachment_USER_MESSAGE_TEMPLATE = "使用 <Attachment></Attachment> 标记用户对话上传的附件内容:\n\n" +
            "%s\n\n" + // 多个 <Attachment></Attachment> 的拼接
            "回答要求：\n- 避免提及 <Attachment></Attachment> 附件的编码格式。";

    @Resource
    private AiSensitiveGuard sensitiveGuard;

    @Resource
    private AiBizDataQueryService bizDataQueryService;
    @Resource
    private AiChatObservabilityService observabilityService;

    @Resource
    private cn.iocoder.yudao.module.ai.service.chat.AiUserCreateHandler userCreateHandler;

    @Resource
    private cn.iocoder.yudao.module.system.api.permission.PermissionApi permissionApi;

    @Resource
    private AiChatMessageMapper chatMessageMapper;

    @Resource
    private AiChatConversationMapper chatConversationMapper;

    @Resource
    private AiChatConversationService chatConversationService;
    @Resource
    private AiChatRoleService chatRoleService;
    @Resource
    private AiModelService modalService;
    @Resource
    private AiKnowledgeSegmentService knowledgeSegmentService;
    @Resource
    private AiKnowledgeDocumentService knowledgeDocumentService;
    @Resource
    private AiToolService toolService;

    @SuppressWarnings("SpringJavaAutowiredFieldsWarningInspection")
    @Autowired(required = false) // 由于 yudao.ai.web-search.enable 配置项，可以关闭 AiWebSearchClient 的功能，所以这里只能不强制注入
    private AiWebSearchClient webSearchClient;

    @SuppressWarnings("SpringJavaAutowiredFieldsWarningInspection")
    @Autowired(required = false) // 由于 yudao.ai.mcp.client.enable 配置项，可以关闭 McpSyncClient 的功能，所以这里只能不强制注入
    private List<McpSyncClient> mcpClients;

    @SuppressWarnings("SpringJavaAutowiredFieldsWarningInspection")
    @Autowired(required = false) // 由于 yudao.ai.mcp.client.enable 配置项，可以关闭 McpSyncClient 的功能，所以这里只能不强制注入
    private McpClientCommonProperties mcpClientCommonProperties;

    @Resource
    private ToolCallbackResolver toolCallbackResolver;

    @Resource
    private cn.iocoder.yudao.module.ai.service.chat.guard.AiToolCallGuard toolCallGuard;
    @Resource
    private cn.iocoder.yudao.module.ai.service.chat.guard.AiChatQuotaService chatQuotaService;

    @Transactional(rollbackFor = Exception.class)
    public AiChatMessageSendRespVO sendMessage(AiChatMessageSendReqVO sendReqVO, Long userId) {
        // 0. 护栏三：每用户每日配额（发起一次问答计 1 次，超限直接业务异常）
        chatQuotaService.checkAndIncrement(TenantContextHolder.getTenantId(), userId);
        // 1.1 校验对话存在
        AiChatConversationDO conversation = chatConversationService
                .validateChatConversationExists(sendReqVO.getConversationId());
        if (ObjUtil.notEqual(conversation.getUserId(), userId)) {
            throw exception(CHAT_CONVERSATION_NOT_EXISTS);
        }
        List<AiChatMessageDO> historyMessages = chatMessageMapper.selectListByConversationId(conversation.getId());
        // 1.2 校验模型
        AiModelDO model = modalService.validateModel(conversation.getModelId());
        ChatModel chatModel = modalService.getChatModel(model.getId());

        // 1.25 可观测：同一 traceId 贯穿五步
        String traceId = UUID.randomUUID().toString().replace("-", "");
        long startMs = System.currentTimeMillis();
        long t = startMs;
        String domain = bizDataQueryService.classifyDomain(sendReqVO.getContent());
        long intentMs = System.currentTimeMillis() - t;
        log.info("[ai-trace][{}] step=INTENT cost={}ms domain={}", traceId, intentMs, domain);
        t = System.currentTimeMillis();

        // 1.3 敏感会话拦截：命中敏感口径时，返回定向提示并留痕，不进入模型调用
        AiSensitiveGuard.SensitiveNotice notice = sensitiveGuard.check(sendReqVO.getContent(), userId);
        long sensitiveMs = System.currentTimeMillis() - t;
        log.info("[ai-trace][{}] step=SENSITIVE cost={}ms result={}", traceId, sensitiveMs,
                notice == null ? "PASS" : notice.category());
        if (notice != null) {
            long auditStart = System.currentTimeMillis();
            AiChatMessageSendRespVO refusal = buildSensitiveRefusal(sendReqVO, conversation, model, userId, notice);
            long auditMs = System.currentTimeMillis() - auditStart;
            log.info("[ai-trace][{}] step=AUDIT cost={}ms type=SENSITIVE_REFUSAL", traceId, auditMs);
            log.info("[ai-trace][{}] step=GENERATE cost=0ms modelId={}", traceId, model.getId());
            observabilityService.record(traceId, userId, conversation.getId(), domain, notice.category(),
                    -1, -1, intentMs, sensitiveMs, 0, 0, auditMs, true, "SENSITIVE");
            return refusal;
        }
        // 1.35 新增用户意图：返回待确认表单卡片（高危操作需人工确认后才建号）
        AiChatMessageCard userCreateCard = userCreateHandler.detectForm(sendReqVO.getContent(), model);
        if (userCreateCard != null) {
            return buildUserCreateCard(sendReqVO, conversation, model, userId, userCreateCard);
        }

        // 1.4 业务数据查询：按上下游矩阵拉取实时数据，注入 Prompt 上下文
        t = System.currentTimeMillis();
        AiBizDataQueryService.BizQueryResult bizResult = bizDataQueryService.query(sendReqVO.getContent(), userId);
        AiChatMessageSendReqVO promptReqVO = sendReqVO;
        if (bizResult.type() == AiBizDataQueryService.Type.DENY) {
            long retrieveMs = System.currentTimeMillis() - t;
            log.info("[ai-trace][{}] step=RETRIEVE cost={}ms type=BIZ_DENY domain={}", traceId, retrieveMs, domain);
            long auditStart = System.currentTimeMillis();
            AiChatMessageSendRespVO refusal = buildSensitiveRefusal(sendReqVO, conversation, model, userId,
                    new AiSensitiveGuard.SensitiveNotice("BIZ_SCOPE", bizResult.text()));
            long auditMs = System.currentTimeMillis() - auditStart;
            log.info("[ai-trace][{}] step=AUDIT cost={}ms type=OUT_OF_DOMAIN_REFUSAL", traceId, auditMs);
            log.info("[ai-trace][{}] step=GENERATE cost=0ms modelId={}", traceId, model.getId());
            observabilityService.record(traceId, userId, conversation.getId(), domain, "BIZ_SCOPE",
                    -1, -1, intentMs, sensitiveMs, retrieveMs, 0, auditMs, true, "OUT_OF_DOMAIN");
            return refusal;
        }
        if (bizResult.type() == AiBizDataQueryService.Type.DATA) {
            promptReqVO = BeanUtils.toBean(sendReqVO, AiChatMessageSendReqVO.class);
            promptReqVO.setContent(sendReqVO.getContent() + "\n\n<BizData>\n" + bizResult.text()
                    + "\n</BizData>\n（以上为业务系统实时查询结果：回答数据类问题时必须优先依据它，并注明统计时间；涉及金额汇总的请求请提示走敏感审批流程。）");
        }

        // 2.1 知识库召回（三态：全候选 infra 失败或部分失败且无结果 → 抛稳定错误码，不裸答）
        RecallResult recall = recallKnowledgeSegment(sendReqVO.getContent(), conversation);
        List<AiKnowledgeSegmentSearchRespBO> knowledgeSegments = recall.segments();
        boolean knowledgeIncomplete = recall.incomplete();
        long retrieveMs = System.currentTimeMillis() - t;
        log.info("[ai-trace][{}] step=RETRIEVE cost={}ms segments={} type={}", traceId, retrieveMs,
                knowledgeSegments.size(), bizResult.type());

        // 2.2 联网搜索
        AiWebSearchResponse webSearchResponse = Boolean.TRUE.equals(sendReqVO.getUseSearch()) && webSearchClient != null ?
                webSearchClient.search(new AiWebSearchRequest().setQuery(sendReqVO.getContent())
                        .setSummary(true).setCount(WEB_SEARCH_COUNT)) : null;

        // 3. 插入 user 发送消息
        AiChatMessageDO userMessage = createChatMessage(conversation.getId(), null, model,
                userId, conversation.getRoleId(), MessageType.USER, sendReqVO.getContent(), sendReqVO.getUseContext(),
                null, sendReqVO.getAttachmentUrls(), null);

        // 3.1 首条消息时，自动生成会话标题
        generateConversationTitleAsync(conversation, model, sendReqVO.getContent());

        // 4.1 插入 assistant 接收消息
        AiChatMessageDO assistantMessage = createChatMessage(conversation.getId(), userMessage.getId(), model,
                userId, conversation.getRoleId(), MessageType.ASSISTANT, "", sendReqVO.getUseContext(),
                knowledgeSegments, null, webSearchResponse);

        // 4.2 创建 chat 需要的 Prompt（护栏一/二：包装工具回调并在当前问答内计数/截断）
        AiToolCallGuard.RequestContext guardContext = toolCallGuard.begin(
                TenantContextHolder.getTenantId(), traceId, userId, conversation.getId());
        Prompt prompt;
        ChatResponse chatResponse;
        try {
            prompt = buildPrompt(conversation, historyMessages, knowledgeSegments, webSearchResponse, model, promptReqVO);
            // L158：必须发送 buildPrompt 构建的完整 Prompt（含系统提示/历史/知识库分段），不能另包简版丢弃上下文
            t = System.currentTimeMillis();
            chatResponse = chatModel.call(prompt);
        } finally {
            toolCallGuard.end();
        }
        long generateMs = System.currentTimeMillis() - t;
        int[] tokens = extractTokens(chatResponse);
        log.info("[ai-trace][{}] step=GENERATE cost={}ms modelId={} inputTokens={} outputTokens={}",
                traceId, generateMs, model.getId(), tokens[0], tokens[1]);

        // 4.3 更新响应内容
        String newContent = AiUtils.getChatResponseContent(chatResponse);
        String newReasoningContent = AiUtils.getChatResponseReasoningContent(chatResponse);
        if (toolCallGuard.wasLimitHit(guardContext)) {
            newContent = StrUtil.blankToDefault(newContent, "")
                    + "\n\n（系统提示：本次工具调用已达上限，以上回答基于已获取的数据。）";
        }
        chatMessageMapper.updateById(new AiChatMessageDO().setId(assistantMessage.getId())
                .setContent(newContent).setReasoningContent(newReasoningContent));
        // 4.4 响应结果
        long auditStart = System.currentTimeMillis();
        Map<Long, AiKnowledgeDocumentDO> documentMap = knowledgeDocumentService.getKnowledgeDocumentMap(
                convertSet(knowledgeSegments, AiKnowledgeSegmentSearchRespBO::getDocumentId));
        List<AiChatMessageRespVO.KnowledgeSegment> segments = BeanUtils.toBean(knowledgeSegments,
                AiChatMessageRespVO.KnowledgeSegment.class, segment -> {
                    AiKnowledgeDocumentDO document = documentMap.get(segment.getDocumentId());
                    segment.setDocumentName(document != null ? document.getName() : null);
                });
        long auditMs = System.currentTimeMillis() - auditStart;
        log.info("[ai-trace][{}] step=AUDIT cost={}ms type=CHAT_DONE", traceId, auditMs);
        // NO_BASIS：无业务数据命中且知识库召回为空；敏感/域外拒绝在前面分支单独记录
        boolean noBasis = knowledgeSegments.isEmpty()
                && bizResult.type() == AiBizDataQueryService.Type.NONE;
        observabilityService.record(traceId, userId, conversation.getId(), domain, "PASS",
                tokens[0], tokens[1], intentMs, sensitiveMs, retrieveMs, generateMs, auditMs,
                noBasis, noBasis ? "NO_BASIS" : null);
        return new AiChatMessageSendRespVO()
                .setSend(BeanUtils.toBean(userMessage, AiChatMessageSendRespVO.Message.class))
                .setReceive(BeanUtils.toBean(assistantMessage, AiChatMessageSendRespVO.Message.class)
                        .setContent(newContent).setSegments(segments)
                        .setWebSearchPages(webSearchResponse != null ? webSearchResponse.getLists() : null))
                .setIncomplete(knowledgeIncomplete);
    }

    @Override
    public Flux<CommonResult<AiChatMessageSendRespVO>> sendChatMessageStream(AiChatMessageSendReqVO sendReqVO,
            Long userId) {
        // 0. 护栏三：每用户每日配额（流式同样计 1 次）
        chatQuotaService.checkAndIncrement(TenantContextHolder.getTenantId(), userId);
        // 1.1 校验对话存在
        AiChatConversationDO conversation = chatConversationService
                .validateChatConversationExists(sendReqVO.getConversationId());
        if (ObjUtil.notEqual(conversation.getUserId(), userId)) {
            throw exception(CHAT_CONVERSATION_NOT_EXISTS);
        }
        List<AiChatMessageDO> historyMessages = chatMessageMapper.selectListByConversationId(conversation.getId());
        // 1.2 校验模型
        AiModelDO model = modalService.validateModel(conversation.getModelId());
        StreamingChatModel chatModel = modalService.getChatModel(model.getId());

        // 1.3 敏感会话拦截：命中敏感口径时，返回定向提示并留痕，不进入模型调用
        AiSensitiveGuard.SensitiveNotice streamNotice = sensitiveGuard.check(sendReqVO.getContent(), userId);
        if (streamNotice != null) {
            AiChatMessageSendRespVO refusal = buildSensitiveRefusal(sendReqVO, conversation, model, userId, streamNotice);
            return Flux.just(CommonResult.success(refusal));
        }
        // 1.35 新增用户意图：返回待确认表单卡片（高危操作需人工确认后才建号）
        AiChatMessageCard streamUserCreateCard = userCreateHandler.detectForm(sendReqVO.getContent(), model);
        if (streamUserCreateCard != null) {
            return Flux.just(CommonResult.success(buildUserCreateCard(sendReqVO, conversation, model, userId, streamUserCreateCard)));
        }

        // 1.4 业务数据查询：按上下游矩阵拉取实时数据，注入 Prompt 上下文
        AiBizDataQueryService.BizQueryResult bizResult = bizDataQueryService.query(sendReqVO.getContent(), userId);
        AiChatMessageSendReqVO promptReqVO = sendReqVO;
        if (bizResult.type() == AiBizDataQueryService.Type.DENY) {
            return Flux.just(CommonResult.success(buildSensitiveRefusal(sendReqVO, conversation, model, userId,
                    new AiSensitiveGuard.SensitiveNotice("BIZ_SCOPE", bizResult.text()))));
        }
        if (bizResult.type() == AiBizDataQueryService.Type.DATA) {
            promptReqVO = BeanUtils.toBean(sendReqVO, AiChatMessageSendReqVO.class);
            promptReqVO.setContent(sendReqVO.getContent() + "\n\n<BizData>\n" + bizResult.text()
                    + "\n</BizData>\n（以上为业务系统实时查询结果：回答数据类问题时必须优先依据它，并注明统计时间；涉及金额汇总的请求请提示走敏感审批流程。）");
        }

        // 2.1 知识库召回（三态同上）。incomplete 必须在请求线程捕获：
        // 流式 chunk 回调运行在 NIO 线程上，读 ThreadLocal 会丢失该标记
        RecallResult recall = recallKnowledgeSegment(sendReqVO.getContent(), conversation);
        List<AiKnowledgeSegmentSearchRespBO> knowledgeSegments = recall.segments();
        boolean knowledgeIncomplete = recall.incomplete();

        // 2.2 联网搜索
        AiWebSearchResponse webSearchResponse = Boolean.TRUE.equals(sendReqVO.getUseSearch()) && webSearchClient != null ?
                webSearchClient.search(new AiWebSearchRequest().setQuery(sendReqVO.getContent())
                        .setSummary(true).setCount(WEB_SEARCH_COUNT)) : null;

        // 3. 插入 user 发送消息
        AiChatMessageDO userMessage = createChatMessage(conversation.getId(), null, model,
                userId, conversation.getRoleId(), MessageType.USER, sendReqVO.getContent(), sendReqVO.getUseContext(),
                null, sendReqVO.getAttachmentUrls(), null);

        // 3.1 首条消息时，自动生成会话标题
        generateConversationTitleAsync(conversation, model, sendReqVO.getContent());

        // 4.1 插入 assistant 接收消息
        AiChatMessageDO assistantMessage = createChatMessage(conversation.getId(), userMessage.getId(), model,
                userId, conversation.getRoleId(), MessageType.ASSISTANT, "", sendReqVO.getUseContext(),
                knowledgeSegments, null, webSearchResponse);

        // 4.2 构建 Prompt，并进行调用（护栏一/二同样生效）
        String streamTraceId = UUID.randomUUID().toString().replace("-", "");
        AiToolCallGuard.RequestContext streamGuard = toolCallGuard.begin(
                TenantContextHolder.getTenantId(), streamTraceId, userId, conversation.getId());
        Prompt prompt;
        Flux<ChatResponse> streamResponse;
        try {
            prompt = buildPrompt(conversation, historyMessages, knowledgeSegments, webSearchResponse, model, promptReqVO);
            streamResponse = chatModel.stream(prompt);
        } finally {
            toolCallGuard.end();
        }

        // 4.3 流式返回
        StringBuffer contentBuffer = new StringBuffer();
        StringBuffer reasoningContentBuffer = new StringBuffer();

        // 防止执行多次知识库和联网搜索
        AtomicBoolean firstExecuteFlag = new AtomicBoolean(true);
        AtomicReference<List<AiChatMessageRespVO.KnowledgeSegment>> cacheSegments = new AtomicReference<>();
        AtomicReference<List<AiWebSearchResponse.WebPage>> cacheWebSearchPages = new AtomicReference<>();
        return streamResponse.map(chunk -> {
            // 仅首次：返回知识库、联网搜索
            if (StrUtil.isEmpty(contentBuffer)) {
                if (firstExecuteFlag.compareAndSet(true, false)) { // CAS 操作，确保仅执行一次
                    Map<Long, AiKnowledgeDocumentDO> documentMap = TenantUtils.executeIgnore(() -> knowledgeDocumentService.getKnowledgeDocumentMap(
                            convertSet(knowledgeSegments, AiKnowledgeSegmentSearchRespBO::getDocumentId)));
                    cacheSegments.set(BeanUtils.toBean(knowledgeSegments, AiChatMessageRespVO.KnowledgeSegment.class, segment -> {
                        AiKnowledgeDocumentDO document = documentMap.get(segment.getDocumentId());
                        segment.setDocumentName(document != null ? document.getName() : null);
                    }));
                    if (webSearchResponse != null) {
                        cacheWebSearchPages.set(webSearchResponse.getLists());
                    }
                }
            }
            // 响应结果
            String newContent = AiUtils.getChatResponseContent(chunk);
            String newReasoningContent = AiUtils.getChatResponseReasoningContent(chunk);
            if (StrUtil.isNotEmpty(newContent)) {
                contentBuffer.append(newContent);
            }
            if (StrUtil.isNotEmpty(newReasoningContent)) {
                reasoningContentBuffer.append(newReasoningContent);
            }
            return success(new AiChatMessageSendRespVO()
                    .setSend(BeanUtils.toBean(userMessage, AiChatMessageSendRespVO.Message.class))
                    .setReceive(BeanUtils.toBean(assistantMessage, AiChatMessageSendRespVO.Message.class)
                            .setContent(StrUtil.nullToDefault(newContent, "")) // 避免 null 的 情况
                            .setReasoningContent(StrUtil.nullToDefault(newReasoningContent, "")) // 避免 null 的 情况
                            .setSegments(cacheSegments.get()).setWebSearchPages(cacheWebSearchPages.get()))
                    .setIncomplete(knowledgeIncomplete)); // 知识库 + 联网搜索（请求线程捕获，非 ThreadLocal）
        }).doOnComplete(() -> {
            if (toolCallGuard.wasLimitHit(streamGuard)) {
                contentBuffer.append("\n\n（系统提示：本次工具调用已达上限，以上回答基于已获取的数据。）");
            }
            // 忽略租户，因为 Flux 异步无法透传租户
            TenantUtils.executeIgnore(() -> chatMessageMapper.updateById(
                    new AiChatMessageDO().setId(assistantMessage.getId()).setContent(contentBuffer.toString())
                            .setReasoningContent(reasoningContentBuffer.toString())));
        }).doOnError(throwable -> {
            log.error("[sendChatMessageStream][userId({}) sendReqVO({}) 发生异常]", userId, sendReqVO, throwable);
            // 忽略租户，因为 Flux 异步无法透传租户
            TenantUtils.executeIgnore(() -> {
                // 如果有内容，则更新内容
                if (StrUtil.isNotEmpty(contentBuffer)) {
                    chatMessageMapper.updateById(new AiChatMessageDO().setId(assistantMessage.getId())
                            .setContent(contentBuffer.toString()).setReasoningContent(reasoningContentBuffer.toString()));
                } else {
                    // 否则，则进行删除
                    chatMessageMapper.deleteById(assistantMessage.getId());
                }
            });
        }).doOnCancel(() -> {
            log.info("[sendChatMessageStream][userId({}) sendReqVO({}) 取消请求]", userId, sendReqVO);
            // 忽略租户，因为 Flux 异步无法透传租户
            TenantUtils.executeIgnore(() -> {
                // 如果有内容，则更新内容
                if (StrUtil.isNotEmpty(contentBuffer)) {
                    chatMessageMapper.updateById(new AiChatMessageDO().setId(assistantMessage.getId())
                            .setContent(contentBuffer.toString()).setReasoningContent(reasoningContentBuffer.toString()));
                } else {
                    // 否则，则进行删除
                    chatMessageMapper.deleteById(assistantMessage.getId());
                }
            });
        }).onErrorResume(error -> Flux.just(error(ErrorCodeConstants.CHAT_STREAM_ERROR)));
    }

    /** 召回结果：命中段落 + 是否不完整（部分候选 infra 故障但有结果） */
    private record RecallResult(List<AiKnowledgeSegmentSearchRespBO> segments, boolean incomplete) {
        static RecallResult empty() {
            return new RecallResult(Collections.emptyList(), false);
        }
    }

    private RecallResult recallKnowledgeSegment(String content, AiChatConversationDO conversation) {
        // 1. 查询聊天角色
        if (conversation == null || conversation.getRoleId() == null) {
            return RecallResult.empty();
        }
        AiChatRoleDO role = chatRoleService.getChatRole(conversation.getRoleId());
        if (role == null || CollUtil.isEmpty(role.getKnowledgeIds())) {
            return RecallResult.empty();
        }
        // 2. 多库统一召回：逐库授权 + 双路检索 + 三态裁决在服务层完成
        AiKnowledgeSegmentRecallRespBO recall = knowledgeSegmentService.searchKnowledgeSegments(
                role.getKnowledgeIds(), content);
        return new RecallResult(recall.getSegments(), recall.isIncomplete());
    }

    private Prompt buildPrompt(AiChatConversationDO conversation, List<AiChatMessageDO> messages,
                               List<AiKnowledgeSegmentSearchRespBO> knowledgeSegments,
                               AiWebSearchResponse webSearchResponse,
                               AiModelDO model, AiChatMessageSendReqVO sendReqVO) {
        List<Message> chatMessages = new ArrayList<>();
        // 1.1 System Context 角色设定
        if (StrUtil.isNotBlank(conversation.getSystemMessage())) {
            chatMessages.add(new SystemMessage(conversation.getSystemMessage()));
        }

        // 1.2 历史 history message 历史消息
        List<AiChatMessageDO> contextMessages = filterContextMessages(messages, conversation, sendReqVO);
        contextMessages.forEach(message -> {
            chatMessages.add(AiUtils.buildMessage(message.getType(), message.getContent()));
            UserMessage attachmentUserMessage = buildAttachmentUserMessage(message.getAttachmentUrls());
            if (attachmentUserMessage != null) {
                chatMessages.add(attachmentUserMessage);
            }
            // TODO @芋艿：历史的知识库；历史的搜索，要不要拼接？
        });

        // 1.3 当前 user message 新发送消息
        chatMessages.add(new UserMessage(sendReqVO.getContent()));

        // 1.4 知识库，通过 UserMessage 实现
        if (CollUtil.isNotEmpty(knowledgeSegments)) {
            String reference = knowledgeSegments.stream()
                    .map(segment -> "<Reference>" + segment.getContent() + "</Reference>")
                    .collect(Collectors.joining("\n\n"));
            chatMessages.add(new UserMessage(String.format(KNOWLEDGE_USER_MESSAGE_TEMPLATE, reference)));
        }

        // 1.5 联网搜索，通过 UserMessage 实现
        if (webSearchResponse != null && CollUtil.isNotEmpty(webSearchResponse.getLists())) {
            String webSearch = webSearchResponse.getLists().stream()
                    .map(page -> {
                        String summary = StrUtil.isNotEmpty(page.getSummary()) ?
                                "\nSummary: " + page.getSummary() : "";
                        return "<WebSearch title=\"" + page.getTitle() + "\" url=\"" + page.getUrl() + "\">"
                                + StrUtil.blankToDefault(page.getSummary(), page.getSnippet()) + "</WebSearch>";
                    })
                    .collect(Collectors.joining("\n\n"));
            chatMessages.add(new UserMessage(String.format(WEB_SEARCH_USER_MESSAGE_TEMPLATE, webSearch)));
        }

        // 1.6 附件，通过 UserMessage 实现
        if (CollUtil.isNotEmpty(sendReqVO.getAttachmentUrls())) {
            UserMessage attachmentUserMessage = buildAttachmentUserMessage(sendReqVO.getAttachmentUrls());
            if (attachmentUserMessage != null) {
                chatMessages.add(attachmentUserMessage);
            }
        }

        // 2.1 查询 tool 工具
        List<ToolCallback> toolCallbacks = getToolCallbackListByRoleId(conversation.getRoleId());
        Map<String,Object> toolContext = CollUtil.isNotEmpty(toolCallbacks) ? AiUtils.buildCommonToolContext()
                : Map.of();
        // 2.2 构建 ChatOptions 对象
        AiPlatformEnum platform = AiPlatformEnum.validatePlatform(model.getPlatform());
        ChatOptions chatOptions = AiUtils.buildChatOptions(platform, model.getModel(),
                conversation.getTemperature(), conversation.getMaxTokens(),
                toolCallbacks, toolContext);
        return new Prompt(chatMessages, chatOptions);
    }

    private List<ToolCallback> getToolCallbackListByRoleId(Long roleId) {
        if (roleId == null) {
            return null;
        }
        AiChatRoleDO chatRole = chatRoleService.getChatRole(roleId);
        if (chatRole == null) {
            return null;
        }
        List<ToolCallback> toolCallbacks = new ArrayList<>();
        // 1. 通过 toolIds
        if (CollUtil.isNotEmpty(chatRole.getToolIds())) {
            Set<String> toolNames = convertSet(toolService.getToolList(chatRole.getToolIds()), AiToolDO::getName);
            // 平台定制：按登录用户的部门上下游矩阵过滤业务查询工具，防止模型工具调用绕过矩阵
            cn.iocoder.yudao.framework.security.core.LoginUser loginUser =
                    cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils.getLoginUser();
            if (loginUser != null) {
                toolNames = new java.util.HashSet<>(toolNames);
                toolNames.retainAll(bizDataQueryService.getAllowedToolNames(loginUser.getId()));
            } else {
                toolNames = new java.util.HashSet<>();
            }
            toolNames.forEach(toolName -> {
                ToolCallback toolCallback = toolCallbackResolver.resolve(toolName);
                if (toolCallback != null) {
                    toolCallbacks.add(toolCallback);
                }
            });
        }
        // 2. 通过 mcpClients
        if (CollUtil.isNotEmpty(mcpClients) && CollUtil.isNotEmpty(chatRole.getMcpClientNames())) {
            chatRole.getMcpClientNames().forEach(mcpClientName -> {
                // 2.1 标准化名字，参考 McpClientAutoConfiguration 的 connectedClientName 方法
                String finalMcpClientName = mcpClientCommonProperties.getName() + " - " + mcpClientName;
                // 2.2 匹配对应的 McpSyncClient
                mcpClients.forEach(mcpClient -> {
                    if (ObjUtil.notEqual(mcpClient.getClientInfo().name(), finalMcpClientName)) {
                        return;
                    }
                    ToolCallback[] mcpToolCallBacks = new SyncMcpToolCallbackProvider(mcpClient).getToolCallbacks();
                    CollUtil.addAll(toolCallbacks, mcpToolCallBacks);
                });
            });
        }
        return toolCallGuard.wrapAll(toolCallbacks);
    }

    /**
     * 从历史消息中，获得倒序的 n 组消息作为消息上下文
     * <p>
     * n 组：指的是 user + assistant 形成一组
     *
     * @param messages     消息列表
     * @param conversation 对话
     * @param sendReqVO    发送请求
     * @return 消息上下文
     */
    private List<AiChatMessageDO> filterContextMessages(List<AiChatMessageDO> messages,
            AiChatConversationDO conversation,
            AiChatMessageSendReqVO sendReqVO) {
        if (conversation.getMaxContexts() == null || ObjUtil.notEqual(sendReqVO.getUseContext(), Boolean.TRUE)) {
            return Collections.emptyList();
        }
        List<AiChatMessageDO> contextMessages = new ArrayList<>(conversation.getMaxContexts() * 2);
        for (int i = messages.size() - 1; i >= 0; i--) {
            AiChatMessageDO assistantMessage = CollUtil.get(messages, i);
            if (assistantMessage == null || assistantMessage.getReplyId() == null) {
                continue;
            }
            AiChatMessageDO userMessage = CollUtil.get(messages, i - 1);
            if (userMessage == null
                    || ObjUtil.notEqual(assistantMessage.getReplyId(), userMessage.getId())
                    || StrUtil.isEmpty(assistantMessage.getContent())) {
                continue;
            }
            // 由于后续要 reverse 反转，所以先添加 assistantMessage
            contextMessages.add(assistantMessage);
            contextMessages.add(userMessage);
            // 超过最大上下文，结束
            if (contextMessages.size() >= conversation.getMaxContexts() * 2) {
                break;
            }
        }
        Collections.reverse(contextMessages);
        return contextMessages;
    }

    private UserMessage buildAttachmentUserMessage(List<String> attachmentUrls) {
        if (CollUtil.isEmpty(attachmentUrls)) {
            return null;
        }
        // 读取文件内容
        Map<String, String> attachmentContents = Maps.newLinkedHashMapWithExpectedSize(attachmentUrls.size());
        for (String attachmentUrl : attachmentUrls) {
            try {
                String name = FileNameUtil.getName(attachmentUrl);
                String mineType = FileTypeUtils.getMineType(name);
                String content;
                if (FileTypeUtils.isImage(mineType)) {
                    // 特殊：图片则转为 Base64
                    byte[] bytes = HttpUtil.downloadBytes(attachmentUrl);
                    content = Base64.encode(bytes);
                } else {
                    content = knowledgeDocumentService.readUrl(attachmentUrl);
                }
                if (StrUtil.isNotEmpty(content)) {
                    attachmentContents.put(name, content);
                }
            } catch (Exception e) {
                log.error("[buildAttachmentUserMessage][读取附件({}) 发生异常]", attachmentUrl, e);
            }
        }
        if (CollUtil.isEmpty(attachmentContents)) {
            return null;
        }

        // 拼接 UserMessage 消息
        String attachment = attachmentContents.entrySet().stream()
                .map(entry -> "<Attachment name=\"" + entry.getKey() + "\">" + entry.getValue() + "</Attachment>")
                .collect(Collectors.joining("\n\n"));
        return new UserMessage(String.format(Attachment_USER_MESSAGE_TEMPLATE, attachment));
    }

    private AiChatMessageDO createChatMessage(Long conversationId, Long replyId,
                                              AiModelDO model, Long userId, Long roleId,
                                              MessageType messageType, String content, Boolean useContext,
                                              List<AiKnowledgeSegmentSearchRespBO> knowledgeSegments,
                                              List<String> attachmentUrls,
                                              AiWebSearchResponse webSearchResponse) {
        AiChatMessageDO message = new AiChatMessageDO().setConversationId(conversationId).setReplyId(replyId)
                .setModel(model.getModel()).setModelId(model.getId()).setUserId(userId).setRoleId(roleId)
                .setType(messageType.getValue()).setContent(content).setUseContext(useContext)
                .setSegmentIds(convertList(knowledgeSegments, AiKnowledgeSegmentSearchRespBO::getId))
                .setAttachmentUrls(attachmentUrls);
        if (webSearchResponse != null) {
            message.setWebSearchPages(webSearchResponse.getLists());
        }
        message.setCreateTime(LocalDateTime.now());
        chatMessageMapper.insert(message);
        return message;
    }

    @Override
    public List<AiChatMessageDO> getChatMessageListByConversationId(Long conversationId) {
        return chatMessageMapper.selectListByConversationId(conversationId);
    }

    @Override
    public AiChatMessageDO getChatMessage(Long id) {
        return chatMessageMapper.selectById(id);
    }

    @Override
    public void deleteChatMessage(Long id, Long userId) {
        // 1. 校验消息存在
        AiChatMessageDO message = chatMessageMapper.selectById(id);
        if (message == null || ObjUtil.notEqual(message.getUserId(), userId)) {
            throw exception(CHAT_MESSAGE_NOT_EXIST);
        }
        // 2. 执行删除
        chatMessageMapper.deleteById(id);
    }

    @Override
    public void deleteChatMessageByConversationId(Long conversationId, Long userId) {
        // 1. 校验消息存在
        List<AiChatMessageDO> messages = chatMessageMapper.selectListByConversationId(conversationId);
        if (CollUtil.isEmpty(messages) || ObjUtil.notEqual(messages.get(0).getUserId(), userId)) {
            throw exception(CHAT_MESSAGE_NOT_EXIST);
        }
        // 2. 执行删除
        chatMessageMapper.deleteByIds(convertList(messages, AiChatMessageDO::getId));
    }

    @Override
    public void deleteChatMessageByAdmin(Long id) {
        // 1. 校验消息存在
        AiChatMessageDO message = chatMessageMapper.selectById(id);
        if (message == null) {
            throw exception(CHAT_MESSAGE_NOT_EXIST);
        }
        // 2. 执行删除
        chatMessageMapper.deleteById(id);
    }

    @Override
    public Integer getChatMessageCount(Long conversationId) {
        return chatMessageMapper.selectCount(AiChatMessageDO::getConversationId, conversationId).intValue();
    }

    @Override
    public Map<Long, Integer> getChatMessageCountMap(Collection<Long> conversationIds) {
        return chatMessageMapper.selectCountMapByConversationId(conversationIds);
    }

    @Override
    public PageResult<AiChatMessageDO> getChatMessagePage(AiChatMessagePageReqVO pageReqVO) {
        return chatMessageMapper.selectPage(pageReqVO);
    }

    @Override
    public List<AiChatMessageDO> searchChatMessageMy(Long userId, String keyword, Integer limit) {
        if (StrUtil.isBlank(keyword)) {
            return Collections.emptyList();
        }
        return chatMessageMapper.selectListByUserIdAndContentLike(userId, keyword.trim(),
                limit != null && limit > 0 ? limit : 100);
    }

    @Override
    public Long confirmCard(Long messageId, java.util.Map<String, String> fieldValues, Long userId) {
        // 1. 校验消息存在且归属当前用户
        AiChatMessageDO message = chatMessageMapper.selectById(messageId);
        if (message == null || ObjUtil.notEqual(message.getUserId(), userId)) {
            throw exception(CHAT_MESSAGE_NOT_EXIST);
        }
        AiChatMessageCard card = message.getCard();
        if (card == null || !AiChatMessageCard.STATUS_PENDING.equals(card.getStatus())) {
            throw exception(CHAT_MESSAGE_NOT_EXIST);
        }
        // 2. 按卡片类型执行
        if (AiChatMessageCard.TYPE_USER_CREATE_FORM.equals(card.getCardType())) {
            // 校验创建用户权限（防止越权建号）
            if (!permissionApi.hasAnyPermissions(userId, "system:user:create")) {
                throw exception(CHAT_MESSAGE_NOT_EXIST);
            }
            Long newUserId = userCreateHandler.confirmCreate(fieldValues);
            // 3. 回写卡片状态，防止重复提交
            card.setStatus(AiChatMessageCard.STATUS_CONFIRMED);
            chatMessageMapper.updateById(new AiChatMessageDO().setId(messageId).setCard(card));
            return newUserId;
        }
        throw exception(CHAT_MESSAGE_NOT_EXIST);
    }
    /**
     * 会话首条消息时，异步生成会话标题（自动命名）
     *
     * 命名规则：标题为空、等于默认标题（"新对话"）或等于角色名时视为"未命名"，
     * 调用会话所绑定的对话模型，根据用户第一条提问总结生成简洁标题，例如
     * "库存产品还有什么？" -> "查询库存产品"。
     */
    private void generateConversationTitleAsync(AiChatConversationDO conversation, AiModelDO model, String firstQuestion) {
        // 1. 判断是否需要自动命名（用户手动改过标题则不再覆盖）
        String currentTitle = StrUtil.trimToEmpty(conversation.getTitle());
        boolean needRename = StrUtil.isBlank(currentTitle) || AiChatConversationDO.TITLE_DEFAULT.equals(currentTitle);
        if (!needRename && conversation.getRoleId() != null) {
            AiChatRoleDO role = chatRoleService.getChatRole(conversation.getRoleId());
            needRename = role != null && currentTitle.equals(role.getName());
        }
        if (!needRename) {
            return;
        }
        // 2. 在请求线程先捕获租户上下文，异步执行时不阻塞对话流
        Long tenantId = TenantContextHolder.getTenantId();
        CompletableFuture.runAsync(() -> TenantUtils.execute(tenantId, () -> {
            try {
                // 3. 调用对话模型生成标题（与正式对话一致，显式指定模型与参数）
                ChatModel chatModel = modalService.getChatModel(model.getId());
                String promptText = "你是会话标题生成器。请根据用户的第一条提问，总结生成一个简洁的会话标题。"
                        + "要求：不超过12个字；体现用户意图（动作+对象，如查询/统计/新增等）；"
                        + "直接输出标题本身，不要输出任何解释、引号或其他内容。\n用户提问：" + firstQuestion;
                AiPlatformEnum platform = AiPlatformEnum.validatePlatform(model.getPlatform());
                ChatOptions chatOptions = AiUtils.buildChatOptions(platform, model.getModel(), 0.3, 64);
                ChatResponse response = chatModel.call(new Prompt(promptText, chatOptions));
                String title = StrUtil.trimToEmpty(AiUtils.getChatResponseContent(response));
                // 清理可能包裹的引号和空白
                if (title.length() >= 2 && title.startsWith("\"") && title.endsWith("\"")) {
                    title = StrUtil.trim(title.substring(1, title.length() - 1));
                }
                // 模型未按格式输出时的兜底：直接截取提问关键文字
                if (StrUtil.isBlank(title) || title.length() > 20) {
                    title = firstQuestion.replaceAll("[?？!！。，,、\\s]+", "");
                    if (title.length() > 15) {
                        title = title.substring(0, 15);
                    }
                }
                // 4. 更新会话标题
                if (StrUtil.isNotBlank(title)) {
                    chatConversationMapper.updateById(new AiChatConversationDO()
                            .setId(conversation.getId()).setTitle(title));
                    log.info("[generateConversationTitle][会话({}) 自动命名: {}]", conversation.getId(), title);
                }
            } catch (Exception e) {
                log.warn("[generateConversationTitle][会话({}) 自动命名失败: {}]", conversation.getId(), e.getMessage());
            }
        }));
    }

    /**
     * 构建「新增用户」表单卡片响应：落库用户提问 + 待确认卡片，交由前端渲染表单
     */
    private AiChatMessageSendRespVO buildUserCreateCard(AiChatMessageSendReqVO sendReqVO,
            AiChatConversationDO conversation, AiModelDO model, Long userId, AiChatMessageCard card) {
        String replyText = StrUtil.blankToDefault(card.getDescription(), "已为你整理好新增用户信息，请确认后提交。");
        AiChatMessageDO userMessage = createChatMessage(conversation.getId(), null, model,
                userId, conversation.getRoleId(), MessageType.USER, sendReqVO.getContent(), sendReqVO.getUseContext(),
                null, sendReqVO.getAttachmentUrls(), null);
        AiChatMessageDO assistantMessage = createChatMessage(conversation.getId(), userMessage.getId(), model,
                userId, conversation.getRoleId(), MessageType.ASSISTANT, replyText, Boolean.TRUE.equals(sendReqVO.getUseContext()),
                null, null, null);
        assistantMessage.setCard(card);
        chatMessageMapper.updateById(new AiChatMessageDO().setId(assistantMessage.getId()).setCard(card));
        // 首条消息时，自动生成会话标题
        generateConversationTitleAsync(conversation, model, sendReqVO.getContent());
        return new AiChatMessageSendRespVO()
                .setSend(BeanUtils.toBean(userMessage, AiChatMessageSendRespVO.Message.class))
                .setReceive(BeanUtils.toBean(assistantMessage, AiChatMessageSendRespVO.Message.class)
                        .setContent(replyText).setCard(card));
    }
    /**
     * 构建敏感会话的定向提示响应：留存用户提问与提示内容，形成完整会话留痕
     */
    private AiChatMessageSendRespVO buildSensitiveRefusal(AiChatMessageSendReqVO sendReqVO,
            AiChatConversationDO conversation, AiModelDO model, Long userId,
            AiSensitiveGuard.SensitiveNotice notice) {
        // 平台定制：敏感/越权查询后台留痕
        bizDataQueryService.insertAudit(userId, sendReqVO.getContent(), "AI_SENSITIVE_REFUSAL", notice.category());
        AiChatMessageDO userMessage = createChatMessage(conversation.getId(), null, model,
                userId, conversation.getRoleId(), MessageType.USER, sendReqVO.getContent(), sendReqVO.getUseContext(),
                null, sendReqVO.getAttachmentUrls(), null);
        AiChatMessageDO assistantMessage = createChatMessage(conversation.getId(), userMessage.getId(), model,
                userId, conversation.getRoleId(), MessageType.ASSISTANT, notice.content(), Boolean.TRUE.equals(sendReqVO.getUseContext()),
                null, null, null);
        return new AiChatMessageSendRespVO()
                .setSend(BeanUtils.toBean(userMessage, AiChatMessageSendRespVO.Message.class))
                .setReceive(BeanUtils.toBean(assistantMessage, AiChatMessageSendRespVO.Message.class)
                        .setContent(notice.content()));
    }


    private int[] extractTokens(ChatResponse response) {
        try {
            var usage = response.getMetadata().getUsage();
            return new int[]{usage.getPromptTokens(), usage.getCompletionTokens()};
        } catch (Exception ex) {
            return new int[]{-1, -1};
        }
    }

}
