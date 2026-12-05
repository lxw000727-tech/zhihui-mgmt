# 彻底完成长任务 · 总报告

> 任务：阶段二（MQ 落地与挂起项清零）→ 阶段三（Python 编排服务）→ 阶段四（部署形态与尾巴清零）
> 执行窗口：后端 ZCode（完全访问），前端同窗口按前端线口径执行
> 前置：续批十三收口门禁已签收（`c55013dd`）+ 收口小批 A/B/C 已结清（`0e33a855`）
> 仓库：后端 `E:\xm\tuopu-erp`（分支 `snapshot`，推送 `git push myhub snapshot:main`）；前端 `E:\xm\tuopu-ui`（分支 `main`）

## 进度总览

| 阶段 | 部分 | 状态 | commit |
| --- | --- | --- | --- |
| 二 | 1 RabbitMQ + outbox | **已完成，待门禁统一签收** | `ba23a04d` |
| 二 | 2 发运通知 | **已完成，待门禁统一签收** | 见「第 2 部分」节 |
| 二 | 3 索引同步上 MQ | **已完成，待门禁统一签收** | 见「第 3 部分」节 |
| 二 | 4 批量导入异步专道 | **已完成，待门禁统一签收** | 见「第 4 部分」节 |
| 二 | 5 预占超时释放（111） | **已完成，待门禁统一签收** | 见「第 5 部分」节 |
| 二 | 6 挂起项三件（107/108/109） | **已完成，待门禁统一签收** | 见「第 6 部分」节 |
| 二 | 7 前端默认角色治本（L211） | **已完成，待门禁统一签收** | 见「第 7 部分」节 |
| 三 | 8 Python 骨架与契约 | **已完成** | 见「阶段三 第 8 部分」节 |
| 三 | 9 编排管线迁移 | 未开始 | — |
| 三 | 10 切换演练与探针 | 未开始 | — |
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
---

## 阶段二 · 第 2 部分：发运通知（outbox 首个业务投递）

### 2.1 做了什么

**A. 存储选型：新建独立表 `erp_shipment_notify`（不复用 `system_notify_message`）**

开工先盘点了两条路，取舍理由：

| 方案 | 优点 | 否决/采纳理由 |
| --- | --- | --- |
| 复用 `system_notify_message`（+ `system_notify_template`） | 与系统站内信中心统一，前端页面现成 | **不采纳**：①本页权限串明确要求 `erp:shipment-notify:query`，复用则要么改 system 权限串（越界改 system 安全模型）、要么前端用 erp 权限调 system 接口（权限与数据域不一致）；②system 站内信是"我的全部通知"，没有发运单/节点维度，无法按单据追溯；③该表没有 `(event_key, receiver_id)` 级唯一键，消费幂等只能靠应用层，不如数据库约束硬 |
| 新建 `erp_shipment_notify` | 权限串、查询维度、幂等约束都能按需求设计；不动 system 模块 | **采纳** |

代价是新增一张表与一套 CRUD，换来领域边界清晰、未触碰 system 模块（其 534 个测试零改动即通过）。

**B. 生产端：状态变更只写 outbox，不直接发 MQ**

- 三个节点接入 `ErpSaleShipmentServiceImpl`：装车 `doLoad`、发运 `doShip`、签收 `doSign`（finish=true）。
- 调用点都在**同一业务事务**内 → 状态回滚则事件一起回滚，状态提交则事件必达。
- 幂等键 `shipment:{shipmentId}:{node}:{nodeId}`，`nodeId` 是每次动作新建的 `erp_sale_shipment_node` 行 id：
  同一次动作重试不重复通知；下一次动作（哪怕同类型节点）仍是新事件。
- 自提单（配送方式 4）在 `doLoad` 里装车即全量签收 → **同一事务发 LOADED + SIGNED 两条**，与实际发生的两个节点一致。

**C. 消费端：幂等 + 租户 + 接收人**

- 队列 `tuopu.erp.shipment-notify` 绑 `tuopu.mq.topic` / `tuopu.mq.shipment.status.changed`；死信 `tuopu.erp.shipment-notify.dlq` 绑 `tuopu.mq.dlx`。
- 消费链路：校验信封 → `TenantUtils.execute(tenantId)` 还原租户 → `tryAcquire(eventKey, group)` 占位 → 解析 payload → 计算接收人 → 逐人落库 → `markDone`，**整段一个事务**。
- 接收人 = **订单创建人**（`erp_sale_order.creator`，非用户 id 时忽略）+ **发运岗**（`ship_staff` 角色启用成员），`LinkedHashSet` 去重。
- 双重幂等：`mq_consumed_event` 唯一键（事件级）+ `erp_shipment_notify` 唯一键 `(event_key, receiver_id)`（人级）。
- 失败处理：容器重试 3 次（1s/2s 退避）后 `default-requeue-rejected=false` → broker 按队列 DLX 参数转死信，不静默丢。

**D. 前端页面 + 权限**

- 页面：`销售管理 / 销售业务 / 发运通知`（菜单 id 13561），权限串 `erp:shipment-notify:query`；按钮"标记已读/全部已读"用 `erp:shipment-notify:update`（按钮 id 13562）。
- 功能：未读红点+浅色底、节点标签、按时间倒序分页、单条已读、全部已读、未读计数、按单号/节点/已读状态筛选。
- 授权：**仅 tenant_id=1** 的 `super_admin`(1) / `gm`(20103) / `sale_manager`(20105) / `sale_staff`(20106) / `ship_staff`(20121) 各授 2 项（菜单+按钮）。同 code 的 10103/10105/… 属 **tenant 100**，按红线**未触碰**。

**E. 顺带修复的两个阻塞项（不修则功能不可用）**

- `@EnableRabbit` 缺失：`@RabbitListener` 不生效，监听容器不启动，RabbitTemplate 是懒连接 → 队列/绑定根本不会被声明（第一部分只在 IT 里临时建连，所以当时看不到问题）。补在 `MqOutboxConfiguration`。
- 消费端重试/死信参数：补 `spring.rabbitmq.listener.simple.*`（3 次重试 + 不 requeue），否则失败消息会无限重投。

### 2.2 改动文件清单

**新增（后端）**

| 文件 | 说明 |
| --- | --- |
| `yudao-module-erp/.../dal/dataobject/sale/ErpShipmentNotifyDO.java` | 通知 DO |
| `yudao-module-erp/.../dal/mysql/sale/ErpShipmentNotifyMapper.java` | 我的分页/未读数/已读/全部已读 |
| `yudao-module-erp/.../service/sale/ErpShipmentNotifyService.java` + `Impl` | 查询与落库（含幂等跳过） |
| `yudao-module-erp/.../service/sale/mq/ErpShipmentNotifyEventPublisher.java` | 生产端：写 outbox |
| `yudao-module-erp/.../service/sale/mq/ShipmentNotifyHandler.java` | 消费逻辑（事务边界、接收人、文案） |
| `yudao-module-erp/.../service/sale/mq/ShipmentNotifyConsumer.java` | `@RabbitListener` 薄壳（租户还原 + 异常上抛） |
| `yudao-module-erp/.../framework/mq/ErpShipmentNotifyMqConfiguration.java` | 队列/DLQ/绑定声明 |
| `yudao-module-erp/.../controller/admin/sale/ErpShipmentNotifyController.java` | 4 个端点（my-page / unread-count / read / read-all） |
| `yudao-module-erp/.../vo/shipment/ErpShipmentNotifyPageReqVO.java`、`ErpShipmentNotifyRespVO.java` | VO |
| `yudao-module-erp/src/test/.../mq/ErpShipmentNotifyTest.java` | 9 例 |
| `sql/mysql/upgrade/20261205_erp_shipment_notify.sql` | 表 DDL |
| `sql/mysql/upgrade/20261205_erp_shipment_notify_menu.sql` | 菜单+按钮+授权（幂等，仅 tenant 1） |
| `out/overnight-work/part2_shipment_notify_live.py` / `part2-shipment-notify.json` | live 脚本与证据 |

