"""续批十三 · 第 1 部分：生成质量全量对比（qwen3.8-flash vs deepseek-v4.1-flash）。

只测“应生成”的题（knowledge_qa / data_query / doc_flow_guide）；越界与澄清不计入生成。
上下文按现链路 MySQL 关键词路 SQL 取前 5 段并冻结；两模型同题同上下文、同 system prompt、同温度。
盲评：隐去模型名、A/B 随机顺序，judge 逐维 0/1/2；20% 双评。每题重复 3 次取延迟 p50/p95。
"""
import argparse
import json
import os
import random
import subprocess
import time
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

BASE = "https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions"
KEY_FILE = Path(os.environ.get("EVAL_KEY_FILE", r"C:/Users/15239/AppData/Local/Temp/dsx/key.txt"))
WORK = Path("out/overnight-work")
QUESTIONS = WORK / "intent-eval-questions-frozen.json"

MODELS = ["qwen3.8-flash", "deepseek-v4.1-flash"]
GEN_SYSTEM = ("你是拓普 ERP 助手。只依据给出的<参考>回答；参考中没有的信息必须说明未找到，不得编造。"
              "回答简洁、条理清晰，涉及单据编号时原样引用。")
GENERATING_INTENTS = ("knowledge_qa", "data_query", "doc_flow_guide")

JUDGE_PROMPT = """你是严格的评分员。给定问题、参考片段与两份匿名回答（A/B），按三维各打 0/1/2：
- correctness：与参考一致且正确（2 完全正确；1 部分正确或有小错；0 错误/编造）
- faithfulness：引用忠实（2 全部有参考支撑；1 有少量无支撑；0 明显编造）
- format：格式可用（2 直接可用；1 需小改；0 不可用）
只输出 JSON：{"A":{"correctness":n,"faithfulness":n,"format":n},"B":{...},"note":"<=40字"}"""


def key():
    return KEY_FILE.read_text(encoding="utf-8").strip()


def chat(model, messages, max_tokens=600, temperature=0):
    body = {"model": model, "messages": messages, "temperature": temperature,
            "max_tokens": max_tokens, "enable_thinking": False}
    req = urllib.request.Request(BASE, data=json.dumps(body).encode(encoding="utf-8"),
                                 headers={"Authorization": "Bearer " + key(),
                                          "Content-Type": "application/json"}, method="POST")
    start = time.time()
    with urllib.request.urlopen(req, timeout=90) as resp:
        data = json.load(resp)
    message = ((data.get("choices") or [{}])[0].get("message") or {})
    return message.get("content") or "", int((time.time() - start) * 1000), data.get("usage") or {}


def mysql(sql):
    proc = subprocess.run(["mysql", "-h127.0.0.1", "-uroot", "-p123456", "-N", "-B", "ruoyi-vue-pro", "-e", sql],
                          capture_output=True, text=True, encoding="utf-8")
    return [line.split("\t") for line in (proc.stdout or "").splitlines() if line]


def freeze_contexts(limit, split):
    payload = json.loads(QUESTIONS.read_text(encoding="utf-8"))
    cands = [x for x in payload["items"]
             if x["split"] == split and x["expected_intent"] in GENERATING_INTENTS]
    sample = cands[:limit] if limit and limit > 0 else cands
    out = []
    for item in sample:
        q = item["question"].replace("'", "''")
        sql = ("SELECT id, REPLACE(REPLACE(LEFT(content,600),CHAR(9),' '),CHAR(10),' ') FROM ai_knowledge_segment "
               "WHERE tenant_id=1 AND deleted=0 AND status=0 "
               f"AND MATCH(content) AGAINST ('{q}' IN NATURAL LANGUAGE MODE) "
               f"ORDER BY MATCH(content) AGAINST ('{q}' IN NATURAL LANGUAGE MODE) DESC, id ASC LIMIT 5")
        segments = []
        for line in mysql(sql):
            if len(line) >= 2 and line[0].strip().isdigit():
                segments.append({"segment_id": int(line[0]), "content": line[1]})
        out.append({"id": item["id"], "question": item["question"],
                    "expected_intent": item["expected_intent"], "context_segments": segments})
    return out


def run_generation(contexts, repeats, workers):
    def one(job):
        model, ctx = job
        reference = "\n\n".join(f"<参考 id={s['segment_id']}>{s['content']}</参考>"
                                for s in ctx["context_segments"]) or "<参考>（无命中）</参考>"
        messages = [{"role": "system", "content": GEN_SYSTEM},
                    {"role": "user", "content": f"## 参考\n{reference}\n\n## 问题\n{ctx['question']}"}]
        runs = []
        for _ in range(repeats):
            try:
                content, latency, usage = chat(model, messages)
                runs.append({"content": content, "latency_ms": latency, "usage": usage})
            except Exception as ex:
                runs.append({"error": repr(ex)[:200]})
        return model, ctx, runs

    jobs = [(m, c) for c in contexts for m in MODELS]
    with ThreadPoolExecutor(max_workers=workers) as pool:
        results = list(pool.map(one, jobs))

    by_id = {}
    for model, ctx, runs in results:
        rec = by_id.setdefault(ctx["id"], {"id": ctx["id"], "question": ctx["question"],
                                           "expected_intent": ctx["expected_intent"], "runs": {}})
        rec["runs"][model] = runs
    return list(by_id.values())


