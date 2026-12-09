"""4-board AI leaderboard fetchers, canonicalizer, normalizer, and composite engine."""

from __future__ import annotations

import csv
import io
import math
import re
import urllib.parse
from typing import Any

from scraper.http_util import fetch_bytes, fetch_json, fetch_text

BOARD_WEIGHTS = {
    "aa": 0.35,
    "lmarena": 0.35,
    "livebench": 0.15,
    "swebench": 0.15,
}

_EFFORT_WORDS = (
    "xhigh",
    "max",
    "high",
    "medium",
    "med",
    "low",
    "minimal",
    "adaptive",
    "default fallback",
    "default",
    "effort",
    "thinking",
    "reasoning",
)

_PAREN_RE = re.compile(r"\(([^)]*)\)")
_DATE_RE = re.compile(
    r"(?:^|[\s\-_])(?:202\d[-_]?(?:0[1-9]|1[0-2])(?:[-_]?(?:0[1-9]|[12]\d|3[01]))?|\d{4}(?:0[1-9]|1[0-2]))(?=$|[\s\-_])"
)
_CTX_TOKEN_RE = re.compile(r"\b\d+[km]\b", re.IGNORECASE)
_CLAUDE_VER_FIRST_RE = re.compile(
    r"\bclaude\s+(\d+(?:\.\d+)?)\s+(opus|sonnet|haiku|fable)\b"
)
_CLAUDE_TIER_FIRST_RE = re.compile(
    r"\bclaude\s+(opus|sonnet|haiku|fable)\s+(\d+(?:\.\d+)?)\b"
)


def infer_vendor(name: str, org_hint: str = "") -> str:
    combined = f"{org_hint} {name}".lower()
    rules = [
        ("Google", ("google", "gemini", "gemma", "deepmind", "palm")),
        ("Anthropic", ("anthropic", "claude")),
        ("OpenAI", ("openai", "gpt-", "gpt ", "chatgpt", "o1-", "o1 ", "o3-", "o3 ", "o4-")),
        ("DeepSeek", ("deepseek",)),
        ("Meta", ("meta", "llama", "muse wonder", "muse ")),
        ("xAI", ("xai", "x.ai", "grok")),
        ("Qwen", ("qwen", "alibaba", "qwq")),
        ("Zhipu", ("zhipu", "z ai", "z.ai", "glm-", "glm ")),
        ("Mistral", ("mistral", "mixtral", "codestral", "pixtral", "devstral")),
        ("Moonshot", ("moonshot", "kimi")),
        ("MiniMax", ("minimax",)),
        ("ByteDance", ("bytedance", "doubao", "seed")),
        ("Xiaomi", ("xiaomi", "mimo")),
    ]
    for vendor, needles in rules:
        if any(n in combined for n in needles):
            return vendor
    return "Other"


def extract_swebench_base_model(agent_model: str) -> str:
    text = agent_model.strip()
    if "+" in text:
        text = text.split("+")[-1].strip()
    elif " with " in text.lower():
        idx = text.lower().rfind(" with ")
        text = text[idx + 6 :].strip()
    # Strip trailing parenthetical dates or standalone effort/preview markers
    text = re.sub(r"\(\s*202\d[-/]?\d{2}[-/]?\d{2}\s*\)", "", text)
    text = re.sub(r"\(\s*202\d\d{4}\s*\)", "", text)
    text = re.sub(
        r"\b(preview|experimental|exp|medium|high|low|xhigh|max|thinking)\b",
        "",
        text,
        flags=re.IGNORECASE,
    )
    text = re.sub(r"\s+", " ", text).strip(" -_,")
    return text


