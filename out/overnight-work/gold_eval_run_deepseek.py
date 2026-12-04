import json, time, urllib.request, sys
BASE='http://127.0.0.1:48085/admin-api'
TOKEN='test9500'
HEAD={'Authorization':'Bearer '+TOKEN,'tenant-id':'1','Content-Type':'application/json'}
def post(path, body):
    req=urllib.request.Request(BASE+path, data=json.dumps(body).encode(), headers=HEAD, method='POST')
    with urllib.request.urlopen(req, timeout=180) as r: return json.load(r)
def create_conv():
    d=post('/ai/chat/conversation/create-my', {'roleId':2,'modelId':6})
    return d['data']
def send(cid, q):
    t=time.time(); d=post('/ai/chat/message/send', {'conversationId':cid,'content':q})
    return d, (time.time()-t)*1000
items=json.load(open('yudao-module-ai/src/test/resources/ai-eval/retrieval-questions.json',encoding='utf-8'))['items']
answers=[]
for i,it in enumerate(items,1):
    q=it['question']; expected=it['expectedSegmentId']
    rec={'no':i,'question':q,'expectedSegmentId':expected}
    try:
        cid=create_conv(); d,ms=send(cid,q)
        if d.get('code')!=0:
            rec.update(success=False,error=str(d.get('code'))+' '+str(d.get('msg')),latencyMs=round(ms),content='',segmentIds=[],recallExpected=False)
        else:
            recv=(d.get('data') or {}).get('receive') or {}
            ids=[s['id'] for s in (recv.get('segments') or [])]
            rec.update(success=True,error=None,latencyMs=round(ms),content=recv.get('content') or '',segmentIds=ids,recallExpected=expected in ids)
    except Exception as e:
        rec.update(success=False,error=repr(e),latencyMs=0,content='',segmentIds=[],recallExpected=False)
    answers.append(rec); print(i,rec['success'],rec['latencyMs'],rec['recallExpected'],flush=True)
json.dump(answers,open('out/overnight-work/gold-eval-answers-deepseek.json','w',encoding='utf-8'),ensure_ascii=False,indent=2)
with open('out/overnight-work/gold-eval-answers-deepseek.md','w',encoding='utf-8') as f:
    f.write('# deepseek3.8-flash 答案全文\n\n')
    for r in answers:
        f.write(f"## {r['no']}. {r['question']}\n- expected: {r['expectedSegmentId']} | success: {r['success']} | latencyMs: {r['latencyMs']} | recallExpected: {r['recallExpected']} | segments: {r['segmentIds']}\n")
        if r['error']: f.write(f"- error: {r['error']}\n")
        f.write('\n'+r['content']+'\n\n')
