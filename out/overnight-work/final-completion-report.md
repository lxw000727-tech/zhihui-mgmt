# 彻底完成长任务 · 总报告

> 任务：阶段二（MQ 落地与挂起项清零）→ 阶段三（Python 编排服务）→ 阶段四（部署形态与尾巴清零）
> 执行窗口：后端 ZCode（完全访问），前端同窗口按前端线口径执行
> 前置：续批十三收口门禁已签收（`c55013dd`）+ 收口小批 A/B/C 已结清（`0e33a855`）
> 仓库：后端 `E:\xm\tuopu-erp`（分支 `snapshot`，推送 `git push myhub snapshot:main`）；前端 `E:\xm\tuopu-ui`（分支 `main`）

## 进度总览

| 阶段 | 部分 | 状态 | commit |
| --- | --- | --- | --- |
| 二 | 1 RabbitMQ + outbox | **已完成，待门禁统一签收** | 见「第 1 部分」节 |
| 二 | 2 发运通知 | 未开始 | — |
| 二 | 3 索引同步上 MQ | 未开始 | — |
| 二 | 4 批量导入异步专道 | 未开始 | — |
| 二 | 5 预占超时释放（111） | 未开始 | — |
| 二 | 6 挂起项三件（107/108/109） | 未开始 | — |
| 二 | 7 前端默认角色治本（L211） | 未开始 | — |
| 三 | 8–10 Python 编排 | 未开始（阶段二签收后才开） | — |
| 四 | 11–15 部署与尾巴 | 未开始（阶段三签收后才开） | — |

---

## 阶段二 · 第 1 部分：RabbitMQ 基础设施与 outbox

### 1.1 做了什么

**A. VM 上新增 RabbitMQ（不改动任何课程/既有容器）**

- 版本**开工现查**：GitHub `rabbitmq/rabbitmq-server` 最新稳定 release 为 **v4.4.1（2026-11-16，非预发布）**，受支持系列 4.4.x/4.3.x/4.2.x/4.1.x/4.0.x/3.13.x。工作区 `/opt/tuopu-compose/docker-compose.yml` 里此前预置的是 `rabbitmq:3.13-management`（12-04 架构升级时写下的占位定义，从未启动过：镜像不在本地、5672/15672 空闲、无数据卷），本次按现查结果替换为 **`rabbitmq:4.4.1-management`**（digest `sha256:d74949457982b2e9d353f8c983f6b490b3b19b83c75209761c338df4c886fc52`，283MB）。
- 纳入 `/opt/tuopu-compose` 管理：容器名 `tuopu-rabbitmq`，`restart: unless-stopped`，`mem_limit: 512m`，日志轮转 20m×3，healthcheck `rabbitmq-diagnostics -q ping`。
- **端口只绑 VM 内网**：`192.168.150.101:5672` / `192.168.150.101:15672`（VMnet8，宿主机可达；不绑 `0.0.0.0`、不绑 `127.0.0.1`）。容器内仍监听 `0.0.0.0`，否则经宿主端口映射进来的连接会被拒绝——这一点写在 `rabbitmq.conf` 注释里，避免后人误改成 `127.0.0.1` 后连不上。
- **凭据不写进编排文件**：`docker-compose.yml` 里改为 `${RABBITMQ_DEFAULT_USER:?…}` / `${RABBITMQ_DEFAULT_PASS:?…}`（缺项时 compose 直接报错退出），口令运行时随机生成（32 位 `[A-Za-z0-9]`，`openssl rand` 生成）写入 `/opt/tuopu-compose/.env`（root:root 600）。仓库内无任何明文口令。
- 插件：`rabbitmq_management` + `rabbitmq_prometheus` + **`rabbitmq_consistent_hash_exchange`**（第 3 部分按 `(tenant_id, knowledge_id)` 分区串行要用，镜像自带 4.4.1 版本）。
- 装前设了**结构防线**：脚本先用 awk 剥离 `rabbitmq:` 段，要求其余内容与备份**逐字节一致**，否则中止安装——起因见 1.5 踩坑②。

**B. 后端 outbox 基础设施（新模块 `yudao-module-mq`）**

