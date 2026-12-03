package cn.iocoder.yudao.module.ai.service.sale;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.biz.system.logger.OperateLogCommonApi;
import cn.iocoder.yudao.framework.common.biz.system.logger.dto.OperateLogCreateReqDTO;
import cn.iocoder.yudao.framework.common.enums.UserTypeEnum;
import cn.iocoder.yudao.framework.common.util.servlet.ServletUtils;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.ai.controller.admin.sale.vo.AiSaleOrderDraftContent;
import cn.iocoder.yudao.module.ai.controller.admin.sale.vo.AiSaleOrderDraftCreateReqVO;
import cn.iocoder.yudao.module.ai.controller.admin.sale.vo.AiSaleOrderDraftPageReqVO;
import cn.iocoder.yudao.module.ai.controller.admin.sale.vo.AiSaleOrderDraftPageRespVO;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.ai.controller.admin.sale.vo.AiSaleOrderDraftRespVO;
import cn.iocoder.yudao.module.ai.controller.admin.sale.vo.AiSaleOrderDraftSubmitReqVO;
import cn.iocoder.yudao.module.ai.dal.dataobject.chat.AiChatConversationDO;
import cn.iocoder.yudao.module.ai.dal.dataobject.model.AiModelDO;
import cn.iocoder.yudao.module.ai.dal.dataobject.sale.AiSaleOrderDraftDO;
import cn.iocoder.yudao.module.ai.dal.mysql.sale.AiSaleOrderDraftMapper;
import cn.iocoder.yudao.module.ai.enums.model.AiModelTypeEnum;
import cn.iocoder.yudao.module.ai.service.chat.AiChatConversationService;
import cn.iocoder.yudao.module.ai.service.model.AiModelService;
import cn.iocoder.yudao.module.ai.util.AiUtils;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.order.ErpSaleOrderSaveReqVO;
import cn.iocoder.yudao.module.erp.service.sale.ErpSaleOrderService;
import cn.iocoder.yudao.module.system.api.permission.PermissionApi;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils.getLoginUserId;
import static cn.iocoder.yudao.module.ai.enums.ErrorCodeConstants.*;

/**
 * AI 起草销售订单：自然语言 -> 草稿 -> 复用销售订单建单校验转正式单。
 *
 * 草稿只落 ai_sale_order_draft，不生成正式订单；提交时调用 ErpSaleOrderService.createSaleOrder，
 * 校验、权限、单号、事务与手工建单完全同轨。
 */
@Slf4j
@Service
public class AiSaleOrderDraftService {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String AUDIT_TYPE = "AI_SALE_ORDER_DRAFT";

    @Resource
    private AiSaleOrderDraftMapper draftMapper;
    @Resource
    private AiModelService modelService;
    @Resource
    private AiChatConversationService chatConversationService;
    @Resource
    private OperateLogCommonApi operateLogApi;
    @Resource
    private PermissionApi permissionApi;
    @Resource
    private JdbcTemplate jdbcTemplate;
    @Resource
    private ErpSaleOrderService saleOrderService;

    @Transactional(rollbackFor = Exception.class)
    public AiSaleOrderDraftRespVO createDraft(AiSaleOrderDraftCreateReqVO reqVO, Long userId) {
        // 1. 模型抽取 JSON（优先沿用来源会话模型，未传会话时用默认对话模型）
        Long modelId = resolveModelId(reqVO.getConversationId());
        AiSaleOrderDraftContent content = extract(reqVO.getContent(), modelId);
        // 2. 客户/产品匹配系统已有主数据 + 手工建单同一套校验
        resolveAndValidate(content);
        // 3. 落草稿（AI 标记，绝不生成正式订单）
        AiSaleOrderDraftDO draft = AiSaleOrderDraftDO.builder()
                .userId(userId).conversationId(reqVO.getConversationId())
                .sourceText(reqVO.getContent()).draftJson(toJson(content))
                .aiDraftFlag(1).status(0).build();
        draftMapper.insert(draft);
        // 4. 复用操作日志通道记录起草全文与快照（租户由当前上下文写入）
        recordAudit(draft.getId(), "CREATE", "AI 起草销售订单草稿", Map.of(
                "sourceText", reqVO.getContent(), "draft", content));
        return toResp(draft, content);
    }

