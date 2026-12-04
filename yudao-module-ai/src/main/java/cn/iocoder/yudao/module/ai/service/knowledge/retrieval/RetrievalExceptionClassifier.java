package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.util.concurrent.TimeoutException;

/** 仅白名单基础设施异常允许降级为“该库排除+不完整”；编程错误与 Error 一律向上抛。 */
public final class RetrievalExceptionClassifier {
    private RetrievalExceptionClassifier() {}

    public static boolean isInfrastructure(Throwable ex) {
        Throwable cur = ex;
        while (cur != null) {
            if (cur instanceof SocketTimeoutException || cur instanceof ConnectException
                    || cur instanceof TimeoutException || cur instanceof IOException) {
                return true;
            }
            String name = cur.getClass().getName();
            if (name.startsWith("org.springframework.dao.DataAccessResourceFailure")
                    || name.startsWith("org.springframework.data.redis.RedisConnectionFailure")
                    || name.startsWith("io.milvus.exception")
                    || name.startsWith("co.elastic.clients.transport")) {
                return true;
            }
            cur = cur.getCause();
        }
        return false;
    }
}
