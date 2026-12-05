"""阶段二第 5 部分 live 验收：预占超时释放（ISSUE-111）。

流程：建订单→审核→建出库单（不审核，产生预占）→ 把出库单 create_time 改到 2 小时前
→ 等定时扫描（10s 间隔）→ 验证预占释放、审计行、站内信、状态标记。
产物 out/overnight-work/part5-reservation-release.json
"""
import json
import subprocess
import time
import urllib.error
import urllib.request

BASE = 'http://127.0.0.1:48082/admin-api'
CUSTOMER = 6056
PRODUCT = 7217
UNIT = 12
WAREHOUSE = 8010
ACCOUNT = 9007
PRICE = 8.5
COUNT = 2


def login():
    body = json.dumps({'username': 'admin', 'password': '123456'}).encode()
    req = urllib.request.Request(BASE + '/system/auth/login', data=body,
                                 headers={'tenant-id': '1', 'Content-Type': 'application/json'}, method='POST')
    with urllib.request.urlopen(req, timeout=30) as r:
        return json.load(r)['data']['accessToken']


TOKEN = login()


def call(method, path, body=None):
    req = urllib.request.Request(
        BASE + path,
        data=None if body is None else json.dumps(body).encode(),
        headers={'tenant-id': '1', 'Content-Type': 'application/json', 'Authorization': 'Bearer ' + TOKEN},
        method=method)
    try:
        with urllib.request.urlopen(req, timeout=60) as r:
            return json.load(r)
    except urllib.error.HTTPError as ex:
        return {'code': ex.code, 'msg': ex.read().decode('utf-8', 'ignore')[:300]}


def mysql(sql):
    out = subprocess.run(['mysql', '-h127.0.0.1', '-uroot', '-p123456', '-N', '-B', 'ruoyi-vue-pro', '-e', sql],
                         capture_output=True, text=True, encoding='utf-8')
    if out.returncode != 0:
        raise RuntimeError(out.stderr[:300])
    return out.stdout.strip()


def reserved():
    v = mysql(f"SELECT reserved_count FROM erp_stock WHERE product_id={PRODUCT} AND warehouse_id={WAREHOUSE} "
              f"AND tenant_id=1 AND deleted=0")
    return float(v) if v else 0.0


result = {}
reserved_before = reserved()

# 1) 订单 + 出库单（不审核 → 预占生效）
order = call('POST', '/erp/sale-order/create', {
    'customerId': CUSTOMER, 'orderTime': time.strftime('%Y-%m-%d %H:%M:%S'), 'discountPercent': 0,
    'remark': '预占超时释放验收单 20261205', 'items': [
        {'productId': PRODUCT, 'productUnitId': UNIT, 'productPrice': PRICE, 'count': COUNT, 'taxPercent': 0}]})
assert order.get('code') == 0, order
order_id = order['data']
assert call('PUT', f'/erp/sale-order/update-status?id={order_id}&status=20').get('code') == 0

order_item_id = int(mysql(
    f"SELECT id FROM erp_sale_order_items WHERE order_id={order_id} AND tenant_id=1 AND deleted=0 LIMIT 1"))
out = call('POST', '/erp/sale-out/create', {
    'orderId': order_id, 'accountId': ACCOUNT, 'outTime': time.strftime('%Y-%m-%d %H:%M:%S'),
    'discountPercent': 0, 'otherPrice': 0, 'remark': '预占超时释放验收出库', 'items': [
        {'orderItemId': order_item_id, 'warehouseId': WAREHOUSE, 'productId': PRODUCT,
         'productUnitId': UNIT, 'productPrice': PRICE, 'count': COUNT, 'taxPercent': 0}]})
assert out.get('code') == 0, out
out_id = out['data']
reserved_after_create = reserved()

# 2) 模拟「超过 1 小时未审核」：把创建时间往前挪 2 小时
mysql(f"UPDATE erp_sale_out SET create_time = DATE_SUB(NOW(), INTERVAL 2 HOUR) WHERE id={out_id} AND tenant_id=1")

# 3) 等定时扫描（扫描间隔 10s，留 40s 余量）
deadline = time.time() + 60
released_flag = None
while time.time() < deadline:
    released_flag = mysql(f"SELECT reserved_released FROM erp_sale_out WHERE id={out_id} AND tenant_id=1")
    if released_flag == '1':
        break
    time.sleep(5)

reserved_after_release = reserved()
audit_rows = mysql(
    f"SELECT sale_out_id, product_id, warehouse_id, release_count, reason FROM erp_stock_reservation_release "
    f"WHERE tenant_id=1 AND sale_out_id={out_id}").splitlines()
notify_rows = mysql(
    "SELECT id,user_id,template_code,read_status+0 FROM system_notify_message "
    f"WHERE tenant_id=1 AND user_id=9500 AND template_code='stock_reservation_released' ORDER BY id DESC LIMIT 3"
).splitlines()

# 4) 未过期不误放：另建一张出库单（create_time 不动），等一轮扫描确认仍为 0
out2 = call('POST', '/erp/sale-out/create', {
    'orderId': order_id, 'accountId': ACCOUNT, 'outTime': time.strftime('%Y-%m-%d %H:%M:%S'),
    'discountPercent': 0, 'otherPrice': 0, 'remark': '未过期对照单', 'items': [
        {'orderItemId': order_item_id, 'warehouseId': WAREHOUSE, 'productId': PRODUCT,
         'productUnitId': UNIT, 'productPrice': PRICE, 'count': 1, 'taxPercent': 0}]})
out2_id = out2.get('data') if out2.get('code') == 0 else None
time.sleep(25)
fresh_flag = mysql(f"SELECT reserved_released FROM erp_sale_out WHERE id={out2_id} AND tenant_id=1") if out2_id else None

result = {
    'orderId': order_id,
    'saleOutId': out_id,
    'reservedBefore': reserved_before,
    'reservedAfterCreate': reserved_after_create,
    'reservedAfterRelease': reserved_after_release,
    'reservedDeltaOnCreate': reserved_after_create - reserved_before,
    'reservedDeltaAfterRelease': reserved_after_release - reserved_after_create,
    'reservedReleasedFlag': released_flag,
    'auditRows': audit_rows,
    'notifyRows': notify_rows,
    'freshOutId': out2_id,
    'freshOutReleasedFlag': fresh_flag,
}
print(json.dumps(result, ensure_ascii=False, indent=2))
open('out/overnight-work/part5-reservation-release.json', 'w', encoding='utf-8').write(
    json.dumps(result, ensure_ascii=False, indent=2))
print('saved')