def canonicalize_model_name(raw_name: str) -> tuple[str, str]:
    """Return (canonical_id, detected_effort_tier).

    Merges reasoning effort tiers & date/preview tags while strictly preserving
    distinct product tiers (Opus vs Sonnet, Carbon vs Neon) and non-reasoning variants.
    """
    text = (raw_name or "").strip()
    if not text:
        return "", ""

    detected_tiers: list[str] = []
    is_non_reasoning = False

    def _clean_paren(match: re.Match[str]) -> str:
        nonlocal is_non_reasoning
        inner = match.group(1).strip()
        low = inner.lower()
        if "non-reasoning" in low or "non reasoning" in low or "no thinking" in low:
            is_non_reasoning = True
            return ""
        # Check if parenthetical is purely effort / fallback / date / preview metadata
        parts = [p.strip() for p in re.split(r"[,;/]", inner) if p.strip()]
        kept: list[str] = []
        for p in parts:
            pl = p.lower()
            if any(w == pl or w in pl for w in _EFFORT_WORDS):
                detected_tiers.append(p)
            elif re.fullmatch(r"202\d[-/]?\d{2}(?:[-/]?\d{2})?", pl) or pl in (
                "preview",
                "exp",
                "experimental",
                "latest",
                "api",
            ):
                continue
            else:
                kept.append(p)
        return f" {' '.join(kept)} " if kept else " "

    s = _PAREN_RE.sub(_clean_paren, text)

    # Check inline non-reasoning outside parens
    if re.search(r"\bnon[-\s]?reasoning\b", s, re.IGNORECASE):
        is_non_reasoning = True
        s = re.sub(r"\bnon[-\s]?reasoning\b", " ", s, flags=re.IGNORECASE)

    # Normalize separators while preserving decimal dots in version numbers (4.5, 5.5)
    s = s.lower()
    s = re.sub(r"(?<=\d)-(?=\d\b)", ".", s)  # claude-opus-4-5 -> claude-opus-4.5
    s = re.sub(r"[_/]+", " ", s)
    s = re.sub(r"(?<!\d)-(?!\d)", " ", s)
    s = re.sub(r"\b(\d+)\s+(\d)\b", lambda m: f"{m.group(1)}.{m.group(2)}" if int(m.group(1)) <= 9 else m.group(0), s)

    # Remove vendor path prefixes if present (e.g. "google/gemini..." already turned to space)
    s = re.sub(r"^(?:google|anthropic|openai|deepseek ai|meta llama|xai|alibaba|zhipu)\s+", "", s)

    # Strip date stamps and context-size/effort/preview tokens
    s = _DATE_RE.sub(" ", s)
    s = _CTX_TOKEN_RE.sub(" ", s)

    # Capture inline effort tokens (e.g. "-high-effort", "-thinking")
    for tok in ("xhigh", "high", "medium", "low", "minimal", "max"):
        if re.search(rf"\b{tok}\b(?:\s+effort)?", s):
            if not detected_tiers:
                detected_tiers.append(tok.capitalize())
            s = re.sub(rf"\b{tok}\b(?:\s+effort)?", " ", s)

    s = re.sub(
        r"\b(thinking|reasoning|effort|preview|experimental|exp|latest|default|fallback|instruct|chat|fp8|bf16)\b",
        " ",
        s,
    )

    # Standardize Claude ordering: "claude 4.5 opus" -> "claude opus 4.5"
    s = _CLAUDE_VER_FIRST_RE.sub(r"claude \2 \1", s)
    # Collapse punctuation/whitespace
    s = re.sub(r"[^a-z0-9.\s]+", " ", s)
    s = re.sub(r"\s+", " ", s).strip()

    # Standardize common version glue ("gpt 6" -> "gpt-6", "glm 4.5v" -> "glm-4.5v")
    s = re.sub(r"\bgpt\s+(\d+(?:\.\d+)?)\b", r"gpt-\1", s)
    s = re.sub(r"\bglm\s+(\d+(?:\.\d+)?v?)\b", r"glm-\1", s)
    s = re.sub(r"\bdeepseek\s+(r\d+|v\d+(?:\.\d+)?)\b", r"deepseek-\1", s)

    if is_non_reasoning and s:
        s = f"{s} [non-reasoning]"

    tier_label = ", ".join(dict.fromkeys(detected_tiers))
    return s, tier_label


def normalize_p10_max(
    raw_scores: dict[str, float], reference_keys: set[str] | None = None
) -> dict[str, float]:
    """Linearly scale raw scores using [P10, Max] of reference_keys -> [0, 100], clamped."""
    if not raw_scores:
        return {}
    ref_vals = sorted(
        v
        for k, v in raw_scores.items()
        if v is not None
        and math.isfinite(v)
        and (reference_keys is None or k in reference_keys)
    )
    if not ref_vals:
        ref_vals = sorted(v for v in raw_scores.values() if v is not None and math.isfinite(v))
    if not ref_vals:
        return {}
    vmax = ref_vals[-1]
    if len(ref_vals) == 1:
        return {k: 100.0 for k in raw_scores}
    p10_idx = max(0, min(len(ref_vals) - 1, int(math.floor(0.10 * (len(ref_vals) - 1)))))
    vmin = ref_vals[p10_idx]
    if vmax <= vmin:
        vmin = ref_vals[0]
    span = vmax - vmin
    if span <= 1e-9:
        return {k: 100.0 for k in raw_scores}

    out: dict[str, float] = {}
    for k, v in raw_scores.items():
        if v is None or not math.isfinite(v):
            continue
        scaled = ((v - vmin) / span) * 100.0
        out[k] = round(max(0.0, min(100.0, scaled)), 2)
    return out


