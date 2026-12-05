package cn.iocoder.yudao.module.ai.service.knowledge.retrieval;

import io.milvus.client.MilvusServiceClient;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.config.CronTask;
import org.springframework.scheduling.config.ScheduledTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * 墓碑定时清理的<strong>接线</strong>测试（阶段二关段条件）。
 *
 * <p>要证明的不是「方法能删数据」，而是「这条 cron 真的被 Spring 注册成了定时任务」——
 * 主审两次指出的缺口正是「方法写了但没人调」。
 * 因此这里起一个最小 Spring 上下文（@EnableScheduling + 真实 MilvusSyncService bean），
 * 从 {@link ScheduledTaskHolder} 里找 cron 表达式，确认注册成功。
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = MilvusTombstoneScheduleWiringTest.WiringConfig.class)
class MilvusTombstoneScheduleWiringTest {

    private static final String EXPECTED_CRON = "0 10 * * * ?";

    @Autowired
    private List<ScheduledTaskHolder> scheduledTaskHolders;

    @Test
    @DisplayName("purgeExpiredTombstones 的 cron 已被 Spring 注册（不是只写了注解没人调）")
    void cronIsRegistered() {
        assertFalse(scheduledTaskHolders.isEmpty(), "应有 ScheduledTaskHolder（@EnableScheduling 生效）");
        List<ScheduledTask> tasks = scheduledTaskHolders.stream()
                .flatMap(holder -> holder.getScheduledTasks().stream())
                .toList();
        assertFalse(tasks.isEmpty(), "定时任务集合不应为空");

        boolean registered = tasks.stream().anyMatch(task ->
                task.getTask() instanceof CronTask cronTask
                        && EXPECTED_CRON.equals(cronTask.getExpression()));
        assertTrue(registered, "应注册 cron=" + EXPECTED_CRON + " 的墓碑清理任务；实际任务数=" + tasks.size());
    }

    @Test
    @DisplayName("清理逻辑本身有效：过期墓碑被删、未过期的保留")
    void purgeRemovesOnlyExpired() {
        JdbcTemplate jdbc = WiringConfig.jdbc();
        Integer expired = jdbc.queryForObject(
                "SELECT COUNT(*) FROM ai_kb_milvus_tombstone WHERE expire_time < NOW()", Integer.class);
        int purged = WiringConfig.service().purgeExpiredTombstones();
        assertEquals(expired == null ? 0 : expired, purged, "删除行数应等于过期行数");

        Integer remainExpired = jdbc.queryForObject(
                "SELECT COUNT(*) FROM ai_kb_milvus_tombstone WHERE expire_time < NOW()", Integer.class);
        assertEquals(0, remainExpired == null ? 0 : remainExpired, "过期行应被清空");
        Integer future = jdbc.queryForObject(
                "SELECT COUNT(*) FROM ai_kb_milvus_tombstone WHERE expire_time >= NOW()", Integer.class);
        assertEquals(1, future, "未过期的那条必须保留");
    }

    @Configuration
    @EnableScheduling
    static class WiringConfig {

        private static JdbcTemplate jdbcTemplate;
        private static MilvusSyncService milvusSyncService;

        @Bean
        public JdbcTemplate wiringJdbcTemplate() {
            JdbcDataSource ds = new JdbcDataSource();
            ds.setURL("jdbc:h2:mem:wire_" + UUID.randomUUID().toString().replace("-", "")
                    + ";MODE=MySQL;DATABASE_TO_UPPER=false;DB_CLOSE_DELAY=-1");
            ds.setUser("sa");
            JdbcTemplate template = new JdbcTemplate(ds);
            template.execute("CREATE TABLE ai_kb_milvus_tombstone ("
                    + " id BIGINT AUTO_INCREMENT PRIMARY KEY, tenant_id BIGINT, knowledge_id BIGINT,"
                    + " segment_id BIGINT, perm_version BIGINT, segment_updated_at BIGINT,"
                    + " event_id VARCHAR(64), expire_time DATETIME)");
            template.update("INSERT INTO ai_kb_milvus_tombstone (tenant_id, knowledge_id, segment_id,"
                    + " perm_version, segment_updated_at, event_id, expire_time) "
                    + "VALUES (1, 3, 900001, 1, 1000, 'old', DATEADD('DAY', -1, NOW()))");
            template.update("INSERT INTO ai_kb_milvus_tombstone (tenant_id, knowledge_id, segment_id,"
                    + " perm_version, segment_updated_at, event_id, expire_time) "
                    + "VALUES (1, 3, 900002, 1, 2000, 'new', DATEADD('DAY', 3, NOW()))");
            jdbcTemplate = template;
            return template;
        }

        @Bean
        public MilvusSyncService wiringMilvusSyncService(JdbcTemplate wiringJdbcTemplate) {
            milvusSyncService = new MilvusSyncService(wiringJdbcTemplate, mock(MilvusServiceClient.class),
                    "tuopu_it_wiring");
            return milvusSyncService;
        }

        static JdbcTemplate jdbc() {
            return jdbcTemplate;
        }

        static MilvusSyncService service() {
            return milvusSyncService;
        }
    }

}