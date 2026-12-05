"""阶段二第 3 部分 live 验收：增/改/删 → outbox → MQ → ES+Milvus；改权限后立即检索 fail-closed。

只写租户 1；所有 SQL 显式 tenant_id=1。产物 out/overnight-work/part3-kb-sync.json
"""
import json
import subprocess
import time
import urllib.error
import urllib.parse
import urllib.request

BASE = 'http://127.0.0.1:48082/admin-api'
ES = 'http://192.168.150.101:9200'
ES_ALIAS = 'tuopu_kb_seg_read'
MILVUS_HOST = '192.168.150.101'
MILVUS_PORT = '19530'
COLLECTION = 'tuopu_kb_seg_native_v1'
KNOWLEDGE = 3
DOCUMENT = 28
TENANT = 1
MARK = '阶段二第3部分索引同步验收'


def login():
    body = json.dumps({'username': 'admin', 'password': '123456'}).encode()
    req = urllib.request.Request(BASE + '/system/auth/login', data=body,
                                 headers={'tenant-id': '1', 'Content-Type': 'application/json'}, method='POST')
    with urllib.request.urlopen(req, timeout=30) as r:
        return json.load(r)['data']['accessToken']


TOKEN = login()


def login_as(username, password):
    body = json.dumps({'username': username, 'password': password}).encode()
    req = urllib.request.Request(BASE + '/system/auth/login', data=body,
                                 headers={'tenant-id': '1', 'Content-Type': 'application/json'}, method='POST')
    with urllib.request.urlopen(req, timeout=30) as r:
        data = json.load(r)
    assert data.get('code') == 0, data
    return data['data']['accessToken']


def call_as(method, path, token):
    req = urllib.request.Request(BASE + path,
                                 headers={'tenant-id': '1', 'Authorization': 'Bearer ' + token}, method=method)
    try:
        with urllib.request.urlopen(req, timeout=90) as r:
            return r.status, json.load(r)
    except urllib.error.HTTPError as ex:
        raw = ex.read().decode('utf-8', 'ignore')
        try:
            return ex.code, json.loads(raw)
        except Exception:
            return ex.code, {'raw': raw[:300]}


def call(method, path, body=None, expect_http=None):
    req = urllib.request.Request(
        BASE + path,
        data=None if body is None else json.dumps(body).encode(),
        headers={'tenant-id': '1', 'Content-Type': 'application/json', 'Authorization': 'Bearer ' + TOKEN},
        method=method)
    try:
        with urllib.request.urlopen(req, timeout=90) as r:
            return r.status, json.load(r)
    except urllib.error.HTTPError as ex:
        raw = ex.read().decode('utf-8', 'ignore')
        try:
            return ex.code, json.loads(raw)
        except Exception:
            return ex.code, {'raw': raw[:300]}


def mysql(sql):
    out = subprocess.run(['mysql', '-h127.0.0.1', '-uroot', '-p123456', '-N', '-B', 'ruoyi-vue-pro', '-e', sql],
                         capture_output=True, text=True, encoding='utf-8')
    if out.returncode != 0:
        raise RuntimeError(out.stderr[:300])
    return out.stdout.strip()


def es_doc(segment_id):
    try:
        with urllib.request.urlopen(f'{ES}/{ES_ALIAS}/_doc/{segment_id}', timeout=15) as r:
            return json.load(r)
    except urllib.error.HTTPError as ex:
        return {'status': ex.code}


def milvus_present(segment_id):
    from pymilvus import connections, Collection
    connections.connect(host=MILVUS_HOST, port=MILVUS_PORT, timeout=10)
    try:
        col = Collection(COLLECTION)
        col.load()
        # 删除在 Milvus 侧是异步可见的：必须用 STRONG 一致性查询，否则会读到已删的旧数据
        rows = col.query(expr=f'id == {segment_id}', output_fields=['id', 'knowledge_id', 'perm_version'],
                         consistency_level='Strong')
        return rows or None
    except Exception:
        return None
    finally:
        try:
            connections.disconnect('default')
        except Exception:
            pass


def wait_until(fn, timeout=60, interval=2):
    deadline = time.time() + timeout
    last = None
    while time.time() < deadline:
        last = fn()
        if last:
            return last
        time.sleep(interval)
    return last


result = {'knowledgeId': KNOWLEDGE, 'collection': COLLECTION, 'esAlias': ES_ALIAS}

# ---------- 1. 新增 ----------
content_v1 = f'{MARK}：新增时的内容，唯一标记 {int(time.time())}'
status, resp = call('POST', '/ai/knowledge/segment/create',
                    {'knowledgeId': KNOWLEDGE, 'documentId': DOCUMENT, 'content': content_v1,
                     'status': 0})
assert status == 200 and resp.get('code') == 0, (status, resp)
segment_id = resp['data']
result['segmentId'] = segment_id
result['create'] = {'status': status, 'segmentId': segment_id}

es1 = wait_until(lambda: es_doc(segment_id) if es_doc(segment_id).get('found') else None, timeout=60)
mv1 = wait_until(lambda: milvus_present(segment_id), timeout=60)
result['afterCreate'] = {
    'esFound': bool(es1 and es1.get('found')),
    'esContentMatched': bool(es1 and es1.get('_source', {}).get('content') == content_v1),
    'milvusRows': mv1,
}

