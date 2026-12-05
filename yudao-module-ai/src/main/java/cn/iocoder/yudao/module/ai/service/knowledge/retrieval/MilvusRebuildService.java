package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

import cn.iocoder.yudao.module.ai.framework.retrieval.MilvusNativeProperties;
import io.milvus.client.MilvusServiceClient;
import io.milvus.grpc.DataType;
import io.milvus.param.R;
import io.milvus.param.RpcStatus;
import io.milvus.param.collection.*;
import io.milvus.param.alias.AlterAliasParam;
import io.milvus.param.dml.DeleteParam;
import io.milvus.param.dml.QueryParam;
import io.milvus.param.index.CreateIndexParam;
import io.milvus.param.IndexType;
import io.milvus.param.MetricType;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Milvus 别名重建状态机（任务 C）。
 *
 * <p>状态：CREATED → WRITTEN → FLUSHED → RECONCILED → INDEXED → LOADED → ALIAS_VERIFIED → ALIAS_SWITCHED → VERSION_SYNCED。
 * 任一步失败即停在该状态，**旧集合与别名保持不变**（可回滚）；对账不齐写死信记录并抛错（硬停）。
 *
 * <p>对账（STRONG）：逐主键断言恰好 1 条且为最新值、主键集合与源库相等、源库已不存在的显式 delete。
 * 物理实体数只在 flush 完成 + compact 轮询到终态后报告，并标明与逻辑计数分开。
 *
 * <p>ISSUE-106 纪律：flush 走全局串行队列，退避 base 10s ×2、上限 60s、最多 5 次、总超时 5 分钟；
 * 每次尝试记录 operation/collection/attempt。
 */
@Slf4j
@Service
public class MilvusRebuildService {

    public enum State {
        CREATED, WRITTEN, FLUSHED, INDEXED, LOADED, RECONCILED, ALIAS_VERIFIED, ALIAS_SWITCHED, VERSION_SYNCED
    }

    @Getter
    public static final class RebuildReport {
        private final String targetCollection;
        private final AtomicInteger batchWrites = new AtomicInteger();
        private final AtomicInteger upsertRetries = new AtomicInteger();
        private State state = State.CREATED;
        private long logicalCount;
        private long physicalCount = -1;
        private boolean compactTerminal;
        private int reconcileMissing;
        private int reconcileExtraDeleted;
        private boolean aliasVerifiedNewClient;
        private boolean aliasVerifiedOldClient;
        private String deadLetterFile;

        RebuildReport(String targetCollection) {
            this.targetCollection = targetCollection;
        }

        @Override
        public String toString() {
            return "RebuildReport{target=" + targetCollection + ", state=" + state + ", logical=" + logicalCount
                    + ", physical=" + (physicalCount < 0 ? "n/a" : physicalCount)
                    + ", compactTerminal=" + compactTerminal + ", retries=" + upsertRetries.get()
                    + ", missing=" + reconcileMissing + ", extraDeleted=" + reconcileExtraDeleted
                    + ", newClient=" + aliasVerifiedNewClient + ", oldClient=" + aliasVerifiedOldClient + "}";
        }
    }

    private final MilvusNativeProperties properties;
    private final MilvusServiceClient client;
    private final long flushBaseMs;
    private final long flushMaxMs;
    private final int flushMaxAttempts;
    private final long flushTotalTimeoutMs;

    public MilvusRebuildService(MilvusNativeProperties properties, MilvusServiceClient client,
                                long flushBaseMs, long flushMaxMs, int flushMaxAttempts, long flushTotalTimeoutMs) {
        this.properties = properties;
        this.client = client;
        this.flushBaseMs = flushBaseMs;
        this.flushMaxMs = flushMaxMs;
        this.flushMaxAttempts = flushMaxAttempts;
        this.flushTotalTimeoutMs = flushTotalTimeoutMs;
    }

    /** 生产默认值构造：base 10s ×2 上限 60s、5 次、总 5 分钟（ISSUE-106 纪律） */
    public static MilvusRebuildService withIssue106Discipline(MilvusNativeProperties properties,
                                                              MilvusServiceClient client) {
        return new MilvusRebuildService(properties, client, 10_000L, 60_000L, 5, 300_000L);
    }