    public AiSaleOrderDraftRespVO getDraft(Long id, Long userId) {
        AiSaleOrderDraftDO draft = getAndCheckOwner(id, userId);
        return toResp(draft, parseDraft(draft.getDraftJson()));
    }

    public PageResult<AiSaleOrderDraftPageRespVO> getDraftPage(AiSaleOrderDraftPageReqVO reqVO, Long userId) {
        boolean admin = permissionApi.hasAnyRoles(userId, "super_admin");
        PageResult<AiSaleOrderDraftDO> page = admin
                ? draftMapper.selectPageAdmin(reqVO)
                : draftMapper.selectPage(reqVO, userId);
        List<AiSaleOrderDraftPageRespVO> rows = new ArrayList<>(page.getList().size());
        for (AiSaleOrderDraftDO draft : page.getList()) {
            rows.add(toPageResp(draft));
        }
        return new PageResult<>(rows, page.getTotal());
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteDraft(Long id, Long userId) {
        AiSaleOrderDraftDO draft = getAndCheckOwner(id, userId);
        if (!Integer.valueOf(0).equals(draft.getStatus())) {
            throw exception(AI_DRAFT_DELETE_SUBMITTED);
        }
        draftMapper.deleteById(id);
        recordAudit(id, "DELETE", "删除 AI 销售订单草稿", Map.of("sourceText", draft.getSourceText()));
    }

    @Transactional(rollbackFor = Exception.class)
    public AiSaleOrderDraftRespVO.SubmitResult submitDraft(AiSaleOrderDraftSubmitReqVO reqVO, Long userId) {
        AiSaleOrderDraftDO draft = getAndCheckOwner(reqVO.getId(), userId);
        if (Integer.valueOf(1).equals(draft.getStatus()) && draft.getSubmittedOrderId() != null) {
            return submitResult(draft.getId(), draft.getSubmittedOrderId(), true);
        }
        AiSaleOrderDraftContent aiContent = parseDraft(draft.getDraftJson());
        AiSaleOrderDraftContent humanContent = applyHumanChanges(aiContent, reqVO);
        // diff 记录：字段名、AI 值、人工值
        String diff = buildDiff(aiContent, humanContent);
        // 抢占提交（0 -> 2），防并发生成两张正式单
        if (draftMapper.claimSubmit(draft.getId()) == 0) {
            AiSaleOrderDraftDO latest = draftMapper.selectById(draft.getId());
            if (latest != null && Integer.valueOf(1).equals(latest.getStatus()) && latest.getSubmittedOrderId() != null) {
                return submitResult(latest.getId(), latest.getSubmittedOrderId(), true);
            }
            throw exception(AI_DRAFT_ALREADY_SUBMITTING);
        }
        // 复用销售订单 create：同一套校验、权限、单号、事务
        Long orderId = saleOrderService.createSaleOrder(buildSaleOrderReq(humanContent));
        // 草稿提交生成的正式单由服务端置 AI 来源标记（手工建单不受影响）
        saleOrderService.markAiDraft(orderId);
        draftMapper.markSubmitted(draft.getId(), orderId, diff);
        recordAudit(draft.getId(), "SUBMIT", "AI 草稿提交为正式销售订单", Map.of(
                "orderId", orderId, "diff", diff));
        return submitResult(draft.getId(), orderId, false);
    }

    // ==================== 抽取与主数据匹配 ====================

    private Long resolveModelId(Long conversationId) {
        if (conversationId != null) {
            AiChatConversationDO conversation = chatConversationService.getChatConversation(conversationId);
            if (conversation != null && conversation.getModelId() != null) {
                return conversation.getModelId();
            }
        }
        return modelService.getRequiredDefaultModel(AiModelTypeEnum.CHAT.getType()).getId();
    }

    private AiSaleOrderDraftContent extract(String content, Long modelId) {
        try {
            AiModelDO model = modelService.getModel(modelId);
            ChatModel chatModel = modelService.getChatModel(model.getId());
            String promptText = "你是销售订单信息抽取器。请从用户原话中抽取客户、产品行、备注，严格只输出 JSON，不要解释。\n"
                    + "JSON 格式：{\"customerName\":\"客户全称\",\"items\":[{\"productName\":\"产品名称或编码\","
                    + "\"count\":1,\"price\":100}],\"remark\":\"备注\"}\n"
                    + "规则：客户和产品必须使用原话中出现的名称；数量/单价为数字；缺失字段用空字符串或 0，不要编造。\n"
                    + "用户原话：" + content;
            ChatOptions options = AiUtils.buildChatOptions(
                    AiPlatformEnumHolder.validate(model.getPlatform()), model.getModel(), 0.0, 1024);
            ChatResponse response = chatModel.call(new Prompt(promptText, options));
            String text = AiUtils.getChatResponseContent(response);
            if (StrUtil.isBlank(text)) {
                throw exception(AI_DRAFT_EXTRACT_FAIL);
            }
            return parseModelJson(text);
        } catch (cn.iocoder.yudao.framework.common.exception.ServiceException ex) {
            throw ex;
        } catch (Exception ex) {
            log.warn("[extract][AI 草稿抽取失败]", ex);
            throw exception(AI_DRAFT_EXTRACT_FAIL);
        }
    }

    private AiSaleOrderDraftContent parseModelJson(String text) {
        try {
            int start = text.indexOf('{');
            int end = text.lastIndexOf('}');
            if (start < 0 || end <= start) {
                throw exception(AI_DRAFT_EXTRACT_FAIL);
            }
            JsonNode node = MAPPER.readTree(text.substring(start, end + 1));
            AiSaleOrderDraftContent content = new AiSaleOrderDraftContent();
            content.setCustomerName(node.path("customerName").asText(null));
            content.setRemark(node.path("remark").asText(null));
            for (JsonNode itemNode : node.path("items")) {
                AiSaleOrderDraftContent.Item item = new AiSaleOrderDraftContent.Item();
                item.setProductName(itemNode.path("productName").asText(null));
                item.setCount(itemNode.hasNonNull("count") ? itemNode.get("count").decimalValue() : null);
                item.setPrice(itemNode.hasNonNull("price") ? itemNode.get("price").decimalValue() : null);
                content.getItems().add(item);
            }
            return content;
        } catch (cn.iocoder.yudao.framework.common.exception.ServiceException ex) {
            throw ex;
        } catch (Exception ex) {
            throw exception(AI_DRAFT_EXTRACT_FAIL);
        }
    }

    private void resolveAndValidate(AiSaleOrderDraftContent content) {
        if (StrUtil.isBlank(content.getCustomerName())) {
            throw exception(AI_DRAFT_CUSTOMER_NOT_FOUND, "");
        }
        resolveCustomer(content, content.getCustomerName());
        if (content.getItems() == null || content.getItems().isEmpty()) {
            throw exception(AI_DRAFT_EMPTY_ITEMS);
        }
        for (AiSaleOrderDraftContent.Item item : content.getItems()) {
            resolveProduct(item);
        }
        // 与手工建单同一套校验（数量/金额/客户/账户/销售员/表头总额）
        saleOrderService.validateSaleOrderForDraft(buildSaleOrderReq(content));
    }

    private void resolveCustomer(AiSaleOrderDraftContent content, String name) {
        Long tenantId = TenantContextHolder.getRequiredTenantId();
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT id, name FROM erp_customer WHERE tenant_id = ? AND deleted = 0 " +
                        "AND (name = ? OR name LIKE ?) ORDER BY (name = ?) DESC, id ASC LIMIT 2",
                tenantId, name, "%" + name + "%", name);
        if (rows.isEmpty()) {
            throw exception(AI_DRAFT_CUSTOMER_NOT_FOUND, name);
        }
        if (rows.size() > 1 && !name.equals(String.valueOf(rows.get(0).get("name")))) {
            throw exception(AI_DRAFT_CUSTOMER_AMBIGUOUS, name);
        }
        content.setCustomerId(((Number) rows.get(0).get("id")).longValue());
        content.setCustomerName(String.valueOf(rows.get(0).get("name")));
    }