**修改（后端）**

| 文件 | 改动 |
| --- | --- |
| `yudao-module-erp/pom.xml` | 依赖 `yudao-module-mq` |
| `ErpSaleShipmentServiceImpl.java` | 三处节点后发事件（**未动** `updateStockCountReserved` / `updateSaleOrderDeliveryStatus` 红线函数） |
| `ErrorCodeConstants.java` | 新增 `SHIPMENT_NOTIFY_NOT_EXISTS`(1_030_608_000) |
| `ErpSaleShipmentDatabaseTest.java` | 新增 `@MockitoBean` 隔离事件发布器 |
| `shipment-test-schema.sql` / `clean.sql` | 新增通知表 |
| `MqOutboxConfiguration.java` | 补 `@EnableRabbit` |
| `application.yaml` | 消费端 retry/DLQ 参数 |
| `PermissionApi.java` + `Impl` + `RoleMapper.java` | 新增 `getUserIdsByRoleCodes`（只取启用角色，租户按上下文） |

**新增（前端 `E:\xm\tuopu-ui`）**

| 文件 | 说明 |
| --- | --- |
| `src/api/erp/sale/shipment-notify/index.ts` | 4 个接口封装 + 节点选项 |
| `src/views/erp/sale/shipment-notify/index.vue` | 列表页（未读标记/已读/全部已读/倒序分页/筛选） |

### 2.3 测试与计数

| 范围 | 命令 | 结果 |
| --- | --- | --- |
| 发运通知专项 | `mvn -o -pl yudao-module-erp -Dtest=ErpShipmentNotifyTest test` | **9 F0/E0/S0** |
| ERP 全量 | `mvn -o -pl yudao-module-erp test` | **210 F0/E0/S0**（201 基线 + 9 新增） |
| system | 同上五模块合并跑 | **534 F0/E0/S8**（基线 534） |
| ai | 同上 | **316 F0/E0/S85**（基线 316） |
| mes | 同上 | **230 F0/E0/S0**（基线 230） |
| mq | 同上 | **8 F0/E0/S0** |
| 六套既有 IT + MqOutboxIT | `-Dtest=KnowledgeProbeIT,…,MqOutboxIT` | **32 F0/E0/S0**（29 + 3） |
| 前端 | `vue-tsc --noEmit` / `eslint` 新文件 | 双 **0 错误** |

`ErpShipmentNotifyTest` 9 例覆盖：装车/发运/签收三节点标题与正文（含签收三种结果文案）｜订单创建人 + 发运岗去重｜无创建人时只发发运岗｜创建人本身是发运岗不重复｜同一事件重复投递不增加通知｜**幂等台账失效时唯一键兜底**｜未读数与倒序分页｜单条已读幂等｜**越权标已读被拒（1_030_608_000）且状态不变**。

### 2.4 live 证据（真 broker + 真库 + 真前端）

| 项 | 证据 |
| --- | --- |
| 走的单据 | 订单 **15124** → 出库 **15615** → 发运单 **FY20261205000001**（id 21，方式 1 厂家配送） |
| 三节点 | 装车 15:49:40 → 发运 15:49:42 → 签收 15:49:44（全部通过接口调用完成） |
| outbox | `shipment:21:LOADED:80` / `SHIPPED:81` / `SIGNED:82`，三条均 `status=SENT retry_count=0` |
| 消费 | 三个事件均 `mq_consumed_event.status=DONE result=NOTIFIED_6` |
| 通知落库 | 18 条 = 3 节点 × 6 人（创建人 9500 + 发运岗 9525/9718/9719/9720/9721） |
| 前端可见 | 菜单「销售管理/销售业务/发运通知」可见；列表 3 条倒序（签收→发运→装车）；未读 3 条 |
| 单条已读 | 点第 1 条「标记已读」→ 未读 2 条 |
| 全部已读 | 点「全部已读」→ 未读 **0 条**，按钮置灰 |
| 作用域正确 | 库内核对：admin(9500) 3 条 `read_status=1`；其余 5 人 15 条仍 `read_status=0`（"全部已读"只影响自己） |
| 截图 | 已读后页面截图（未读 0 条 / 共 3 条 / 节点标签与倒序正确） |

### 2.5 未做 / 已知边界

| 项 | 说明 |
| --- | --- |
| 通知只做站内 | 未接短信/邮件/企微（任务只要求站内通知） |
| 无"通知详情"页 | 列表用 `show-overflow-tooltip` 展示全文；内容短（≤512 字），暂不需要详情页 |
| 消费端分区串行 | 本部分不需要（单队列、单消费者、事件本身带幂等键）；按 key 分区串行是第 3 部分的前置要求 |
| 前端构建 | 只做了 `vue-tsc` + `eslint` 与 dev 实跑；未跑 `build:prod`（阶段二门禁统一跑全量前端冒烟） |

---

## 阶段二 · 第 3 部分：索引同步上 MQ（承接 ISSUE-113）

### 3.1 做了什么

**A. 传输通道：一致性哈希交换机 + 单消费者**

- 交换机 `tuopu.mq.kb-sync`（`x-consistent-hash`，durable），队列 `tuopu.ai.kb-sync`（绑定权重 100），死信 `tuopu.ai.kb-sync.dlq`。
- **分片键 = routing key = `tenantId:knowledgeId`**：同一知识库的事件必落同一队列；队列单消费者（`concurrency="1"`）→ 同库串行。
  多实例扩展时每实例一个队列（同一交换机），同键仍只进一个消费者，**不依赖 JVM 锁**。
- 生产端 `KbSegmentSyncEventPublisher` 只写 outbox；消费端 `KbSegmentSyncConsumer`（薄壳）+ `KbSegmentSyncHandler`（逻辑）。

**B. 接入点：分段的增/改/删/启停**

| 入口 | 事件 |
| --- | --- |
| `createKnowledgeSegment`（单条新增） | UPSERT |
| `createKnowledgeSegmentBySplitContent`（文档切片批量） | 逐分段 UPSERT |
| `updateKnowledgeSegment` | UPSERT |
| `updateKnowledgeSegmentStatus`（启停） | UPSERT（停用由消费端按库判定为删除） |
| `deleteKnowledgeSegment` / `deleteKnowledgeSegmentByDocumentId` | DELETE |