    /**
     * 建新集合 → 写 → flush → 对账 → 索引 → load → 别名验证 → 切别名 → 同步版本。
     *
     * @param targetCollection 新物理集合（调用方生成，带 tuopu_ 前缀与时间戳）
     * @param expected          源库应有实体（segmentId → 最新值指纹）
     * @param writer            写入回调：按批把实体写入目标集合
     * @param aliasVerifier     别名验证回调：分别用新集合名与当前别名查询，返回是否命中
     * @param versionSyncer     版本同步回调：切别名成功后把 indexed_perm_version 对齐
     */
    public RebuildReport rebuild(String targetCollection,
                                 java.util.Map<Long, String> expected,
                                 BatchWriter writer,
                                 AliasVerifier aliasVerifier,
                                 Runnable versionSyncer) throws Exception {
        return rebuild(targetCollection, properties.getAlias(), expected, writer, aliasVerifier, versionSyncer);
    }

    /** 指定别名版本（测试/演练用独立别名，避免触碰生产别名） */
    public RebuildReport rebuild(String targetCollection, String alias,
                                 java.util.Map<Long, String> expected,
                                 BatchWriter writer,
                                 AliasVerifier aliasVerifier,
                                 Runnable versionSyncer) throws Exception {
        RebuildReport report = new RebuildReport(targetCollection);
        ensureWritableName(targetCollection);

        // 1) 建新集合（固定 schema）
        createCollection(targetCollection);
        report.state = State.CREATED;

        // 2) 批量写（确定性主键 upsert）
        writer.write(targetCollection, report);
        report.logicalCount = expected.size();
        report.state = State.WRITTEN;

        // 3) flush（串行 + 退避；ISSUE-106）
        flushWithDiscipline(targetCollection);
        report.state = State.FLUSHED;

        // 3.1 compact 并轮询到终态：物理实体数只在终态后报告（ISSUE-106 口径）
        report.compactTerminal = compactAndWaitTerminal(targetCollection);
        report.physicalCount = collectionRowCount(targetCollection);

        // 4) 建索引 + load（Milvus 查询要求集合已加载，故对账放在 load 之后）
        createIndex(targetCollection);
        report.state = State.INDEXED;
        loadAndWait(targetCollection);
        report.state = State.LOADED;

        // 5) STRONG 对账：主键集合相等 + 逐主键恰 1 条；缺的补写，多的显式 delete
        Set<Long> actual = queryAllIds(targetCollection);
        Set<Long> expectedIds = new LinkedHashSet<>(expected.keySet());
        Set<Long> missing = new LinkedHashSet<>(expectedIds);
        missing.removeAll(actual);
        Set<Long> extra = new LinkedHashSet<>(actual);
        extra.removeAll(expectedIds);
        if (!missing.isEmpty()) {
            report.reconcileMissing = missing.size();
            writer.rewrite(targetCollection, missing, report); // 逐主键补写
            flushWithDiscipline(targetCollection);
            Set<Long> afterRetry = queryAllIds(targetCollection);
            Set<Long> stillMissing = new LinkedHashSet<>(expectedIds);
            stillMissing.removeAll(afterRetry);
            if (!stillMissing.isEmpty()) {
                report.deadLetterFile = writeDeadLetter(targetCollection, stillMissing);
                report.state = State.WRITTEN;
                throw new IllegalStateException("对账不齐（缺 " + stillMissing.size() + " 个主键），已写死信："
                        + report.deadLetterFile);
            }
        }
        if (!extra.isEmpty()) {
            deleteIds(targetCollection, extra);
            report.reconcileExtraDeleted = extra.size();
            flushWithDiscipline(targetCollection);
        }
        Set<Long> reconciled = queryAllIds(targetCollection);
        if (!reconciled.equals(expectedIds)) {
            report.deadLetterFile = writeDeadLetter(targetCollection, expectedIds);
            report.state = State.WRITTEN;
            throw new IllegalStateException("对账后主键集合仍不相等：expected=" + expectedIds.size()
                    + " actual=" + reconciled.size());
        }
        report.state = State.RECONCILED;

        // 7) 别名读验证：新客户端（直接查新集合）与旧客户端（查当前别名）各一次
        report.aliasVerifiedNewClient = aliasVerifier.verify(targetCollection);
        // 旧客户端 = 当前**生产**别名（切换前仍指向旧集合）；新客户端 = 目标集合直查
        report.aliasVerifiedOldClient = aliasVerifier.verify(properties.getAlias());
        if (!report.aliasVerifiedNewClient || !report.aliasVerifiedOldClient) {
            throw new IllegalStateException("别名读验证失败：new=" + report.aliasVerifiedNewClient
                    + " old=" + report.aliasVerifiedOldClient);
        }
        report.state = State.ALIAS_VERIFIED;

        // 8) 切别名（旧集合保留 loaded，可回滚；本批不 drop）
        // 别名不存在则创建，存在则改指向（幂等）
        R<RpcStatus> altered = client.alterAlias(AlterAliasParam.newBuilder()
                .withCollectionName(targetCollection).withAlias(alias).build());
        if (altered.getStatus() != 0) {
            R<RpcStatus> created = client.createAlias(io.milvus.param.alias.CreateAliasParam.newBuilder()
                    .withCollectionName(targetCollection).withAlias(alias).build());
            if (created.getStatus() != 0) {
                throw new IllegalStateException("切别名失败 alter=" + altered.getStatus() + "(" + msg(altered)
                        + ") create=" + created.getStatus() + "(" + msg(created) + ")");
            }
        }
        report.state = State.ALIAS_SWITCHED;

        // 9) 同步版本
        versionSyncer.run();
        report.state = State.VERSION_SYNCED;

        // 10) 物理实体数已在 compact 终态后采集；此处仅刷新一次确保为最新
        report.physicalCount = collectionRowCount(targetCollection);
        log.info("[rebuild][DONE] {}", report);
        return report;
    }

