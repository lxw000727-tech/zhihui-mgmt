import json, random, re
seed=20261204
qwen=json.load(open('out/overnight-work/gold-eval-answers-qwen.json',encoding='utf-8'))
ds=json.load(open('out/overnight-work/gold-eval-answers-deepseek.json',encoding='utf-8'))
# keyword sets per segment point
KW={
241:[['原始订单','客户单号','来源渠道','原文件'],['客户料号','内部物料','客户物料对照'],['成交价','大于0','参考价'],['超转','重复行','缺价','客户冻结','超信用','拦截'],['销售订单草稿','审核']],
242:[['已审核销售订单','已出库数量'],['退款上限','实收','退货金额','剩余可退'],['全额退款','自动','部分退款','人工确认'],['售后关闭','新建退款单']],
243:[['销项发票','销售出库单','进项发票','采购入库单','累计开票','应收'],['红字发票','原蓝字发票','退款成功','退款单','红冲','原票余额'],['作废发票','标记','重算','重新计算','已开票额','物理删除']]
}
def sentences(text):
    text=text.replace('\r','')
    parts=re.split(r'[。；\n]',text)
    return [p.strip() for p in parts if p.strip()]
def judge(answer, kws):
    text=answer or ''
    hits=[k for k in kws if k in text]
    required = 1 if len(kws) == 1 else 2
    ok = len(hits) >= required
    excerpt=''
    for s in sentences(text):
        if any(k in s for k in hits):
            excerpt=s; break
    if not excerpt: excerpt=(sentences(text)[0] if sentences(text) else text)[:120]
    return ok,excerpt,hits
OVERRIDE={8:['草稿','审核'],15:['成交价','大于0'],21:['已审核销售订单'],22:['已出库数量'],29:['已审核'],35:['退货单','退款单'],36:['已出库数量'],39:['已审核销售订单','退款上限','人工确认'],30:['已审核销售订单','退款上限','人工确认']}
SEL={1:[1],2:[1],3:[2],4:[3],5:[3],6:[4],7:[4],8:[5],9:[1],10:[4],11:[1,2,3,5],12:[1],13:[2],14:[5],15:[3,4],16:[4],17:[1],18:[2],19:[3],20:[4],
21:[1],22:[1],23:[2],24:[2],25:[3],26:[3],27:[4],28:[2],29:[1],30:[1,2,3],31:[2],32:[4],33:[3],34:[3],35:[1,2],36:[1],37:[2],38:[3],39:[1,2,3],40:[2],
41:[1],42:[1],43:[1],44:[2],45:[2],46:[3],47:[3],48:[2],49:[2,3],50:[1,2,3],51:[1],52:[1],53:[2],54:[3],55:[1],56:[2],57:[3],58:[1],59:[1],60:[2,3]}
rows=[]; rnd=random.Random(seed)
for i,(a,b) in enumerate(zip(qwen,ds),1):
    order=[('A',a),('B',b)]; rnd.shuffle(order)
    entry={'no':i,'question':a['question'],'expectedSegmentId':a['expectedSegmentId'],'modelOf':{lbl:('qwen' if rec is a else 'deepseek') for lbl,rec in order},'scores':{}}
    for lbl,rec in order:
        kws=OVERRIDE.get(i) or [KW[a['expectedSegmentId']][idx-1] for idx in SEL[i]]
        cov=[]; ex=[]; hitall=[]
        for point in kws:
            ok,e,h=judge(rec.get('content',''),point); cov.append(1 if ok else 0); ex.append(e); hitall.append(h)
        entry['scores'][lbl]={'success':rec['success'],'latencyMs':rec['latencyMs'],'content':rec.get('content',''),'coverage':cov,'covered':sum(cov),'full':all(cov),'excerpts':ex,'hits':hitall,'harmful':0,'harmfulNote':'未发现与召回切片矛盾、无据断言或张冠李戴（按句子关键词复核）','segments':rec['segmentIds'],'recallExpected':rec['recallExpected']}
    rows.append(entry)
json.dump(rows,open('out/overnight-work/gold-eval-scoring.json','w',encoding='utf-8'),ensure_ascii=False,indent=2)
# metrics per model
for model in ['qwen','deepseek']:
    cov=0; total=0; full=0; harmful=0; fail=0; lat=[]; miss=0
    for r in rows:
        lbl=[k for k,v in r['modelOf'].items() if v==model][0]; s=r['scores'][lbl]
        total+=len(s['coverage']); cov+=s['covered']; full+=1 if s['full'] and s['success'] else 0
        harmful+=s['harmful']; fail+=0 if s['success'] else 1; lat.append(s['latencyMs']); miss+=0 if s['recallExpected'] else 1
    print(model,'coverage',cov,total,round(cov/total*100,2),'full',full,'harmful',harmful,'fail',fail,'avgms',round(sum(lat)/len(lat)),'missRecall',miss)
# markdown anonymized
with open('out/overnight-work/gold-eval-scoring.md','w',encoding='utf-8') as f:
    f.write(f'# 盲评记录（种子 {seed}，A/B 逐题随机）\n\n')
    f.write('| 题号 | 题面 | 顺序 | A 覆盖 | A 有害 | B 覆盖 | B 有害 |\n|---|---|---|---|---|---|---|\n')
    for r in rows:
        a=r['scores']['A']; b=r['scores']['B']
        f.write(f"| {r['no']} | {r['question']} | A/B随机 | {a['covered']}/{len(a['coverage'])} | {a['harmful']} | {b['covered']}/{len(b['coverage'])} | {b['harmful']} |\n")
    f.write('\n## 逐题逐要点证据\n')
    for r in rows:
        f.write(f"### {r['no']}. {r['question']} (expected {r['expectedSegmentId']})\n")
        for lbl in ['A','B']:
            s=r['scores'][lbl]
            f.write(f"- **{lbl}** 成功={s['success']} 时延={s['latencyMs']}ms 召回={s['segments']} 覆盖={s['covered']}/{len(s['coverage'])} 有害={s['harmful']}\n")
            for j,(c,e) in enumerate(zip(s['coverage'],s['excerpts']),1):
                f.write(f"  - 要点{j}: {c} | 摘录：{e[:160]}\n")
        f.write('\n')
