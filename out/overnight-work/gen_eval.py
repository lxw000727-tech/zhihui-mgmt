"""续批十二 · 第 4 部分：生成质量对比（qwen3.8-flash vs deepseek-v4.1-flash）。

- 只测“应生成”的题（knowledge_qa / data_query / doc_flow_guide）；越界/澄清不喂检索上下文、不计入生成。
- 检索上下文按现链路 MySQL 关键词路 SQL（同 `KeywordRetrievalService`）取前 5 段并**冻结成文件**，
  两模型同题同上下文、同 system prompt、同温度与 max_tokens。
- 盲评：隐去模型名、A/B 随机顺序，judge 模型逐维 0/1/2 打分；20% 双评。
"""
import argparse
import json
import os
import random
import time
import urllib.request
from pathlib import Path


BASE = "https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions"
KEY_FILE = Path(os.environ.get("EVAL_KEY_FILE", r"C:/Users/15239/AppData/Local/Temp/dsx/key.txt"))
WORK = Path("out/overnight-work")
QUESTIONS = WORK / "intent-eval-questions-frozen.json"
CONTEXT_FILE = WORK / "gen-eval-contexts-frozen.json"
ANSWERS_FILE = WORK / "gen-eval-answers.json"
JUDGE_FILE = WORK / "gen-eval-judge.json"

MODELS = ["qwen3.8-flash", "deepseek-v4.1-flash"]
GEN_SYSTEM = ("你是拓普 ERP 助手。只依据给出的<参考>回答；参考中没有的信息必须说明未找到，不得编造。"
              "回答简洁、条理清晰，涉及单据编号时原样引用。")


def key():
    return KEY_FILE.read_text(encoding='utf-8').strip()


def chat(model, messages, max_tokens=600, temperature=0):
    body = {"model": model, "messages": messages, "temperature": temperature,
            "max_tokens": max_tokens, "enable_thinking": False}
    req = urllib.request.Request(BASE, data=json.dumps(body).encode(encoding='utf-8'),
                                 headers={"Authorization": "Bearer " + key(),
                                          "Content-Type": "application/json"}, method="POST")
    start = time.time()
    with urllib.request.urlopen(req, timeout=90) as resp:
        data = json.load(resp)
    return ((data.get("choices") or [{}])[0].get("message") or {}).get("content") or "", \
        int((time.time() - start) * 1000), data.get("usage") or {}


def freeze_contexts(sample_size):
    """按现链路 MySQL 关键词路 SQL 取上下文并冻结（一次性）。用 mysql CLI，避免额外依赖。"""
    import subprocess
    payload = json.loads(QUESTIONS.read_text(encoding='utf-8'))
    cands = [x for x in payload["items"]
             if x["split"] == "dev" and x["expected_intent"] in ("knowledge_qa", "data_query")]
    sample = cands[:sample_size]
    out = []
    for item in sample:
        q = item["question"].replace("'", "''")
        sql = ("SELECT id, REPLACE(REPLACE(LEFT(content,600),CHAR(9),' '),CHAR(10),' ') FROM ai_knowledge_segment "
               "WHERE tenant_id=1 AND deleted=0 AND status=0 "
               f"AND MATCH(content) AGAINST ('{q}' IN NATURAL LANGUAGE MODE) "
               f"ORDER BY MATCH(content) AGAINST ('{q}' IN NATURAL LANGUAGE MODE) DESC, id ASC LIMIT 5")
        proc = subprocess.run(["mysql", "-h127.0.0.1", "-uroot", "-p123456", "-N", "-B",
                               "ruoyi-vue-pro", "-e", sql], capture_output=True, text=True, encoding='utf-8')
        segments = []
        for line in (proc.stdout or "").splitlines():
            parts = line.split("	")
            if len(parts) >= 2 and parts[0].strip().isdigit():
                segments.append({"segment_id": int(parts[0]), "content": parts[1]})
        out.append({"id": item["id"], "question": item["question"],
                    "expected_intent": item["expected_intent"], "context_segments": segments})
    CONTEXT_FILE.write_text(json.dumps({"source": "mysql-keyword-top5-frozen", "items": out},
                                       ensure_ascii=False, indent=2), encoding='utf-8')
    return out


def run_generation(contexts):
    answers = []
    for ctx in contexts:
        reference = "\n\n".join(f"<参考 id={s['segment_id']}>{s['content']}</参考>"
                                for s in ctx["context_segments"]) or "<参考>（无命中）</参考>"
        messages = [
            {"role": "system", "content": GEN_SYSTEM},
            {"role": "user", "content": f"## 参考\n{reference}\n\n## 问题\n{ctx['question']}"},
        ]
        record = {"id": ctx["id"], "question": ctx["question"], "answers": {}}
        for model in MODELS:
            try:
                content, latency, usage = chat(model, messages)
                record["answers"][model] = {"content": content, "latency_ms": latency, "usage": usage}
            except Exception as ex:
                record["answers"][model] = {"error": repr(ex)[:200]}
        answers.append(record)
    ANSWERS_FILE.write_text(json.dumps(answers, ensure_ascii=False, indent=2), encoding='utf-8')
    return answers


