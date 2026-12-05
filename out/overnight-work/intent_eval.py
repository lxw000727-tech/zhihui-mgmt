"""续批十二 · 第 4 部分：意图分类两模式实测（dev 集，温度 0，每题 3 次）。

用法：
  python -I intent_eval.py --limit 40 --reps 3 --budget-cny 5

约束：
- 只直调百炼兼容模式 API；key 从临时文件读取，**不打印、不入库、不写报告**。
- 费用上限：按 usage token × 价格快照估算，超过即停（status=budget_exceeded）。
- 原始响应全量落 JSONL 归档。
"""
import argparse
import json
import os
import statistics
import time
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

BASE = "https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions"
KEY_FILE = Path(os.environ.get("EVAL_KEY_FILE", r"C:/Users/15239/AppData/Local/Temp/dsx/key.txt"))
WORK = Path("out/overnight-work")
QUESTIONS = WORK / "intent-eval-questions-frozen.json"
PRICES = WORK / "price-snapshot.json"

ACTIONS = ["knowledge_qa", "data_query", "doc_flow_guide", "out_of_scope", "need_clarify"]
DOMAINS = ["STOCK", "WORK_ORDER", "QC", "PURCHASE", "SALE", "EQUIPMENT", "GENERAL"]

SYSTEM = (
    "你是 ERP 助手的意图路由分类器。只输出一个 JSON 对象，不要任何解释或 Markdown。"
    "字段：intent（枚举：knowledge_qa 知识问答 / data_query 数据查询统计 / doc_flow_guide 单据流程指引 / "
    "out_of_scope 越界拒答 / need_clarify 需澄清）、domain（枚举：STOCK/WORK_ORDER/QC/PURCHASE/SALE/EQUIPMENT/GENERAL）、"
    "confidence（0-1 的小数，自报置信）、slots（对象，可空）。"
)

JSON_SCHEMA = {
    "type": "object",
    "properties": {
        "intent": {"type": "string", "enum": ACTIONS},
        "domain": {"type": "string", "enum": DOMAINS},
        "confidence": {"type": "number", "minimum": 0, "maximum": 1},
        "slots": {"type": "object"},
    },
    "required": ["intent", "domain", "confidence"],
    "additionalProperties": False,
}

TOOL_SPEC = [{
    "type": "function",
    "function": {
        "name": "route_intent",
        "description": "对用户问题做意图与领域分类",
        "parameters": JSON_SCHEMA,
    },
}]


def load_key():
    return KEY_FILE.read_text(encoding="utf-8").strip()


def load_prices():
    if PRICES.exists():
        return json.loads(PRICES.read_text(encoding="utf-8"))
    return {}


def cost_cny(model, usage, prices):
    """按价格快照估算（元/百万 token）；缺价返回 0 并标记 unknown。"""
    p = prices.get(model) or {}
    inp = p.get("input_cny_per_million")
    out = p.get("output_cny_per_million")
    if inp is None or out is None or not usage:
        return 0.0, False
    pt = usage.get("prompt_tokens") or 0
    ct = usage.get("completion_tokens") or 0
    return (pt / 1_000_000.0) * inp + (ct / 1_000_000.0) * out, True


def call_api(model, mode, question, key, timeout=60):
    messages = [{"role": "system", "content": SYSTEM}, {"role": "user", "content": question}]
    # enable_thinking=false：关闭推理过程，保证结构化输出稳定且省 token（生产拟采用同一配置）
    body = {"model": model, "messages": messages, "temperature": 0, "max_tokens": 1000,
            "enable_thinking": False}
    if mode == "function_call":
        body["tools"] = TOOL_SPEC
        body["tool_choice"] = {"type": "function", "function": {"name": "route_intent"}}
    else:
        body["response_format"] = {"type": "json_object"}
    req = urllib.request.Request(BASE, data=json.dumps(body).encode(encoding="utf-8"),
                                 headers={"Authorization": "Bearer " + key, "Content-Type": "application/json"},
                                 method="POST")
    start = time.time()
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        data = json.load(resp)
    latency_ms = int((time.time() - start) * 1000)
    choice = (data.get("choices") or [{}])[0]
    message = choice.get("message") or {}
    if mode == "function_call":
        calls = message.get("tool_calls") or []
        raw_args = calls[0]["function"]["arguments"] if calls else None
        content = message.get("content") or ""
        # 容错：模型可能把 JSON 放在 content 而不是 tool_calls（仍按首次解析率如实统计）
        raw_text = raw_args if raw_args else (content or None)
        extra_text = content if raw_args else ""
    else:
        raw_text = message.get("content") or ""
        extra_text = ""
    return {
        "latency_ms": latency_ms,
        "raw": raw_text,
        "extra_text": extra_text,
        "usage": data.get("usage") or {},
        "finish_reason": choice.get("finish_reason"),
    }


