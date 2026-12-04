package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

/** 请求级不完整标记：单库基础设施故障被隔离时置位，最终结果带“不完整”语义。 */
public final class RetrievalDegradationContext {
    private static final ThreadLocal<Boolean> INCOMPLETE = ThreadLocal.withInitial(() -> Boolean.FALSE);
    private RetrievalDegradationContext() {}
    public static void reset() { INCOMPLETE.set(Boolean.FALSE); }
    public static void markIncomplete() { INCOMPLETE.set(Boolean.TRUE); }
    public static boolean isIncomplete() { return Boolean.TRUE.equals(INCOMPLETE.get()); }
    public static void clear() { INCOMPLETE.remove(); }
}