`simple` 向量引擎仍同步写（旧行为不变）；**ES 与原生 Milvus 改为经 MQ 异步同步**，这正是「只换传输通道、不重写同步逻辑」：
`MilvusSyncService.applyUpsert/applyDelete` 与 `ElasticsearchIndexService.syncSegment/deleteSegment` 都是续批十三已有实现。

**C. 以 MySQL 为真相源（防覆盖的关键）**

事件只作「触发信号」：消费端**现查库**拿 content / status / `perm_version` / `dept_scope_mode` / `dept_ids`，再写引擎。
因此乱序或重复投递都不会把旧内容写回去；删除时库里已无行，按删除处理（墓碑 + 双引擎删除）。

**D. 串行域（本部分门禁项）**

新增 `SerialGuard`（Redisson 实现，跨进程）：
- 增量同步持**全局读锁** + 该 `tenant:knowledge` 的独占锁；
- 全量重建持**全局写锁**（`KbRebuildService` 是唯一运维/接口入口），与增量天然互斥，增量之间仍可并行；
- 拿不到锁 → 抛异常 → MQ 重试 → 重试耗尽进死信，**不静默跳过**。

**E. 水位条件推进（防御纵深）**

`advanceWatermark` 从「无条件覆盖」改为「`WHERE 旧值 < 新值` 才更新，否则保持」：
只防水位被旧事件回退，**不防数据覆盖**（覆盖由 C/D 两项共同防住）。墓碑 SQL 也改为 Java 侧算过期时间，去掉 `DATE_ADD(... INTERVAL ? DAY)` 这种只有 MySQL 认的写法。

**F. 权限口径不变**

权限变更仍走库事务 + `perm_version+1`，检索侧 `perm_version != indexed_perm_version` 直接 fail-closed；
MQ 延迟只影响**内容新鲜度**，不产生越权窗口——由下面 3.4 的实测证明。

### 3.2 改动文件清单

**新增**

| 文件 | 说明 |
| --- | --- |
| `ai/framework/retrieval/KbSyncMqConfiguration.java` | 一致性哈希交换机 / 队列 / DLQ / 绑定 |
| `ai/service/knowledge/retrieval/KbSegmentSyncEventPublisher.java` | 生产端（写 outbox） |
| `ai/service/knowledge/retrieval/KbSegmentSyncConsumer.java` | `@RabbitListener(concurrency=1)` 薄壳 |
| `ai/service/knowledge/retrieval/KbSegmentSyncHandler.java` | 消费逻辑（真相源 / 判定 / 双引擎 / 失败上抛） |
| `ai/service/knowledge/retrieval/SerialGuard.java` + `RedissonSerialGuard.java` | 串行域抽象与 Redisson 实现 |
| `ai/service/knowledge/retrieval/KbRebuildService.java` | 全量重建唯一入口（持全局写锁） |
| `ai/src/test/.../MilvusWatermarkConcurrencyTest.java` | 4 例（门禁项：乱序/重复/并发/删后旧 upsert） |
| `ai/src/test/.../KbSegmentSyncHandlerTest.java` | 6 例（真相源/删除判定/停用/STALE/失败上抛/库不存在） |
| `out/overnight-work/part3_kb_sync_live.py` / `part3-kb-sync.json` | live 脚本与证据 |

**修改**

| 文件 | 改动 |
| --- | --- |
| `ai/pom.xml` | 依赖 `yudao-module-mq` |
| `AiKnowledgeSegmentServiceImpl.java` | 5 个写路径发事件（**未动**任何检索/权限逻辑） |
| `MilvusSyncService.java` | 水位条件推进；墓碑过期时间移到 Java 侧 |
| `MilvusRebuildConfiguration.java` | 装配 `SerialGuard` |

### 3.3 测试与计数

| 范围 | 结果 |
| --- | --- |
| AI 全量 | **326 F0/E0/S85**（316 基线 + 10 新增） |
| ERP / system / mes / mq | **210 / 534 / 230 / 8**（均 F0/E0，与基线持平） |
| 七套 IT（含 MqOutboxIT） | **32 F0/E0/S0** |
| 前端 | 本部分无前端改动 |

`MilvusWatermarkConcurrencyTest`（门禁项）4 例：旧事件后到 → `STALE_REJECTED` 且水位不回退｜同事件重复 → `DUPLICATE_IGNORED`｜**同库并发（串行域内）→ 水位必为新值**｜删除后旧 upsert 被拒且墓碑保留。

`KbSegmentSyncHandlerTest` 6 例：以库为准（CUSTOM 部门必须带 deptIds，不能放开）｜删除落双引擎｜停用视同删除｜**STALE 时两个引擎都不写**｜Milvus 失败向上抛（不吞）｜知识库不存在时跳过。

### 3.4 live 证据（真 broker + 真 ES + 真 Milvus + 真库）

| 阶段 | 证据 |
| --- | --- |
| 新增分段 446 | `POST /ai/knowledge/segment/create` → outbox `kb-seg:446:UPSERT:…` SENT；**ES `_source.content` 与提交内容一致**；**Milvus STRONG 查询返回该 id（knowledge_id=3, perm_version=1）** |
| 修改 | `PUT /ai/knowledge/segment/update` → 第二条 UPSERT SENT；ES 内容变为 v2；Milvus 该 id 仍在 |
| 删除 | `DELETE /ai/knowledge/segment/delete?id=446` → DELETE SENT；**ES 404**；**Milvus STRONG 查询为空**；`ai_kb_milvus_sync_watermark` 推进到 `…DELETE…`；`ai_kb_milvus_tombstone` 有 446 |
| 权限口径 | 用户 zhangwei(9506, sale_staff)：改 `perm_version` 前检索 **5 条命中**；`perm_version+1` 后立即检索 **0 条**，服务端日志 `[retrieval][DENY] stage=PERMISSION knowledge=3 reason=PERM_VERSION_MISMATCH`（DENY→空数组，HTTP 200；不是返回旧权限结果）。测完版本已还原、临时角色绑定已删除 |
| 清理 | 生产 Milvus 集合 STRONG 查询为空；ES 索引回到 **143**（与源库一致）；测试分段与临时绑定均清除 |

### 3.5 踩坑与处置（都已修，留档）

① **`CommonStatusEnum.ENABLE = 0`（不是 1）**。handler 一开始写死 `status == 1`，把「启用」判成「停用」，导致所有 UPSERT 都走删除分支、Milvus 永远写不进去。改用 `CommonStatusEnum.isEnable(...)`。这类魔法数字必须在评审时抓。

② **MySQL DATETIME 秒级四舍五入破坏排序键**。UPSERT 用库里 `update_time`（16:43:46.718 存成 16:43:47.000），同秒内的 DELETE 事件（…46.999）会被判「更旧」而 `STALE_REJECTED`，删除永远不生效。改用**事件时间（毫秒）**作排序键，UPSERT/DELETE 同一基准。与第 1 部分 outbox `next_retry_time` 是同一类坑。

③ **Milvus 删除是异步可见的**。`delete` 之后立刻 query 仍能读到，必须用 `consistency_level='Strong'` 或轮询；`num_entities` 也包含未 compact 的已删数据（显示 155，实际 2）。验收脚本已改用 STRONG。

