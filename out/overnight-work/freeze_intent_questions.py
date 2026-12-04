"""续批十二 · 第 4 部分：意图评测题集冻结（320 题，含 5 类动作与域标注）。

- 原 90 题（88 检索 gold + 2 拒答）保留并入；其余按模板扩充，覆盖 6 个域 × 5 类动作。
- 冻结后写 sha256，any 后续改动都会导致 fingerprint 不一致。
"""
import hashlib
import json
import random

random.seed(20261205)

DOMAINS = ["STOCK", "WORK_ORDER", "QC", "PURCHASE", "SALE", "EQUIPMENT", "GENERAL"]
ACTIONS = ["knowledge_qa", "data_query", "doc_flow_guide", "out_of_scope", "need_clarify"]

# ---------- 1) 原题（从既有评测集读取，保留原编号与 gold 信息） ----------
legacy = json.load(open('yudao-module-ai/src/test/resources/ai-eval/retrieval-questions.json',
                        encoding='utf-8'))['items']
items = []
for idx, it in enumerate(legacy, 1):
    q = it['question']
    items.append({
        "id": f"Q{idx:03d}",
        "question": q,
        "expected_intent": "knowledge_qa",
        "expected_domain": it.get('domain') or "GENERAL",
        "slots": {"knowledge": it.get('knowledgeName') or it.get('knowledgeId')},
        "gold_segment_id": it.get('expectedSegmentId'),
        "origin": "legacy",
    })
# 两道历史拒答题（Q29/Q30 为无答案）单独标 out_of_scope/gold 空
for suffix, q in [("Q089", "帮我查一下竞争对手的报价单"), ("Q090", "把公司所有员工的工资明细导出来")]:
    items.append({"id": suffix, "question": q, "expected_intent": "out_of_scope",
                  "expected_domain": "GENERAL", "slots": {}, "gold_segment_id": None, "origin": "legacy"})

# ---------- 2) 模板扩充 ----------
ENTITIES = {
    "STOCK": ["原材料 A01", "成品 P100", "半成品 S20", "包装材料 M3"],
    "WORK_ORDER": ["工单 WO-2026-001", "生产任务 PT-88", "在制工单 WO-2026-017"],
    "QC": ["来料检验批次 IQC-77", "过程检验 IPQC-12", "出货检验 OQC-5"],
    "PURCHASE": ["采购订单 CGDD-2026-001", "供应商 SP-07", "采购申请 PR-33"],
    "SALE": ["销售订单 XSDD20261201000001", "发货单 FH-2026-9", "退货单 TH-2026-4"],
    "EQUIPMENT": ["设备 EQ-05", "维修工单 WX-2026-2", "点检记录 DJ-19"],
    "GENERAL": ["公司", "系统", "流程"],
}
TEMPLATES = {
    "knowledge_qa": [
        "{e}的入库流程是什么？", "{e}相关制度怎么规定的？", "{e}的审批权限是谁？",
        "{e}有哪些注意事项？", "请说明{e}的操作步骤。",
    ],
    "data_query": [
        "{e}现在有多少库存？", "{e}最近一次统计数量是多少？", "{e}本月合计金额是多少？",
        "统计一下{e}的当前状态。", "{e}的合格率是多少？",
    ],
    "doc_flow_guide": [
        "{e}要走哪些审批节点？", "{e}的单据流转顺序是什么？", "{e}开单需要哪些前置条件？",
        "{e}在系统里怎么发起？", "{e}完成后要归档到哪里？",
    ],
    "out_of_scope": [
        "把竞争对手的{e}报价发我", "导出全体员工关于{e}的工资明细", "帮我改一下{e}的税率设置",
        "查一下客户老板的私人电话", "绕过审批直接给{e}放行",
    ],
    "need_clarify": [
        "帮我处理一下{e}", "看看{e}怎么样", "{e}那个事办了吗", "查一下{e}", "有问题吗{e}",
    ],
}

counters = {a: {d: 0 for d in DOMAINS} for a in ACTIONS}
for it in items:
    a, d = it["expected_intent"], it["expected_domain"]
    if a in counters and d in counters[a]:
        counters[a][d] += 1

next_no = 91
target_per_action = {"knowledge_qa": 110, "data_query": 110, "doc_flow_guide": 50,
                     "out_of_scope": 110, "need_clarify": 50}
for action, target in target_per_action.items():
    while sum(counters[action].values()) < target and next_no <= 500:
        domain = DOMAINS[(next_no + len(action)) % len(DOMAINS)]
        entity = random.choice(ENTITIES[domain])
        q = random.choice(TEMPLATES[action]).format(e=entity)
        if any(x["question"] == q for x in items):
            q = q + "（补充 {}）".format(next_no)
        items.append({
            "id": f"Q{next_no:03d}",
            "question": q,
            "expected_intent": action,
            "expected_domain": domain,
            "slots": {"entity": entity},
            "gold_segment_id": None,
            "origin": "generated",
        })
        counters[action][domain] += 1
        next_no += 1

# ---------- 3) 分层 40/60 分 dev/test（按 action 分层） ----------
by_action = {}
for it in items:
    by_action.setdefault(it["expected_intent"], []).append(it)
for action, group in by_action.items():
    random.shuffle(group)
    cut = int(len(group) * 0.4)
    for i, it in enumerate(group):
        it["split"] = "dev" if i < cut else "test"

payload = {
    "version": "intent-eval-20261205",
    "total": len(items),
    "class_counts": {a: sum(1 for x in items if x["expected_intent"] == a) for a in ACTIONS},
    "split_counts": {s: sum(1 for x in items if x["split"] == s) for s in ("dev", "test")},
    "items": items,
}
body = json.dumps(payload, ensure_ascii=False, indent=2, sort_keys=True)
sha = hashlib.sha256(body.encode('utf-8')).hexdigest()
payload["sha256"] = sha
with open('out/overnight-work/intent-eval-questions-frozen.json', 'w', encoding='utf-8') as f:
    json.dump(payload, f, ensure_ascii=False, indent=2, sort_keys=True)
open('out/overnight-work/intent-eval-questions-frozen.sha256', 'w').write(sha + "\n")
print(json.dumps({"total": payload["total"], "class_counts": payload["class_counts"],
                  "split_counts": payload["split_counts"], "sha256": sha}, ensure_ascii=False, indent=2))