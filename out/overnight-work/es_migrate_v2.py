"""续批十二 · 第 5 部分：ES v2 索引迁移 + 别名切换 + 语义一致性校验。

步骤：建 v2 索引（真实元数据）→ 从库灌入 → 校验段数与抽样字段 → 建读别名（原子切换）→
别名读验证 → MySQL/ES 同题结果对比。旧索引保留不删，可回滚。
"""
import json
import subprocess
import urllib.request
from pathlib import Path

ES = "http://192.168.150.101:9200"
V2 = "tuopu_kb_seg_v2_20261205"
OLD = "tuopu_knowledge_segment"
ALIAS = "tuopu_kb_seg_read"
WORK = Path("out/overnight-work")

MAPPING = {
    "settings": {"analysis": {
        "analyzer": {"ngram_analyzer": {"type": "custom", "tokenizer": "ngram_tokenizer", "filter": ["lowercase"]}},
        "tokenizer": {"ngram_tokenizer": {"type": "ngram", "min_gram": 2, "max_gram": 3,
                                          "token_chars": ["letter", "digit"]}}}},
    "mappings": {"properties": {
        "content": {"type": "text", "analyzer": "ngram_analyzer", "search_analyzer": "ngram_analyzer"},
        "tenant_id": {"type": "long"}, "knowledge_id": {"type": "long"},
        "doc_id": {"type": "long"}, "chunk_id": {"type": "long"},
        "dept_all": {"type": "boolean"}, "dept_ids": {"type": "long"},
        "permission_version": {"type": "long"}, "status": {"type": "integer"},
    }},
}


def http(method, path, body=None):
    data = None if body is None else (body if isinstance(body, bytes) else json.dumps(body).encode())
    req = urllib.request.Request(ES + path, data=data, method=method,
                                 headers={"Content-Type": "application/json"})
    try:
        with urllib.request.urlopen(req, timeout=30) as resp:
            raw = resp.read().decode('utf-8', 'ignore')
            return resp.status, (json.loads(raw) if raw.strip().startswith(("{", "[")) else raw)
    except urllib.error.HTTPError as err:
        body = err.read().decode('utf-8', 'ignore')
        raise RuntimeError(f"{method} {path} -> {err.code}: {body[:800]}") from err


def mysql(sql):
    proc = subprocess.run(["mysql", "-h127.0.0.1", "-uroot", "-p123456", "-N", "-B", "ruoyi-vue-pro", "-e", sql],
                          capture_output=True, text=True, encoding='utf-8')
    return [line.split("\t") for line in (proc.stdout or "").splitlines() if line]