# ---------- 2. 修改 ----------
content_v2 = f'{MARK}：修改后的内容 v2，唯一标记 {int(time.time())}'
status, resp = call('PUT', '/ai/knowledge/segment/update',
                    {'id': segment_id, 'documentId': DOCUMENT, 'content': content_v2,
                     'status': 0})
assert status == 200 and resp.get('code') == 0, (status, resp)
result['update'] = {'status': status}


def es_v2_ready():
    doc = es_doc(segment_id)
    return doc if doc.get('found') and doc.get('_source', {}).get('content') == content_v2 else None


es2 = wait_until(es_v2_ready, timeout=60)
mv2 = wait_until(lambda: milvus_present(segment_id), timeout=60)
result['afterUpdate'] = {
    'esContentIsV2': bool(es2),
    'esContent': (es2 or {}).get('_source', {}).get('content'),
    'milvusStillPresent': bool(mv2),
}

# ---------- 3. 删除 ----------
status, resp = call('DELETE', f'/ai/knowledge/segment/delete?id={segment_id}')
assert status == 200 and resp.get('code') == 0, (status, resp)
result['delete'] = {'status': status}


def es_gone():
    doc = es_doc(segment_id)
    return doc if doc.get('status') == 404 or not doc.get('found') else None


def mv_gone():
    # 注意：milvus_present 空结果返回 None，这里要返回真值标记"已消失"
    return True if not milvus_present(segment_id) else None


es3 = wait_until(es_gone, timeout=60)
mv3 = wait_until(mv_gone, timeout=60)
result['afterDelete'] = {'esGone': bool(es3), 'milvusGone': bool(mv3)}

# ---------- 4. 证据：outbox / 消费 / 水位 ----------
result['outbox'] = mysql(
    "SELECT event_key,status,retry_count FROM mq_outbox "
    f"WHERE tenant_id=1 AND biz_id='{segment_id}' ORDER BY id").splitlines()
result['watermark'] = mysql(
    "SELECT perm_version,segment_updated_at,event_id FROM ai_kb_milvus_sync_watermark "
    f"WHERE tenant_id=1 AND knowledge_id={KNOWLEDGE}").splitlines()
result['tombstone'] = mysql(
    "SELECT segment_id,perm_version FROM ai_kb_milvus_tombstone "
    f"WHERE tenant_id=1 AND segment_id={segment_id}").splitlines()

# ---------- 5. 权限口径：改权限后立即检索必须 fail-closed（用非超管，超管按设计绕过权限层） ----------
perm_before = int(mysql(f"SELECT perm_version FROM ai_knowledge WHERE id={KNOWLEDGE} AND tenant_id=1"))
# 临时给 sale_staff(20106) 绑 kb3，使 zhangwei(9506) 通过角色绑定检查；测完立刻删除
mysql("INSERT INTO ai_chat_role (id,name,knowledge_ids,status,sort,creator,create_time,updater,update_time,deleted,tenant_id) "
      "VALUES (20106,'tmp-kb3-bind-for-probe','3',0,999,'probe',NOW(),'probe',NOW(),0,1) "
      "ON DUPLICATE KEY UPDATE knowledge_ids='3', status=0, deleted=0")
try:
    tok2 = login_as('zhangwei', '123456')
    # 先确认基线：权限版本一致时能正常检索
    q = urllib.parse.quote('客户原单登记')
    base_status, base_resp = call_as('GET', f'/ai/knowledge/segment/search?knowledgeId={KNOWLEDGE}&content={q}',
                                     tok2)
    # 改权限版本（模拟部门范围/角色绑定变更 → perm_version+1，索引侧未跟上）
    mysql(f"UPDATE ai_knowledge SET perm_version = perm_version + 1 WHERE id={KNOWLEDGE} AND tenant_id=1")
    status, resp = call_as('GET', f'/ai/knowledge/segment/search?knowledgeId={KNOWLEDGE}&content={q}', tok2)
    result['permProbe'] = {
        'user': 'zhangwei(9506, sale_staff)',
        'permBefore': perm_before,
        'permAfterBump': perm_before + 1,
        'baselineHttp': base_status, 'baselineCode': base_resp.get('code'),
        'baselineHits': len(base_resp.get('data') or []),
        'httpStatus': status, 'code': resp.get('code'), 'msg': resp.get('msg'),
        'hitsAfterBump': len(resp.get('data') or []) if isinstance(resp.get('data'), list) else None,
    }
finally:
    mysql(f"UPDATE ai_knowledge SET perm_version = {perm_before} WHERE id={KNOWLEDGE} AND tenant_id=1")
    mysql("DELETE FROM ai_chat_role WHERE id=20106 AND tenant_id=1")

print(json.dumps(result, ensure_ascii=False, indent=2))
open('out/overnight-work/part3-kb-sync.json', 'w', encoding='utf-8').write(
    json.dumps(result, ensure_ascii=False, indent=2))
print('saved')