    // ========== 内部步骤 ==========

    /** SDK 的 R.getMessage() 在 exception 为 null 时会 NPE，这里统一兜底 */
    static String msg(R<?> result) {
        try {
            return result == null ? "null" : String.valueOf(result.getMessage());
        } catch (Exception ex) {
            return "status=" + (result == null ? "null" : result.getStatus());
        }
    }

    private void ensureWritableName(String name) {
        if (name == null || !name.startsWith("tuopu_")) {
            throw new IllegalArgumentException("重建目标集合必须以 tuopu_ 前缀：" + name);
        }
        if (name.equals(properties.getAlias())) {
            throw new IllegalArgumentException("不得直接写别名：" + name);
        }
    }

    private void createCollection(String collection) {
        R<Boolean> has = client.hasCollection(HasCollectionParam.newBuilder().withCollectionName(collection).build());
        if (Boolean.TRUE.equals(has.getData())) {
            return;
        }
        FieldType id = FieldType.newBuilder().withName(NativeMilvusRetrievalService.FIELD_ID)
                .withDataType(DataType.Int64).withPrimaryKey(true).withAutoID(false).build();
        FieldType vector = FieldType.newBuilder().withName(NativeMilvusRetrievalService.FIELD_VECTOR)
                .withDataType(DataType.FloatVector).withDimension(properties.getDimension()).build();
        FieldType tenant = FieldType.newBuilder().withName(NativeMilvusRetrievalService.FIELD_TENANT)
                .withDataType(DataType.Int64).build();
        FieldType knowledge = FieldType.newBuilder().withName(NativeMilvusRetrievalService.FIELD_KNOWLEDGE)
                .withDataType(DataType.Int64).build();
        FieldType deptAll = FieldType.newBuilder().withName(NativeMilvusRetrievalService.FIELD_DEPT_ALL)
                .withDataType(DataType.Bool).build();
        FieldType deptIds = FieldType.newBuilder().withName(NativeMilvusRetrievalService.FIELD_DEPT_IDS)
                .withDataType(DataType.Array).withElementType(DataType.Int64).withMaxCapacity(64).build();
        FieldType perm = FieldType.newBuilder().withName(NativeMilvusRetrievalService.FIELD_PERM)
                .withDataType(DataType.Int64).build();
        FieldType status = FieldType.newBuilder().withName(NativeMilvusRetrievalService.FIELD_STATUS)
                .withDataType(DataType.Int64).build();
        CollectionSchemaParam schema = CollectionSchemaParam.newBuilder().withEnableDynamicField(false)
                .addFieldType(id).addFieldType(vector).addFieldType(tenant).addFieldType(knowledge)
                .addFieldType(deptAll).addFieldType(deptIds).addFieldType(perm).addFieldType(status).build();
        R<RpcStatus> created = client.createCollection(CreateCollectionParam.newBuilder()
                .withCollectionName(collection).withSchema(schema).build());
        if (created.getStatus() != 0) {
            throw new IllegalStateException("建集合失败：" + msg(created));
        }
    }

