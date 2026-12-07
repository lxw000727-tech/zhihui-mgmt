package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

import cn.iocoder.yudao.module.ai.framework.retrieval.MilvusRebuildConfiguration;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * 全量重建的统一入口（阶段二第 3 部分串行域）。
 *
 * <p><b>为什么需要它</b>：重建会重建整个集合，若与增量同步并发，两边都会写同一批主键，
 * 结果取决于时序。因此重建必须与增量<b>互斥</b>：增量持全局读锁，重建持全局写锁。
 *
 * <p><b>唯一入口约定</b>：运维脚本、未来的管理端点、补偿任务一律走本类；
 * 直接调用 {@link MilvusRebuildService} 只允许用于 fixture 演练（测试集合 + fixture 别名）。
 *
 * @author 智慧管理平台
 */
@Slf4j
@Service
public class KbRebuildService {

    @Resource
    private MilvusRebuildService milvusRebuildService;
    @Resource
    private SerialGuard serialGuard;

    /**
     * 带串行域的重建（与增量同步互斥）。
     */
    public MilvusRebuildService.RebuildReport rebuild(String targetCollection, String alias,
                                                      Map<Long, String> expected,
                                                      MilvusRebuildService.BatchWriter writer,
                                                      MilvusRebuildService.AliasVerifier aliasVerifier,
                                                      Runnable versionSyncer) throws Exception {
        return serialGuard.exclusive("rebuild:" + targetCollection,
                () -> milvusRebuildService.rebuild(targetCollection, alias, expected, writer, aliasVerifier,
                        versionSyncer));
    }

    /**
     * 带串行域的重建（使用生产别名）。
     */
    public MilvusRebuildService.RebuildReport rebuild(String targetCollection, Map<Long, String> expected,
                                                      MilvusRebuildService.BatchWriter writer,
                                                      MilvusRebuildService.AliasVerifier aliasVerifier,
                                                      Runnable versionSyncer) throws Exception {
        return serialGuard.exclusive("rebuild:" + targetCollection,
                () -> milvusRebuildService.rebuild(targetCollection, expected, writer, aliasVerifier,
                        versionSyncer));
    }

    /** 供报告/端点展示当前是否处于串行域保护下 */
    public boolean isGuarded() {
        return serialGuard != SerialGuard.noop() && !(serialGuard == null);
    }

}