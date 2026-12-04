package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

import java.io.IOException;

/**
 * 引擎适配器抛出的类型化故障：适配器自己能判断类别时使用（如 HTTP 200 但缺结果节点 → EMPTY_RESPONSE）。
 * 继承 IOException，因而对分类器天然可见；detail 只进日志，不对外。
 */
public class RetrievalEngineException extends IOException {

    private final RetrievalInfraCode infraCode;

    public RetrievalEngineException(RetrievalInfraCode infraCode, String detail) {
        super(detail);
        this.infraCode = infraCode;
    }

    public RetrievalEngineException(RetrievalInfraCode infraCode, String detail, Throwable cause) {
        super(detail, cause);
        this.infraCode = infraCode;
    }

    public RetrievalInfraCode getInfraCode() {
        return infraCode;
    }
}