④ **单条新增路径漏发事件**。最初只改了「文档切片批量」路径，`createKnowledgeSegment`（单条）没发事件，表现为「ES 有、Milvus 没有」。补齐后通过。**教训：接入点要按 controller 端点逐个对表，不能只改看起来"主"的那条。**

⑤ **ES 孤儿文档**。诊断阶段用 SQL 直删过两条分段（没走 API、没发事件），ES 里留下 2 条孤儿，把 `ElasticsearchMetadataIT` 的「索引数=源库数」断言打破（145 vs 143）。已按 chunk_id 精确定位并删除，回归恢复。**这也反证了「以库为准 + 事件驱动」的必要性：绕过入口改库会造成索引漂移。**

### 3.6 未做 / 已知边界

| 项 | 说明 |
| --- | --- |
| kb-sync 未用 `mq_consumed_event` | 幂等由「以库为准 + 水位 gate」保证，再加一层台账对单消费者是冗余；发运通知（多接收人）才需要人级台账 |
| 多实例部署 | 当前单队列单消费者；多实例时每实例一个队列（同交换机、不同队列名），代码已按分片键设计，无需改逻辑 |
| 生产集合写入 | live 验收确实往生产 Milvus 集合与 ES 索引写了 1 条测试分段，随后经 DELETE 事件删除并 STRONG 复核为空；未触碰任何生产 alias（读别名只用于查询） |
| 重建入口 | 生产入口统一走 `KbRebuildService`（持写锁）；直接调 `MilvusRebuildService` 只允许 fixture 演练。当前没有在线重建端点，属运维脚本范畴 |

---

## 阶段二 · 第 4 部分：销售订单批量导入异步专道

### 4.1 做了什么

**A. 表与状态机**

- `erp_sale_order_import_task`：`TODO → PROCESSING → DONE | PARTIAL_FAILED | FAILED`；
  唯一键 `(tenant_id, file_hash, operator_id)` —— **同一个人重复上传同一文件只会有一个任务**。
- `erp_sale_order_import_row`：保存每行的原始文本（客户名/产品名/数量/单价）与结果（订单号 / 错误码 / 原因）。

**B. 异步专道**

`POST /erp/sale-order/import/upload` 只做三件事：算文件 SHA-256 → 幂等检查 → 解析行落库 + 写 outbox；
真正建单在 MQ 消费端（队列 `tuopu.erp.sale-order-import`）执行，**逐行独立事务**，一行失败不影响其它行。

**C. 行级校验复用手工建单**

消费端按名称解析客户/产品 id 后，直接调 `ErpSaleOrderService.createSaleOrder(...)`：
- 成功 → 记录生成的订单号；
- 业务失败 → `ServiceException` 的 `code` 与 `message` **原样落库**（与手工建单同码同文）；
- 仅「名称解析不到 / 数量不是数字」这类**导入专有**问题使用导入自有错误码（1_030_609_002/003/004）。

**D. 前端**

`销售管理 / 销售业务 / 订单批量导入`（菜单 13563，权限串 `erp:sale-order:import`，仅授 tenant 1 的 super_admin/gm/sale_manager/sale_staff）：
上传、任务列表（状态/成功/失败行数）、行级结果弹窗、模板下载、结果文件下载。

### 4.2 改动文件清单

**新增（后端）**：`ErpSaleOrderImportTaskDO` / `ErpSaleOrderImportRowDO` / 两个 Mapper / `ErpSaleOrderImportService(+Impl)` /
`ErpSaleOrderImportController` / `ErpSaleOrderImportMqConfiguration` / `ErpSaleOrderImportConsumer` /
`ErpSaleOrderImportPageReqVO` / `ErpSaleOrderImportTaskRespVO` / `ErpSaleOrderImportRowRespVO` /
`sql/mysql/upgrade/20261205_erp_sale_order_import.sql` + `_menu.sql` / `ErpSaleOrderImportTest`（5 例）/
`out/overnight-work/part4_order_import_live.py` + `part4-order-import.json`

**修改**：`ErrorCodeConstants`（1_030_609_xxx 五个码）、ERP 测试 schema 与 clean 脚本。
**新增（前端）**：`src/api/erp/sale/order-import/index.ts`、`src/views/erp/sale/order-import/index.vue`。

### 4.3 测试与计数

| 范围 | 结果 |
| --- | --- |
| 导入专项 | **5 F0/E0/S0** |
| ERP 全量 | **215 F0/E0/S0**（210 + 5） |
| 前端 | `vue-tsc` / `eslint` 均 0 错误 |

导入专项 5 例：全成功→DONE｜混合→PARTIAL_FAILED 且失败行保留码与原因｜**手工建单的 ServiceException 原样透传（码 + 文案）**｜终态任务重复处理不重复建单｜`(file_hash, operator)` 唯一键生效。

### 4.4 live 证据

| 项 | 证据 |
| --- | --- |
| 文件 | 23 行（表头 + 20 合法 + 3 非法），SHA-256 `0e3425b8…e6d` |
| 任务 | id=1，`PARTIAL_FAILED`，total=23 / success=20 / failed=3 |
| 成功行 | 20 张订单落库（15125…15144），`ordersDelta=20` |
| 失败行 | 行 22 `1_030_609_002 客户不存在：不存在的客户XYZ`；行 23 `1_030_609_003 产品不存在：不存在的产品XYZ`；行 24 `1_030_609_004 行数据不合法：数量不是合法数字：abc` |
| 幂等 | 同文件第二次上传 → 返回**同一 taskId=1**；该 hash 的任务行数 **1**；`ordersDelta=0`；任务状态仍 PARTIAL_FAILED |

### 4.5 未做 / 已知边界

| 项 | 说明 |
| --- | --- |
| 测试订单保留 | 20 张真实订单（15125–15144）留在租户 1，属正常业务数据，未删除（红线：不删既有业务数据） |
| 失败行重试 | 本批不提供「只重跑失败行」的按钮；重跑口径是修文件后重新上传（新文件 = 新 hash = 新任务） |
| 上传文件不落盘 | 只存行数据与 hash，原文件不留存（结果文件由行表动态生成） |
| 单文件上限 | 5000 行（防单任务过大），超限直接拒绝 |

---

## 阶段二 · 第 5 部分：预占超时释放（ISSUE-111）

### 5.1 做了什么

- **规则**：销售出库单创建即预占库存；超过阈值（默认 **168 小时 = 7 天**，与「出库周结」节奏一致）仍未审核的，
  自动释放其明细占用的预占 —— 长期挂着的预占会压低可用库存，直接影响 MRP 与接单。
- **配置化**：`yudao.erp.stock.reservation-timeout-hours` / `scan-interval-ms` / `batch-size`，
  均可用环境变量覆盖（演练时临时调短，生产默认 7 天 / 10 分钟）。
- **不改红线**：预占本身仍走既有 `ErpStockService.updateStockCountReserved`，新服务只在**外层编排**调用，
  函数体零改动。