- 表 `mq_outbox`：`id / biz_type / biz_id / event_key(唯一) / exchange_name / routing_key / payload(JSON) / status / retry_count / next_retry_time / last_error / sent_time / trace_id / tenant_id` + 标准审计列。唯一键 `uk_outbox_event_key` 是**业务幂等第一道闸**。
- 表 `mq_consumed_event`：`(event_key, consumer_group)` 唯一，消费端幂等台账。
- `MqOutboxService.append()`：业务事务内落行；唯一键冲突即幂等返回既有 id；注册 `afterCommit` 回调触发即时投递（**回滚则不触发**）。
- `MqOutboxRelay`：`PENDING →(claim 条件更新)→ SENDING → SENT / PENDING(退避) / DEAD`。双通道 = 提交后即时触发 + `@Scheduled` 扫描兜底；跨租户扫描用 `TenantUtils.executeIgnore`，逐行按行内 `tenant_id` 投递；claim 是 `WHERE status='PENDING'` 条件更新，多实例并发只有一方拿到行。
- `MqPublisher`（传输抽象）+ `RabbitMqPublisher`（真实现）：持久化消息、`publisher-confirm-type=correlated`，**ack 才算成功**；nack/超时一律抛异常走重试，宁可重投不可静默丢（消费端幂等兜底）。
- DEAD 处置：ERROR 日志 + 独立审计 logger `MQ_OUTBOX_AUDIT`（结构化字段、不记 payload）+ Micrometer 计数 `mq_outbox_{sent,retry,dead}_total`。
- `MqIdempotentConsumer`：`tryAcquire(eventKey, group)` 在**业务同一事务**内占位，业务回滚则占位一起回滚，重投可再来一次；成功 `markDone`。

**C. 配置口径**

- `application-local.yaml` / `application-dev.yaml`：RabbitMQ 连接全部改为环境变量占位（`RABBITMQ_HOST/PORT/USER/PASSWORD/VHOST`），host 默认值仅 `192.168.150.101`（本机 VM），**口令默认空**、必须注入；开启 `publisher-confirm-type: correlated`、`publisher-returns`、`template.mandatory`，并关掉模板层重试（重试只由 outbox 控制，避免双重重试放大）。
- `application.yaml`：显式写出 `yudao.mq.outbox.*` 全量参数（值与代码默认一致），便于运维核对。
- 本机开发口径：口令写在 `C:\Users\15239\AppData\Local\Temp\tuopu-mq.env`（600，不入仓，重启时 `source` 注入），值从 VM `/opt/tuopu-compose/.env` 现取。

### 1.2 改动文件清单

**新增**

| 文件 | 说明 |
| --- | --- |
| `yudao-module-mq/pom.xml` | 新模块（依赖 biz-tenant / mybatis / mq starter / spring-rabbit / micrometer-core） |
| `yudao-module-mq/.../dal/dataobject/outbox/MqOutboxDO.java` | 发件箱 DO（继承 TenantBaseDO） |
| `yudao-module-mq/.../dal/dataobject/outbox/MqConsumedEventDO.java` | 消费幂等台账 DO |
| `yudao-module-mq/.../dal/mysql/outbox/MqOutboxMapper.java` | 含 claim/markSent/markRetry/markDead（手写 SQL 全部显式带 `tenant_id` + `deleted=0`） |
| `yudao-module-mq/.../dal/mysql/outbox/MqConsumedEventMapper.java` | 幂等台账 Mapper |
| `yudao-module-mq/.../framework/outbox/MqOutboxProperties.java` | `yudao.mq.outbox.*` 配置 + 非法值钳制 |
| `yudao-module-mq/.../framework/outbox/MqOutboxConfiguration.java` | 交换机声明、投递线程池、`@EnableScheduling` |
| `yudao-module-mq/.../service/outbox/MqOutboxService.java` / `MqOutboxServiceImpl.java` | 写入入口（事务内、幂等、afterCommit 触发） |
| `yudao-module-mq/.../service/outbox/MqOutboxAppend.java` | 写入请求（可指定 exchange/routingKey，第 3 部分要用） |
| `yudao-module-mq/.../service/outbox/MqPublisher.java` / `RabbitMqPublisher.java` | 传输抽象 + RabbitMQ 实现（confirm 语义） |
| `yudao-module-mq/.../service/outbox/MqOutboxRelay.java` | 投递状态机 + 审计 + 指标 |
| `yudao-module-mq/.../service/outbox/MqIdempotentConsumer.java` | 消费幂等 |
| `yudao-module-mq/src/test/...` | `MqOutboxTest`（8 例）+ H2 schema/clean/yaml |
| `yudao-framework/.../mq/core/MqConstants.java` | 交换机/header 常量 |
| `yudao-framework/.../mq/core/MqEventEnvelope.java` | 统一事件信封（业务负载一律放 payload Map） |
| `sql/mysql/upgrade/20261205_mq_outbox.sql` | 两张表 DDL（可重跑） |
| `yudao-server/src/test/java/cn/iocoder/yudao/MqOutboxIT.java` | live 闭环 IT（3 例） |

