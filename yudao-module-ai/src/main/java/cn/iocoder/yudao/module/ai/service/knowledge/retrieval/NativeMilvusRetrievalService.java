package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDO;
import cn.iocoder.yudao.module.ai.framework.retrieval.MilvusNativeProperties;
import cn.iocoder.yudao.module.ai.service.knowledge.permission.AuthorizedKnowledge;
import cn.iocoder.yudao.module.ai.service.model.AiModelService;
import io.milvus.client.MilvusServiceClient;
import io.milvus.common.clientenum.ConsistencyLevelEnum;
import io.milvus.exception.MilvusException;
import io.milvus.grpc.DataType;
import io.milvus.param.ConnectParam;
import io.milvus.param.IndexType;
import io.milvus.param.MetricType;
import io.milvus.param.R;
import io.milvus.param.RpcStatus;
import io.milvus.param.collection.*;
import io.milvus.param.alias.CreateAliasParam;
import io.milvus.param.alias.AlterAliasParam;
import io.milvus.param.dml.InsertParam;
import io.milvus.param.dml.SearchParam;
import io.milvus.param.index.CreateIndexParam;
import io.milvus.response.SearchResultsWrapper;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 原生 Milvus 向量检索（任务 4）：固定 schema、确定性主键、过滤在 topK 之前、读只走别名。
 *
 * <p>与框架封装路径的区别：
 * <ul>
 *   <li>直接读 {@code R.getStatus()} 细分服务端错误（限流/鉴权/非法参数），关闭 ISSUE-110 的“未知归并”口径；</li>
 *   <li>schema 显式带 tenant_id / dept_all / dept_ids / perm_version，过滤表达式由统一 filter builder 生成；</li>
 *   <li>**失败不静默回退**：任何失败都按 infra 契约上抛，由上层三态裁决。</li>
 * </ul>
 */
@Slf4j
@Service
public class NativeMilvusRetrievalService {

    static final String FIELD_ID = "id";
    static final String FIELD_VECTOR = "vector";
    static final String FIELD_TENANT = "tenant_id";
    static final String FIELD_KNOWLEDGE = "knowledge_id";
    static final String FIELD_DEPT_ALL = "dept_all";
    static final String FIELD_DEPT_IDS = "dept_ids";
    static final String FIELD_PERM = "perm_version";
    static final String FIELD_STATUS = "status";

    @Resource
    private MilvusNativeProperties properties;
    @Resource
    private AiModelService modelService;

    private volatile MilvusServiceClient client;
    private volatile boolean ready = false;

    @PostConstruct
    public void init() {
        properties.validate();
        try {
            client = new MilvusServiceClient(ConnectParam.newBuilder()
                    .withHost(properties.getHost()).withPort(properties.getPort()).build());
            ready = true;
            log.info("[NativeMilvus] 客户端就绪 {}:{} alias={}", properties.getHost(), properties.getPort(),
                    properties.getAlias());
        } catch (Exception ex) {
            // 不静默回退：保持 ready=false，检索调用会抛 INFRA
            log.error("[NativeMilvus][初始化失败，检索将按 INFRA 失败，不回退 simple] err={}", ex.toString());
        }
    }

    @PreDestroy
    public void close() {
        try {
            if (client != null) {
                client.close();
            }
        } catch (Exception ignored) {
        }
    }

    public boolean isReady() {
        return ready && client != null;
    }

    /** 复用同一 SDK 客户端（重建服务用；不新建连接、不改变读路径） */
    public MilvusServiceClient client() {
        return client;
    }