- **并发安全**：出库单新增 `reserved_released`（0 有效 / 1 超时释放 / 2 随审核释放），
  超时释放与「审核通过」通过**条件更新**抢同一行（0→1 vs 0→2），只有抢到的一方才动预占；
  审核时若发现已被超时释放，则跳过预占释放（库存扣减照常，货已出），避免重复释放造成超卖。
- **审计与通知**：每次释放写 `erp_stock_reservation_release`（单号/商品/仓库/数量/原因），
  并打结构化审计日志 `ERP_STOCK_RESERVATION_AUDIT`；同时通过系统站内信（模板 `stock_reservation_released`）
  通知**订单创建人**。

### 5.2 改动文件清单

**新增**：`ErpStockReservationProperties` / `ErpStockReservationConfiguration` / `ErpStockReservationReleaseDO` /
`ErpStockReservationReleaseMapper` / `ErpStockReservationReleaseService` /
`sql/mysql/upgrade/20261205_erp_stock_reservation_release.sql`（含 ALTER 幂等、通知模板、审计表）/
`ErpStockReservationReleaseServiceTest`（4 例）/ `out/overnight-work/part5_reservation_release_live.py` +
`part5-reservation-release.json`

**修改**：`ErpSaleOutDO`（加 `reservedReleased`）、`ErpSaleOutMapper`（加 CAS 与超时扫描）、
`ErpSaleOutServiceImpl.updateSaleOutStatus`（审核/反审核走 CAS）、`application.yaml`（配置项 + 环境变量占位）、
H2 测试 schema（补列与表）。

### 5.3 测试与计数

| 范围 | 结果 |
| --- | --- |
| 预占释放专项 | **4 F0/E0/S0** |
| ERP 全量 | **219 F0/E0/S0**（215 + 4） |

专项 4 例：超时释放生效（预占回退一次、状态置 1、审计 1 行、通知 1 次）｜**未过期不误放**（零调用、状态保持 0）｜
**审核先抢到时释放让行**（不双释放、不产生审计）｜**释放先抢到时审核 CAS 失败**（调用方据此跳过）。

### 5.4 live 证据

| 项 | 证据 |
| --- | --- |
| 造预占 | 订单 15145 → 出库单 15616（不审核），`reserved_count` 0 → **2** |
| 模拟超时 | `create_time` 前移 2 小时（阈值临时设为 1h、扫描 10s） |
| 释放 | 自动扫描后 `reserved_count` 2 → **0**，`reserved_released = 1` |
| 审计 | `erp_stock_reservation_release`：`15616 / 7217 / 8010 / 2.000000 / TIMEOUT` |
| 通知 | `system_notify_message` id=97 → 用户 9500（订单创建人），模板 `stock_reservation_released`，未读 |
| 未过期对照 | 另一张出库单 15618（1 件、未改时间）等一轮扫描后 `reserved_released` 仍为 **0**，`reserved_count` 保持 **1** |

### 5.5 未做 / 已知边界

| 项 | 说明 |
| --- | --- |
| 阈值默认值依据 | 7 天：出库单通常按周对账/审核，超过一周未审核基本可判作废。已在报告与代码注释写明 |
| 不提供手工释放入口 | 本批只做超时自动释放；人工释放可走「取消出库单」（既有路径） |
| live 留下的单据 | 15616（已释放预占）、15618（正常持有 1 件预占，将在 7 天后被自动释放），均为真实业务数据，未删除 |

---

## 阶段二 · 第 6 部分：挂起项三件（ISSUE-107 / 108 / 109）

### 6.1 ISSUE-107：候选库由服务端按权限枚举（已关闭）

- 多库检索入口 `searchKnowledgeSegments(ids, content)` 改为**服务端枚举**：
  逐 id 校验「存在 + 启用 + 有权限」，任一不满足即**静默剔除**并记安全指标/日志；
  传进来的 id 只作「意愿过滤」，越权 id 永远不会进入召回。
- 与旧行为的差别：旧实现用 `validateKnowledgeExists`，**不存在的 id 会抛「知识库不存在」**，
  一个伪造 id 就能让整个检索失败；现在按越权静默处理（不暴露库存在性）。
- 定向测试 `KnowledgeCandidateEnumerationTest` 3 例：不存在 id 剔除不抛错｜停用库剔除｜
  **越权库剔除且不影响其它库**（授权库仍进编排）。

### 6.2 ISSUE-108：权限变更管理入口（已关闭）

- 新端点 `PUT /ai/knowledge/update-dept-scope`（VO：id / mode=ALL|CUSTOM / deptIds），
  权限串 **`ai:knowledge:perm`**，菜单已建（13564）且**只授 super_admin**（tenant 1）。
- 实现上**直接调既有 `KnowledgePermissionService.updateDeptScope`**（同事务：perm_version+1 + 部门行重建 + 审计），
  **没有新开第二条变更通道**。
- 实测：非超管调用 → `code=403`；超管 `ALL → CUSTOM(部门 20001) → ALL`，`perm_version` **1 → 2 → 3**，
  `dept_scope_mode` 随之为 ALL→CUSTOM→ALL。

### 6.3 ISSUE-109：前端消费 incomplete（已关闭）

- `MessageList.vue` 在回答气泡内新增提示条（`el-alert` warning）：
  「知识库检索结果不完整 / 部分知识库本次未能召回（基础设施临时不可用）…」；
- `index.vue` 在流式回调里检测顶层 `data.incomplete`，把它挂到当前回答上；
- `ChatMessageVO` 增加可选字段 `knowledgeIncomplete?: boolean`。
- 也就是说：后端 `partialFailure=true` 时前端**显式提示**，不再静默当完整结果展示。
- 校验：`vue-tsc` 与 `eslint` 均 0 错误；**live 未造出引擎故障场景**（见 6.4 边界说明）。

### 6.4 本部分边界

| 项 | 说明 |
| --- | --- |
| 109 的 live 证据 | 需要“某一检索引擎临时不可用”才能触发 `incomplete`；本批没有对生产链路做故障注入（避免污染索引），因此 109 的证据是「代码路径 + 前端类型/构建校验」，不是运行截图 |
| 107 的 live 证据 | 同上：伪造 id 的端到端表现由单测覆盖（3 例）；live 侧只验证了 108 的权限与版本推进 |

---

## 阶段二 · 第 7 部分：前端默认角色治本（L211）

- 删除 `ConversationList.vue` 里写死的 `const AI_DEFAULT_ROLE_ID = 1`。
- 新建 `GET /ai/chat/conversation/default-role`：返回当前租户**第一个启用的公开角色**（`{roleId, roleName}`），
  没有配置时返回 `null`。
- 前端新建会话改为：先取默认角色 → 取不到就提示「当前租户没有可用的聊天角色，请管理员在 AI 控制台启用公开角色并绑定模型」；
  取到了再建会话，失败时**透传后端 `msg`**（不再一律显示“未完成初始化”的假象文案）。
- 实测：`GET /ai/chat/conversation/default-role` → `{"roleId":1,"roleName":"小普智询"}`。
- 前端 `vue-tsc` + `eslint` 0 错误。

---

## 阶段二门禁自检（2026-12-05 18:20）

### 已达成

