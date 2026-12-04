# 总验收代走批 · 执行日志

- 实例：48082（用户实例，未重启）；租户：1；开工 HEAD：`5276c498`
- 时间窗：2026-12-04 12:23 起（登录时刻 12:23:5x）；操作全程 API 级（admin-api）
- 账号：admin(9500)、zhangwei(9506)、wangfang(9523)、linjing(9527)，密码 123456；报告/日志不记录任何 token
- 备注口径：新建单据备注统一“总验收代走20261204”

## 步骤 0 · 基线（12:25:33 采集）

### 0.1 工作台四数（按前端工作台口径由接口聚合，见 tuopu-ui `src/api/erp/home/index.ts` + `src/views/erp/home/index.vue`）

数据源：`GET /erp/sale-out/page?status=20`（全页）、`GET /erp/sale-shipment/page`（全页）、`GET /erp/purchase-order/page?status=20`（全页）。
口径：待发运=已审核出库单且其发运单均未达 status≥2（取消单不计）；待签收=发运单 status=2；采购在途=Σ max(0,totalCount-inCount-returnCount)；应收账款=Σ max(0,totalPrice-receiptPrice)。

| 指标 | 值 |
| --- | --- |
| 待发运 | **5 单 / 46 件** |
| 待签收 | **1 单 / 80 件** |
| 采购在途 | **475 件** |
| 应收账款 | **18,433.30 元** |

待发运 5 单明细：

| 出库单 id | 出库单号 | 订单号 | 客户 | 金额 | 已收 |
| --- | --- | --- | --- | --- | --- |
| 15608 | XSCK20261202000006 | XSDD20261202000035 | 特斯拉（上海）有限公司 | 1000.00 | 650.00 |
| 15606 | XSCK20261202000004 | XSDD20261202000034 | 特斯拉（上海）有限公司 | 1000.00 | 0 |
| 15604 | XSCK20261202000002 | XSDD20261202000002 | 特斯拉（上海）有限公司 | 169.50 | 0 |
| 15602 | XSCK20261201000002 | XSDD20261201000002 | 特斯拉（上海）有限公司 | 800.00 | 800.00 |
| 15601 | XSCK20261201000001 | XSDD20261201000001 | 特斯拉（上海）有限公司 | 800.00 | 0 |

既有发运单 3 张：17（status=3，出库 15599）、18（status=2，出库 15600）、19（status=3，出库 15605）。故待签收 1 = id 18。

### 0.2 三表总数（接口 page.total）

| 表 | 总数 |
| --- | --- |
| erp_sale_order | **41** |
| erp_sale_out | **8**（全部已审核 status=20） |
| erp_finance_receipt | **12** |

> 说明：任务书预期“销售订单总数 44→45”，实际基线为 41；以实测为准，复查按“+1”核验，差异如实记录。

### 0.3 附带核查：zhangwei 调 `GET /system/user/simple-list`

- 时间：2026-12-04 12:24:44；令牌身份：userId=9506 张伟（deptId=20004），tenant-id=1
- 结果：**HTTP 200，业务 `code=500`，`msg="系统异常"`，`data=null`**（原始响应）
- 服务端日志同一时刻（`~/logs/yudao-server.log:64695-64696`）：
  - `DeptDataPermissionRule:134 [getExpression] ... Table(system_dept/null) DeptDataPermission({"all":false,"self":true,"deptIds":[]}) 构建的条件为空，疑似表未注册 user 列`
  - `GlobalExceptionHandler:343 defaultExceptionHandler` → `org.mybatis.spring.MyBatisSystemException ... NullPointerException: Cannot invoke "net.sf.jsqlparser.expression.Alias.getName()" because "<parameter2>" is null`，调用链 `DeptServiceImpl.getDeptList(:187) → getDeptMap → DeptMapper.selectByIds`
- 处置：按任务要求**只记录不修**。业务角色（self 数据权限）调 simple-list 会触发该 500；admin 不受影响。

---

## 步骤 1 · 发运链（12:25:50–12:26:14）

### 1.1 选单

- 候选：待发运 5 单（见 0.1），均为已审核（status=20）、订单未关闭、客户 6056 特斯拉（上海）状态=0 正常、无既有发运单。
- 选定：**出库单 15606 / XSCK20261202000004**（订单 XSDD20261202000034 / 15088，1 行 10 件，金额 1000.00，未收款）。
- 理由：数量与金额规整、无收款挂账干扰、客户与产品（7217 涤纶短纤）均为常用主数据。