    /** 建集合（固定 schema，确定性主键 id=segment_id）与索引 */
    public void ensureCollection(String collection) throws Exception {
        requireClient();
        R<Boolean> has = client.hasCollection(HasCollectionParam.newBuilder().withCollectionName(collection).build());
        if (Boolean.TRUE.equals(has.getData())) {
            return;
        }
        FieldType id = FieldType.newBuilder().withName(FIELD_ID).withDataType(DataType.Int64)
                .withPrimaryKey(true).withAutoID(false).build();
        FieldType vector = FieldType.newBuilder().withName(FIELD_VECTOR).withDataType(DataType.FloatVector)
                .withDimension(properties.getDimension()).build();
        FieldType tenant = FieldType.newBuilder().withName(FIELD_TENANT).withDataType(DataType.Int64).build();
        FieldType knowledge = FieldType.newBuilder().withName(FIELD_KNOWLEDGE).withDataType(DataType.Int64).build();
        FieldType deptAll = FieldType.newBuilder().withName(FIELD_DEPT_ALL).withDataType(DataType.Bool).build();
        FieldType deptIds = FieldType.newBuilder().withName(FIELD_DEPT_IDS).withDataType(DataType.Array)
                .withElementType(DataType.Int64).withMaxCapacity(64).build();
        FieldType perm = FieldType.newBuilder().withName(FIELD_PERM).withDataType(DataType.Int64).build();
        FieldType status = FieldType.newBuilder().withName(FIELD_STATUS).withDataType(DataType.Int64).build();
        CollectionSchemaParam schema = CollectionSchemaParam.newBuilder()
                .withEnableDynamicField(false)
                .addFieldType(id).addFieldType(vector).addFieldType(tenant).addFieldType(knowledge)
                .addFieldType(deptAll).addFieldType(deptIds).addFieldType(perm).addFieldType(status).build();
        R<RpcStatus> created = client.createCollection(CreateCollectionParam.newBuilder()
                .withCollectionName(collection).withSchema(schema).build());
        checkStatus(created, "createCollection");
        R<RpcStatus> index = client.createIndex(CreateIndexParam.newBuilder()
                .withCollectionName(collection).withFieldName(FIELD_VECTOR)
                .withIndexType(IndexType.valueOf(properties.getIndexType()))
                .withMetricType(MetricType.valueOf(properties.getMetricType()))
                .withExtraParam("{}").build());
        checkStatus(index, "createIndex");
        log.info("[NativeMilvus] 集合与索引已创建 collection={}", collection);
    }

    /** 建/改别名（读路径只认别名） */
    public void ensureAlias(String collection, String alias) throws Exception {
        requireClient();
        R<RpcStatus> created = client.createAlias(CreateAliasParam.newBuilder()
                .withCollectionName(collection).withAlias(alias).build());
        if (created.getStatus() != 0) {
            // 已存在则改指向
            R<RpcStatus> altered = client.alterAlias(AlterAliasParam.newBuilder()
                    .withCollectionName(collection).withAlias(alias).build());
            checkStatus(altered, "alterAlias");
        }
    }

    public void load(String collection) throws Exception {
        requireClient();
        R<RpcStatus> load = client.loadCollection(LoadCollectionParam.newBuilder()
                .withCollectionName(collection).withSyncLoad(true)
                .withSyncLoadWaitingTimeout(properties.getLoadTimeoutSeconds()).build());
        checkStatus(load, "loadCollection");
    }

    /** 写入/覆盖一条（确定性主键 upsert） */
    public void upsert(long segmentId, List<Float> vector, long tenantId, long knowledgeId, boolean deptAll,
                       List<Long> deptIds, long permVersion, long status) throws Exception {
        requireClient();
        List<InsertParam.Field> fields = new ArrayList<>();
        fields.add(new InsertParam.Field(FIELD_ID, List.of(segmentId)));
        fields.add(new InsertParam.Field(FIELD_VECTOR, List.of(vector)));
        fields.add(new InsertParam.Field(FIELD_TENANT, List.of(tenantId)));
        fields.add(new InsertParam.Field(FIELD_KNOWLEDGE, List.of(knowledgeId)));
        fields.add(new InsertParam.Field(FIELD_DEPT_ALL, List.of(deptAll)));
        fields.add(new InsertParam.Field(FIELD_DEPT_IDS, List.of(deptIds)));
        fields.add(new InsertParam.Field(FIELD_PERM, List.of(permVersion)));
        fields.add(new InsertParam.Field(FIELD_STATUS, List.of(status)));
        R<io.milvus.grpc.MutationResult> result = client.upsert(io.milvus.param.dml.UpsertParam.newBuilder()
                .withCollectionName(properties.getAlias())
                .withFields(fields)
                .build());
        checkStatus(result, "upsert");
    }

    /** 检索：过滤（tenant/knowledge/部门/版本/状态）在 topK 之前生效 */
    public List<RetrievalHit> search(AuthorizedKnowledge authorized, String query, int topK) throws Exception {
        requireClient();
        AiKnowledgeDO knowledge = authorized.knowledge();
        EmbeddingModel embeddingModel = modelService.getEmbeddingModel(knowledge.getEmbeddingModelId());
        List<Float> vector = toFloats(embeddingModel.embed(query));
        String expr = buildExpr(authorized);
        SearchParam param = SearchParam.newBuilder()
                .withCollectionName(properties.getAlias())
                .withVectorFieldName(FIELD_VECTOR)
                .withVectors(List.of(vector))
                .withTopK(topK)
                .withMetricType(MetricType.valueOf(properties.getMetricType()))
                .withExpr(expr)
                .withConsistencyLevel(ConsistencyLevelEnum.valueOf(properties.getConsistencyLevel().toUpperCase(java.util.Locale.ROOT)))
                .withOutFields(List.of(FIELD_KNOWLEDGE))
                .build();
        R<io.milvus.grpc.SearchResults> result = client.search(param);
        checkStatus(result, "search");
        SearchResultsWrapper wrapper = new SearchResultsWrapper(result.getData().getResults());
        List<RetrievalHit> hits = new ArrayList<>();
        int rank = 1;
        for (int i = 0; i < wrapper.getIDScore(0).size(); i++) {
            long id = Long.parseLong(String.valueOf(wrapper.getIDScore(0).get(i).getLongID()));
            double score = wrapper.getIDScore(0).get(i).getScore();
            hits.add(new RetrievalHit(id, score, rank++, "VECTOR_NATIVE"));
        }
        return hits;
    }

