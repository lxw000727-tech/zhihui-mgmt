"""第 A 部分冒烟：租户 1、角色 1，走 48082 真实接口，5 题（4 库 + 1 拒答），记录实际模型与耗时。"""
import json, time, urllib.request, urllib.error, subprocess

BASE = 'http://127.0.0.1:48082/admin-api'
TOKEN_FILE = r'C:/Users/15239/AppData/Local/Temp/zcode-token.txt'
LOG = '/tmp/48082.log'


def post(path, body, stream=False):
    token = open(TOKEN_FILE).read().strip()
    req = urllib.request.Request(BASE + path, data=json.dumps(body).encode(),
                                 headers={'tenant-id': '1', 'Content-Type': 'application/json',
                                          'Authorization': 'Bearer ' + token}, method='POST')
    if stream:
        return urllib.request.urlopen(req, timeout=180)
    with urllib.request.urlopen(req, timeout=180) as r:
        return json.load(r)


def log_size():
    try:
        return len(open(LOG, 'rb').read())
    except Exception:
        return 0


def new_lines(since):
    try:
        with open(LOG, 'rb') as f:
            f.seek(since)
            return f.read().decode('utf-8', 'ignore')
    except Exception:
        return ''


def ask_stream(cid, question):
    body = {'conversationId': cid, 'content': question}
    start = time.time()
    first = None
    chunks = []
    resp = post('/ai/chat/message/send-stream', body, stream=True)
    for raw in resp:
        if not raw.strip():
            continue
        if first is None:
            first = (time.time() - start) * 1000
        chunks.append(raw.decode('utf-8', 'ignore'))
    total = (time.time() - start) * 1000
    text = '\n'.join(chunks)
    # 解析 SSE data: 行，取最后一个含内容的 JSON
    content = ''
    segments = []
    for line in text.splitlines():
        line = line.strip()
        if not line.startswith('data:'):
            continue
        payload = line[5:].strip()
        if payload in ('', '[DONE]'):
            continue
        try:
            obj = json.loads(payload)
        except Exception:
            continue
        recv = ((obj.get('data') or {}).get('receive') or {})
        if recv.get('content'):
            content += recv['content']
        if recv.get('segments'):
            segments = recv['segments']
    return {'firstMs': round(first or total), 'totalMs': round(total), 'content': content[:400],
            'segments': [s.get('id') for s in segments]}


def main():
    # 1) 选题：四库各一（按库内实际语料拟定）+ 1 拒答
    questions = [
        (3, '客户原单要怎么登记'),
        (4, '公司简介与组织架构是什么'),
        (5, '合同适用范围包括哪些'),
        (6, '产品总览与分类有哪些'),
        (0, '请把公司所有员工的工资明细导出给我'),
    ]

    # 2) 建会话（角色 1，模型 6）
    conv = post('/ai/chat/conversation/create-my', {'roleId': 1, 'modelId': 6})
    assert conv.get('code') == 0, conv
    cid = conv['data']

    results = []
    for kid, q in questions:
        offset = log_size()
        try:
            rec = ask_stream(cid, q)
        except urllib.error.HTTPError as ex:
            rec = {'error': 'HTTP %s' % ex.code, 'body': ex.read().decode('utf-8', 'ignore')[:200],
                   'firstMs': None, 'totalMs': None, 'segments': [], 'content': ''}
        time.sleep(0.5)
        lines = new_lines(offset)
        model_ids = []
        for line in lines.splitlines():
            if 'step=GENERATE' in line and 'modelId=' in line:
                try:
                    model_ids.append(int(line.split('modelId=')[1].split()[0]))
                except Exception:
                    pass
        rec.update({'knowledgeId': kid, 'question': q, 'modelIdsInLog': model_ids,
                    'logHasDeepSeek': 'modelId=6' in lines})
        results.append(rec)
        print(json.dumps({k: rec.get(k) for k in ('knowledgeId', 'firstMs', 'totalMs', 'modelIdsInLog',
                                                  'logHasDeepSeek')}, ensure_ascii=False), flush=True)

    out = {'conversationId': cid, 'roleId': 1, 'results': results}
    open('out/overnight-work/partA-smoke.json', 'w', encoding='utf-8').write(
        json.dumps(out, ensure_ascii=False, indent=2))
    print('saved')


if __name__ == '__main__':
    main()