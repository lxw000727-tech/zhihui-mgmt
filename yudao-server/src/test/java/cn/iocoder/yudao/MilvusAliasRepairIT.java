package cn.iocoder.yudao;

import io.milvus.client.MilvusServiceClient;
import io.milvus.param.ConnectParam;
import io.milvus.param.alias.AlterAliasParam;
import io.milvus.param.collection.ShowCollectionsParam;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 一次性诊断/修复：列出集合与别名指向，把悬空别名恢复到真实集合。
 * 默认不跑；显式执行后可由主审删除本文件。
 */
@Tag("integration")
class MilvusAliasRepairIT {

    private static final String HOST = "192.168.150.101";
    private static final int PORT = 19530;
    private static final String ALIAS = "tuopu_kb_seg_read_milvus";
    private static final String REAL = "tuopu_kb_seg_native_v1";

    @Test
    void inspectAndRepair() {
        MilvusServiceClient client = new MilvusServiceClient(ConnectParam.newBuilder()
                .withHost(HOST).withPort(PORT).build());
        try {
            var collections = client.showCollections(ShowCollectionsParam.newBuilder().build());
            System.out.println("[repair] collections=" + collections.getData().getCollectionNamesList());

            String current = null;
            for (String name : collections.getData().getCollectionNamesList()) {
                var desc = client.describeCollection(io.milvus.param.collection.DescribeCollectionParam.newBuilder()
                        .withCollectionName(name).build());
                if (desc.getStatus() == 0 && desc.getData() != null
                        && desc.getData().getAliasesList().contains(ALIAS)) {
                    current = name;
                    break;
                }
            }
            System.out.println("[repair] alias " + ALIAS + " -> " + current);

            if (!REAL.equals(current)) {
                var result = client.alterAlias(AlterAliasParam.newBuilder()
                        .withCollectionName(REAL).withAlias(ALIAS).build());
                System.out.println("[repair] alter status=" + result.getStatus());
                assertSame(0, result.getStatus(), "恢复别名失败");
            }

            // 复查
            String after = null;
            for (String name : collections.getData().getCollectionNamesList()) {
                var desc = client.describeCollection(io.milvus.param.collection.DescribeCollectionParam.newBuilder()
                        .withCollectionName(name).build());
                if (desc.getStatus() == 0 && desc.getData() != null
                        && desc.getData().getAliasesList().contains(ALIAS)) {
                    after = name;
                }
            }
            System.out.println("[repair] after=" + after);
            assertEquals(REAL, after, "别名必须恢复到真实集合");
        } finally {
            client.close();
        }
    }
}