**修改**

| 文件 | 改动 |
| --- | --- |
| `pom.xml` | `<modules>` 增加 `yudao-module-mq` |
| `yudao-server/pom.xml` | 依赖 `yudao-module-mq` |
| `yudao-framework/.../rabbitmq/config/YudaoRabbitMQAutoConfiguration.java` | Jackson 转换器增加 **trusted packages 白名单**（见 1.5 踩坑①） |
| `yudao-server/src/main/resources/application.yaml` | 新增 `yudao.mq.outbox.*` 显式配置块 |
| `yudao-server/src/main/resources/application-local.yaml` | RabbitMQ 连接改环境变量占位 + confirm/mandatory；移除明文 `rabbit/rabbit` |
| `yudao-server/src/main/resources/application-dev.yaml` | 同上，移除上游默认 `guest/guest` |

**VM（不入仓，属部署产物）**

| 路径 | 说明 |
| --- | --- |
| `/opt/tuopu-compose/docker-compose.yml` | rabbitmq 段重写（版本/凭据占位/健康检查/日志轮转）；其余段经结构防线校验逐字节不变 |
| `/opt/tuopu-compose/docker-compose.yml.bak-20261205` | 变更前备份 |
| `/opt/tuopu-compose/rabbitmq/rabbitmq.conf` | 监听/内存水位/心跳 |
| `/opt/tuopu-compose/rabbitmq/enabled_plugins` | management + prometheus + consistent_hash_exchange |
| `/opt/tuopu-compose/.env` | 凭据（600，不入仓） |

### 1.3 测试与计数

| 范围 | 命令 | 结果 |
| --- | --- | --- |
| outbox 单测 | `mvn -o -pl yudao-module-mq test` | **8 F0/E0/S0** |
| outbox live IT | `mvn -o -pl yudao-server -Dtest=MqOutboxIT test` | **3 F0/E0/S0** |
| 六套既有 IT + 新 IT | `-Dtest=KnowledgeProbeIT,KnowledgeScaffoldIT,MilvusRebuildIT,MilvusSyncIT,NativeMilvusIT,ElasticsearchMetadataIT,MqOutboxIT` | **32 F0/E0/S0**（29 既有 + 3 新增） |
| system | `mvn -o -pl yudao-module-system test` | **534 F0/E0/S8**（基线 534） |
| erp | 同上 | **201 F0/E0/S0**（基线 201） |
| ai | 同上 | **316 F0/E0/S85**（基线 316；目录内另有 4 个历史 live 探针报告已排除，非本次运行） |
| mes | 同上 | **230 F0/E0/S0**（基线 230） |
| mq（新） | 同上 | **8 F0/E0/S0** |

`MqOutboxTest` 8 例覆盖：①事务回滚不落行不投递；②提交后恰投递一次（重复扫描不再投）；③失败退避重试（`retry_count+1`、`next_retry_time` 后移、错误摘要落库、未到期不被扫到）；④超限置 DEAD 且不再自动重试；⑤append 幂等（同 eventKey 只一行）；⑥claim 互斥（终态行 claim 必失败）；⑦信封字段完整（租户/路由键/payload）；⑧消费幂等台账（同 eventKey 同组只放行一次，跨组互不影响）。

`MqOutboxIT` 3 例（真 broker）覆盖：①提交后状态推进到 SENT、broker 收到 1 条且信封与 payload 完整、无第二条；②重复 append 只一行只一条消息；③手动补扫不会重复投递已终态事件。

### 1.4 live 证据

