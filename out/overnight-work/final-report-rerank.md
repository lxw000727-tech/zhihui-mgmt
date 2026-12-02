# L194 知识库重排接线批最终报告

- 项目：`E:\xm\yudao-vue-pro`，分支 `snapshot`
- 基线 HEAD：`784a2198`
- 执行日期：2026-12-02/03
- 验证实例：48083（已停止）；48082（PID 40860）未操作
- 硬约束：未改账号密码；未删业务数据；未把明文密钥写入任何配置/日志/报告；`spring.ai.model.rerank` 保持 false（路径 B 不依赖框架自动配置）

## 一、步骤 0：模型标识探针

通过 L155 受控明文接口（超管 token、tenant 1）在临时实例读取密钥行 id=3，仅在进程内存中使用，未打印。

百炼原生端点：`POST https://dashscope.aliyuncs.com/api/v1/services/rerank/text-rerank/text-rerank`

| 候选 | 状态码 | 返回摘要 | 结论 |
| --- | --- | --- | --- |
| `gte-rerank-v2` | **200** | `output.results` 3 条，index/score：1→0.1732、2→0.0059、0→0.0058；含 usage/request_id | **定版** |
| `gte-rerank` | **403** | `AccessDenied`（无权限） | 不可用 |

## 二、步骤 1：读码结论与路径选择

- 现有 rerank 调用：`AiKnowledgeSegmentServiceImpl` 通过 `@Autowired(required=false) RerankModel` 直接注入容器 Bean；因 `spring.ai.model.rerank=false`，Bean 不存在，重排从未执行。
- `AiModelFactoryImpl` 无 RERANK 构建分支（只有 chat/image/embedding/vectorstore）。
- 选择 **路径 B**：补齐工厂 RERANK 分支（低成本）+ 新建 ai_model 行；searchDocument 改为按启用 RERANK 模型行经工厂构建。理由是 factory 扩展点清晰、模型/密钥沿用现有模型管理，无需开框架自动配置，也避免 `BAILIAN_API_KEY` 环境变量缺失导致启动问题。

模型行（`out/overnight-work/l194-rerank-model.sql`，幂等）：

| id | key_id | name | model | platform | type | status | tenant_id |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 8 | 3 | 百炼重排 gte-rerank-v2 | gte-rerank-v2 | TongYi | 6 (RERANK) | 0 启用 | 1 |

## 三、代码改动

1. `AiModelFactory` / `AiModelFactoryImpl.java:301`
   - 新增 `getOrCreateRerankModel(platform, apiKey, url, model)`；
   - 仅 TongYi 构建 `DashScopeRerankModel`；
   - RestClient 连接超时 **3s**、读取超时 **5s**（秒级，失败快速降级）。
2. `AiModelService` / `AiModelServiceImpl.java:147/154`
   - `getEnabledRerankModel()`：取启用 RERANK 行（无则 null）；
   - `getRerankModel(model)`：校验密钥并构建。
3. `AiKnowledgeSegmentServiceImpl.java`
   - 移除可选 RerankModel 字段，改为经工厂按模型行取；初始化失败只 warn，走纯向量。
   - `searchDocument`（约 285 行起）：
     - 重排启用时候选 topK×4；
     - options 构造 + call 整体 try/catch，失败 `log.warn` 带知识库 id/异常摘要，**返回重排前候选原序**，不抛错、不返回空；
     - 重排结果用 `DocumentWithScore.score` 覆盖 output Document 的 score。DashScope 的 output 文档不带重排分，若不覆盖，后续仍按向量分排序，重排等于没生效（本次实链复现后修正）。
4. 阈值口径：
   - 保持知识库配置的 `similarityThreshold`（id=3 为 0.5）与 `topK` 数值不变；
   - 阈值恢复为作用于**向量召回**，重排负责候选内排序与取 topK。上游代码把阈值套在重排分上，实测会把相关分段全部过滤（重排分常低于 0.5），导致问答无依据；此调整是重排可用性的必要条件，配置值未改。

## 四、单测（ai 套件，2 条新增）

`AiKnowledgeRerankTest`：
1. **反事实证明**：stub RerankModel 把 A,B,C 反转为 C,B,A（重排分 .9/.8/.7），断言最终结果顺序为 C,B,A——证明重排真实生效，不是向量本身排对。
2. **降级证明**：stub 抛 `RuntimeException("rerank timeout")`，断言不抛错且结果回退为向量原序 A,B,C。

## 五、48083 实链验收

同一问题「退款上限怎么计算？」，知识库 id=3，topK=5：

| 状态 | 结果（分段 id / score） |
| --- | --- |
| 重排未启用（ai_model id=8 status=1） | 242 / 0.738043；243 / 0.559338 |
| 重排启用（status=0） | 242 / 0.654262；243 / 0.140835 |

- 本次问题顺序未变化（242 仍第一），但分数已由 rerank 重写（243 从 0.559 降到 0.141）；顺序变化能力由反事实单测证明。
- 问答回归（重排启用）：
  - 「售后额度上限怎么计算？」→ 正确引用「退款上限按实收与退货金额口径、不得超过剩余可退、全额自动完成/部分人工确认」。
  - 「票据作废后怎么处理？」→ 正确引用「仅标记状态、不物理删除、重算已开票额；红冲另走红字发票」。
  - 「今天食堂菜单是什么？」→ 明确无知识库依据，不编造。

## 六、回归与交付

| 套件 | 结果 |
| --- | --- |
| AI | **141 tests，F0/E0，Skipped 85**（基线 138，+3：重排 2、矩阵/既有调整） |
| ERP | **183 tests，F0/E0** |
| MES | **230 tests，F0/E0** |
| system | **521 tests，E85/F0，Skipped 8**（与基线一致，无 system 改动） |

- 标准 jar：`E:\xm\yudao-vue-pro\yudao-server\target\yudao-server.jar`，396,057,681 字节，2026-12-03 00:12
- 配置：未写任何明文密钥；`spring.ai.model.rerank` 仍为 false；密钥仅以 key_id=3 引用。
- 48083 已停止；48082 未操作；未删除任何业务数据。
- 提交推送后新 HEAD 以 `git ls-remote myhub refs/heads/main` 为准。

## 七、遗留动作

- 其它环境需执行 `out/overnight-work/l194-rerank-model.sql` 建同款 RERANK 模型行（本地已执行）。
- 重排分与向量分尺度不同，已按「阈值管向量召回、重排管排序」落定；若主审要求阈值也约束重排分，需另行定义重排分阈值（本批未改配置值）。
- 知识库 id=3 的 rerank 实链只验证了单问题；更多语料未做批量评估。