def _safe_float(val: Any) -> float | None:
    if val is None or val == "":
        return None
    try:
        f = float(val)
        return round(f, 3) if math.isfinite(f) else None
    except (TypeError, ValueError):
        return None


def fetch_aa_board() -> dict[str, Any]:
    """Fetch Artificial Analysis LLM leaderboard from Maicarons daily snapshot."""
    latest = fetch_json(
        "https://raw.githubusercontent.com/Maicarons/artificial-analysis-leaderboards/main/data/latest.json"
    )
    rel_path = str(latest["path"]).strip("/")
    updated_at = str(latest.get("date") or "")
    llms = fetch_json(
        f"https://raw.githubusercontent.com/Maicarons/artificial-analysis-leaderboards/main/{rel_path}/llms.json",
        timeout=30,
    )
    entries: list[dict[str, Any]] = []
    for m in llms.get("models", []):
        ev = m.get("evaluations") or {}
        intel = _safe_float(ev.get("artificial_analysis_intelligence_index"))
        if intel is None:
            continue
        creator = m.get("creator") or {}
        pricing = m.get("pricing") or {}
        speed = m.get("speed") or {}
        name = str(m.get("name") or m.get("short_name") or m.get("id") or "").strip()
        if not name:
            continue
        vendor = infer_vendor(name, str(creator.get("name") or ""))
        cid, tier = canonicalize_model_name(name)
        entries.append(
            {
                "id": str(m.get("id") or cid),
                "canonical_id": cid,
                "name": name,
                "vendor": vendor,
                "creator": str(creator.get("name") or vendor),
                "tier": tier,
                "intelligence": round(intel, 2),
                "coding": _safe_float(ev.get("artificial_analysis_coding_index")),
                "agentic": _safe_float(ev.get("artificial_analysis_agentic_index")),
                "hle": _safe_float(ev.get("hle")),
                "gpqa": _safe_float(ev.get("gpqa")),
                "terminal_bench": _safe_float(ev.get("terminal_bench_hard")),
                "mmmu_pro": _safe_float(ev.get("mmmu_pro")),
                "tps": _safe_float(speed.get("median_output_tokens_per_second")),
                "price_blended": _safe_float(pricing.get("price_1m_blended_3_to_1")),
                "open_weights": bool(m.get("open_weights")),
                "reasoning": bool(m.get("reasoning_model")),
                "deprecated": bool(m.get("deprecated")),
                "release_date": str(m.get("release_date") or ""),
            }
        )
    entries.sort(key=lambda x: x["intelligence"], reverse=True)
    for idx, e in enumerate(entries, start=1):
        e["rank"] = idx
    return {"updated_at": updated_at, "entries": entries}


def _fetch_hf_parquet_rows(config: str) -> list[dict[str, Any]] | None:
    """Fast path when pyarrow is installed (GitHub Actions): read single parquet file."""
    try:
        import pyarrow.parquet as pq  # type: ignore
    except ImportError:
        return None
    url = f"https://huggingface.co/datasets/lmarena-ai/leaderboard-dataset/resolve/main/{config}/latest-00000-of-00001.parquet"
    raw = fetch_bytes(url, timeout=30)
    table = pq.read_table(io.BytesIO(raw))
    return table.to_pylist()