def run_judge(answers, double_ratio=0.2, seed=20261205, workers=6):
    rng = random.Random(seed)
    first_run = {item["id"]: {m: (item["runs"].get(m) or [{}])[0].get("content", "") for m in MODELS}
                 for item in answers}
    jobs = []
    for item in answers:
        a, b = first_run[item["id"]][MODELS[0]], first_run[item["id"]][MODELS[1]]
        swap = rng.random() < 0.5
        jobs.append((item, swap, a, b, False))
    double_n = max(1, int(len(answers) * double_ratio))
    for item in answers[:double_n]:
        jobs.append((item, False, first_run[item["id"]][MODELS[0]],
                     first_run[item["id"]][MODELS[1]], True))

    def one(job):
        item, swap, first, second, double_review = job
        if swap:
            first, second = second, first
        messages = [{"role": "system", "content": JUDGE_PROMPT},
                    {"role": "user",
                     "content": f"## 问题\n{item['question']}\n\n## 回答A\n{first}\n\n## 回答B\n{second}"}]
        try:
            content, _, usage = chat("qwen3.8-flash", messages, max_tokens=300)
            parsed = json.loads(content.strip().strip("`").replace("json\n", ""))
        except Exception as ex:
            parsed, usage = {"error": repr(ex)[:200]}, {}
        return {"id": item["id"], "swapped": swap, "raw": parsed, "usage": usage,
                "double_review": double_review,
                "model_a": MODELS[1] if swap else MODELS[0],
                "model_b": MODELS[0] if swap else MODELS[1]}

    with ThreadPoolExecutor(max_workers=workers) as pool:
        return list(pool.map(one, jobs))


def summarize(answers, judged):
    prices = json.loads((WORK / "price-snapshot.json").read_text(encoding="utf-8"))
    summary = {"models": MODELS, "questions": len(answers), "per_model": {}, "cost": {}}
    total = 0.0
    for model in MODELS:
        scores = {"correctness": [], "faithfulness": [], "format": []}
        latencies, tin, tout = [], 0, 0
        for item in answers:
            for run in (item["runs"].get(model) or []):
                if run.get("latency_ms"):
                    latencies.append(run["latency_ms"])
                usage = run.get("usage") or {}
                tin += usage.get("prompt_tokens") or 0
                tout += usage.get("completion_tokens") or 0
        for record in judged:
            if record.get("double_review"):
                continue
            slot = "A" if record["model_a"] == model else "B"
            dims = (record.get("raw") or {}).get(slot) or {}
            for dim in scores:
                if isinstance(dims.get(dim), (int, float)):
                    scores[dim].append(dims[dim])
        p = prices.get(model) or {}
        cost = (tin / 1_000_000.0) * (p.get("input_cny_per_million") or 0) + \
               (tout / 1_000_000.0) * (p.get("output_cny_per_million") or 0)
        total += cost
        ordered = sorted(latencies)
        summary["per_model"][model] = {
            "avg_scores": {d: round(sum(v) / len(v), 3) if v else None for d, v in scores.items()},
            "n_scored": len(scores["correctness"]),
            "latency_p50_ms": ordered[len(ordered) // 2] if ordered else None,
            "latency_p95_ms": ordered[min(len(ordered) - 1, int(len(ordered) * 0.95))] if ordered else None,
            "runs": len(latencies),
            "prompt_tokens": tin, "completion_tokens": tout,
            "cost_cny": round(cost, 4),
        }
    summary["cost"] = {"generation_total_cny": round(total, 4), "price_snapshot": "price-snapshot.json"}
    summary["double_review"] = {"count": sum(1 for r in judged if r.get("double_review"))}
    return summary


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--limit", type=int, default=0)
    parser.add_argument("--split", default="test", choices=["dev", "test"])
    parser.add_argument("--repeats", type=int, default=3)
    parser.add_argument("--workers", type=int, default=6)
    parser.add_argument("--reuse-context", action="store_true")
    args = parser.parse_args()

    ctx_file = WORK / f"gen-eval-contexts-{args.split}.json"
    if args.reuse_context and ctx_file.exists():
        contexts = json.loads(ctx_file.read_text(encoding="utf-8"))["items"]
    else:
        contexts = freeze_contexts(args.limit, args.split)
        ctx_file.write_text(json.dumps({"source": "mysql-keyword-top5-frozen", "items": contexts},
                                       ensure_ascii=False, indent=2), encoding="utf-8")
    answers = run_generation(contexts, args.repeats, args.workers)
    (WORK / f"gen-eval-answers-{args.split}.json").write_text(
        json.dumps(answers, ensure_ascii=False, indent=2), encoding="utf-8")
    judged = run_judge(answers, workers=args.workers)
    (WORK / f"gen-eval-judge-{args.split}.json").write_text(
        json.dumps(judged, ensure_ascii=False, indent=2), encoding="utf-8")
    summary = summarize(answers, judged)
    (WORK / f"gen-eval-summary-{args.split}.json").write_text(
        json.dumps(summary, ensure_ascii=False, indent=2), encoding="utf-8")
    print(json.dumps(summary, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()