| 门禁项 | 结果 |
| --- | --- |
| 第 1–7 部分代码完成 | ✅ 七个部分全部实现并推送 |
| 后端四线单测 | system **534** / erp **219** / ai **329** / mes **230** / mq **8**，全部 **F0/E0** |
| 前端 tsc + eslint | 新增/修改文件 0 错误 |
| 三开关默认值 | `keyword-backend=mysql`、`vector-backend=simple`、`chat-backend=java` 未改动 |
| 红线 diff | `updateStockCountReserved` / `updateSaleOrderDeliveryStatus` 函数体、退款双通道口径**零改动**；预占释放只在 cadence 外层编排调用 |
| 生产 alias | `tuopu_kb_seg_read_milvus → tuopu_kb_seg_native_v1` 全程只读，本批无任何 alias 切换 |
| ISSUE 关闭 | 107 / 108 / 109 / 111 均有关闭证据节；113 为上一批已关，本批仅回引 |

### ⚠ 未达成（外部依赖阻塞，非代码缺陷）

**阿里云百炼账户欠费**：`{"code":"Arrearage","message":"Access denied, please make sure your account is in good standing."}`，
embedding 与生成调用全部 400。导致依赖真实 embedding 的 IT 无法通过：

| IT | 结果 | 归因 |
| --- | --- | --- |
| `MqOutboxIT` | 3 F0/E0 ✅ | 不依赖 embedding |
| `MilvusSyncIT` | 6 F0/E0 ✅ | 不依赖 embedding（用固定向量） |
| `KnowledgeScaffoldIT` | 4 F0/E0 ✅ | 不依赖 embedding |
| `KnowledgeProbeIT` / `MilvusRebuildIT` / `NativeMilvusIT` | setUp 失败 | **Arrearage**（setUp 里要算 embedding） |
| `ElasticsearchMetadataIT` | 2 失败 | 语义检索路依赖 embedding，**Arrearage** 导致空结果 |

补充证据：ES 索引本身完好（`_count=143`，gold 文档 241「销售订单录入规范」phrase 命中 1 条），
说明失败不是数据或代码问题。

**处理**：按「外部依赖不可用、不硬撑降质」的纪律，此处**不宣称门禁通过**，停在本节等主审裁定：
1. 充值/换可用的百炼 key 后，我重跑这四套 IT 补证；或
2. 主审书面接受「这四套 IT 因外部欠费暂缺证据、其余门禁项已达成」，作为带条件签收。

在此之前，阶段二**不进入阶段三**。

### 门禁复测（2026-12-05 18:45，欠费已解除）

主审提供了可用的百炼凭证。处置与结果：

| 步骤 | 结果 |
| --- | --- |
| 凭证连通性 | 先**只读探针**（不写库）：DashScope `text-embedding-v3` 返回 200、1024 维 |
| 替换范围 | `ai_api_key` 的 id=3（TongYi，embedding 用）与 id=11（OpenAI 兼容，deepseek 生成用），均以 `ENC:` + AES-256 密文写入 |
| 回滚准备 | 变更前把两条旧密文备份到本机临时目录（600），**核对可解密后**才覆盖；临时文件已删，密钥明文与密文均未进入仓库/报告/日志 |
| 检索冒烟 | `GET /ai/knowledge/segment/search?knowledgeId=3` → code=0，**5 条命中** |
| 生成冒烟 | 角色 1 / 模型 6 流式问答：首字 3809ms、总 4363ms、回答 82 字（内容正确） |
| 七套 IT | **32 F0/E0/S0**（修复下述数据不一致后） |

**复测中发现并修复的一处数据不一致（非代码缺陷）**：
第 6 部分 108 的 live 探针把知识库 3 的 `perm_version` 推到 3、并手工对齐了 `indexed_perm_version=3`，
但 ES 文档里的 `permission_version` 仍是建索引时的 **1**，检索过滤 `permission_version = indexed` 落空 →
`ElasticsearchMetadataIT` 两例失败（别名读无命中 / 语义 gold 未命中）。
把 `perm_version`/`indexed_perm_version` 恢复为 1（与已索引文档一致）后，该 IT 3/3 通过、七套合跑 32/32 全绿。
**教训**：改权限版本号必须同步重建索引（或让索引侧跟上），否则版本过滤会把整库"藏起来"。

### 门禁结论（更新）

| 门禁项 | 结果 |
| --- | --- |
| 第 1–7 部分 | ✅ 全部完成并推送（后端 `4c6c54fd`、前端 `2ef044a`） |
| 后端四线单测 | system **534** / erp **219** / ai **329** / mes **230** / mq **8**，全 F0/E0 |
| 七套 IT | **32 F0/E0/S0** |
| 前端 tsc + eslint | 0 错误 |
| 三开关默认 / 红线 diff / 生产 alias | 均符合（见上节） |
| ISSUE 101/102/103/106/107/108/109/110/111/113/115/116/117 | 全部 CLOSED |

**阶段二门禁：全部达成**，等主审签收后进阶段三。

---

## 阶段二关段条件：墓碑定时清理接线（微提交 `b88ba674`）

**背景（主审指出）**：`MilvusSyncService.purgeExpiredTombstones()` 此前只有方法、**没有任何调用方**——
第 3 部分本应顺带完成、补证裁定第 3 步也列了，两次未做且报告未提，证据链差最后一环。

**本提交（独立、不夹带）**

| 项 | 内容 |
| --- | --- |
| 文件 1 | `MilvusSyncService.java`：新增 `scheduledPurgeExpiredTombstones()`，`@Scheduled(cron = "0 10 * * * ?")`（与既有 Redis 清理任务同风格：整点后第 10 分钟）；异常吞掉并记 ERROR，不让定时线程停摆；清理逻辑仍在 `purgeExpiredTombstones()`，保持可测/可运维直调 |
| 文件 2 | `MilvusTombstoneScheduleWiringTest.java`（新，2 例） |
| 提交哈希 | **`b88ba674`** |

**测试证据**

| 用例 | 断言 | 结果 |
| --- | --- | --- |
| `cronIsRegistered` | 起最小 Spring 上下文（`@EnableScheduling` + 真实 `MilvusSyncService` bean），从 `ScheduledTaskHolder.getScheduledTasks()` 里找到 `CronTask` 且表达式等于 `0 10 * * * ?` | ✅ 证明是**接线生效**，不是只写注解 |
| `purgeRemovesOnlyExpired` | 造 1 条过期 + 1 条未过期墓碑，调用后过期被删、未过期保留 | ✅ |

**回归**：AI 全量 **331 F0/E0/S85**（329 + 2 新增）；`MilvusSyncIT` **6 F0/E0**。
**改动范围**：仅上述 2 个文件（`git status` 可核），无其它改动。

> 生产上下文同样满足条件：`RetrievalEngineConfiguration` 已 `@EnableScheduling`，
> `MilvusSyncService` 由 `MilvusRebuildConfiguration` 以 `@Bean` 装配，`ScheduledAnnotationBeanPostProcessor`
> 对所有 bean（含 `@Bean` 产物）生效。

### 阶段三交叉影响预判

阶段三只动 Python 编排层（调 Java 检索接口、不直连 ES/Milvus、不碰权限链路），
与本次接线无耦合；第 8 部分报告将按主审要求复核并标注任何耦合点。