def parse_and_validate(raw_text):
    """返回 (parsed|None, first_parse_ok, schema_ok, enum_ok, fields_ok, error)"""
    if raw_text is None or not str(raw_text).strip():
        return None, False, False, False, False, "empty"
    text = str(raw_text).strip()
    if text.startswith("```"):
        text = text.strip("`")
        if text.startswith("json"):
            text = text[4:]
    try:
        parsed = json.loads(text)
    except Exception as ex:
        return None, False, False, False, False, "parse:" + type(ex).__name__
    first_parse = True
    if not isinstance(parsed, dict):
        return None, first_parse, False, False, False, "not_object"
    schema_ok = all(k in parsed for k in ("intent", "domain", "confidence"))
    enum_ok = parsed.get("intent") in ACTIONS and parsed.get("domain") in DOMAINS
    fields_ok = schema_ok and isinstance(parsed.get("confidence"), (int, float))
    return parsed, first_parse, schema_ok, enum_ok, fields_ok, None


def pct(values, p):
    if not values:
        return None
    values = sorted(values)
    k = max(0, min(len(values) - 1, int(round((p / 100.0) * (len(values) - 1)))))
    return values[k]


def prf(gold, pred, labels):
    out = {}
    for label in labels:
        tp = sum(1 for g, p in zip(gold, pred) if g == label and p == label)
        fp = sum(1 for g, p in zip(gold, pred) if g != label and p == label)
        fn = sum(1 for g, p in zip(gold, pred) if g == label and p != label)
        precision = tp / (tp + fp) if tp + fp else 0.0
        recall = tp / (tp + fn) if tp + fn else 0.0
        f1 = 2 * precision * recall / (precision + recall) if precision + recall else 0.0
        out[label] = {"precision": round(precision, 4), "recall": round(recall, 4), "f1": round(f1, 4),
                      "support": tp + fn}
    macro = sum(v["f1"] for v in out.values()) / len(out) if out else 0.0
    return out, round(macro, 4)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--limit", type=int, default=0, help="取样条数（0=该 split 全量）")
    parser.add_argument("--split", default="dev", choices=["dev", "test"], help="分层：dev 定阈值，test 做 go/no-go")
    parser.add_argument("--workers", type=int, default=6)
    parser.add_argument("--reps", type=int, default=3)
    parser.add_argument("--budget-cny", type=float, default=5.0)
    parser.add_argument("--model", default="qwen3.8-flash")
    args = parser.parse_args()

    key = load_key()
    prices = load_prices()
    payload = json.loads(QUESTIONS.read_text(encoding="utf-8"))
    pool_items = [x for x in payload["items"]
                  if x["split"] == args.split and x["expected_intent"] in ACTIONS]
    if args.limit and args.limit > 0:
        per_class = max(1, args.limit // len(ACTIONS))
        sample = []
        for action in ACTIONS:
            sample.extend([x for x in pool_items if x["expected_intent"] == action][:per_class])
    else:
        sample = pool_items
        per_class = "all"

    results = []
    spent = 0.0
    price_known = True
    status = "ok"
    raw_path = WORK / f"intent-eval-raw-{args.model}-{args.split}.jsonl"
    raw_file = raw_path.open("w", encoding="utf-8")

    def run_one(job):
        mode, item, rep = job
        try:
            resp = call_api(args.model, mode, item["question"], key)
        except Exception as ex:
            return {"mode": mode, "id": item["id"], "rep": rep, "error": repr(ex)[:200]}
        parsed, first_parse, schema_ok, enum_ok, fields_ok, err = parse_and_validate(resp["raw"])
        return {"mode": mode, "id": item["id"], "rep": rep, "question": item["question"],
                "expected_intent": item["expected_intent"], "expected_domain": item["expected_domain"],
                "parsed": parsed, "first_parse_ok": first_parse, "schema_ok": schema_ok,
                "enum_ok": enum_ok, "fields_ok": fields_ok, "error": err,
                "latency_ms": resp["latency_ms"], "usage": resp["usage"],
                "extra_text_rate": 1 if (resp["extra_text"] or "").strip() else 0}

    jobs = [(mode, item, rep) for mode in ("function_call", "json_schema")
            for item in sample for rep in range(args.reps)]
    with ThreadPoolExecutor(max_workers=max(1, args.workers)) as pool:
        for rec in pool.map(run_one, jobs):
            results.append(rec)
            raw_file.write(json.dumps(rec, ensure_ascii=False) + "\n")
            c, known = cost_cny(args.model, rec.get("usage"), prices)
            spent += c
            price_known = price_known and known
            if spent > args.budget_cny:
                status = "budget_exceeded"
                break
    raw_file.close()

    summary = {"model": args.model, "split": args.split, "status": status, "calls": len(results),
               "spent_cny_estimated": round(spent, 4), "price_known": price_known,
               "sample_per_class": per_class, "reps": args.reps, "modes": {}}

    for mode in ("function_call", "json_schema"):
        rows = [r for r in results if r["mode"] == mode]
        ok_rows = [r for r in rows if not r.get("error")]
        n = len(ok_rows) or 1
        # 第一次出现的每次调用都算独立样本；一致性按 (id) 聚合 3 次
        by_id = {}
        for r in ok_rows:
            by_id.setdefault(r["id"], []).append(r)
        intent_consistent = sum(1 for rs in by_id.values()
                                if len({(x["parsed"] or {}).get("intent") for x in rs}) == 1)
        full_consistent = sum(1 for rs in by_id.values()
                              if len({json.dumps(x["parsed"], sort_keys=True, ensure_ascii=False)
                                      for x in rs}) == 1)
        gold = [r["expected_intent"] for r in ok_rows if r["parsed"] and r["enum_ok"]]
        pred = [(r["parsed"] or {}).get("intent") for r in ok_rows if r["parsed"] and r["enum_ok"]]
        per_class, macro = prf(gold, pred, ACTIONS)
        confusion = {}
        for g, p in zip(gold, pred):
            confusion.setdefault(g, {}).setdefault(str(p), 0)
            confusion[g][str(p)] += 1
        latencies = [r["latency_ms"] for r in ok_rows]
        summary["modes"][mode] = {
            "calls": len(rows),
            "api_errors": len(rows) - len(ok_rows),
            "first_parse_rate": round(sum(1 for r in ok_rows if r["first_parse_ok"]) / n, 4),
            "first_schema_valid_rate": round(sum(1 for r in ok_rows if r["schema_ok"]) / n, 4),
            "enum_legal_rate": round(sum(1 for r in ok_rows if r["enum_ok"]) / n, 4),
            "fields_complete_rate": round(sum(1 for r in ok_rows if r["fields_ok"]) / n, 4),
            "extra_text_rate": round(sum(1 for r in ok_rows if r["extra_text_rate"]) / n, 4),
            "intent_consistency_3reps": round(intent_consistent / max(1, len(by_id)), 4),
            "full_consistency_3reps": round(full_consistent / max(1, len(by_id)), 4),
            "macro_f1": macro,
            "per_class": per_class,
            "confusion_matrix": confusion,
            "latency_p50_ms": pct(latencies, 50),
            "latency_p95_ms": pct(latencies, 95),
        }

    out = WORK / f"intent-eval-summary-{args.model}-{args.split}.json"
    out.write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding="utf-8")
    print(json.dumps(summary, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()