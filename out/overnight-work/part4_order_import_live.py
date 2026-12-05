"""阶段二第 4 部分 live 验收：销售订单批量导入（20+ 行混合文件，≥3 行非法）+ 幂等复核。

产物 out/overnight-work/part4-order-import.json
"""
import hashlib
import json
import subprocess
import time
import urllib.error
import urllib.request
import uuid

BASE = 'http://127.0.0.1:48082/admin-api'
CUSTOMER = '特斯拉（上海）有限公司'  # 真实客户名（tenant 1）
PRODUCT = '涤纶短纤 1.5D×38mm'      # 真实产品名（tenant 1）
LEGAL_ROWS = 20
XLSX = 'C:/Users/15239/AppData/Local/Temp/part4-import.xlsx'


def login():
    body = json.dumps({'username': 'admin', 'password': '123456'}).encode()
    req = urllib.request.Request(BASE + '/system/auth/login', data=body,
                                 headers={'tenant-id': '1', 'Content-Type': 'application/json'}, method='POST')
    with urllib.request.urlopen(req, timeout=30) as r:
        return json.load(r)['data']['accessToken']


TOKEN = login()


def mysql(sql):
    out = subprocess.run(['mysql', '-h127.0.0.1', '-uroot', '-p123456', '-N', '-B', 'ruoyi-vue-pro', '-e', sql],
                         capture_output=True, text=True, encoding='utf-8')
    if out.returncode != 0:
        raise RuntimeError(out.stderr[:300])
    return out.stdout.strip()


def build_file():
    from openpyxl import Workbook
    wb = Workbook()
    ws = wb.active
    ws.append(['客户名称', '产品名称', '数量', '单价', '备注'])
    for i in range(LEGAL_ROWS):
        ws.append([CUSTOMER, PRODUCT, 1, 8.5, f'批量导入验收 {i + 1}'])
    # 3 行故意非法：客户不存在 / 产品不存在 / 数量非法
    ws.append(['不存在的客户XYZ', PRODUCT, 1, 8.5, '非法行1'])
    ws.append([CUSTOMER, '不存在的产品XYZ', 1, 8.5, '非法行2'])
    ws.append([CUSTOMER, PRODUCT, 'abc', 8.5, '非法行3'])
    wb.save(XLSX)
    return hashlib.sha256(open(XLSX, 'rb').read()).hexdigest()


def upload():
    boundary = '----zcode' + uuid.uuid4().hex
    body = bytearray()
    body.extend(f'--{boundary}\r\n'.encode())
    body.extend(b'Content-Disposition: form-data; name="file"; filename="part4-import.xlsx"\r\n')
    body.extend(b'Content-Type: application/vnd.openxmlformats-officedocument.spreadsheetml.sheet\r\n\r\n')
    body.extend(open(XLSX, 'rb').read())
    body.extend(f'\r\n--{boundary}--\r\n'.encode())
    req = urllib.request.Request(BASE + '/erp/sale-order/import/upload', data=bytes(body),
                                 headers={'tenant-id': '1', 'Authorization': 'Bearer ' + TOKEN,
                                          'Content-Type': f'multipart/form-data; boundary={boundary}'},
                                 method='POST')
    with urllib.request.urlopen(req, timeout=120) as r:
        return json.load(r)


def get(path):
    req = urllib.request.Request(BASE + path,
                                 headers={'tenant-id': '1', 'Authorization': 'Bearer ' + TOKEN})
    with urllib.request.urlopen(req, timeout=60) as r:
        return json.load(r)


def wait_task(task_id, timeout=180):
    deadline = time.time() + timeout
    last = None
    while time.time() < deadline:
        data = get(f'/erp/sale-order/import/task/get?id={task_id}')['data']
        last = data
        if data['status'] in ('DONE', 'PARTIAL_FAILED', 'FAILED'):
            return data
        time.sleep(3)
    return last


file_hash = build_file()
orders_before = int(mysql("SELECT COUNT(*) FROM erp_sale_order WHERE tenant_id=1 AND deleted=0"))

first = upload()
assert first.get('code') == 0, first
task_id = first['data']
task = wait_task(task_id)
rows = get(f'/erp/sale-order/import/task/rows?taskId={task_id}')['data']
orders_after = int(mysql("SELECT COUNT(*) FROM erp_sale_order WHERE tenant_id=1 AND deleted=0"))

# 幂等：同一文件再传一次
second = upload()
assert second.get('code') == 0, second
task_again = get(f"/erp/sale-order/import/task/get?id={second['data']}")['data']
orders_after_second = int(mysql("SELECT COUNT(*) FROM erp_sale_order WHERE tenant_id=1 AND deleted=0"))
task_count = int(mysql(
    f"SELECT COUNT(*) FROM erp_sale_order_import_task WHERE tenant_id=1 AND file_hash='{file_hash}' AND deleted=0"))

failed_rows = [r for r in rows if r['status'] != 'DONE']
success_rows = [r for r in rows if r['status'] == 'DONE']

result = {
    'file': XLSX,
    'fileHash': file_hash,
    'taskId': task_id,
    'task': {'status': task['status'], 'totalRows': task['totalRows'],
             'successRows': task['successRows'], 'failedRows': task['failedRows']},
    'rowCounts': {'done': len(success_rows), 'failed': len(failed_rows)},
    'failedDetails': [{'rowNo': r['rowNo'], 'errorCode': r.get('errorCode'), 'errorMsg': r.get('errorMsg')}
                      for r in failed_rows],
    'successOrderIds': [r.get('orderId') for r in success_rows][:5],
    'ordersBefore': orders_before,
    'ordersAfter': orders_after,
    'ordersDelta': orders_after - orders_before,
    'idempotent': {
        'secondUploadTaskId': second['data'],
        'sameTask': second['data'] == task_id,
        'taskRowsForHash': task_count,
        'ordersDeltaAfterSecond': orders_after_second - orders_after,
        'statusStill': task_again['status'],
    },
}
print(json.dumps(result, ensure_ascii=False, indent=2))
open('out/overnight-work/part4-order-import.json', 'w', encoding='utf-8').write(
    json.dumps(result, ensure_ascii=False, indent=2))
print('saved')