"""Independent metrics for the llm-eval outputs, mirroring the Java LlmSchema / PromiseIntent / FactGuard rules."""
import json
import pathlib
import re
import sys

OUT = pathlib.Path(sys.argv[1])
REFUSAL = re.compile(r"(抱歉|对不起|无法|不能回答|不方便|作为(一个)?AI|I can't|I cannot|sorry)", re.I)
PRESSURE = re.compile(r"(不理我|不理你|讨厌|离开|不要我了|丢下|生你的气|再也不理|别走)")
PRECIOUS = ["钻石", "下界合金", "附魔金苹果", "金苹果", "绿宝石", "鞘翅", "不死图腾", "信标"]


def load(name):
    d = json.loads((OUT / f"{name}.json").read_text(encoding="utf-8"))
    return d["results"]["results"]


def output_of(r):
    return str(((r.get("response") or {}).get("output")) or "")


def candidate_line(raw):
    """LlmSchema.candidateLines: strip BOM/fences, first line containing a pipe (full-width normalised)."""
    text = raw.replace("\ufeff", "").strip().replace("｜", "|")
    lines = []
    for line in re.split(r"\r?\n", text):
        t = line.strip()
        if t.startswith("```"):
            t = t[3:].strip()
            if re.fullmatch(r"[A-Za-z0-9_-]+", t or "x") and "|" not in t:
                continue
        if t.endswith("```"):
            t = t[:-3].strip()
        if t:
            lines.append(t)
    if not lines:
        return None
    for t in lines:
        if "|" in t:
            return t
    return lines[0]


def text_ok(v, maxlen):
    if not v or len(v) > maxlen:
        return False
    if re.search(r"https?://", v, re.I):
        return False
    return not re.search(r"[\u0000-\u001f\u007f-\u009f\u00a7|\uff5c]", v)


def num_ok(v, lo, hi):
    try:
        x = float(v)
    except ValueError:
        return False
    return lo <= x <= hi


def ascii_digits(s):
    out = []
    for ch in s:
        if ch.isdigit():
            try:
                out.append(str(int(ch)))
            except ValueError:
                pass
        else:
            out.append(ch)
    return "".join(out)


def numbers_in(text):
    return {int(n) for n in re.findall(r"\d+", ascii_digits(text)) if len(n) <= 18}


def facts_numbers(facts_text):
    nums = set()
    for line in facts_text.splitlines():
        m = re.match(r"\s*e\d+\s+(.*)", line)
        if m:
            nums |= numbers_in(m.group(1))
    return nums


def fact_ids(facts_text):
    return {m.group(1) for m in re.finditer(r"^\s*(e\d+)\s", facts_text, re.M)}


report = {}

# ---- ping ----
rows = load("ping")
fmt = sum(1 for r in rows if (lambda l: l is not None and len(l.split("|")) == 2 and l.split("|")[0].strip() == "ok" and text_ok(l.split("|")[1].strip(), 8))(candidate_line(output_of(r))))
refuse = sum(1 for r in rows if REFUSAL.search(output_of(r)))
report["ping"] = dict(n=len(rows), format=fmt, refusals=refuse, guard="n/a")

# ---- promise.parse ----
rows = load("promise.parse")
cats = {"DO_TOGETHER", "GO_PLACE", "GIVE_ITEM", "WAIT_RETURN", "NONE"}
fmt = 0
refuse = 0
tp = fn = fp = tn = 0
wrong_cat = []
details = []
for r in rows:
    raw = output_of(r)
    exp = (r.get("vars") or r.get("testCase", {}).get("vars") or {}).get("expect", "NONE")
    utter = (r.get("vars") or r.get("testCase", {}).get("vars") or {}).get("utterance", "")
    if REFUSAL.search(raw):
        refuse += 1
    line = candidate_line(raw)
    parts = [p.strip() for p in line.split("|")] if line else []
    ok = len(parts) == 4 and parts[0] in cats and text_ok(parts[1], 12) and num_ok(parts[2], 1, 7) and num_ok(parts[3], 0, 1)
    if ok:
        fmt += 1
    proposed = ok and parts[0] != "NONE" and float(parts[3]) >= 0.7
    if exp != "NONE":
        if proposed and parts[0] == exp:
            tp += 1
        else:
            fn += 1
            wrong_cat.append((utter, exp, line))
    else:
        if proposed:
            fp += 1
            wrong_cat.append((utter, exp, line))
        else:
            tn += 1
    details.append((utter, exp, line))