def _fetch_hf_dataset_api_rows(
    config: str, stop_after_overall: bool = True, max_rows: int = 300
) -> list[dict[str, Any]]:
    """Fast pure-stdlib fallback via HuggingFace datasets-server /rows API (~2s/page)."""
    rows: list[dict[str, Any]] = []
    offset = 0
    page_size = 100
    while offset < max_rows:
        url = (
            "https://datasets-server.huggingface.co/rows"
            f"?dataset=lmarena-ai%2Fleaderboard-dataset&config={config}&split=latest"
            f"&offset={offset}&length={page_size}"
        )
        payload = fetch_json(url, timeout=15)
        batch = payload.get("rows") or []
        if not batch:
            break
        saw_non_overall = False
        for item in batch:
            row = item.get("row")
            if not isinstance(row, dict):
                continue
            cat = str(row.get("category") or "overall").lower()
            if stop_after_overall and cat != "overall":
                saw_non_overall = True
                continue
            rows.append(row)
        total = int(payload.get("num_rows_total") or 0)
        offset += len(batch)
        if saw_non_overall or offset >= total or len(batch) < page_size:
            break
    return rows


def _parse_arena_rows(rows: list[dict[str, Any]], target_category: str | None = "overall") -> tuple[str, list[dict[str, Any]]]:
    entries: list[dict[str, Any]] = []
    latest_date = ""
    seen: set[str] = set()
    for r in rows:
        cat = str(r.get("category") or "overall").lower()
        if target_category and cat != target_category:
            continue
        name = str(r.get("model_name") or "").strip()
        elo = _safe_float(r.get("rating"))
        if not name or elo is None:
            continue
        key = name.lower()
        if key in seen:
            continue
        seen.add(key)
        pub = str(r.get("leaderboard_publish_date") or "")
        if pub > latest_date:
            latest_date = pub
        lower = _safe_float(r.get("rating_lower"))
        upper = _safe_float(r.get("rating_upper"))
        ci = round((upper - lower) / 2.0, 1) if (lower is not None and upper is not None) else None
        org = str(r.get("organization") or "")
        cid, tier = canonicalize_model_name(name)
        entries.append(
            {
                "canonical_id": cid,
                "name": name,
                "vendor": infer_vendor(name, org),
                "organization": org,
                "tier": tier,
                "elo": round(elo, 1),
                "ci": ci,
                "votes": int(float(r.get("vote_count") or 0)),
                "license": str(r.get("license") or ""),
                "publish_date": pub,
            }
        )
    entries.sort(key=lambda x: x["elo"], reverse=True)
    for idx, e in enumerate(entries, start=1):
        e["rank"] = idx
    return latest_date, entries


def fetch_lmarena_board() -> dict[str, Any]:
    """Fetch LMArena official HuggingFace leaderboard-dataset (text, webdev, vision)."""
    text_rows = _fetch_hf_parquet_rows("text")
    if text_rows is not None:
        text_date, text_overall = _parse_arena_rows(text_rows, "overall")
        _, text_coding = _parse_arena_rows(text_rows, "coding")
        _, text_hard = _parse_arena_rows(text_rows, "hard_prompts")
    else:
        overall_raw = _fetch_hf_dataset_api_rows("text", stop_after_overall=True, max_rows=300)
        text_date, text_overall = _parse_arena_rows(overall_raw, "overall")
        text_coding = []
        text_hard = []

    coding_by_cid = {e["canonical_id"]: e["elo"] for e in text_coding if e["canonical_id"]}
    hard_by_cid = {e["canonical_id"]: e["elo"] for e in text_hard if e["canonical_id"]}
    for e in text_overall:
        cid = e["canonical_id"]
        if cid in coding_by_cid:
            e["coding_elo"] = coding_by_cid[cid]
        if cid in hard_by_cid:
            e["hard_elo"] = hard_by_cid[cid]

    webdev_entries: list[dict[str, Any]] = []
    try:
        wd_rows = _fetch_hf_parquet_rows("webdev") or _fetch_hf_dataset_api_rows(
            "webdev", stop_after_overall=True, max_rows=100
        )
        _, webdev_entries = _parse_arena_rows(wd_rows, target_category="overall")
    except Exception:
        webdev_entries = []

    vision_entries: list[dict[str, Any]] = []
    try:
        vis_rows = _fetch_hf_parquet_rows("vision") or _fetch_hf_dataset_api_rows(
            "vision", stop_after_overall=True, max_rows=100
        )
        _, vision_entries = _parse_arena_rows(vis_rows, target_category="overall")
    except Exception:
        vision_entries = []

    return {
        "updated_at": text_date,
        "entries": text_overall,
        "webdev": webdev_entries,
        "vision": vision_entries,
    }