### 运维兜底（即日起有效，写入第 8 部分报告）

经 108 端点做**纯部门范围变更**后，目前没有自动再索引触发——该库会保持 fail-closed 不可见，
直到下一次分段事件同步或人工重建。**临时口径**：权限变更后由操作人手动触发一次该库重建
（`KbRebuildService`），并检索验证恢复后再收工。
长期解法已登记为阶段四第 12 部分事项（「权限变更自动触发再索引」）。

---

# 阶段三 · 第 8 部分：Python 编排服务骨架与契约

> 阶段二已由主审正式关段（条件签收，关段条件 `b88ba674` 已补齐并回读确认）。

## 8.1 交付物

| 项 | 内容 |
| --- | --- |
| 服务 | `E:\xm\tuopu-erp\ai-service\`（FastAPI，代码入仓便于复核） |
| 端点 | `GET /health`（无鉴权）、`GET /v1/diagnostics`（鉴权，返回 Java 连通性 + LLM 配置摘要）、`POST /v1/orchestrate`（鉴权，**第 9 部分实现**，当前 501） |
| 部署 | VM `/opt/tuopu-ai-service` → `docker compose` 的 `ai-service`，容器 `tuopu-ai-service`，`192.168.150.101:48090`，`mem_limit 512m`，healthcheck 走 `/health` |
| 鉴权 | `X-Internal-Token`（常量时间比较）+ `X-Caller-Id`（白名单 `yudao-server`/`tuopu-ops`）；缺任一或 token 错 → 401，不回显期望值 |
| 令牌来源 | VM `/opt/tuopu-compose/.env` 的 `TUOPU_AI_SHARED_TOKEN`（随机 40 位，600，**不入仓**）；compose 用 `${...:?}` 强制注入，镜像与仓库内均无默认值 |
| 契约 | `ai-service/docs/contract.md`：「Java 做权限与检索、Python 只做编排与生成」的职责边界、请求/响应形状、错误码、不变量 |

**为什么代码入仓**：契约与骨架需要主审直接 review；部署仍走 compose 的 `/opt/tuopu-ai-service`（代码用 tar 同步到该目录），本地开发目录与部署目录分离。

## 8.2 边界（写进契约，第 9/10 部分必须遵守）

- Python **不直连** ES / Milvus / MySQL；一切检索走 Java 接口（`app/java_client.py`）。
- Python **不实现权限判定**：拿到什么段落用什么；越权判定在 Java。
- 配额仍走 Java 侧 Redis 同一套计数，Python 不另起一套。
- 模型：主 `deepseek-v4.1-flash`、备 `qwen3.8-flash`，与收口小批切换结果一致；**不自动回退**。
- `orchestrate` 在管线未实现前返回 **501**，不返回假回答。

## 8.3 验证

| 项 | 结果 |
| --- | --- |
| 单测 | `pytest tests -q` → **9 passed**（健康无鉴权、diagnostics 正例且不回显 token、缺 token/缺 caller/错 token/未知 caller 四类 401、orchestrate 501、orchestrate 需鉴权、缺令牌启动失败） |
| 容器 | `tuopu-ai-service \| Up (healthy) \| 192.168.150.101:48090->48090/tcp` |
| 启动日志 | `[startup] java_base=http://192.168.150.1:48082 llm_primary=deepseek-v4.1-flash llm_configured=False` |
| 鉴权反例 | 无 token **401**、错 token **401**、缺 caller **401** |
| 鉴权正例 | 正确 token+caller → **200**，`caller=yudao-server` |
| 跨 VM→宿主连通 | `java_reachable=true`（容器访问 `192.168.150.1:48082/admin-api/actuator/health` 返回 200） |
| health 无鉴权 | **200** |

## 8.4 运维兜底（主审要求，长期有效）

> **权限变更后必须手动重建索引**：经 108 端点做纯部门范围变更后，目前没有自动再索引触发，
> 该知识库会保持 fail-closed（检索不可见）直到下一次分段事件同步或人工重建。
> 操作口径：变更成功后立即用 `KbRebuildService` 触发一次该库重建，并检索验证恢复后再收工。
> 自动触发已登记为阶段四第 12 部分事项。

## 8.5 阶段三与 Java 侧的耦合点（预判，第 9 部分复核）

| 耦合点 | 现状 | 阶段三影响 |
| --- | --- | --- |
| 多库检索 | Java 的 `searchKnowledgeSegments` 只在聊天链路内部，**未对 HTTP 暴露** | 第 9 部分若要 Python 做多库编排，需 Java 新增批量检索端点，属新增接口，须按 ISSUE 流程报主审 |
| 配额 | Java 已有 Redis 原子计数 | Python 需经 Java 接口调用，不新建计数 |
| 审计 | Java 侧 `ai_query_audit` | Python 经 Java 接口回写，不直连表 |
| 流式输出 | Java 侧 SSE | Python 侧需等价语义（首字/增量/结束标记/异常中断），第 10 部分验收 |

**本部分未发现强耦合**；上述"多库检索端点"是唯一可能需要 Java 侧配合的点，第 9 部分开工前先给结论。

---

# 阶段三 · 第 9 部分（进行中，遇架构级阻塞，先报裁定）

## 9.1 已交付

| 项 | 内容 |
| --- | --- |
| 管线骨架 | `ai-service/app/pipeline.py`：节点与 Java 管线**一一对应**（配额 → 前置(域分类/敏感词/业务数据) → 召回 → Prompt → 生成 → 审计），每段标注 Java 出处 |
| 已实现段 | **Prompt 组装**（与 Java `KNOWLEDGE_USER_MESSAGE_TEMPLATE` 同文：`<Reference>` 包裹 + 「避免提及来源」要求 + `<BizData>` 注入）；**生成**（百炼兼容模式，主 deepseek / 备 qwen，不自动回退） |
| 同值同义常量 | `RRF_K=60`、`RERANK_TOP_N=5`、`PER_ROUTE_TOP_K=20`、无召回标记 `NO_BASIS`（与 Java 现状一致：标记但照常生成，不拒答） |
| 失败语义 | 依赖未就绪时 `POST /v1/orchestrate` → **503 + `JAVA_DEPENDENCY_NOT_EXPOSED`**，响应体附四段缺口清单；**不返回假回答、不在 Python 侧另建一套** |
| 契约补充 | `docs/contract.md` §6：四段所需 Java 端点的建议形状、安全要求、常量清单 |
| 单测 | `pytest` **9 passed**（含「依赖未就绪返回 503 且缺口清单完整」） |
| 部署验证 | 容器重建后 healthy；`/v1/orchestrate` 实测 **503**，`stage=quota`，缺口 `[quota, precheck, recall, audit]` |

## 9.2 阻塞：四段必须由 Java 新增内部端点（请主审裁定）

读 Java 实现后确认，下列能力**只存在于 Java 服务内部方法**，没有 HTTP 入口：

