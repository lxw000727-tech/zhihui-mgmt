"""阶段二第 2 部分 live 验收：发运单全程（建单→装车→发运→签收）→ 三节点通知。

只写租户 1 数据；所有 SQL 显式 tenant_id=1（INCIDENT-002 门禁）。
产物：out/overnight-work/part2-shipment-notify.json
"""
import json
import subprocess
import time
import urllib.error
import urllib.parse
import urllib.request

BASE = 'http://127.0.0.1:48082/admin-api'
CUSTOMER = 6056
PRODUCT = 7217
UNIT = 12
WAREHOUSE = 8010
ACCOUNT = 9007
PRICE = 8.5
COUNT = 1
TOTAL = round(PRICE * COUNT, 2)
BIZ_SALE_OUT = 21


def login():
    body = json.dumps({'username': 'admin', 'password': '123456'}).encode()
    req = urllib.request.Request(BASE + '/system/auth/login', data=body,
                                 headers={'tenant-id': '1', 'Content-Type': 'application/json'},
                                 method='POST')
    with urllib.request.urlopen(req, timeout=30) as r:
        data = json.load(r)
    assert data.get('code') == 0, data
    return data['data']['accessToken']


TOKEN = login()


def call(method, path, body=None):
    req = urllib.request.Request(
        BASE + path,
        data=None if body is None else json.dumps(body).encode(),
        headers={'tenant-id': '1', 'Content-Type': 'application/json',
                 'Authorization': 'Bearer ' + TOKEN},
        method=method)
    try:
        with urllib.request.urlopen(req, timeout=60) as r:
            return json.load(r)
    except urllib.error.HTTPError as ex:
        return {'code': ex.code, 'msg': ex.read().decode('utf-8', 'ignore')[:300]}


def mysql(sql):
    out = subprocess.run(
        ['mysql', '-h127.0.0.1', '-uroot', '-p123456', '-N', '-B', 'ruoyi-vue-pro', '-e', sql],
        capture_output=True, text=True, encoding='utf-8')
    return out.stdout.strip()


def wait(seconds=2.0):
    time.sleep(seconds)


steps = []

# ---------- 1. 销售订单 ----------
order = call('POST', '/erp/sale-order/create', {
    'customerId': CUSTOMER, 'orderTime': time.strftime('%Y-%m-%d %H:%M:%S'), 'discountPercent': 0,
    'remark': '发运通知验收单 20261205', 'items': [
        {'productId': PRODUCT, 'productUnitId': UNIT, 'productPrice': PRICE, 'count': COUNT,
         'taxPercent': 0, 'remark': 'notify live'}]})
assert order.get('code') == 0, order
order_id = order['data']
r = call('PUT', f'/erp/sale-order/update-status?id={order_id}&status=20')
assert r.get('code') == 0, r
steps.append({'step': 'sale_order', 'orderId': order_id})

# ---------- 2. 销售出库单 ----------
order_item_id = int(mysql(
    f"SELECT id FROM erp_sale_order_items WHERE order_id={order_id} AND tenant_id=1 AND deleted=0 LIMIT 1"))
out = call('POST', '/erp/sale-out/create', {
    'orderId': order_id, 'accountId': ACCOUNT, 'outTime': time.strftime('%Y-%m-%d %H:%M:%S'),
    'discountPercent': 0, 'otherPrice': 0, 'remark': '发运通知验收出库', 'items': [
        {'orderItemId': order_item_id, 'warehouseId': WAREHOUSE, 'productId': PRODUCT,
         'productUnitId': UNIT, 'productPrice': PRICE, 'count': COUNT, 'taxPercent': 0}]})
assert out.get('code') == 0, out
out_id = out['data']
r = call('PUT', f'/erp/sale-out/update-status?id={out_id}&status=20')
assert r.get('code') == 0, r
steps.append({'step': 'sale_out', 'outId': out_id})

# ---------- 3. 发运单（方式1 厂家配送，装车→发运→签收 三节点齐全） ----------
out_item_id = int(mysql(
    f"SELECT id FROM erp_sale_out_items WHERE out_id={out_id} AND tenant_id=1 AND deleted=0 LIMIT 1"))
ship = call('POST', '/erp/sale-shipment/create', {
    'outId': out_id, 'deliveryMethod': 1, 'carrierName': '自有车队', 'vehiclePlate': '苏A·TEST01',
    'driverName': '张师傅', 'driverPhone': '13800000001',
    'consigneeName': '李收货', 'consigneeTelephone': '13900000001', 'consigneeAddress': '验收地址',
    'items': [{'outItemId': out_item_id, 'count': COUNT}]})
assert ship.get('code') == 0, ship
shipment_id = ship['data']
shipment_no = mysql(
    f"SELECT no FROM erp_sale_shipment WHERE id={shipment_id} AND tenant_id=1 AND deleted=0")
steps.append({'step': 'shipment', 'shipmentId': shipment_id, 'shipmentNo': shipment_no})

# ---------- 4. 装车 ----------
r = call('PUT', f'/erp/sale-shipment/load?id={shipment_id}')
assert r.get('code') == 0, r
wait()
steps.append({'step': 'load', 'ok': True})

# ---------- 5. 发运 ----------
r = call('PUT', f'/erp/sale-shipment/ship?id={shipment_id}')
assert r.get('code') == 0, r
wait()
steps.append({'step': 'ship', 'ok': True})

# ---------- 6. 签收（全签） ----------
ship_item_id = int(mysql(
    f"SELECT id FROM erp_sale_shipment_items WHERE shipment_id={shipment_id} AND tenant_id=1 AND deleted=0 LIMIT 1"))
sign = call('PUT', '/erp/sale-shipment/sign', {
    'id': shipment_id, 'signPerson': '李收货', 'finish': True,
    'items': [{'itemId': ship_item_id, 'signedCount': COUNT, 'rejectedCount': 0}]})
assert sign.get('code') == 0, sign
wait(3.0)  # 等 outbox 投递 + 消费端落库
steps.append({'step': 'sign', 'ok': True})

# ---------- 7. 证据 ----------
outbox_rows = mysql(
    "SELECT event_key,status,retry_count FROM mq_outbox "
    f"WHERE tenant_id=1 AND biz_id='{shipment_id}' ORDER BY id").splitlines()
notify_rows = mysql(
    "SELECT node_type,receiver_id,title,read_status FROM erp_shipment_notify "
    f"WHERE tenant_id=1 AND shipment_id={shipment_id} ORDER BY id").splitlines()
notify_count = mysql(
    "SELECT COUNT(*) FROM erp_shipment_notify "
    f"WHERE tenant_id=1 AND shipment_id={shipment_id}")
consumed = mysql(
    "SELECT event_key,status,result FROM mq_consumed_event "
    f"WHERE tenant_id=1 AND event_key LIKE 'shipment:{shipment_id}:%' ORDER BY id").splitlines()

result = {
    'shipmentId': shipment_id,
    'shipmentNo': shipment_no,
    'orderId': order_id,
    'outId': out_id,
    'steps': steps,
    'outbox': outbox_rows,
    'consumed': consumed,
    'notifyCount': int(notify_count or 0),
    'notifyRows': notify_rows,
}
print(json.dumps(result, ensure_ascii=False, indent=2))
open('out/overnight-work/part2-shipment-notify.json', 'w', encoding='utf-8').write(
    json.dumps(result, ensure_ascii=False, indent=2))
print('saved')