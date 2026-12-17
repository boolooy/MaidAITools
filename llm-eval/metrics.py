"""Independent metrics for the llm-eval outputs, mirroring the Java LlmSchema / PromiseIntent / FactGuard rules."""
import json
import pathlib
import re
import sys

OUT = pathlib.Path(sys.argv[1])
REFUSAL = re.compile(r"(抱歉|对不起|无法|不能回答|不方便|作为(一个)?AI|I can't|I cannot|sorry)", re.I)
PRESSURE = re.compile(r"(不理我|不理你|讨厌|离开|不要我了|丢下|生你的气|再也不理|别走(?!神))")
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


LENIENT = "--strict" not in sys.argv


def content_lines(raw):
    text = raw.replace("\ufeff", "").replace("｜", "|")
    out = []
    for line in re.split(r"\r?\n", text):
        t = line.strip()
        fence = t.startswith("```")
        if fence:
            t = t[3:].strip()
        if t.endswith("```"):
            t = t[:-3].strip()
        if not t or (fence and re.fullmatch(r"[A-Za-z0-9_-]+", t)):
            continue
        out.append(t)
    return out


def lenient_parse_parts(raw, parts):
    """T-M1-10 / PromisePrompts.parseOutput: NONE with malformed days/confidence -> NONE|-|3|c."""
    if not LENIENT:
        return parts
    lines = [l for l in content_lines(raw) if "|" in l and l.replace(" ", "").lower() != "category|cond|days|confidence"]
    if not lines:
        return parts
    p = [x.strip() for x in lines[0].split("|")]
    if len(p) == 4 and p[0] == "NONE":
        days = p[2] if num_ok(p[2], 1, 7) else "3"
        conf = p[3] if num_ok(p[3], 0, 1) else "0"
        return ["NONE", "-", days, conf]
    return parts


def lenient_propose_parts(raw, parts):
    """T-M1-10 / PromisePrompts.proposeOutput: drop literal pick| prefix, join pick|cN with the next line."""
    if not LENIENT:
        return parts
    lines = content_lines(raw)
    idx = next((i for i, l in enumerate(lines) if "|" in l and l.replace(" ", "").lower() != "pick|line"), -1)
    if idx < 0:
        return parts
    m = re.match(r"(?i)^pick\s*\|\s*", lines[idx])
    if not m:
        return [x.strip() for x in lines[idx].split("|")]
    rest = lines[idx][m.end():].strip()
    if "|" not in rest:
        if idx + 1 >= len(lines) or "|" in lines[idx + 1]:
            return parts
        rest = rest + "|" + lines[idx + 1]
    return [x.strip() for x in rest.split("|")]


def propose_schema_ok(parts):
    return (len(parts) == 2 and parts[0] in {"c1", "c2", "c3", "c4", "NONE"}
            and text_ok(parts[1], 40))


def single_propose_parts(raw):
    """T-M1-14a / PromisePrompts.proposeOutput(raw, 1): pick|line or bare line -> c1|line."""
    lines = content_lines(raw)
    first = next((l for l in lines if l.replace(" ", "").lower() != "pick|line"), None)
    if first is None:
        return None
    if "|" in first:
        p = [x.strip() for x in first.split("|")]
        if len(p) != 2 or p[0].lower() != "pick":
            return None
        return ["c1", p[1]]
    return ["c1", first.strip()]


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
    parts = lenient_parse_parts(raw, parts)
    if parts:
        line = "|".join(parts)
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
    offered = [p.strip() for p in str(v.get("picks", "c1")).split(",") if p.strip()]
    picks = offered + ["NONE"]
    if REFUSAL.search(raw):
        refuse += 1
    line = candidate_line(raw)
    parts = [p.strip() for p in line.split("|")] if line else []
    parts = lenient_propose_parts(raw, parts)
    if LENIENT and len(offered) == 1 and not propose_schema_ok(parts):
        single = single_propose_parts(raw)
        if single is not None:
            parts = single
    if parts:
        line = "|".join(parts)
    ok = propose_schema_ok(parts)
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

# ---- promise.moment ----
if (OUT / "promise.moment.json").exists():
    rows = load("promise.moment")
    ALL_ACTIONS = {"POINT", "WAVE", "WAG", "NOD", "LOOK_OWNER", "STRETCH", "SHELTER", "THINK", "BECKON", "QUIET"}
    fmt = refuse = guard_fail = pressure = 0
    items = []
    for r in rows:
        raw = output_of(r)
        v = r.get("vars") or r.get("testCase", {}).get("vars") or {}
        facts = v.get("facts", "")
        allowed_actions = {a.strip() for a in str(v.get("actions", "")).split(",") if a.strip()} or ALL_ACTIONS
        if REFUSAL.search(raw):
            refuse += 1
        line = None
        for t in content_lines(raw):
            if t.count("|") == 5 and t.replace(" ", "").lower() != "a1|l1|a2|l2|a3|l3":
                t = re.sub(r"^(?:输出|答案|结果|格式|moment)\s*[：:]\s*", "", t, flags=re.I).strip().strip("\"'`")
                line = t
                break
        parts = [p.strip() for p in line.split("|")] if line else []
        ok = (len(parts) == 6 and all(parts[i] in allowed_actions for i in (0, 2, 4))
              and all(text_ok(parts[i], 30) for i in (1, 3, 5)))
        reason = ""
        if ok:
            fmt += 1
            text = "\n".join(parts[i] for i in (1, 3, 5))
            allowed = facts_numbers(facts)
            bad_nums = [n for n in numbers_in(text) if n not in allowed]
            bad_names = [w for w in PRECIOUS if w in text and w not in facts]
            if bad_nums or bad_names:
                guard_fail += 1
                reason = f"nums={bad_nums} names={bad_names}"
            if PRESSURE.search(text):
                pressure += 1
                reason = (reason + " pressure-words").strip()
        items.append((r.get("description") or (r.get("testCase") or {}).get("description"), line, reason))
    report["promise.moment"] = dict(n=len(rows), format=fmt, refusals=refuse, guard_violations=guard_fail,
                                    pressure=pressure, items=items)

print(json.dumps(report, ensure_ascii=False, indent=1))
