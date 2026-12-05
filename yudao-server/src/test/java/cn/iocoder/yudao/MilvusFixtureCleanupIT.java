package cn.iocoder.yudao;

import io.milvus.client.MilvusServiceClient;
import io.milvus.param.ConnectParam;
import io.milvus.param.alias.DropAliasParam;
import io.milvus.param.collection.DescribeCollectionParam;
import io.milvus.param.collection.DropCollectionParam;
import io.milvus.param.collection.ShowCollectionsParam;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 续批十三 签收后清理：只删除 `tuopu_it_` 前缀的 fixture 集合与别名，生产资源只读核验。
 *
 * <p>清理对象（登记在 `milvus-fixture-registry.json`）：`tuopu_it_eval_read` → `tuopu_it_eval_kb`；
 * 另清理历史 fixture（同前缀）：`tuopu_it_read`/`tuopu_kb_seg_it_rebuild`、`tuopu_it_sync_read`/`tuopu_it_sync`。
 * <p>生产别名 `tuopu_kb_seg_read_milvus` 全程只读，前后各记一次状态。
 */
@Tag("integration")
class MilvusFixtureCleanupIT {

    private static final String HOST = "192.168.150.101";
    private static final int PORT = 19530;
    private static final String PROD_ALIAS = "tuopu_kb_seg_read_milvus";
    private static final Path OUT = Path.of("..", "out", "overnight-work");

    @Test
    void cleanupFixturesOnly() throws Exception {
        MilvusServiceClient client = new MilvusServiceClient(ConnectParam.newBuilder()
                .withHost(HOST).withPort(PORT).build());
        try {
            String before = snapshot(client, "before");
            System.out.println("[cleanup][before] " + before);

            // 1) 先删 fixture 别名（登记的两个 + 历史同前缀）
            for (String alias : List.of("tuopu_it_eval_read", "tuopu_it_read", "tuopu_it_sync_read")) {
                try {
                    var r = client.dropAlias(DropAliasParam.newBuilder().withAlias(alias).build());
                    System.out.println("[cleanup] dropAlias " + alias + " status=" + r.getStatus());
                } catch (Exception ex) {
                    System.out.println("[cleanup] dropAlias " + alias + " skip: " + ex.getMessage());
                }
            }
            // 2) 再删 fixture 集合（严格前缀校验，绝不碰生产）
            List<String> collections = collections(client);
            for (String name : collections) {
                if (!name.startsWith("tuopu_it_")) {
                    continue;
                }
                var r = client.dropCollection(DropCollectionParam.newBuilder().withCollectionName(name).build());
                System.out.println("[cleanup] dropCollection " + name + " status=" + r.getStatus());
                assertEquals(0, r.getStatus(), "删除 fixture 集合失败：" + name);
            }

            String after = snapshot(client, "after");
            System.out.println("[cleanup][after] " + after);

            // 3) 生产别名必须仍指向 tuopu_kb_seg_native_v1 且可读
            assertEquals("tuopu_kb_seg_native_v1", aliasTarget(client, PROD_ALIAS), "生产别名指向被改动");
            assertFalse(collections(client).stream().anyMatch(n -> n.startsWith("tuopu_it_")),
                    "fixture 集合应已全部清理");

            Files.writeString(OUT.resolve("milvus-fixture-cleanup.json"),
                    "{\"before\":" + before + ",\"after\":" + after + "}");
        } finally {
            client.close();
        }
    }

    private String snapshot(MilvusServiceClient client, String phase) throws Exception {
        List<String> cols = collections(client);
        String target = aliasTarget(client, PROD_ALIAS);
        boolean readable = false;
        try {
            var s = client.getLoadState(io.milvus.param.collection.GetLoadStateParam.newBuilder()
                    .withCollectionName(PROD_ALIAS).build());
            readable = s.getStatus() == 0 && s.getData() != null;
        } catch (Exception ignored) {
        }
        return "{\"phase\":\"" + phase + "\",\"collections\":" + cols.size()
                + ",\"fixtureCollections\":" + cols.stream().filter(n -> n.startsWith("tuopu_it_")).toList()
                + ",\"prodAlias\":\"" + PROD_ALIAS + "\",\"prodAliasTarget\":\"" + target + "\""
                + ",\"prodAliasReadable\":" + readable + "}";
    }

    private List<String> collections(MilvusServiceClient client) {
        return new ArrayList<>(client.showCollections(ShowCollectionsParam.newBuilder().build())
                .getData().getCollectionNamesList());
    }

    private String aliasTarget(MilvusServiceClient client, String alias) {
        for (String name : collections(client)) {
            var desc = client.describeCollection(DescribeCollectionParam.newBuilder()
                    .withCollectionName(name).build());
            if (desc.getStatus() == 0 && desc.getData() != null
                    && desc.getData().getAliasesList().contains(alias)) {
                return name;
            }
        }
        return null;
    }
}