    /**
     * 统一 filter builder 的产物 → 原生表达式（字段名用本集合 schema 的真实列名，
     * 与 Spring AI 集合的 tenant/knowledge/perm 简写在语义上一一对应）。
     */
    public String buildExpr(AuthorizedKnowledge authorized) {
        cn.iocoder.yudao.module.ai.service.knowledge.permission.KnowledgeFilter f = authorized.filter();
        StringBuilder sb = new StringBuilder();
        sb.append(FIELD_TENANT).append(" == ").append(f.getTenantId());
        sb.append(" and ").append(FIELD_KNOWLEDGE).append(" == ").append(f.getKnowledgeId());
        sb.append(" and ").append(FIELD_PERM).append(" == ").append(f.getPermissionVersion());
        if (f.isDeptAll()) {
            sb.append(" and ").append(FIELD_DEPT_ALL).append(" == true");
        } else {
            String depts = f.getDeptIds().stream()
                    .map(d -> "ARRAY_CONTAINS(" + FIELD_DEPT_IDS + ", " + d + ")")
                    .collect(java.util.stream.Collectors.joining(" or "));
            sb.append(" and (").append(depts).append(")");
        }
        sb.append(" and ").append(FIELD_STATUS).append(" == 0");
        return sb.toString();
    }

    /** 服务端状态码细分（关闭 ISSUE-110 的“未知归并”）：限流/鉴权/非法参数/其余 */
    static RetrievalInfraCode classifyStatus(int status) {
        io.milvus.grpc.ErrorCode code = io.milvus.grpc.ErrorCode.forNumber(status);
        if (code == null) {
            return RetrievalInfraCode.INFRA_UNAVAILABLE;
        }
        return switch (code) {
            case RateLimit -> RetrievalInfraCode.ENGINE_RATE_LIMITED;
            case PermissionDenied -> RetrievalInfraCode.ENGINE_AUTH_FAILED;
            case IllegalArgument, IllegalDimension, IllegalIndexType, IllegalCollectionName, IllegalTOPK,
                 IllegalRowRecord, IllegalVectorID, IllegalSearchResult, IllegalMetricType ->
                    RetrievalInfraCode.ENGINE_BAD_RESPONSE;
            default -> RetrievalInfraCode.INFRA_UNAVAILABLE;
        };
    }

    private void checkStatus(R<?> result, String operation) throws Exception {
        if (result == null) {
            throw new RetrievalEngineException(RetrievalInfraCode.INFRA_UNAVAILABLE, operation + ": null result");
        }
        if (result.getStatus() != 0) {
            int status = result.getStatus();
            String serverMessage = result.getMessage();
            RetrievalInfraCode code = classifyStatus(status);
            InfraCause cause = switch (code) {
                case ENGINE_RATE_LIMITED -> InfraCause.RATE_LIMITED;
                case ENGINE_AUTH_FAILED -> InfraCause.AUTH_FAILED;
                case ENGINE_BAD_RESPONSE -> InfraCause.BAD_RESPONSE;
                default -> InfraCause.SERVER_ERROR;
            };
            log.error("[NativeMilvus][{} 失败] status={} code={} cause={} msg={}", operation, status, code, cause,
                    serverMessage);
            throw new RetrievalEngineException(code, operation + " status=" + status
                    + " (" + (io.milvus.grpc.ErrorCode.forNumber(status)) + ") msg=" + serverMessage);
        }
        if (result.getException() != null) {
            // 异常链上无状态号时，交给分类器按类型判定（MilvusException → 现有分支）
            throw new RetrievalEngineException(RetrievalInfraCode.INFRA_UNAVAILABLE,
                    operation + " exception: " + result.getException());
        }
    }

    private void requireClient() throws Exception {
        if (!isReady()) {
            // 不静默回退 simple：按 infra 契约失败
            throw new RetrievalEngineException(RetrievalInfraCode.INFRA_UNAVAILABLE,
                    "native milvus client not ready");
        }
    }

    private static List<Float> toFloats(float[] values) {
        List<Float> list = new ArrayList<>(values.length);
        for (float v : values) {
            list.add(v);
        }
        return list;
    }
}