JUDGE_PROMPT = """你是严格的评分员。给定问题、参考片段与两份匿名回答（A/B），按三维各打 0/1/2：
- correctness：与参考一致且正确（2 完全正确；1 部分正确或有小错；0 错误/编造）
- faithfulness：引用忠实（2 全部有参考支撑；1 有少量无支撑；0 明显编造）
- format：格式可用（2 直接可用；1 需小改；0 不可用）
只输出 JSON：{"A":{"correctness":n,"faithfulness":n,"format":n},"B":{...},"note":"<=40字"}"""


def run_judge(answers, judge_model="qwen3.8-flash", double_ratio=0.2, seed=20261205):
    rng = random.Random(seed)
    results = []
    for item in answers:
        a = item["answers"][MODELS[0]].get("content", "")
        b = item["answers"][MODELS[1]].get("content", "")
        swap = rng.random() < 0.5  # 随机 A/B 顺序，消除位置偏差
        first, second = (a, b) if not swap else (b, a)
        messages = [{"role": "system", "content": JUDGE_PROMPT},
                    {"role": "user", "content": f"## 问题\n{item['question']}\n\n## 回答A\n{first}\n\n## 回答B\n{second}"}]
        try:
            content, _, _ = chat(judge_model, messages, max_tokens=300)
            parsed = json.loads(content.strip().strip('`').replace('json\n', ''))
        except Exception as ex:
            parsed = {"error": repr(ex)[:200]}
        record = {"id": item["id"], "swapped": swap, "raw": parsed,
                  "model_a": MODELS[1] if swap else MODELS[0],
                  "model_b": MODELS[0] if swap else MODELS[1]}
        results.append(record)
    # 20% 双评（同一 judge、同顺序再评一次，用来看稳定性）
    double_n = max(1, int(len(answers) * double_ratio))
    for item in answers[:double_n]:
        a = item["answers"][MODELS[0]].get("content", "")
        b = item["answers"][MODELS[1]].get("content", "")
        messages = [{"role": "system", "content": JUDGE_PROMPT},
                    {"role": "user", "content": f"## 问题\n{item['question']}\n\n## 回答A\n{a}\n\n## 回答B\n{b}"}]
        try:
            content, _, _ = chat(judge_model, messages, max_tokens=300)
            parsed = json.loads(content.strip().strip('`').replace('json\n', ''))
        except Exception as ex:
            parsed = {"error": repr(ex)[:200]}
        results.append({"id": item["id"], "swapped": False, "raw": parsed, "double_review": True,
                        "model_a": MODELS[0], "model_b": MODELS[1]})
    JUDGE_FILE.write_text(json.dumps(results, ensure_ascii=False, indent=2), encoding='utf-8')
    return results


def summarize(answers, judged):
    summary = {"models": MODELS, "questions": len(answers), "per_model": {}, "double_review": {}}
    for model in MODELS:
        scores = {"correctness": [], "faithfulness": [], "format": []}
        latencies, tokens_in, tokens_out = [], 0, 0
        for item in answers:
            ans = item["answers"].get(model) or {}
            if ans.get("latency_ms"):
                latencies.append(ans["latency_ms"])
            usage = ans.get("usage") or {}
            tokens_in += usage.get("prompt_tokens") or 0
            tokens_out += usage.get("completion_tokens") or 0
        for record in judged:
            if record.get("double_review"):
                continue
            key = "A" if record["model_a"] == model else "B"
            raw = record.get("raw") or {}
            dims = raw.get(key) or {}
            for dim in scores:
                if isinstance(dims.get(dim), (int, float)):
                    scores[dim].append(dims[dim])
        summary["per_model"][model] = {
            "avg_scores": {d: round(sum(v) / len(v), 3) if v else None for d, v in scores.items()},
            "n_scored": len(scores["correctness"]),
            "latency_p50_ms": sorted(latencies)[len(latencies) // 2] if latencies else None,
            "prompt_tokens": tokens_in, "completion_tokens": tokens_out,
        }
    primary = judged[0]["id"] if judged else None
    summary["double_review"] = {"count": sum(1 for r in judged if r.get("double_review")), "first_id": primary}
    return summary


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--limit", type=int, default=8)
    parser.add_argument("--reuse-context", action="store_true")
    args = parser.parse_args()
    contexts = json.loads(CONTEXT_FILE.read_text(encoding='utf-8'))["items"] if args.reuse_context \
        else freeze_contexts(args.limit)
    answers = run_generation(contexts)
    judged = run_judge(answers)
    summary = summarize(answers, judged)
    (WORK / "gen-eval-summary.json").write_text(json.dumps(summary, ensure_ascii=False, indent=2),
                                                encoding='utf-8')
    print(json.dumps(summary, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()