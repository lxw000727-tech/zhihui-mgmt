import json,re
items=json.load(open('yudao-module-ai/src/test/resources/ai-eval/retrieval-questions.json',encoding='utf-8'))['items']
seg={}
cur=None
for line in open('out/overnight-work/gold-eval-segments.txt',encoding='utf-8'):
    line=line.rstrip('\n')
    if line.startswith('==== '): cur=int(line[5:]); seg[cur]=[]
    elif cur and line.strip():
        m=re.match(r'^\d+\.\s*(.*)$',line.strip())
        if m: seg[cur].append(m.group(1).strip())
SEL={
1:[1],2:[1],3:[2],4:[3],5:[3],6:[4],7:[4],8:[5],9:[1],10:[4],11:[1,2,3,5],12:[1],13:[2],14:[5],15:[3,4],16:[4],17:[1],18:[2],19:[3],20:[4],
21:[1],22:[1],23:[2],24:[2],25:[3],26:[3],27:[4],28:[2],29:[1],30:[1,2,3],31:[2],32:[4],33:[3],34:[3],35:[1,2],36:[1],37:[2],38:[3],39:[1,2,3],40:[2],
41:[1],42:[1],43:[1],44:[2],45:[2],46:[3],47:[3],48:[2],49:[2,3],50:[1,2,3],51:[1],52:[1],53:[2],54:[3],55:[1],56:[2],57:[3],58:[1],59:[1],60:[2,3]
}
out=['# 金标要点集（60题，逐题2–5点）\n','来源：60题检索评测集原题；要点仅从 expectedSegmentId 切片原文提炼。\n']
for i,it in enumerate(items,1):
    sid=it['expectedSegmentId']; idxs=SEL[i]
    out.append(f"## {i}. {it['question']}")
    out.append(f"- expectedSegmentId: {sid}")
    for j,k in enumerate(idxs,1): out.append(f"  {j}. {seg[sid][k-1]}")
    out.append('')
open('out/overnight-work/gold-eval-keypoints.md','w',encoding='utf-8').write('\n'.join(out))
print('ok')
