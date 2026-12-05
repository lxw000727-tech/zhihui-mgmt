package cn.iocoder.yudao.module.mq.dal.mysql.outbox;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.module.mq.dal.dataobject.outbox.MqOutboxDO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 发件箱 Mapper。
 *
 * <p>注意：自定义 SQL（{@code @Update}）不会被 MyBatis-Plus 自动拼租户/逻辑删除条件，
 * 因此每条语句都显式写 {@code tenant_id} 与 {@code deleted=0}
 * （INCIDENT-002 教训：脚本与手写 SQL 一律显式带租户过滤，不允许裸查询）。
 */
@Mapper
public interface MqOutboxMapper extends BaseMapperX<MqOutboxDO> {

    /**
     * 扫描到期的待投递行（跨租户，调用方需在 executeIgnore 内使用）。
     *
     * <p>用 MyBatis-Plus 的 wrapper 而不是手写 {@code @Select}：只有走 MP 生成的 resultMap，
     * {@code payload} 的 {@code JacksonTypeHandler} 才会生效（手写 SQL 只做自动映射，Map 字段会是 null）。
     */
    default List<MqOutboxDO> selectDue(LocalDateTime now, int limit) {
        return selectList(new com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<MqOutboxDO>()
                .eq("status", MqOutboxDO.STATUS_PENDING)
                .le("next_retry_time", now)
                .orderByAsc("id")
                .last("LIMIT " + Math.max(1, limit)));
    }

    /**
     * 抢占一行：只有把 PENDING 改成 SENDING 的那个投递者拿到执行权。
     *
     * @return 影响行数；1 = 抢到，0 = 被别的投递者抢走或已终态
     */
    @Update("UPDATE mq_outbox SET status = 'SENDING', updater = 'mq-outbox-relay', update_time = NOW() "
            + "WHERE id = #{id} AND tenant_id = #{tenantId} AND status = 'PENDING' AND deleted = 0")
    int claim(@Param("id") Long id, @Param("tenantId") Long tenantId);

    @Update("UPDATE mq_outbox SET status = 'SENT', sent_time = #{sentTime}, updater = 'mq-outbox-relay', "
            + "last_error = NULL, update_time = NOW() "
            + "WHERE id = #{id} AND tenant_id = #{tenantId} AND status = 'SENDING' AND deleted = 0")
    int markSent(@Param("id") Long id, @Param("tenantId") Long tenantId,
                 @Param("sentTime") LocalDateTime sentTime);

    @Update("UPDATE mq_outbox SET status = 'PENDING', retry_count = #{retryCount}, "
            + "next_retry_time = #{nextRetryTime}, last_error = #{lastError}, "
            + "updater = 'mq-outbox-relay', update_time = NOW() "
            + "WHERE id = #{id} AND tenant_id = #{tenantId} AND status = 'SENDING' AND deleted = 0")
    int markRetry(@Param("id") Long id, @Param("tenantId") Long tenantId,
                  @Param("retryCount") int retryCount,
                  @Param("nextRetryTime") LocalDateTime nextRetryTime,
                  @Param("lastError") String lastError);

    @Update("UPDATE mq_outbox SET status = 'DEAD', retry_count = #{retryCount}, last_error = #{lastError}, "
            + "updater = 'mq-outbox-relay', update_time = NOW() "
            + "WHERE id = #{id} AND tenant_id = #{tenantId} AND status = 'SENDING' AND deleted = 0")
    int markDead(@Param("id") Long id, @Param("tenantId") Long tenantId,
                 @Param("retryCount") int retryCount, @Param("lastError") String lastError);

    /**
     * 计数（运维/测试用）
     */
    default long countByStatus(Long tenantId, String status) {
        return selectCount(new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<MqOutboxDO>()
                .eq(MqOutboxDO::getTenantId, tenantId)
                .eq(MqOutboxDO::getStatus, status));
    }

}