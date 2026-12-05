package cn.iocoder.yudao;

import io.milvus.client.MilvusServiceClient;
import io.milvus.param.ConnectParam;
import io.milvus.param.MetricType;
import io.milvus.param.collection.DescribeCollectionParam;
import io.milvus.param.collection.GetLoadStateParam;
import io.milvus.param.collection.ShowCollectionsParam;
import io.milvus.param.dml.SearchParam;
import io.milvus.common.clientenum.ConsistencyLevelEnum;
import io.milvus.grpc.LoadState;
import io.milvus.response.SearchResultsWrapper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 续批十三 第 0 部分：生产 Milvus 别名**只读**核验。
 *
 * <p>只做 showCollections / describeCollection / getLoadState / search 四类只读操作，
 * **不含任何 create/alter/drop/upsert/delete**。用于门禁前后对比快照。
 *
 * <p>默认不跑；显式：mvn -pl yudao-server -Dtest=MilvusAliasSnapshotIT test
 */
@Tag("integration")
class MilvusAliasSnapshotIT {

    private static final String HOST = "192.168.150.101";
    private static final int PORT = 19530;
    private static final String ALIAS = "tuopu_kb_seg_read_milvus";
    private static final String EXPECTED_COLLECTION = "tuopu_kb_seg_native_v1";

    @Test
    void snapshotReadOnly() {
        MilvusServiceClient client = new MilvusServiceClient(ConnectParam.newBuilder()
                .withHost(HOST).withPort(PORT).build());
        try {
            // 1) 集合清单（只读）
            List<String> collections = client.showCollections(
                    ShowCollectionsParam.newBuilder().build()).getData().getCollectionNamesList();
            System.out.println("[alias-snapshot] collections=" + collections);

            // 2) 反查别名指向（只读 describeCollection）
            String target = null;
            for (String name : collections) {
                var desc = client.describeCollection(DescribeCollectionParam.newBuilder()
                        .withCollectionName(name).build());
                if (desc.getStatus() == 0 && desc.getData() != null
                        && desc.getData().getAliasesList().contains(ALIAS)) {
                    target = name;
                    break;
                }
            }
            System.out.println("[alias-snapshot] alias=" + ALIAS + " -> " + target);
            assertNotNull(target, "生产别名不存在或未绑定任何集合（硬停条件）");
            assertEquals(EXPECTED_COLLECTION, target, "生产别名指向异常（硬停条件）");

            // 3) 加载状态（只读）
            var load = client.getLoadState(GetLoadStateParam.newBuilder()
                    .withCollectionName(target).build());
            String loadState = load.getStatus() == 0 && load.getData() != null
                    ? String.valueOf(load.getData().getState()) : "unknown(status=" + load.getStatus() + ")";
            System.out.println("[alias-snapshot] loadState=" + loadState);

            // 4) 可读性抽查（只读 search，零向量，tenant=1）
            List<Float> zero = new ArrayList<>();
            for (int i = 0; i < 1024; i++) {
                zero.add(0F);
            }
            var search = client.search(SearchParam.newBuilder()
                    .withCollectionName(ALIAS)
                    .withVectorFieldName("vector")
                    .withVectors(List.of(zero))
                    .withTopK(1)
                    .withMetricType(MetricType.COSINE)
                    .withExpr("tenant_id == 1")
                    .withConsistencyLevel(ConsistencyLevelEnum.STRONG)
                    .build());
            int hits = 0;
            if (search.getStatus() == 0 && search.getData() != null) {
                try {
                    hits = new SearchResultsWrapper(search.getData().getResults()).getIDScore(0).size();
                } catch (Exception ignored) {
                    hits = 0;
                }
            }
            System.out.println("[alias-snapshot] searchStatus=" + search.getStatus()
                    + " message=" + (search.getException() == null ? "-" : search.getException()) + " hits=" + hits);

            // 5) 快照汇总（供报告引用）
            String snapshot = String.format(
                    "{\"alias\":\"%s\",\"target\":\"%s\",\"loadState\":\"%s\",\"searchStatus\":%d,\"searchHits\":%d,"
                            + "\"collections\":%d}",
                    ALIAS, target, loadState, search.getStatus(), hits, collections.size());
            System.out.println("[alias-snapshot][JSON] " + snapshot);
            java.nio.file.Files.writeString(java.nio.file.Path.of("out", "overnight-work",
                    "milvus-alias-snapshot.json"), snapshot, java.nio.charset.StandardCharsets.UTF_8);

            assertEquals(0, search.getStatus(), "生产别名不可读（硬停条件）");
        } catch (java.io.IOException ex) {
            throw new IllegalStateException(ex);
        } finally {
            client.close();
        }
    }
}