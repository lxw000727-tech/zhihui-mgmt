# 架构升级总批（v2）· 问题清单

> 规则：问题记录不阻塞后续阶段；红线/数据丢失/权限越权三类立即停阶段上报。本清单按发现顺序追加。

## ISSUE-001（阻断本批）Docker / Docker Compose 不可用

- **发现时间**：2026-12-04，阶段一开工前
- **现象**：
  - `docker --version`、`docker compose version`、`docker info` 均为 `command not found`
  - `C:\Program Files\Docker\Docker\resources\bin\docker.exe` 不存在，`C:\Program Files\Docker` 不存在
  - PowerShell `Get-Command docker` 无结果
  - WSL `wsl -l -v` 无已安装发行版；WSL 内 `command -v docker` 不可用
- **影响**：全局硬约束要求 ES/Milvus/RabbitMQ/Python 全部用 Docker Compose 编排；无 Docker 则阶段一至阶段四均无法按规开工。**本批停止，未做任何代码/配置/数据变更。**
- **建议处置**：安装 Docker Desktop（Windows）或 Docker Engine + Compose v2，确认 `docker info` 正常；部署批释放运行时后，从阶段一重新开工。
- **状态**：OPEN（阻断）
- **证据**：`out/overnight-work/arch-upgrade-log.md` 步骤 0 表

## ISSUE-002（环境提醒，非阻断）运行时被上一批占用

- **现象**：48082 后端、80 前端、6379 Redis 正在运行（上一批 `start-all.bat` 拉起）。
- **影响**：本批未启动/停止任何运行时，避免与“部署批执行中，同一时刻只许一个窗口占用运行时”冲突；后续阶段需要独占时须先与部署批协调停服。
- **建议处置**：阶段一开工前确认部署批已结束，按需停止 48082/80 后再起 Compose 组件。
- **状态**：OPEN（提醒）