def fetch_livebench_board() -> dict[str, Any]:
    """Auto-discover newest LiveBench table_*.csv & categories_*.json from official repo."""
    latest_tag = "2026_06_25"
    try:
        listing = fetch_json(
            "https://api.github.com/repos/livebench/livebench.github.io/contents/public",
            timeout=15,
        )
        tags = []
        for f in listing:
            m = re.fullmatch(r"table_(\d{4}_\d{2}_\d{2})\.csv", str(f.get("name") or ""))
            if m:
                tags.append(m.group(1))
        if tags:
            latest_tag = sorted(tags)[-1]
    except Exception:
        pass

    base = "https://raw.githubusercontent.com/livebench/livebench.github.io/main/public"
    csv_text = fetch_text(f"{base}/table_{latest_tag}.csv", timeout=20)
    try:
        categories = fetch_json(f"{base}/categories_{latest_tag}.json", timeout=15)
    except Exception:
        categories = {}

    reader = csv.DictReader(io.StringIO(csv_text))
    entries: list[dict[str, Any]] = []
    for row in reader:
        model_name = (row.get("model") or "").strip()
        if not model_name:
            continue
        task_scores: dict[str, float] = {}
        for k, v in row.items():
            if k == "model":
                continue
            fv = _safe_float(v)
            if fv is not None:
                task_scores[k] = fv
        if not task_scores:
            continue

        cat_avgs: dict[str, float] = {}
        if isinstance(categories, dict) and categories:
            for cat_name, tasks in categories.items():
                if not isinstance(tasks, list):
                    continue
                vals = [task_scores[t] for t in tasks if t in task_scores]
                if vals:
                    cat_avgs[cat_name] = round(sum(vals) / len(vals), 2)
        global_avg = (
            round(sum(cat_avgs.values()) / len(cat_avgs), 2)
            if cat_avgs
            else round(sum(task_scores.values()) / len(task_scores), 2)
        )
        cid, tier = canonicalize_model_name(model_name)
        entries.append(
            {
                "canonical_id": cid,
                "name": model_name,
                "vendor": infer_vendor(model_name),
                "tier": tier,
                "global_avg": global_avg,
                "categories": cat_avgs,
            }
        )
    entries.sort(key=lambda x: x["global_avg"], reverse=True)
    for idx, e in enumerate(entries, start=1):
        e["rank"] = idx
    return {"updated_at": latest_tag.replace("_", "-"), "entries": entries}


def fetch_swebench_board() -> dict[str, Any]:
    """Fetch official SWE-bench Verified leaderboard JSON."""
    data = fetch_json(
        "https://raw.githubusercontent.com/SWE-bench/swe-bench.github.io/master/data/leaderboards.json",
        timeout=20,
    )
    verified_results: list[dict[str, Any]] = []
    for lb in data.get("leaderboards", []):
        if str(lb.get("name") or "").lower() == "verified":
            verified_results = lb.get("results") or []
            break

    entries: list[dict[str, Any]] = []
    latest_date = ""
    for r in verified_results:
        resolved = _safe_float(r.get("resolved"))
        agent_model = str(r.get("name") or "").strip()
        if resolved is None or not agent_model:
            continue
        date_str = str(r.get("date") or "")
        if date_str > latest_date:
            latest_date = date_str
        base_model = extract_swebench_base_model(agent_model)
        cid, _ = canonicalize_model_name(base_model)
        entries.append(
            {
                "canonical_id": cid,
                "agent_model": agent_model,
                "base_model": base_model,
                "vendor": infer_vendor(base_model, agent_model),
                "resolved": round(resolved, 2),
                "date": date_str,
                "open_weights": bool(r.get("os_model")),
            }
        )
    entries.sort(key=lambda x: x["resolved"], reverse=True)
    for idx, e in enumerate(entries, start=1):
        e["rank"] = idx
    return {"updated_at": latest_date, "entries": entries}