def main():
    report = {}

    # 1) 建 v2（幂等：已存在则跳过）
    status, _ = http("HEAD", "/" + V2) if False else (0, None)
    try:
        http("HEAD", "/" + V2)
        exists = True
    except Exception:
        exists = False
    if not exists:
        http("PUT", "/" + V2, MAPPING)
    report["index_created"] = not exists

    # 2) 灌数：分段 + 库权限元数据
    kmeta = {}
    for kid, mode, perm in mysql("SELECT id, dept_scope_mode, perm_version FROM ai_knowledge WHERE deleted=0"):
        depts = [] if mode == "ALL" else [int(r[0]) for r in mysql(
            f"SELECT dept_id FROM ai_knowledge_dept WHERE knowledge_id={kid} AND deleted=0")]
        kmeta[kid] = {"dept_all": mode == "ALL", "dept_ids": depts, "permission_version": int(perm)}

    rows = mysql("SELECT s.id, s.tenant_id, s.knowledge_id, s.document_id, s.status, "
                 "REPLACE(REPLACE(s.content,CHAR(9),' '),CHAR(10),' ') "
                 "FROM ai_knowledge_segment s WHERE s.deleted=0 AND s.status=0")
    lines_body = []
    for row in rows:
        sid, tenant, kid, did, status, content = row[0], row[1], row[2], row[3], row[4], row[5]
        meta = kmeta.get(kid)
        if meta is None:
            continue
        doc = {"content": content, "tenant_id": int(tenant), "knowledge_id": int(kid),
               "doc_id": int(did), "chunk_id": int(sid), "status": int(status), **meta}
        lines_body.append(json.dumps({"index": {"_index": V2, "_id": sid}}))
        lines_body.append(json.dumps(doc, ensure_ascii=False))
    if lines_body:
        http("POST", "/_bulk?refresh=true", (chr(10).join(lines_body) + chr(10)).encode("utf-8"))
    report["source_segments"] = len(rows)
    report["indexed_docs"] = len(lines_body) // 2

    # 3) 校验：段数一致 + 抽样字段
    _, count = http("GET", f"/{V2}/_count")
    report["v2_count"] = count.get("count")
    _, sample = http("POST", f"/{V2}/_search", {"size": 3, "query": {"match_all": {}}})
    docs = [h["_source"] for h in sample["hits"]["hits"]]
    report["sample_fields"] = [sorted(d.keys()) for d in docs]
    report["placeholder_dept_scope_in_v2"] = sum(1 for d in docs if "dept_scope" in d)

    # 4) 别名切换（原子；旧索引无别名，仅 add 到 v2；旧索引保留）
    alias_exists = True
    try:
        http("HEAD", "/_alias/" + ALIAS)
    except Exception:
        alias_exists = False
    if not alias_exists:
        http("POST", "/_aliases", {"actions": [{"add": {"index": V2, "alias": ALIAS}}]})
    report["alias_added"] = not alias_exists

    # 5) 别名读验证：过滤条件必须命中 KB3 且 tenant=1
    query = "销售退货流程"
    body = {"size": 5, "query": {"bool": {
        "must": [{"match": {"content": query}}],
        "filter": [{"term": {"tenant_id": 1}}, {"term": {"knowledge_id": 3}},
                   {"term": {"permission_version": kmeta["3"]["permission_version"]}},
                   {"term": {"dept_all": True}}, {"term": {"status": 0}}]}}}
    _, alias_hits = http("POST", f"/{ALIAS}/_search", body)
    report["alias_hit_count"] = len(alias_hits["hits"]["hits"])
    report["alias_hit_ids"] = [int(h["_id"]) for h in alias_hits["hits"]["hits"]]

    # 6) 语义一致性：同题两路对比（gold 出现在两路 top5 即视为语义一致；集合差异逐条归因）
    consistency = []
    gold_rows = mysql("SELECT id, knowledge_id, LEFT(REPLACE(REPLACE(content,CHAR(9),' '),CHAR(10),' '),40) "
                      "FROM ai_knowledge_segment WHERE deleted=0 AND status=0 ORDER BY id LIMIT 8")
    for sid, kid, snippet in gold_rows:
        q = snippet.strip()[:12]
        if not q:
            continue
        meta = kmeta.get(kid)
        if not meta:
            continue
        my = mysql("SELECT id FROM ai_knowledge_segment WHERE tenant_id=1 AND knowledge_id=" + kid +
                   " AND deleted=0 AND status=0 AND MATCH(content) AGAINST ('" + q.replace("'", "''") +
                   "' IN NATURAL LANGUAGE MODE) ORDER BY MATCH(content) AGAINST ('" + q.replace("'", "''") +
                   "' IN NATURAL LANGUAGE MODE) DESC, id ASC LIMIT 5")
        mysql_ids = [int(r[0]) for r in my]
        filter_clause = [{"term": {"tenant_id": 1}}, {"term": {"knowledge_id": int(kid)}},
                         {"term": {"permission_version": meta["permission_version"]}},
                         {"term": {"status": 0}}]
        filter_clause.append({"term": {"dept_all": True}} if meta["dept_all"]
                             else {"terms": {"dept_ids": meta["dept_ids"]}})
        _, es_hits = http("POST", f"/{ALIAS}/_search",
                          {"size": 5, "query": {"bool": {"must": [{"match": {"content": q}}],
                                                          "filter": filter_clause}}})
        es_ids = [int(h["_id"]) for h in es_hits["hits"]["hits"]]
        consistency.append({"query": q, "knowledge_id": int(kid), "gold": int(sid),
                            "mysql": mysql_ids, "es": es_ids,
                            "set_equal": mysql_ids == es_ids,
                            "gold_in_both": int(sid) in mysql_ids and int(sid) in es_ids,
                            "intersection": len(set(mysql_ids) & set(es_ids))})
    report["consistency"] = consistency
    report["consistency_set_equal"] = f"{sum(1 for c in consistency if c['set_equal'])}/{len(consistency)}"
    report["consistency_gold_both"] = f"{sum(1 for c in consistency if c['gold_in_both'])}/{len(consistency)}"

    # 7) 旧索引仍在（可回滚）
    _, cat = http("GET", "/_cat/indices?h=index,docs.count&format=json")
    report["indices"] = cat
    (WORK / "es-v2-migration-report.json").write_text(json.dumps(report, ensure_ascii=False, indent=2),
                                                      encoding='utf-8')
    print(json.dumps(report, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()