package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

import java.util.List;

/**
 * 单路检索结果：显式带三态，不再依赖 ThreadLocal（线程池/流式回调下会丢）。
 *
 * @param hits    本路命中；ERROR 态恒为空
 * @param status  OK / INFRA_FAILED / EXCLUDED
 * @param infraCode  ERROR 态的 infra 码
 * @param reason  EXCLUDED 态的否定码（见 KnowledgeDenyCode），仅日志
 * @param detail  故障摘要，仅日志，不对外
 * @param cause   故障原因维度（指标）；UNKNOWN 表示无法判定，不承诺自动重试
 */
public record RouteResult(List<RetrievalHit> hits, RouteStatus status, RetrievalInfraCode infraCode,
                          String reason, String detail, InfraCause cause) {

    public enum RouteStatus {
        /** ALLOW：引擎正常返回（可能有命中也可能为空） */
        OK,
        /** ERROR(infra)：基础设施故障 */
        INFRA_FAILED,
        /** DENY：权限/版本排除，永不计入失败与超时 */
        EXCLUDED
    }

    public static RouteResult ok(List<RetrievalHit> hits) {
        return new RouteResult(hits == null ? List.of() : hits, RouteStatus.OK, null, null, null, null);
    }

    public static RouteResult infraFailed(RetrievalInfraCode infraCode, String detail) {
        return infraFailed(infraCode, infraCode.getDefaultCause(), detail);
    }

    public static RouteResult infraFailed(RetrievalInfraCode infraCode, InfraCause cause, String detail) {
        return new RouteResult(List.of(), RouteStatus.INFRA_FAILED, infraCode, null, detail, cause);
    }

    public static RouteResult excluded(String reason) {
        return new RouteResult(List.of(), RouteStatus.EXCLUDED, null, reason, null, null);
    }
}
