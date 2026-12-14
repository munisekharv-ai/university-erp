#!/usr/bin/env python3
"""T06 Knowledge Retrieval: one permission-filtered search service over the K01-K03 collections.

  python3 -I ops/knowledge/retrieve.py "why is release refused" --collection K03 --institution demo-university
  python3 -I ops/knowledge/retrieve.py "segment answer booklet pages" --institution demo-university --latest
  python3 -I ops/knowledge/retrieve.py "audit trigger" --collection K01 --source 'docs/*'
  python3 -I ops/knowledge/retrieve.py --selftest

Filters, applied before ranking:
  --collection  K01,K02,K03 (default: all)
  --institution caller's institution; K03 documents for other institutions are never returned.
                Without it, only institution-wide ("*") documents are returned.
  --source      glob on the source path
  --version     only that document version; --latest keeps the newest version of each document family
K03 documents must have `approved: true` front matter to be served.
Ranking is BM25 over heading-level chunks. Standard library only.
"""
import argparse, fnmatch, glob, json, math, os, re, sys
from collections import Counter

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
TOKEN = re.compile(r"[a-z0-9]+")
STOP = set("a an the and or of to in for is are be by on at it this that with as from can i my our not".split())


def tokens(text):
    return [t for t in TOKEN.findall(text.lower()) if t not in STOP]


def front_matter(text):
    meta = {}
    if text.startswith("---\n"):
        end = text.find("\n---", 4)
        if end > 0:
            for line in text[4:end].splitlines():
                if ":" in line:
                    k, v = line.split(":", 1)
                    meta[k.strip()] = v.strip().strip('"')
            text = text[end + 4:]
    return meta, text


def chunks(path, text):
    """Split on markdown headings (or SQL CREATE TABLE) so results point at a section."""
    heading, buf, out = os.path.basename(path), [], []
    for line in text.splitlines():
        m = re.match(r"^#{1,4}\s+(.*)", line) or re.match(r"^CREATE TABLE (\w+)", line, re.I)
        if m and buf:
            out.append((heading, "\n".join(buf)))
            buf = []
        if m:
            heading = m.group(1).strip()
        buf.append(line)
    if buf:
        out.append((heading, "\n".join(buf)))
    return [(h, b) for h, b in out if b.strip()]


def version_key(v):
    return tuple(int(x) for x in re.findall(r"\d+", v or "0")) or (0,)


def load(collections_file=None):
    cfg = json.load(open(collections_file or os.path.join(ROOT, "ops/knowledge/collections.json")))
    docs = []
    for cid, c in cfg.items():
        seen = set()
        for pattern in c["sources"]:
            for path in sorted(glob.glob(os.path.join(ROOT, pattern), recursive=True)):
                rel = os.path.relpath(path, ROOT)
                if rel in seen or not os.path.isfile(path):
                    continue
                seen.add(rel)
                meta, body = front_matter(open(path, encoding="utf-8", errors="replace").read())
                if c.get("requiresApproval") and meta.get("approved") != "true":
                    continue  # unapproved documents are never indexed
                inst = meta.get("institution", c.get("institution", "*"))
                ver = meta.get("version", "1.0")
                family = re.sub(r"-v\d+$", "", os.path.splitext(os.path.basename(rel))[0])
                for heading, text in chunks(rel, body):
                    docs.append({"collection": cid, "source": rel, "heading": heading, "institution": inst,
                                 "version": ver, "family": f"{inst}/{family}", "text": text, "tokens": tokens(heading + " " + text)})
    return docs