    private void resolveProduct(AiSaleOrderDraftContent.Item item) {
        if (StrUtil.isBlank(item.getProductName())) {
            throw exception(AI_DRAFT_PRODUCT_NOT_FOUND, "");
        }
        Long tenantId = TenantContextHolder.getRequiredTenantId();
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT id, name, unit_id FROM erp_product WHERE tenant_id = ? AND deleted = 0 " +
                        "AND (name = ? OR bar_code = ? OR name LIKE ? OR bar_code LIKE ?) " +
                        "ORDER BY (name = ? OR bar_code = ?) DESC, id ASC LIMIT 2",
                tenantId, item.getProductName(), item.getProductName(),
                "%" + item.getProductName() + "%", "%" + item.getProductName() + "%",
                item.getProductName(), item.getProductName());
        if (rows.isEmpty()) {
            throw exception(AI_DRAFT_PRODUCT_NOT_FOUND, item.getProductName());
        }
        if (rows.size() > 1 && !item.getProductName().equals(String.valueOf(rows.get(0).get("name")))) {
            throw exception(AI_DRAFT_PRODUCT_AMBIGUOUS, item.getProductName());
        }
        Map<String, Object> row = rows.get(0);
        item.setProductId(((Number) row.get("id")).longValue());
        item.setProductName(String.valueOf(row.get("name")));
        item.setProductUnitId(row.get("unit_id") != null ? ((Number) row.get("unit_id")).longValue() : null);
    }

    private ErpSaleOrderSaveReqVO buildSaleOrderReq(AiSaleOrderDraftContent content) {
        ErpSaleOrderSaveReqVO reqVO = new ErpSaleOrderSaveReqVO();
        reqVO.setCustomerId(content.getCustomerId());
        reqVO.setOrderTime(LocalDateTime.now());
        reqVO.setDiscountPercent(BigDecimal.ZERO);
        reqVO.setRemark(content.getRemark());
        List<ErpSaleOrderSaveReqVO.Item> items = new ArrayList<>();
        for (AiSaleOrderDraftContent.Item source : content.getItems()) {
            ErpSaleOrderSaveReqVO.Item item = new ErpSaleOrderSaveReqVO.Item();
            item.setProductId(source.getProductId());
            item.setProductUnitId(source.getProductUnitId());
            item.setCount(source.getCount());
            item.setProductPrice(source.getPrice());
            items.add(item);
        }
        reqVO.setItems(items);
        return reqVO;
    }

    // ==================== 人工修改 / 归属 / 审计 ====================

    private AiSaleOrderDraftContent applyHumanChanges(AiSaleOrderDraftContent ai,
                                                      AiSaleOrderDraftSubmitReqVO reqVO) {
        AiSaleOrderDraftContent human = parseDraft(toJson(ai));
        if (reqVO.getCustomerId() != null) {
            human.setCustomerId(reqVO.getCustomerId());
            if (StrUtil.isNotBlank(reqVO.getCustomerName())) {
                human.setCustomerName(reqVO.getCustomerName());
            }
        } else if (StrUtil.isNotBlank(reqVO.getCustomerName())) {
            resolveCustomer(human, reqVO.getCustomerName());
        }
        if (reqVO.getRemark() != null) {
            human.setRemark(reqVO.getRemark());
        }
        if (reqVO.getItems() != null && !reqVO.getItems().isEmpty()) {
            List<AiSaleOrderDraftContent.Item> items = new ArrayList<>();
            for (AiSaleOrderDraftSubmitReqVO.Item change : reqVO.getItems()) {
                AiSaleOrderDraftContent.Item item = new AiSaleOrderDraftContent.Item();
                item.setProductId(change.getProductId());
                item.setProductName(change.getProductName());
                item.setProductUnitId(change.getProductUnitId());
                item.setCount(change.getCount());
                item.setPrice(change.getPrice());
                if (item.getProductId() == null) {
                    resolveProduct(item);
                }
                items.add(item);
            }
            human.setItems(items);
        }
        return human;
    }

    private String buildDiff(AiSaleOrderDraftContent ai, AiSaleOrderDraftContent human) {
        List<Map<String, Object>> diffs = new ArrayList<>();
        addDiff(diffs, "customerId", ai.getCustomerId(), human.getCustomerId());
        addDiff(diffs, "remark", ai.getRemark(), human.getRemark());
        int max = Math.max(ai.getItems() == null ? 0 : ai.getItems().size(),
                human.getItems() == null ? 0 : human.getItems().size());
        for (int i = 0; i < max; i++) {
            AiSaleOrderDraftContent.Item aiItem = ai.getItems() != null && i < ai.getItems().size() ? ai.getItems().get(i) : null;
            AiSaleOrderDraftContent.Item humanItem = human.getItems() != null && i < human.getItems().size() ? human.getItems().get(i) : null;
            addDiff(diffs, "items[" + i + "].productId", aiItem != null ? aiItem.getProductId() : null,
                    humanItem != null ? humanItem.getProductId() : null);
            addDiff(diffs, "items[" + i + "].count", aiItem != null ? aiItem.getCount() : null,
                    humanItem != null ? humanItem.getCount() : null);
            addDiff(diffs, "items[" + i + "].price", aiItem != null ? aiItem.getPrice() : null,
                    humanItem != null ? humanItem.getPrice() : null);
        }
        try {
            return MAPPER.writeValueAsString(diffs);
        } catch (Exception ex) {
            return "[]";
        }
    }

    private static void addDiff(List<Map<String, Object>> diffs, String field, Object ai, Object human) {
        String aiText = ai == null ? null : String.valueOf(ai);
        String humanText = human == null ? null : String.valueOf(human);
        if (!java.util.Objects.equals(aiText, humanText)) {
            Map<String, Object> diff = new LinkedHashMap<>();
            diff.put("field", field);
            diff.put("aiValue", ai);
            diff.put("humanValue", human);
            diffs.add(diff);
        }
    }

    private AiSaleOrderDraftDO getAndCheckOwner(Long id, Long userId) {
        AiSaleOrderDraftDO draft = draftMapper.selectById(id);
        if (draft == null) {
            throw exception(AI_DRAFT_NOT_EXISTS);
        }
        if (!java.util.Objects.equals(draft.getUserId(), userId)
                && !permissionApi.hasAnyRoles(userId, "super_admin")) {
            recordAudit(draft.getId(), "DENY", "越权访问 AI 销售订单草稿", Map.of("userId", userId));
            throw exception(AI_DRAFT_FORBIDDEN);
        }
        return draft;
    }

    private void recordAudit(Long draftId, String subType, String action, Map<String, Object> extra) {
        try {
            OperateLogCreateReqDTO dto = new OperateLogCreateReqDTO();
            dto.setUserId(getLoginUserId());
            dto.setUserType(UserTypeEnum.ADMIN.getValue());
            dto.setType(AUDIT_TYPE);
            dto.setSubType(subType);
            dto.setBizId(draftId);
            dto.setAction(action);
            dto.setExtra(toJson(extra));
            dto.setRequestMethod("AI");
            dto.setRequestUrl("/ai/sale-order/draft");
            try {
                var request = ServletUtils.getRequest();
                dto.setUserIp(request != null ? ServletUtils.getClientIP(request) : "127.0.0.1");
                dto.setUserAgent(request != null ? ServletUtils.getUserAgent(request) : "AI");
            } catch (Exception ex) {
                dto.setUserIp("127.0.0.1");
                dto.setUserAgent("AI");
            }
            operateLogApi.createOperateLogAsync(dto);
        } catch (Exception ex) {
            log.warn("[recordAudit][AI 草稿审计写入失败 draft({}) subType({})]", draftId, subType, ex);
        }
    }

    private AiSaleOrderDraftPageRespVO toPageResp(AiSaleOrderDraftDO draft) {
        AiSaleOrderDraftPageRespVO vo = new AiSaleOrderDraftPageRespVO();
        vo.setId(draft.getId());
        vo.setCreateTime(draft.getCreateTime());
        vo.setStatus(draft.getStatus());
        vo.setSubmittedOrderId(draft.getSubmittedOrderId());
        if (draft.getSubmittedOrderId() != null) {
            var order = saleOrderService.getSaleOrder(draft.getSubmittedOrderId());
            vo.setSubmittedOrderNo(order != null ? order.getNo() : null);
        }
        vo.setSourceSummary(StrUtil.maxLength(StrUtil.blankToDefault(draft.getSourceText(), ""), 100));
        try {
            AiSaleOrderDraftContent content = parseDraft(draft.getDraftJson());
            vo.setCustomerId(content.getCustomerId());
            vo.setCustomerName(content.getCustomerName());
            vo.setItemCount(content.getItems() != null ? content.getItems().size() : 0);
            BigDecimal total = BigDecimal.ZERO;
            if (content.getItems() != null) {
                for (AiSaleOrderDraftContent.Item item : content.getItems()) {
                    if (item.getCount() != null && item.getPrice() != null) {
                        total = total.add(item.getCount().multiply(item.getPrice()));
                    }
                }
            }
            vo.setTotalAmount(total);
        } catch (Exception ex) {
            vo.setItemCount(0);
            vo.setTotalAmount(BigDecimal.ZERO);
        }
        return vo;
    }

    private AiSaleOrderDraftContent parseDraft(String json) {
        try {
            return MAPPER.readValue(json, AiSaleOrderDraftContent.class);
        } catch (Exception ex) {
            throw exception(AI_DRAFT_EXTRACT_FAIL);
        }
    }

    private AiSaleOrderDraftRespVO toResp(AiSaleOrderDraftDO draft, AiSaleOrderDraftContent content) {
        AiSaleOrderDraftRespVO resp = new AiSaleOrderDraftRespVO();
        resp.setId(draft.getId());
        resp.setSourceText(draft.getSourceText());
        resp.setAiDraftFlag(draft.getAiDraftFlag());
        resp.setStatus(draft.getStatus());
        resp.setSubmittedOrderId(draft.getSubmittedOrderId());
        resp.setContent(content);
        return resp;
    }

    private AiSaleOrderDraftRespVO.SubmitResult submitResult(Long draftId, Long orderId, boolean duplicated) {
        AiSaleOrderDraftRespVO.SubmitResult result = new AiSaleOrderDraftRespVO.SubmitResult();
        result.setDraftId(draftId);
        result.setOrderId(orderId);
        if (orderId != null) {
            var order = saleOrderService.getSaleOrder(orderId);
            result.setOrderNo(order != null ? order.getNo() : null);
        }
        result.setDuplicated(duplicated);
        return result;
    }

    private static String toJson(Object value) {
        try {
            return MAPPER.writeValueAsString(value);
        } catch (Exception ex) {
            throw exception(AI_DRAFT_EXTRACT_FAIL);
        }
    }

    /** 避免额外 import：校验平台枚举。 */
    private static final class AiPlatformEnumHolder {
        private static cn.iocoder.yudao.module.ai.enums.model.AiPlatformEnum validate(String platform) {
            return cn.iocoder.yudao.module.ai.enums.model.AiPlatformEnum.validatePlatform(platform);
        }
    }
}