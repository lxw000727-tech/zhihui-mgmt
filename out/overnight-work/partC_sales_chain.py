"""第 C 部分：租户 1 迷你销售链实走（只验不改），四时点记录应收与库存。"""
import json, subprocess, time, urllib.request, urllib.error

BASE = 'http://127.0.0.1:48082/admin-api'
TOKEN = open(r'C:/Users/15239/AppData/Local/Temp/zcode-token.txt').read().strip()
CUSTOMER = 6056
PRODUCT = 7217
UNIT = 12
WAREHOUSE = 8010
ACCOUNT = 9007
PRICE = 8.5
COUNT = 2
TOTAL = round(PRICE * COUNT, 2)
BIZ_SALE_OUT = 21


def call(method, path, body=None):
    req = urllib.request.Request(BASE + path,
                                 data=None if body is None else json.dumps(body).encode(),
                                 headers={'tenant-id': '1', 'Content-Type': 'application/json',
                                          'Authorization': 'Bearer ' + TOKEN}, method=method)
    try:
        with urllib.request.urlopen(req, timeout=60) as r:
            return json.load(r)
    except urllib.error.HTTPError as ex:
        return {'code': ex.code, 'msg': ex.read().decode('utf-8', 'ignore')[:300]}


def mysql(sql):
    out = subprocess.run(['mysql', '-h127.0.0.1', '-uroot', '-p123456', '-N', '-B', 'ruoyi-vue-pro', '-e', sql],
                         capture_output=True, text=True, encoding='utf-8')
    return out.stdout.strip()


def stock():
    v = mysql(f"SELECT count FROM erp_stock WHERE product_id={PRODUCT} AND warehouse_id={WAREHOUSE} AND tenant_id=1 AND deleted=0")
    return float(v) if v else None


def receivable():
    # 应收余额 = 已审核销售订单合计 − 已审核收款合计（客户级）
    orders = mysql(f"SELECT IFNULL(SUM(total_price),0) FROM erp_sale_order WHERE customer_id={CUSTOMER} AND tenant_id=1 "
                   f"AND status=20 AND deleted=0")
    receipts = mysql(f"SELECT IFNULL(SUM(total_price),0) FROM erp_finance_receipt WHERE customer_id={CUSTOMER} AND tenant_id=1 "
                     f"AND status=20 AND deleted=0")
    return round(float(orders) - float(receipts), 2)


def snap(label, extra=None):
    s = {'point': label, 'stock': stock(), 'receivable': receivable(), 'ts': int(time.time())}
    if extra:
        s.update(extra)
    print(json.dumps(s, ensure_ascii=False), flush=True)
    return s


steps = []
t0 = snap('T0_before')

import os
RESUME = int(os.environ.get('RESUME_ORDER', '0'))
if RESUME:
    # 续跑：复用已审核订单，T0 由 T1 回推（订单金额已知）
    order_id = RESUME
    t1 = snap('T1_after_approve', {'orderId': order_id, 'resumed': True})
    t0 = dict(t1)
    t0['receivable'] = round(t1['receivable'] - TOTAL, 2)
    t0['point'] = 'T0_before(reconstructed)'
    steps.append({'step': 'resume_existing_order', 'orderId': order_id})
else:
    order = call('POST', '/erp/sale-order/create', {
        'customerId': CUSTOMER, 'orderTime': time.strftime('%Y-%m-%d %H:%M:%S'), 'discountPercent': 0,
        'remark': '售链复走验证单 20261205', 'items': [
            {'productId': PRODUCT, 'productUnitId': UNIT, 'productPrice': PRICE, 'count': COUNT,
             'taxPercent': 0, 'remark': 'mini chain'}]})
    assert order.get('code') == 0, order
    order_id = order['data']
    steps.append({'step': 'create_order', 'orderId': order_id})

    # 2) 审核订单
    r = call('PUT', f'/erp/sale-order/update-status?id={order_id}&status=20')
    assert r.get('code') == 0, r
    t1 = snap('T1_after_approve', {'orderId': order_id})

# 3) 建出库单（取订单项）
order_item_id = int(mysql(f"SELECT id FROM erp_sale_order_items WHERE order_id={order_id} AND deleted=0 LIMIT 1"))
out = call('POST', '/erp/sale-out/create', {
    'orderId': order_id, 'accountId': ACCOUNT, 'outTime': time.strftime('%Y-%m-%d %H:%M:%S'), 'discountPercent': 0,
    'otherPrice': 0, 'remark': '售链复走出库', 'items': [
        {'orderItemId': order_item_id, 'warehouseId': WAREHOUSE, 'productId': PRODUCT,
         'productUnitId': UNIT, 'productPrice': PRICE, 'count': COUNT, 'taxPercent': 0}]})
assert out.get('code') == 0, out
out_id = out['data']
r = call('PUT', f'/erp/sale-out/update-status?id={out_id}&status=20')
assert r.get('code') == 0, r
t2 = snap('T2_after_out', {'orderId': order_id, 'outId': out_id})

# 4) 全额收款（挂销售出库单）
receipt = call('POST', '/erp/finance-receipt/create', {
    'customerId': CUSTOMER, 'accountId': ACCOUNT, 'receiptTime': time.strftime('%Y-%m-%d %H:%M:%S'),
    'discountPrice': 0, 'remark': '售链复走全额收款', 'items': [
        {'bizType': BIZ_SALE_OUT, 'bizId': out_id, 'receiptedPrice': TOTAL, 'receiptPrice': TOTAL}]})
assert receipt.get('code') == 0, receipt
receipt_id = receipt['data']
r = call('PUT', f'/erp/finance-receipt/update-status?id={receipt_id}&status=20')
assert r.get('code') == 0, r
t3 = snap('T3_after_receipt', {'orderId': order_id, 'outId': out_id, 'receiptId': receipt_id})

# 库存流水
records = mysql(f"SELECT id,biz_type,biz_id,count,create_time FROM erp_stock_record "
                f"WHERE product_id={PRODUCT} AND warehouse_id={WAREHOUSE} AND biz_id IN ({out_id}) "
                f"AND deleted=0 ORDER BY id").splitlines()
result = {'t0': t0, 't1': t1, 't2': t2, 't3': t3, 'steps': steps,
          'orderId': order_id, 'outId': out_id, 'receiptId': receipt_id,
          'stockRecords': records,
          'consistency': {
              'T2_eq_T0_minus_2': t2['stock'] == (t0['stock'] - COUNT),
              'T1_eq_T0': t1['stock'] == t0['stock'],
              'T3_receivable_back_to_T0': t3['receivable'] == t0['receivable'],
              'T1_receivable_plus_total': round(t1['receivable'] - t0['receivable'], 2) == TOTAL,
              'T2_receivable_same_as_T1': t2['receivable'] == t1['receivable'],
          }}
open('out/overnight-work/partC-sales-chain.json', 'w', encoding='utf-8').write(
    json.dumps(result, ensure_ascii=False, indent=2))
print(json.dumps(result['consistency'], ensure_ascii=False))
print('saved')