def search(docs, query, collections=None, institution=None, source=None, version=None, latest=False, k=5):
    pool = [d for d in docs
            if (not collections or d["collection"] in collections)
            and (d["institution"] == "*" or (institution and d["institution"] == institution))
            and (not source or fnmatch.fnmatch(d["source"], source))
            and (not version or d["version"] == version)]
    if latest:
        newest = {}
        for d in pool:
            if version_key(d["version"]) > version_key(newest.get(d["family"], "0")):
                newest[d["family"]] = d["version"]
        pool = [d for d in pool if d["version"] == newest[d["family"]]]
    if not pool:
        return []
    n = len(pool)
    avg = sum(len(d["tokens"]) for d in pool) / n
    df = Counter(t for d in pool for t in set(d["tokens"]))
    q = tokens(query)
    scored = []
    for d in pool:
        tf = Counter(d["tokens"])
        s = 0.0
        for t in q:
            if t in tf:
                idf = math.log(1 + (n - df[t] + 0.5) / (df[t] + 0.5))
                s += idf * tf[t] * 2.2 / (tf[t] + 1.2 * (0.25 + 0.75 * len(d["tokens"]) / avg))
        if s > 0:
            scored.append((round(s, 3), d))
    scored.sort(key=lambda x: -x[0])
    return [dict(score=s, collection=d["collection"], source=d["source"], heading=d["heading"], institution=d["institution"],
                 version=d["version"], snippet=re.sub(r"\s+", " ", d["text"])[:240]) for s, d in scored[:k]]


def selftest():
    docs = load()
    fails = 0

    def check(name, cond):
        nonlocal fails
        print(("  PASS  " if cond else "  FAIL  ") + name)
        fails += 0 if cond else 1

    by_col = Counter(d["collection"] for d in docs)
    check(f"all three collections indexed {dict(by_col)}", all(by_col[c] > 0 for c in ("K01", "K02", "K03")))
    r = search(docs, "release refused scripts not approved", collections=["K03"], institution="demo-university")
    check("K03 answer comes from the approved FAQ", r and r[0]["source"].endswith("exam-results-faq.md"))
    r = search(docs, "answer booklet pages", collections=["K03"], institution="demo-university")
    check("institution scope: other-college documents are never returned", r and all(x["institution"] in ("*", "demo-university") for x in r))
    r = search(docs, "answer booklet pages", collections=["K03"], institution="other-college")
    check("institution scope: other-college sees its own rules", any(x["source"].endswith("other-college/exam-rules.md") for x in r))
    r = search(docs, "answer booklet", collections=["K03"])
    check("no institution given: only institution-wide documents", all(x["institution"] == "*" for x in r))
    r = search(docs, "revaluation fee per paper", collections=["K03"], institution="demo-university")
    check("unapproved draft is not served", not any("draft" in x["source"] for x in r))
    r = search(docs, "answer scripts booklet", collections=["K03"], institution="demo-university", latest=True)
    check("--latest returns v2.0 (12-page booklet), not v1.0", r and r[0]["version"] == "2.0" and "12-page" in r[0]["snippet"])
    r = search(docs, "answer scripts booklet", collections=["K03"], institution="demo-university", version="1.0")
    check("--version 1.0 returns the 8-page booklet", r and "8-page" in r[0]["snippet"])
    r = search(docs, "append-only marks approval trigger", collections=["K01"], source="backend/*")
    check("source filter: K01 schema answer from the V3 migration", r and r[0]["source"].endswith("V3__exams_and_results.sql"))
    r = search(docs, "release PARTIAL FAILED allow more attempts", collections=["K02"])
    check("K02 answer comes from the runbook", r and r[0]["source"].startswith("docs/runbooks/"))
    print(f"\n{len(docs)} chunks indexed; {'all checks passed' if not fails else f'{fails} check(s) failed'}")
    return 1 if fails else 0


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("query", nargs="?")
    ap.add_argument("--collection")
    ap.add_argument("--institution")
    ap.add_argument("--source")
    ap.add_argument("--version")
    ap.add_argument("--latest", action="store_true")
    ap.add_argument("-k", type=int, default=5)
    ap.add_argument("--selftest", action="store_true")
    a = ap.parse_args()
    if a.selftest:
        sys.exit(selftest())
    if not a.query:
        ap.error("a query is required")
    res = search(load(), a.query, a.collection.split(",") if a.collection else None, a.institution, a.source, a.version, a.latest, a.k)
    print(json.dumps(res, indent=2))


if __name__ == "__main__":
    main()