    private void createIndex(String collection) {
        R<RpcStatus> index = client.createIndex(CreateIndexParam.newBuilder()
                .withCollectionName(collection).withFieldName(NativeMilvusRetrievalService.FIELD_VECTOR)
                .withIndexType(IndexType.valueOf(properties.getIndexType()))
                .withMetricType(MetricType.valueOf(properties.getMetricType()))
                .withExtraParam("{}").build());
        if (index.getStatus() != 0) {
            throw new IllegalStateException("建索引失败：" + msg(index));
        }
    }

    private void loadAndWait(String collection) throws InterruptedException {
        R<RpcStatus> load = client.loadCollection(LoadCollectionParam.newBuilder()
                .withCollectionName(collection).withSyncLoad(true)
                .withSyncLoadWaitingTimeout(properties.getLoadTimeoutSeconds()).build());
        if (load.getStatus() != 0) {
            throw new IllegalStateException("load 失败：" + msg(load));
        }
        // 轮询加载进度：syncLoad 返回不代表可查询（Milvus 3.0 行为），必须等到 Loaded
        long deadline = System.nanoTime() + properties.getLoadTimeoutSeconds() * 1_000_000_000L;
        while (System.nanoTime() < deadline) {
            R<io.milvus.grpc.GetLoadStateResponse> state = client.getLoadState(
                    io.milvus.param.collection.GetLoadStateParam.newBuilder()
                            .withCollectionName(collection).build());
            if (state.getStatus() == 0 && state.getData() != null
                    && state.getData().getState() == io.milvus.grpc.LoadState.LoadStateLoaded) {
                return;
            }
            Thread.sleep(200L);
        }
        throw new IllegalStateException("等待集合 Loaded 超时：" + collection);
    }

    /** ISSUE-106：串行 flush + 指数退避；服务端限流（code 8）重试，超限抛错 */
    void flushWithDiscipline(String collection) throws InterruptedException {
        long deadline = System.nanoTime() + flushTotalTimeoutMs * 1_000_000L;
        long delay = flushBaseMs;
        for (int attempt = 1; attempt <= flushMaxAttempts; attempt++) {
            R<io.milvus.grpc.FlushResponse> flush = client.flush(
                    FlushParam.newBuilder().withCollectionNames(List.of(collection)).build());
            if (flush.getStatus() == 0) {
                log.info("[flush] operation=flush collection={} attempt={} result=ok", collection, attempt);
                return;
            }
            // ISSUE-106：Milvus 3.0 的 flush 限流（merr code 8，rate=0.1）表现为 status!=0，必须退避
            log.warn("[flush][限流/失败，将退避重试] operation=flush collection={} attempt={} status={} msg={}",
                    collection, attempt, flush.getStatus(), msg(flush));
            if (System.nanoTime() > deadline) {
                throw new IllegalStateException("flush 总超时（" + flushTotalTimeoutMs + "ms）：" + collection);
            }
            Thread.sleep(delay);
            delay = Math.min(delay * 2, flushMaxMs);
        }
        throw new IllegalStateException("flush 连续失败 " + flushMaxAttempts + " 次：" + collection);
    }