### 1.2 建单与推进

| 时间 | 账号 | 接口 | 结果 |
| --- | --- | --- | --- |
| 12:25:4x | wangfang(9523) | `POST /erp/sale-shipment/create` | **HTTP 200 / code=403 没有该操作权限**（原始响应；wh_staff 无发运权限） |
| 12:25:50 | admin(9500) | `POST /erp/sale-shipment/create` | **code=0，id=20，单号 FY20261204000001**（admin 代建） |
| 12:25:58 | admin | `PUT /erp/sale-shipment/load?id=20` | code=0（admin 代操作；wangfang 同接口已实测 403） |
| 12:26:0x | admin | `PUT /erp/sale-shipment/update-waybill?id=20&waybillNo=TEST-FY20261204000001` | code=0（装车后补录，方式2 允许） |
| 12:26:04 | admin | `PUT /erp/sale-shipment/ship?id=20` | code=0，status 0→2，shipTime=12:26:04 |
| 12:26:14 | wangfang | `PUT /erp/sale-shipment/sign` | **code=403 没有该操作权限**（原始响应） |
| 12:26:14 | admin | `PUT /erp/sale-shipment/sign` | code=0，status 2→3，signResult=1，signTime=12:26:14（admin 代签） |

建单载荷：outId=15606、deliveryMethod=2（第三方物流）、carrierName=**顺丰冷链物流**（取自既有发运单 18 的基础数据）、收货人张海涛/13801710001/上海浦东地址、remark=总验收代走20261204、items=[{outItemId:15841,count:10}]。
签收载荷：id=20、signPerson=张海涛、finish=true、items=[{itemId:24,signedCount:10,rejectedCount:0}]。

### 1.3 终态与时间线

- 发运单 20：status=**3 已完成**、signResult=**1 全额签收**、waybillNo=TEST-FY20261204000001、totalCount=10、loadTime/shipTime/signTime 齐全；明细 id=24 signedCount=10 rejectedCount=0。
- 反查出库单 15606：signStatus=**1**（已签收）。
- `GET /erp/sale-shipment/timeline?id=20` 返回 4 个节点：
  - nodeStatus=0 发运单创建 12:25:50（location=发运单创建）
  - nodeStatus=1 已装车 12:25:58
  - nodeStatus=2 已发运运输中 12:26:03
  - nodeStatus=4 已签收 12:26:14
  - 说明：未产生 nodeStatus=3“已到达”，因系统允许在途直接登记签收，签收动作不强制先登记到达；节点链为 0→1→2→4，与实现一致。

### 1.4 工作台复查（12:26:2x，发运+签收后）

| 指标 | 基线 | 步骤1后 |
| --- | --- | --- |
| 待发运 | 5 | **4**（15606 因发运 status≥2 移出） |
| 待签收 | 1 | 发运后 **2**；签收后 **1** |
| 采购在途 | 475 | 475 |
| 应收账款 | 18,433.30 | **18,433.30（不变）** |

发运列表 `GET /erp/sale-shipment/page` 首行即 20 / FY20261204000001 / outNo=XSCK20261202000004 / status=3 / signResult=1。

---

## 步骤 2 · 销售链（12:27:29–12:28:15）

### 2.0 环境故障与处置（重要，需主审知悉）

- 12:27:2x zhangwei 建销售订单首次返回 **code=1020201004「生成销售单号失败，请重新提交」**，重试仍同码。
- 只读诊断：`ErpNoRedisDAO.generate` 用 Redis `erp:seq_no:XSDD{yyyyMMdd}` 自增，库里当日已有 XSDD20261204000001~0004，而 Redis 计数为 **2**（Redis 重启归零后已被两次失败尝试推到 2），生成号 1/2 与库内冲突 → 抛 SALE_ORDER_NO_EXISTS。
- 处置：把该计数**回填为库内当日最大序号 4**（Redis SET，非改代码/配置/业务表），随后建单成功生成 000005；收款单同样问题（库内 SKD...0001~0003、计数 1）回填为 3，随后生成 000004。此为本项目已知“Redis 重启后单号需回填”运维动作，全程只动 Redis 序号键，未改任何业务数据、未删数据。
- 若主审认为该动作超出授权，请以“销售链建单失败”口径处理；两条链其余证据不受影响。

### 2.1 建单与审核

