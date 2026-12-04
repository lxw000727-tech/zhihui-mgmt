# 架构升级总批（v2）· 执行日志

- 项目：后端 `E:/xm/tuopu-erp`，开工 HEAD `692990fa`（工作区干净）
- 时间：2026-12-04
- 执行窗口工作目录：`D:\App\AI\ZCode\data\.zcode\workspace\...`（不在仓库内）
- 当前运行时：48082 后端、80 前端、6379 Redis 由上一批 `start-all.bat` 拉起并保持运行；本批未启动/停止任何运行时，避免与“部署批执行中”的独占要求冲突。

## 步骤 0 · 前置环境检查（本批第一动作）

| 检查 | 命令 | 结果 |
| --- | --- | --- |
| Docker CLI | `docker --version` | **command not found** |
| Docker Compose | `docker compose version` | **command not found** |
| Docker 引擎 | `docker info` | **command not found** |
| 常见安装路径 | `C:\Program Files\Docker\Docker\resources\bin\docker.exe` | 不存在 |
| Docker Desktop 目录 | `C:\Program Files\Docker` | 不存在 |
| PowerShell 解析 | `Get-Command docker` | 无结果 |
| WSL | `wsl -l -v` | 无已安装发行版（输出为 wsl 帮助） |
| WSL 内 Docker | `wsl -e sh -lc 'command -v docker'` | 不可用 |

结论：**本机未安装可用的 Docker / Docker Compose**。

## 停止决定

全局硬约束明确：

> 新组件一律 Docker Compose 编排……**Docker 不可用就停下上报，不许改用其他方式硬凑。**

因此本批在阶段一开工前**停止**：

- 未创建 `E:\xm\compose\` 编排文件；
- 未创建 `E:\xm\tuopu-ai-service`（阶段三目录）；
- 未改任何 Java 代码、配置、表结构、前端；
- 未触碰五条红线文件（`updateStockCountReserved`、`updateSaleOrderDeliveryStatus`、退货单审批流、`MesProWorkOrderErpBridge`、退款双通道）；
- 未向任何知识库/业务库写入；
- 未执行 ES/Milvus/MQ/Python 任何接入动作。

## 待恢复条件

1. 安装 Docker Desktop（Windows）或 Docker Engine + Compose v2；
2. `docker info` 能正常返回 ServerVersion，`docker compose version` 可用；
3. 确认端口 9200/19530/5672/6379/48090 等无冲突（本批会按 Compose 只绑 127.0.0.1）；
4. 部署批结束、运行时独占释放后，按阶段一重新开工。

恢复后从阶段一步骤“Compose 起 Elasticsearch/Milvus”开始，不需要重做步骤 0 的代码盘点（本批未消耗仓库状态）。

## 本批变更

**零代码、零配置、零数据变更。** 仅新增本日志与问题清单两份 `out/overnight-work/` 文档。
---

# v3 虚拟机部署 · 重新开工（2026-12-04）

> 上一版因本机无 Docker 停止；本版改用 VMware CentOS 7 虚拟机（192.168.150.101，Docker 26.1.4 / Compose v2.27.1）。

## 阶段 0 · 环境核验（通过）

| 检查 | 结果 |
| --- | --- |
| SSH 免密 | `ssh root@192.168.150.101 "echo ok"` → ok，hostname=heima |
| Docker | 26.1.4, build 5650f9b |
| Docker Compose | v2.27.1 |
| 根分区 | 50G，已用 19G，**可用 32G**（≥20G） |
| 现有容器 | nacos、mysql:8.0、deploy-attu-1(attu v3.0.0-beta.6)、**hm-milvus(milvusdb/milvus:v3.0.0, healthy)**、hm-postgres、hm-etcd、hm-minio；全部保持不动 |
| Milvus 版本 | `milvusdb/milvus:v3.0.0`（客户端需兼容；pymilvus 2.5.4 实测可连） |
| 端口 9200/5672/15672/48090/6380 | **全部 FREE** |
| Milvus 健康 | `curl http://192.168.150.101:9091/healthz` → **OK** |
| Milvus 现有 collection | `langchain_collection`、`insurance_collection222`、`insurance_collection`（本批只建 `tuopu_` 前缀，不动这些） |
| Windows→VM 22 | `Test-NetConnection 192.168.150.101 -Port 22` → **True** |
| 48082 监听地址 | `0.0.0.0:48082`（PID 14040，非仅 127.0.0.1） |
| VM→Windows Java | `curl http://192.168.150.1:48082/...` → **200** |
| 48082/80/6379 状态 | 开工时均未运行（部署批已结束）；本批已启动 Redis 6379 + 后端 48082 用于阶段 0 连通性验证 |

残余风险登记：hm-milvus 19530/9091 无鉴权且发布在 VM 全部网卡（0.0.0.0），仅 VMnet8 内网可达；ES 按开发模式关闭 xpack security；均在阶段报告登记，不在本批改课环境。

下一步：阶段一 Compose 起 ES。
