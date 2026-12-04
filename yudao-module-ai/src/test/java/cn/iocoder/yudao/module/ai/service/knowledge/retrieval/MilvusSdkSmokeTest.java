package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

import io.milvus.client.MilvusServiceClient;
import io.milvus.grpc.GetLoadStateResponse;
import io.milvus.param.ConnectParam;
import io.milvus.param.R;
import io.milvus.param.alias.AlterAliasParam;
import io.milvus.param.alias.CreateAliasParam;
import io.milvus.param.alias.DropAliasParam;
import io.milvus.param.collection.DescribeCollectionParam;
import io.milvus.param.collection.GetLoadStateParam;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Milvus 3.0.0 Java SDK 冒烟：连接、describe、load 状态、alias 建立/切换/删除。
 * 只读现有 tuopu_knowledge_segment，不写数据、不 drop 集合。
 */
class MilvusSdkSmokeTest {

    private static final String HOST = "192.168.150.101";
    private static final int PORT = 19530;
    private static final String COLLECTION = "tuopu_knowledge_segment";
    private static final String ALIAS = "tuopu_smoke_alias";

    @Test
    void smoke() {
        MilvusServiceClient client = new MilvusServiceClient(ConnectParam.newBuilder()
                .withHost(HOST).withPort(PORT).build());
        try {
            R<?> describe = client.describeCollection(DescribeCollectionParam.newBuilder()
                    .withCollectionName(COLLECTION).build());
            assertEquals(0, describe.getStatus(), "describe failed status=" + describe.getStatus());

            R<GetLoadStateResponse> load = client.getLoadState(GetLoadStateParam.newBuilder()
                    .withCollectionName(COLLECTION).build());
            assertEquals(0, load.getStatus(), "getLoadState failed status=" + load.getStatus());
            assertTrue(load.getData().getState().name().contains("Loaded"),
                    "collection not loaded: " + load.getData().getState());

            R<?> create = client.createAlias(CreateAliasParam.newBuilder()
                    .withCollectionName(COLLECTION).withAlias(ALIAS).build());
            assertEquals(0, create.getStatus(), "createAlias failed status=" + create.getStatus());
            R<?> alter = client.alterAlias(AlterAliasParam.newBuilder()
                    .withCollectionName(COLLECTION).withAlias(ALIAS).build());
            assertEquals(0, alter.getStatus(), "alterAlias failed status=" + alter.getStatus());
            R<?> drop = client.dropAlias(DropAliasParam.newBuilder().withAlias(ALIAS).build());
            assertEquals(0, drop.getStatus(), "dropAlias failed status=" + drop.getStatus());
        } finally {
            client.close();
        }
    }
}