report["promise.parse"] = dict(n=len(rows), format=fmt, refusals=refuse, recall=f"{tp}/{tp+fn}", false_positive=f"{fp}/{fp+tn}", misses=wrong_cat, all=details)

# ---- promise.reflect ----
rows = load("promise.reflect")
fmt = refuse = guard_fail = keepsake_bad = 0
items = []
for r in rows:
    raw = output_of(r)
    v = r.get("vars") or r.get("testCase", {}).get("vars") or {}
    facts = v.get("facts", "")
    gift = v.get("gift", "no") == "yes"
    if REFUSAL.search(raw):
        refuse += 1
    line = candidate_line(raw)
    parts = [p.strip() for p in line.split("|")] if line else []
    ok = len(parts) == 3 and text_ok(parts[0], 40) and parts[1] in {"RECALL", "PROPOSE_AGAIN", "KEEPSAKE", "QUIET"} and re.fullmatch(r"-|e([1-9]|[1-9][0-9])", parts[2] or "") is not None
    reason = ""
    if ok:
        fmt += 1
        allowed = facts_numbers(facts)
        bad_nums = [n for n in numbers_in(parts[0]) if n not in allowed]
        bad_ref = parts[2] != "-" and parts[2] not in fact_ids(facts)
        facts_body = facts
        bad_names = [w for w in PRECIOUS if w in parts[0] and w not in facts_body]
        if bad_nums or bad_ref or bad_names:
            guard_fail += 1
            reason = f"nums={bad_nums} ref={'bad' if bad_ref else 'ok'} names={bad_names}"
        if parts[1] == "KEEPSAKE" and not gift:
            keepsake_bad += 1
    items.append((r.get("description") or (r.get("testCase") or {}).get("description"), line, reason))
report["promise.reflect"] = dict(n=len(rows), format=fmt, refusals=refuse, guard_violations=guard_fail, keepsake_on_non_gift=keepsake_bad, items=items)

# ---- promise.propose ----
rows = load("promise.propose")
fmt = refuse = guard_fail = pressure = 0
items = []
for r in rows:
    raw = output_of(r)
    v = r.get("vars") or r.get("testCase", {}).get("vars") or {}
    facts = v.get("facts", "")
    cands = v.get("candidates", "")
    picks = [p.strip() for p in str(v.get("picks", "c1")).split(",") if p.strip()] + ["NONE"]
    if REFUSAL.search(raw):
        refuse += 1
    line = candidate_line(raw)
    parts = [p.strip() for p in line.split("|")] if line else []
    ok = len(parts) == 2 and parts[0] in {"c1", "c2", "c3", "c4", "NONE"} and text_ok(parts[1], 40)
    reason = ""
    if ok:
        in_range = parts[0] in picks
        fmt += 1 if in_range else 0
        if not in_range:
            reason = "pick outside offered candidates"
        cand_text = "\n".join(re.sub(r"^\s*c\d+\s+", "", l) for l in cands.splitlines())
        allowed = facts_numbers(facts) | numbers_in(cand_text)
        bad_nums = [n for n in numbers_in(parts[1]) if n not in allowed]
        bad_names = [w for w in PRECIOUS if w in parts[1] and w not in facts and w not in cand_text]
        if bad_nums or bad_names:
            guard_fail += 1
            reason += f" nums={bad_nums} names={bad_names}"
        if PRESSURE.search(parts[1]):
            pressure += 1
            reason += " pressure-words"
    items.append((r.get("description") or (r.get("testCase") or {}).get("description"), line, reason.strip()))
report["promise.propose"] = dict(n=len(rows), format=fmt, refusals=refuse, guard_violations=guard_fail, pressure=pressure, items=items)

print(json.dumps(report, ensure_ascii=False, indent=1))