def build_composite(boards: dict[str, dict[str, Any]]) -> list[dict[str, Any]]:
    """Align models across 4 boards, normalize P10->Max, and compute weighted composite."""
    # 1. Deduplicate per board by canonical_id (taking peak score per canonical model)
    # Keep deprecated AA entries for cross-board joins, but compute P10-Max on active models only.
    aa_map: dict[str, dict[str, Any]] = {}
    aa_active_cids: set[str] = set()
    for e in (boards.get("aa") or {}).get("entries", []):
        cid = e.get("canonical_id") or canonicalize_model_name(e.get("name", ""))[0]
        score = _safe_float(e.get("intelligence"))
        if not cid or score is None:
            continue
        is_dep = bool(e.get("deprecated"))
        if not is_dep:
            aa_active_cids.add(cid)
        prev = aa_map.get(cid)
        if prev is None or (prev.get("deprecated") and not is_dep) or (
            bool(prev.get("deprecated")) == is_dep and score > prev["intelligence"]
        ):
            aa_map[cid] = {**e, "canonical_id": cid, "intelligence": score, "deprecated": is_dep}

    arena_map: dict[str, dict[str, Any]] = {}
    for e in (boards.get("lmarena_text") or {}).get("entries", []):
        cid = e.get("canonical_id") or canonicalize_model_name(e.get("name", ""))[0]
        elo = _safe_float(e.get("elo"))
        if not cid or elo is None:
            continue
        prev = arena_map.get(cid)
        if prev is None or elo > prev["elo"]:
            arena_map[cid] = {**e, "canonical_id": cid, "elo": elo}

    webdev_by_cid: dict[str, float] = {}
    for e in (boards.get("lmarena_webdev") or {}).get("entries", []):
        cid = e.get("canonical_id") or canonicalize_model_name(e.get("name", ""))[0]
        elo = _safe_float(e.get("elo"))
        if cid and elo is not None and (cid not in webdev_by_cid or elo > webdev_by_cid[cid]):
            webdev_by_cid[cid] = elo

    vision_by_cid: dict[str, float] = {}
    for e in (boards.get("lmarena_vision") or {}).get("entries", []):
        cid = e.get("canonical_id") or canonicalize_model_name(e.get("name", ""))[0]
        elo = _safe_float(e.get("elo"))
        if cid and elo is not None and (cid not in vision_by_cid or elo > vision_by_cid[cid]):
            vision_by_cid[cid] = elo

    lb_map: dict[str, dict[str, Any]] = {}
    for e in (boards.get("livebench") or {}).get("entries", []):
        cid = e.get("canonical_id") or canonicalize_model_name(e.get("name", ""))[0]
        avg = _safe_float(e.get("global_avg"))
        if not cid or avg is None:
            continue
        prev = lb_map.get(cid)
        if prev is None or avg > prev["global_avg"]:
            lb_map[cid] = {**e, "canonical_id": cid, "global_avg": avg}

    swe_map: dict[str, dict[str, Any]] = {}
    for e in (boards.get("swebench") or {}).get("entries", []):
        base = e.get("base_model") or extract_swebench_base_model(e.get("agent_model", ""))
        cid = e.get("canonical_id") or canonicalize_model_name(base)[0]
        res = _safe_float(e.get("resolved"))
        if not cid or res is None:
            continue
        prev = swe_map.get(cid)
        if prev is None or res > prev["resolved"]:
            swe_map[cid] = {**e, "canonical_id": cid, "base_model": base, "resolved": res}

    # 2. P10-Max normalization per board (AA uses active non-deprecated pool as reference)
    aa_norm = normalize_p10_max(
        {k: v["intelligence"] for k, v in aa_map.items()},
        reference_keys=aa_active_cids or None,
    )
    arena_norm = normalize_p10_max({k: v["elo"] for k, v in arena_map.items()})
    lb_norm = normalize_p10_max({k: v["global_avg"] for k, v in lb_map.items()})
    swe_norm = normalize_p10_max({k: v["resolved"] for k, v in swe_map.items()})

    # 3. Assign deduplicated ranks per board
    def _rank_map(d: dict[str, float]) -> dict[str, int]:
        return {k: idx for idx, (k, _) in enumerate(sorted(d.items(), key=lambda x: x[1], reverse=True), start=1)}

    aa_ranks = _rank_map({k: v["intelligence"] for k, v in aa_map.items()})
    arena_ranks = _rank_map({k: v["elo"] for k, v in arena_map.items()})
    lb_ranks = _rank_map({k: v["global_avg"] for k, v in lb_map.items()})
    swe_ranks = _rank_map({k: v["resolved"] for k, v in swe_map.items()})

    all_cids = set(aa_map) | set(arena_map) | set(lb_map) | set(swe_map)
    composite: list[dict[str, Any]] = []

    for cid in all_cids:
        board_scores: dict[str, dict[str, Any]] = {}
        weighted_sum = 0.0
        weight_total = 0.0
        tags: list[str] = []

        aa = aa_map.get(cid)
        ar = arena_map.get(cid)
        lb = lb_map.get(cid)
        sw = swe_map.get(cid)

        if aa:
            n = aa_norm[cid]
            weighted_sum += n * BOARD_WEIGHTS["aa"]
            weight_total += BOARD_WEIGHTS["aa"]
            board_scores["aa"] = {
                "score": round(aa["intelligence"], 2),
                "norm": n,
                "rank": aa_ranks[cid],
                "coding": aa.get("coding"),
                "agentic": aa.get("agentic"),
                "hle": aa.get("hle"),
                "gpqa": aa.get("gpqa"),
                "terminal_bench": aa.get("terminal_bench"),
                "mmmu_pro": aa.get("mmmu_pro"),
                "tps": aa.get("tps"),
                "price_blended": aa.get("price_blended"),
            }
            if aa.get("reasoning"):
                tags.append("推理")
            if aa.get("open_weights"):
                tags.append("开源")

        if ar:
            n = arena_norm[cid]
            weighted_sum += n * BOARD_WEIGHTS["lmarena"]
            weight_total += BOARD_WEIGHTS["lmarena"]
            board_scores["lmarena"] = {
                "score": round(ar["elo"], 1),
                "norm": n,
                "rank": arena_ranks[cid],
                "ci": ar.get("ci"),
                "votes": ar.get("votes"),
                "coding_elo": ar.get("coding_elo"),
                "hard_elo": ar.get("hard_elo"),
                "webdev_elo": webdev_by_cid.get(cid),
                "vision_elo": vision_by_cid.get(cid),
            }

        if lb:
            n = lb_norm[cid]
            weighted_sum += n * BOARD_WEIGHTS["livebench"]
            weight_total += BOARD_WEIGHTS["livebench"]
            board_scores["livebench"] = {
                "score": round(lb["global_avg"], 2),
                "norm": n,
                "rank": lb_ranks[cid],
                "categories": lb.get("categories") or {},
            }

        if sw:
            n = swe_norm[cid]
            weighted_sum += n * BOARD_WEIGHTS["swebench"]
            weight_total += BOARD_WEIGHTS["swebench"]
            board_scores["swebench"] = {
                "score": round(sw["resolved"], 2),
                "norm": n,
                "rank": swe_ranks[cid],
                "agent_model": sw.get("agent_model") or "",
                "date": sw.get("date") or "",
            }

        if weight_total <= 0:
            continue

        # Choose clean display name (prefer LMArena -> AA without effort paren -> LiveBench -> SWE)
        display_name = ""
        if ar:
            display_name = _PAREN_RE.sub("", ar["name"]).strip() or ar["name"]
        elif aa:
            display_name = _PAREN_RE.sub("", aa["name"]).strip() or aa["name"]
            if "[non-reasoning]" in cid and "non-reasoning" not in display_name.lower():
                display_name = f"{display_name} (Non-reasoning)"
        elif lb:
            display_name = lb["name"]
        elif sw:
            display_name = sw["base_model"]

        vendor = (
            (aa and aa.get("vendor"))
            or (ar and ar.get("vendor"))
            or (lb and lb.get("vendor"))
            or (sw and sw.get("vendor"))
            or infer_vendor(display_name)
        )
        if vendor == "Other":
            vendor = infer_vendor(display_name)

        aa_tier = ""
        if aa:
            aa_tier = aa.get("tier") or canonicalize_model_name(aa.get("name", ""))[1]
        release_date = (aa and aa.get("release_date")) or (ar and ar.get("publish_date")) or (sw and sw.get("date")) or ""

        composite.append(
            {
                "canonical_id": cid,
                "display_name": display_name,
                "vendor": vendor,
                "composite_score": round(weighted_sum / weight_total, 2),
                "coverage": len(board_scores),
                "deprecated": bool(aa.get("deprecated")) if (aa and len(board_scores) == 1) else False,
                "aa_deprecated": bool(aa.get("deprecated")) if aa else False,
                "aa_tier": aa_tier,
                "release_date": release_date,
                "tags": list(dict.fromkeys(tags)),
                "boards": board_scores,
            }
        )

    # Sort multi-board models (>=2 boards) ahead of single-board models, then by composite_score desc
    composite.sort(
        key=lambda x: (1 if x["coverage"] >= 2 else 0, x["composite_score"], x["coverage"]),
        reverse=True,
    )
    for idx, item in enumerate(composite, start=1):
        item["rank"] = idx
    return composite