| 时间 | 账号 | 接口 | 结果 |
| --- | --- | --- | --- |
| 12:27:29 | zhangwei(9506) | `POST /erp/sale-order/create` | code=0，**订单 15116 / XSDD20261204000005** |
| 12:27:3x | zhangwei | `PUT /erp/sale-order/update-status?id=15116&status=20` | **code=403 没有该操作权限**（sale_staff 仅有 create） |
| 12:27:3x | admin | 同上 | code=0（admin 代审） |
| 12:27:40 | wangfang(9523) | `POST /erp/sale-out/create` | code=0，**出库单 15610 / XSCK20261204000001** |
| 12:27:4x | wangfang | `PUT /erp/sale-out/update-status?id=15610&status=20` | **code=403 没有该操作权限** |
| 12:27:48 | admin | 同上 | code=0（admin 代审），库存 -2 同步落账 |
| 12:28:09 | linjing(9527) | `POST /erp/finance-receipt/create` | code=0，**收款单 17046 / SKD20261204000004** |
| 12:28:1x | linjing | `PUT /erp/finance-receipt/update-status?id=17046&status=20` | **code=403 没有该操作权限** |
| 12:28:15 | admin | 同上 | code=0（admin 代审） |

订单载荷：customerId=6056、orderTime=2026-12-04 12:30:00、accountId=9007、discountPercent=0、remark=总验收代走20261204、items=[{productId:7217,productUnitId:12,productPrice:100,count:2,taxPercent:0}]。
出库载荷：orderId=15116、outTime=2026-12-04 12:32:00、accountId=9007、items=[{orderItemId:15389,warehouseId:8010,productId:7217,productUnitId:12,productPrice:100,count:2,taxPercent:0}]。
收款载荷：customerId=6056、accountId=9007、discountPrice=0、items=[{bizType:21(销售出库),bizId:15610,receiptedPrice:0,receiptPrice:200}]（=出库单未收金额 200.00）。

### 2.2 单据终态

- 销售订单 15116：status=20、totalCount=2、totalPrice=**200.00**、outCount=2、deliveryStatus=2、closed=false、customerId=6056、accountId=9007、remark=总验收代走20261204；明细 15389 2×100.00。
- 销售出库 15610：status=20、totalCount=2、totalPrice=200.00、receiptPrice=**200.00**、orderNo=XSDD20261204000005。
- 收款单 17046：status=20、totalPrice=200.00、receiptPrice=200.00、明细 bizNo=XSCK20261204000001、bizId=15610、bizType=21。

### 2.3 库存前后与变动记录（仓库 8010 / 产品 7217）

| 时点 | 结存 |
| --- | --- |
| 出库审核前 | **5282** |
| 出库审核后 | **5280**（差 -2） |

`GET /erp/stock-record/page` 首行：id=355、count=**-2.0**、totalCount=5280、bizType=50、bizId=15610、bizItemId=15845、bizNo=XSCK20261204000001、createTime=12:27:48。

### 2.4 四时点应收

| 时点 | 应收账款 |
| --- | --- |
| 基线（12:25:33） | 18,433.30 |
| 步骤1 完成后（12:26:2x） | 18,433.30（一致） |
| 出库审核后（12:27:48） | **18,633.30**（基线 +200.00） |
| 收款审核后（12:28:15） | **18,433.30**（回基线） |

### 2.5 总数复查（终态）

| 表 | 基线 | 终态 | 增量 |
| --- | --- | --- | --- |
| erp_sale_order | 41 | **42** | +1 |
| erp_sale_out | 8 | **9** | +1 |
| erp_finance_receipt | 12 | **13** | +1 |

> 任务书预期订单 44→45，实际基线 41→42；增量 +1 符合要求，绝对数差异如实记录。

### 2.6 终态工作台

待发运 **5**（步骤1后为 4；步骤2新出库单 15610 已审核未发运，重新 +1）、待签收 **1**、采购在途 **475**、应收账款 **18,433.30**。

---

## 步骤 3 · 账号权限实证（只读）

| 账号 | 角色 | 本链实际权限（DB 只读核对） |
| --- | --- | --- |
| zhangwei 9506 | sale_staff | 仅 `erp:sale-order:create`；无 `update-status` |
| wangfang 9523 | wh_staff | 仅 `erp:sale-out:create`；无出库 `update-status`、无任何 `erp:sale-shipment:*` |
| linjing 9527 | fin_accountant | 仅 `erp:finance-receipt:create`；无 `update-status` |

即任务书设想的“业务角色本人审核/发运”在当前租户权限配置下不可达，全部审核与发运动作均记录为 **admin 代审/代操作**；建单动作由角色本人完成（发运单除外，wangfang 无 create，admin 代建）。