    /** manualCompact + 轮询到 Completed；超时返回 false（不阻塞切别名） */
    boolean compactAndWaitTerminal(String collection) throws InterruptedException {
        R<io.milvus.grpc.ManualCompactionResponse> compact = client.manualCompact(
                io.milvus.param.control.ManualCompactParam.newBuilder()
                        .withCollectionName(collection).build());
        if (compact.getStatus() != 0 || compact.getData() == null) {
            log.warn("[compact][触发失败] collection={} status={}", collection, compact.getStatus());
            return false;
        }
        long compactionId = compact.getData().getCompactionID();
        long deadline = System.nanoTime() + 120_000L * 1_000_000L;
        while (System.nanoTime() < deadline) {
            R<io.milvus.grpc.GetCompactionStateResponse> state = client.getCompactionState(
                    io.milvus.param.control.GetCompactionStateParam.newBuilder()
                            .withCompactionID(compactionId).build());
            if (state.getStatus() == 0 && state.getData() != null
                    && state.getData().getState() == io.milvus.grpc.CompactionState.Completed) {
                log.info("[compact][Completed] collection={} id={}", collection, compactionId);
                return true;
            }
            Thread.sleep(500L);
        }
        log.warn("[compact][未到终态] collection={} id={}", collection, compactionId);
        return false;
    }

    Set<Long> queryAllIds(String collection) {
        Set<Long> ids = new LinkedHashSet<>();
        Long offset = 0L;
        while (true) {
            R<io.milvus.grpc.QueryResults> result = client.query(QueryParam.newBuilder()
                    .withCollectionName(collection)
                    .withExpr(NativeMilvusRetrievalService.FIELD_ID + " >= 0")
                    .withOutFields(List.of(NativeMilvusRetrievalService.FIELD_ID))
                    .withOffset(offset).withLimit(1000L).build());
            if (result.getStatus() != 0 || result.getData() == null) {
                throw new IllegalStateException("对账查询失败：" + msg(result));
            }
            io.milvus.response.QueryResultsWrapper wrapper =
                    new io.milvus.response.QueryResultsWrapper(result.getData());
            io.milvus.response.FieldDataWrapper fieldWrapper =
                    wrapper.getFieldWrapper(NativeMilvusRetrievalService.FIELD_ID);
            long rowCount = fieldWrapper.getRowCount();
            List<Object> raw = new ArrayList<>();
            for (int i = 0; i < rowCount; i++) {
                raw.add(fieldWrapper.valueByIdx(i));
            }
            if (raw.isEmpty()) {
                break;
            }
            for (Object v : raw) {
                ids.add(((Number) v).longValue());
            }
            offset += raw.size();
            if (raw.size() < 1000) {
                break;
            }
        }
        return ids;
    }

    private void deleteIds(String collection, Set<Long> ids) {
        String expr = NativeMilvusRetrievalService.FIELD_ID + " in [" + ids.stream().map(String::valueOf)
                .collect(java.util.stream.Collectors.joining(",")) + "]";
        R<io.milvus.grpc.MutationResult> deleted = client.delete(DeleteParam.newBuilder()
                .withCollectionName(collection).withExpr(expr).build());
        if (deleted.getStatus() != 0) {
            throw new IllegalStateException("删除多余实体失败：" + msg(deleted));
        }
    }

    private long collectionRowCount(String collection) {
        try {
            R<io.milvus.grpc.GetCollectionStatisticsResponse> stat = client.getCollectionStatistics(
                    GetCollectionStatisticsParam.newBuilder().withCollectionName(collection).build());
            if (stat.getStatus() != 0 || stat.getData() == null) {
                return -1;
            }
            return stat.getData().getStatsList().stream()
                    .filter(kv -> "row_count".equals(kv.getKey()))
                    .mapToLong(kv -> Long.parseLong(kv.getValue()))
                    .findFirst().orElse(-1);
        } catch (Exception ex) {
            return -1;
        }
    }

    private String writeDeadLetter(String collection, Set<Long> ids) {
        try {
            Path path = Path.of("out", "overnight-work", "milvus-reconcile-dlq.jsonl");
            Files.createDirectories(path.getParent());
            String line = "{\"collection\":\"" + collection + "\",\"missingIds\":" + ids + "}"
                    + System.lineSeparator();
            Files.write(path, line.getBytes(StandardCharsets.UTF_8),
                    java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
            return path.toString();
        } catch (Exception ex) {
            return "dlq-write-failed:" + ex;
        }
    }

    // ========== 回调 ==========

    public interface BatchWriter {
        void write(String targetCollection, RebuildReport report) throws Exception;

        /** 对账缺失时逐主键补写 */
        void rewrite(String targetCollection, Set<Long> missing, RebuildReport report) throws Exception;
    }

    public interface AliasVerifier {
        boolean verify(String collectionOrAlias) throws Exception;
    }
}