| 段 | Java 现状 | 为什么不能在 Python 就地实现 |
| --- | --- | --- |
| 配额 | `AiChatQuotaService.checkAndIncrement`（Redis 原子计数） | 任务明确「仍走 Java 侧同一 Redis 计数，不许 Python 另起一套」 |
| 前置 | `AiBizDataQueryService.classifyDomain` / `AiSensitiveGuard.check` / `AiBizDataQueryService.query` | 词表与域规则在 Java 侧（DB/配置），Python 复制一份必然与原口径漂移 |
| 召回 | `searchKnowledgeSegments`（多库统一召回：逐库授权 + 双路 + RRF + gte-rerank-v2） | ① 多库入口**未对 HTTP 暴露**；② 现有单库端点在内部已完成 RRF+rerank，只返回 top5，Python 拿不到 RRF 前候选，**无法用同参数重做 RRF/重排**，二次重排会与 Java 口径不一致 |
| 审计 | `observabilityService.record` → `ai_query_audit` | 任务明确「经 Java 接口写同一审计表，不直写库表」 |

**三个可选方案（请主审择一）**

| 方案 | 做法 | 代价 | 风险 |
| --- | --- | --- | --- |
| **A（推荐）** | Java 新增 4 个 `/ai/internal/**` 端点（配额/前置/召回原始候选/审计），用对称内部 token + 仅容器网段；Python 严格按契约编排 | Java 侧约 300–400 行 + 一轮回归 | 接口设计与鉴权需评审；但口径 100% 同源 |
| B | Python 直连 Redis（配额）与 MySQL（审计），敏感词/域规则导出成共享文件 | 改动最小 | **违背任务红线**（不直连、不另起计数），不推荐 |
| C | 阶段三缩水：Python 只做「检索→生成→流式」，配额/前置/审计仍由 Java 外壳承担（即 Java 继续持有完整链路，Python 仅作内嵌引擎） | 最小 | 不是「管线迁移」，第 10 部分的「chat-backend=python 切换」会名不副实 |

## 9.3 未做（等裁定后继续）

- 30 题 Java/Python 双跑对比（需方案 A 的召回端点才能同口径）
- 运行态 Redis 键规范与 TTL（第 9 部分要求写进报告）—— 依赖管线跑通后再定，避免先定后改
- 第 10 部分切换/回滚演练与伪造上下文探针

## 9.4 阶段三耦合点复核结论

第 8 部分预判的「多库检索端点」已确认是硬阻塞，且**比预想更大**：不只是多库，还包括配额/前置/审计三段共四处。
其余（Prompt、生成、流式语义）无耦合，已按 Java 同文实现。

---

# 阶段三 · 第 9 部分（方案 A）：Java 内部端点已落地（Python 侧与双跑待续）

## 9A.1 交付：4 个 `/ai/internal/**` 端点

| 端点 | 复用的 Java 实现 | 关键口径 |
| --- | --- | --- |
| `POST /ai/internal/chat/quota/increment` | `AiChatQuotaService.checkAndIncrement` | 按 `(tenant, requestId, endpoint)` 幂等：双跑同 requestId 只计一次 |
| `POST /ai/internal/chat/precheck` | `AiBizDataQueryService.classifyDomain` / `AiSensitiveGuard.check` / `AiBizDataQueryService.query` | 返回 domain / sensitive / bizData，规则与词表**零复制** |
| `POST /ai/internal/knowledge/recall` | `KnowledgeRecallOrchestrator.recall`（授权 + 双路）+ `RrfFusionService` + `RerankModel`（仅 `includeStages=true`） | **返回双路原始候选**（ID/分数/名次/正文），不 RRF、不 rerank、不截 top5；`includeStages` 只是给三层对齐用的 Java 基准 |
| `POST /ai/internal/chat/audit` | `AiChatObservabilityService.record` | 写同一张 `ai_chat_observability`，回填 `backend` / `run_mode`（新增列，默认 java/live） |

**安全（硬条件 2）**：独立 `SecurityFilterChain`（`@Order(1)`，`securityMatcher=/admin-api/ai/internal/**`），
要求 `AI_INTERNAL` 权限——该权限只由 `AiInternalAuthFilter` 在「服务令牌（常量时间）+ HMAC-SHA256 签名 + 短时效」三关通过后授予。
**没有 permitAll、不挂菜单**；令牌/密钥只从 `TUOPU_AI_SHARED_TOKEN` / `TUOPU_AI_INTERNAL_HMAC_SECRET` 注入，缺失时内部端点整体 401。
签名串：`tenantId \n userId \n expireAt \n requestId`，TTL 60s、时钟偏差 5s。

**新增 DDL**：`ai_chat_observability` 加 `backend`/`run_mode` 列 + 联合索引；`ai_internal_request_log` 幂等台账。

## 9A.2 实测证据（宿主机 48082）

| 场景 | 结果 |
| --- | --- |
| 无鉴权头 | **401** |
| 错签名 | **401** |
| 过期签名（ttl=-600） | **401** |
| 签名超出 TTL 上限（ttl=120 > 60+5） | **401**（说明 TTL 校验生效） |
| 正确签名 → precheck | **200**，`sensitive.hit=false`、`bizData.type=NONE`、`domain=null`（该问句不命中域关键词，符合既有规则） |
| 配额首次 / 重复 | `{counted:true,duplicated:false}` / `{counted:false,duplicated:true}` |
| 召回（4 库，topKPerRoute=20） | 200，`routes=4`，keyword `[10,13,18,6]`、vector `[11,12,10,1]`（库内实际命中数，未人为补足 20） |
| 命中样例 | `segmentId=368 score=12.93 rank=1 route=KEYWORD`，正文已带回 |
| 三层基准（includeStages） | kb=3：`rrf=14`，`rerankTop=[241,368,380,383,369]`（gold 241 居首） |
| 审计 | 200 `{recorded:true}`；库内 `trace_id=probe-… backend=python run_mode=shadow` |
| 幂等台账 | `ai_internal_request_log` 中 quota/audit 各 1 行 |

## 9A.3 未完成项（断点，续跑照此接）

| 项 | 状态 | 续跑步骤 |
| --- | --- | --- |
| Python 侧 RRF(k=60) + gte-rerank-v2 + 生成 | **未做** | 改 `ai-service/app/pipeline.py`：把 `_quota/_precheck/_recall/_audit` 四处改为调用上述端点（HMAC 签名客户端），RRF 用 `score=Σ1/(60+rank)`，rerank 调 DashScope `gte-rerank-v2`（topN=5），再拼 Prompt 生成 |
| 30 题双跑 + 三层对齐 | **未做** | 需先完成上一行；对齐口径：①候选集（Python 收到的 raw == Java `stage=raw`）②RRF 后顺序逐库比对（Python 算的 vs `rrfOrder`）③rerank 后前 5（Python vs `rerankTop`） |
| 伪造上下文探针（终端直连） | **部分** | 已证「无/错/过期签名 → 401」；还需补「带普通用户 Bearer 直连内部端点 → 401」与「Python 无密钥时无法构造有效签名」 |
| 全量回归 | 待跑 | 4 端点落地后需重跑四线 + IT，确认无回归 |

**未完成原因**：本会话上下文已接近上限，按「预算/额度触顶：收尾成节、登记断点、不硬撑降质」的口径停在此处。
Java 侧已完整可用（探针全过），Python 侧只差接线与双跑，均有明确续跑路径。