| 项 | 证据 |
| --- | --- |
| Broker 版本 | `rabbitmqctl version` → **4.4.1**；管理台 `rabbitmq_version=4.4.1 erlang=29.1.3` |
| 容器 | `tuopu-rabbitmq \| rabbitmq:4.4.1-management \| Up (healthy)`；`mem=536870912`、`restart=unless-stopped`；`started=2026-12-05T05:58:18Z` |
| 监听地址 | `ss -lntp` → 仅 `192.168.150.101:5672` 与 `192.168.150.101:15672`；VM 内 `curl 127.0.0.1:15672` → 拒绝（**非 0.0.0.0**） |
| 宿主机可达 | 管理台 `GET /api/overview` → **200**（经 VMnet8）；错误口令 → **401** |
| vhost/权限 | vhost 仅 `['tuopu']`；用户 `tuopu` 对 vhost `tuopu` 权限 `.* .* .*`；对 `/` 请求 → **404**（无权限） |
| 交换机 | `tuopu.mq.topic`(topic,durable)、`tuopu.mq.dlx`(direct,durable) 由应用启动自动声明 |
| 队列 | 业务队列为空（首次业务投递在第 2 部分）；fixture 队列 `tuopu_it_outbox_queue` 已在 IT 结束时删除 |
| outbox 表 | `mq_outbox` / `mq_consumed_event` 建成，行数 0（IT 清理后） |
| 应用启动 | 日志 `[MqOutboxConfiguration] outbox 已启用：batchSize=50 maxRetry=5 backoff=[10, 30, …]`；`项目启动成功` |
| relay 健康 | 启动后日志中 `scheduledScan 异常` / `dispatchNow 异常` / `onFailure` 命中数 **0**；`MQ_OUTBOX_AUDIT` 命中数 **0**（无 DEAD） |
| IT 实跑 | `[outbox-it] 投递闭环 OK：id=22 eventKey=it-outbox-deliver-1` |
| 课程/既有容器 | 变更前后 9 个容器 ID 与状态完全一致；**ES `StartedAt=2026-12-05T01:41:37Z`、`RestartCount=0`**（未被重建） |

### 1.5 踩坑与处置（已修，留档）

① **Jackson trusted packages 只做精确包名匹配**。Spring AMQP 默认只信任 `java.util`/`java.lang`，自定义事件类被拒（`IllegalArgumentException: The class … is not in the trusted packages`）。先按"包前缀"写了 `cn.iocoder.yudao`——**不生效**（此版本不认父子包前缀）；改为精确包名 `cn.iocoder.yudao.framework.mq.core` 后通过。因此定下设计约束：**所有 MQ 消息体都是 `MqEventEnvelope`，业务负载一律放 `payload` Map**，白名单保持单一包、不用 `*`。

② **MySQL DATETIME 无小数秒导致刚写入的行被漏投一轮**。`next_retry_time` 用 `LocalDateTime.now()`（带纳秒）落库会被四舍五入到下一秒，`next_retry_time <= NOW()` 当场不成立。改为 `.withNano(0)`（首投与重试都改）。表现是"提交后要等下一轮扫描才投"，容易被误判成投递器坏了。

③ **`@ConditionalOnBean` 不能用在 `@Component` 上**。`RabbitMqPublisher` 早期加了 `@ConditionalOnBean(RabbitTemplate.class)`，组件扫描阶段条件评估早于 `RabbitTemplate` 定义，导致 publisher 没注册、投递静默失败。去掉注解（`spring-rabbit` 在 classpath 且已配置时 `RabbitTemplate` 必然存在）。

④ **异步即时投递会与测试里的手动扫描竞争**。IT 一开始断言"`dispatchBatch` 返回 1"，但 `immediate-dispatch=true` 时 afterCommit 已抢先投完，返回 0。断言改为**等最终状态**（轮询到 SENT）+ 验证 broker 侧消息数与内容。

⑤ **灌 compose 时的誊写事故（未造成影响）**。第一次安装把 ES 的 `xpack.security.http.ssl.enabled` 误写成 `xpack.http.ssl.enabled`；因脚本设计为先 diff 预览、再安装、最后才 `up`，`up` 未执行到，ES 容器未被重建（`StartedAt`/`RestartCount` 前后一致）。已改回，并加了"rabbitmq 段之外逐字节一致"的结构防线，同类誊写错误此后无法装上。

### 1.6 未做 / 已知边界

| 项 | 说明 |
| --- | --- |
| 管理台未上 TLS | 15672 为 HTTP，仅 VMnet8 内网可达；生产化需反代 + TLS，登记为后续硬化项 |
| broker 用户为 administrator | 本地开发口径（单用户全权限）。生产需最小权限用户（仅目标 vhost 的 configure/write/read），登记为部署前硬化项 |
| 课程容器 `mq`（rabbitmq:3.8，已退出） | 占位 `0.0.0.0:5672/15672`，与本次容器**端口共存**；当前 `exited` 不冲突，若被启动会抢占端口。**按红线未动课程容器**，仅登记风险 |
| 扫描空转 | 每 2s 一次 `SELECT`（走 `idx_outbox_due`）；正常路径靠 immediate-dispatch，扫描仅兜底，如需降频改 `scan-interval-ms` 即可 |
| 业务侧尚无写入方 | 本部分只交基础设施；首个业务投递（发运通知）在第 2 部分 |