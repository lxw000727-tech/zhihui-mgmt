package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

import io.milvus.client.MilvusServiceClient;
import io.milvus.common.clientenum.ConsistencyLevelEnum;
import io.milvus.grpc.CompactionState;
import io.milvus.grpc.GetCompactionStateResponse;
import io.milvus.param.ConnectParam;
import io.milvus.param.R;
import io.milvus.param.alias.AlterAliasParam;
import io.milvus.param.alias.CreateAliasParam;
import io.milvus.param.alias.DropAliasParam;
import io.milvus.param.collection.*;
import io.milvus.grpc.DataType;
import io.milvus.param.control.GetCompactionStateParam;
import io.milvus.param.index.CreateIndexParam;
import io.milvus.param.dml.*;
import io.milvus.param.IndexType;
import io.milvus.param.MetricType;
import io.milvus.response.QueryResultsWrapper;
import io.milvus.response.SearchResultsWrapper;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Milvus 数据面补验：ARRAY 建表/插入/过滤/STRONG/alias/upsert/delete/compact。
 * 临时集合 tuopu_cap_dp_*，finally 清理。
 */
class MilvusDataPlaneSmokeTest {

    private static final String HOST = "192.168.150.101";
    private static final int PORT = 19530;

    @Test
    void dataPlane() {
        String suffix = String.valueOf(System.currentTimeMillis());
        String collection = "tuopu_cap_dp_" + suffix;
        String alias = "tuopu_cap_alias_" + suffix;
        MilvusServiceClient client = new MilvusServiceClient(ConnectParam.newBuilder()
                .withHost(HOST).withPort(PORT).build());
        try {
            // 1. schema：id 主键、tenant/perm 标量、dept_ids ARRAY<INT64>、embedding
            FieldType id = FieldType.newBuilder().withName("id").withDataType(DataType.Int64)
                    .withPrimaryKey(true).withAutoID(false).build();
            FieldType tenant = FieldType.newBuilder().withName("tenant").withDataType(DataType.Int64).build();
            FieldType knowledge = FieldType.newBuilder().withName("knowledge").withDataType(DataType.Int64).build();
            FieldType dept = FieldType.newBuilder().withName("dept_ids").withDataType(DataType.Array)
                    .withElementType(DataType.Int64).withMaxCapacity(8).build();
            FieldType perm = FieldType.newBuilder().withName("perm").withDataType(DataType.Int64).build();
            FieldType emb = FieldType.newBuilder().withName("embedding").withDataType(DataType.FloatVector)
                    .withDimension(4).build();
            R<?> create = client.createCollection(CreateCollectionParam.newBuilder()
                    .withCollectionName(collection)
                    .withSchema(CollectionSchemaParam.newBuilder()
                            .addFieldType(id).addFieldType(tenant).addFieldType(knowledge).addFieldType(dept).addFieldType(perm).addFieldType(emb)
                            .build())
                    .build());
            assertEquals(0, create.getStatus(), "createCollection status=" + create.getStatus());

            R<?> index = client.createIndex(CreateIndexParam.newBuilder()
                    .withCollectionName(collection).withFieldName("embedding")
                    .withIndexType(IndexType.FLAT).withMetricType(MetricType.COSINE)
                    .withExtraParam("{}").build());
            assertEquals(0, index.getStatus(), "createIndex status=" + index.getStatus());

            R<?> load = client.loadCollection(LoadCollectionParam.newBuilder()
                    .withCollectionName(collection).build());
            assertEquals(0, load.getStatus(), "load status=" + load.getStatus());
            waitLoaded(client, collection);

            // 2. insert：含空数组
            List<InsertParam.Field> fields = new ArrayList<>();
            fields.add(new InsertParam.Field("id", Arrays.asList(1L, 2L, 3L)));
            fields.add(new InsertParam.Field("tenant", Arrays.asList(1L, 1L, 1L)));
            fields.add(new InsertParam.Field("knowledge", Arrays.asList(3L, 3L, 3L)));
            fields.add(new InsertParam.Field("dept_ids", Arrays.asList(
                    Collections.singletonList(20004L), Collections.singletonList(20005L), Collections.emptyList())));
            fields.add(new InsertParam.Field("perm", Arrays.asList(1L, 1L, 1L)));
            fields.add(new InsertParam.Field("embedding", Arrays.asList(
                    Arrays.asList(1f, 0f, 0f, 0f), Arrays.asList(0f, 1f, 0f, 0f), Arrays.asList(0f, 0f, 1f, 0f))));
            R<?> insert = client.insert(InsertParam.newBuilder().withCollectionName(collection)
                    .withFields(fields).build());
            assertEquals(0, insert.getStatus(), "insert status=" + insert.getStatus());
            client.flush(FlushParam.newBuilder().addCollectionName(collection).build());

            // 3. QUERY + SEARCH 过滤（STRONG）
            String expr = "tenant == 1 and perm == 1 and ARRAY_CONTAINS(dept_ids, 20004)";
            R<io.milvus.grpc.QueryResults> q = client.query(QueryParam.newBuilder()
                    .withCollectionName(collection).withExpr(expr).withOutFields(Arrays.asList("id", "dept_ids"))
                    .withConsistencyLevel(ConsistencyLevelEnum.STRONG).build());
            assertEquals(0, q.getStatus(), "query status=" + q.getStatus());
            QueryResultsWrapper qw = new QueryResultsWrapper(q.getData());
            assertEquals(1, qw.getRowCount(), "query should hit 1 row");

            R<io.milvus.grpc.SearchResults> s = client.search(SearchParam.newBuilder()
                    .withCollectionName(collection).withExpr(expr).withOutFields(Arrays.asList("id"))
                    .withTopK(10).withVectorFieldName("embedding")
                    .withVectors(Collections.singletonList(Arrays.asList(1f, 0f, 0f, 0f)))
                    .withMetricType(MetricType.COSINE).withConsistencyLevel(ConsistencyLevelEnum.STRONG).build());
            assertEquals(0, s.getStatus(), "search status=" + s.getStatus());
            SearchResultsWrapper sw = new SearchResultsWrapper(s.getData().getResults());
            assertEquals(1, sw.getRowRecords(0).size(), "search should hit 1 row");

            // 4. alias 读
            assertEquals(0, client.createAlias(CreateAliasParam.newBuilder()
                    .withCollectionName(collection).withAlias(alias).build()).getStatus());
            R<io.milvus.grpc.QueryResults> qa = client.query(QueryParam.newBuilder()
                    .withCollectionName(alias).withExpr("id == 1").withOutFields(Collections.singletonList("id"))
                    .withConsistencyLevel(ConsistencyLevelEnum.STRONG).build());
            assertEquals(0, qa.getStatus(), "alias query status=" + qa.getStatus());
            assertEquals(1, new QueryResultsWrapper(qa.getData()).getRowCount());

            // 5. upsert 已有主键（更新 dept/perm/vector）
            List<InsertParam.Field> up = new ArrayList<>();
            up.add(new InsertParam.Field("id", Collections.singletonList(1L)));
            up.add(new InsertParam.Field("tenant", Collections.singletonList(1L)));
            up.add(new InsertParam.Field("knowledge", Collections.singletonList(3L)));
            up.add(new InsertParam.Field("dept_ids", Collections.singletonList(Collections.singletonList(20006L))));
            up.add(new InsertParam.Field("perm", Collections.singletonList(2L)));
            up.add(new InsertParam.Field("embedding", Collections.singletonList(Arrays.asList(0f, 0f, 0f, 1f))));
            R<?> upsert = client.upsert(UpsertParam.newBuilder().withCollectionName(collection)
                    .withFields(up).build());
            assertEquals(0, upsert.getStatus(), "upsert status=" + upsert.getStatus());
            client.flush(FlushParam.newBuilder().addCollectionName(collection).build());
            R<io.milvus.grpc.QueryResults> qu = client.query(QueryParam.newBuilder()
                    .withCollectionName(collection).withExpr("id == 1").withOutFields(Arrays.asList("id", "perm"))
                    .withConsistencyLevel(ConsistencyLevelEnum.STRONG).build());
            QueryResultsWrapper quw = new QueryResultsWrapper(qu.getData());
            assertEquals(1, quw.getRowCount(), "upsert should leave exactly 1 row for id=1");
            assertEquals(2L, ((Number) quw.getFieldWrapper("perm").getFieldData().get(0)).longValue(),
                    "upsert did not update perm");

            // 6. delete 主键 + STRONG 不可见
            R<?> del = client.delete(DeleteParam.newBuilder().withCollectionName(collection)
                    .withExpr("id in [2]").build());
            assertEquals(0, del.getStatus(), "delete status=" + del.getStatus());
            R<io.milvus.grpc.QueryResults> qd = client.query(QueryParam.newBuilder()
                    .withCollectionName(collection).withExpr("id == 2").withOutFields(Collections.singletonList("id"))
                    .withConsistencyLevel(ConsistencyLevelEnum.STRONG).build());
            assertEquals(0, new QueryResultsWrapper(qd.getData()).getRowCount(), "deleted id still visible");

            // 7. compact
            R<io.milvus.grpc.ManualCompactionResponse> compact = client.manualCompact(io.milvus.param.control.ManualCompactParam.newBuilder()
                    .withCollectionName(collection).build());
            assertEquals(0, compact.getStatus(), "compact status=" + compact.getStatus());
            System.out.println("[milvus-smoke] compact jobId=" + compact.getData().getCompactionID());
            Thread.sleep(1000);
            R<io.milvus.grpc.QueryResults> qAfter = client.query(QueryParam.newBuilder()
                    .withCollectionName(collection).withExpr("id == 1").withOutFields(Collections.singletonList("id"))
                    .withConsistencyLevel(ConsistencyLevelEnum.STRONG).build());
            assertEquals(1, new QueryResultsWrapper(qAfter.getData()).getRowCount(), "query after compact failed");
        } catch (Exception ex) {
            throw new AssertionError("Milvus data-plane smoke failed: " + ex, ex);
        } finally {
            try {
                client.dropAlias(DropAliasParam.newBuilder().withAlias(alias).build());
            } catch (Exception e) {
                System.err.println("[milvus-smoke] dropAlias cleanup failed: " + e);
            }
            try {
                client.releaseCollection(ReleaseCollectionParam.newBuilder().withCollectionName(collection).build());
            } catch (Exception e) {
                System.err.println("[milvus-smoke] release cleanup failed: " + e);
            }
            try {
                client.dropCollection(DropCollectionParam.newBuilder().withCollectionName(collection).build());
            } catch (Exception e) {
                System.err.println("[milvus-smoke] dropCollection cleanup failed: " + e);
            }
            client.close();
        }
    }

    private static void waitLoaded(MilvusServiceClient client, String collection) throws Exception {
        for (int i = 0; i < 30; i++) {
            R<io.milvus.grpc.GetLoadStateResponse> state = client.getLoadState(
                    GetLoadStateParam.newBuilder().withCollectionName(collection).build());
            if (state.getStatus() == 0 && state.getData().getState().name().contains("Loaded")) {
                return;
            }
            Thread.sleep(1000);
        }
        throw new IllegalStateException("collection not loaded in 30s");
    }
}