"""4-board live 2026 AI leaderboard fetchers (AA Official, LMArena, Scale SEAL HLE & SWE Atlas)."""

from __future__ import annotations

import io
import json
import math
import re
from datetime import datetime, timezone
from typing import Any

from scraper.http_util import fetch_bytes, fetch_json, fetch_text

BOARD_WEIGHTS = {
    "aa": 0.35,
    "lmarena": 0.30,
    "seal_hle": 0.20,
    "swe_atlas": 0.15,
}

_EFFORT_OR_HARNESS_WORDS = (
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
    "claude code",
    "antigravity cli",
    "gemini cli",
    "codex",
    "muse code",
    "mini-swe-agent",
    "swe-agent",
    "openhands",
    "mcp-atlas",
    "scaffold",
    "agent",
)

_PAREN_RE = re.compile(r"\(([^)]*)\)")
_DATE_RE = re.compile(
    r"(?:^|[\s\-_])(?:202\d[-_]?(?:0[1-9]|1[0-2])(?:[-_]?(?:0[1-9]|[12]\d|3[01]))?|\d{4}(?:0[1-9]|1[0-2]))(?=$|[\s\-_])"
)
_CTX_TOKEN_RE = re.compile(r"\b\d+[km]\b", re.IGNORECASE)
_CLAUDE_VER_FIRST_RE = re.compile(
    r"\bclaude\s+(\d+(?:\.\d+)?)\s+(opus|sonnet|haiku|fable)\b"
)


def infer_vendor(name: str, org_hint: str = "") -> str:
    combined = f"{org_hint} {name}".lower()
    rules = [
        ("Google", ("google", "gemini", "gemma", "deepmind", "palm")),
        ("Anthropic", ("anthropic", "claude", "fable")),
        ("OpenAI", ("openai", "gpt-", "gpt ", "chatgpt", "o1-", "o1 ", "o3-", "o3 ", "o4-")),
        ("DeepSeek", ("deepseek",)),
        ("Meta", ("meta", "llama", "muse wonder", "muse spark", "muse ember", "muse ")),
        ("xAI", ("xai", "x.ai", "grok")),
        ("Qwen", ("qwen", "alibaba", "qwq")),
        ("Zhipu", ("zhipu", "z ai", "z.ai", "glm-", "glm ")),
        ("Mistral", ("mistral", "mixtral", "codestral", "pixtral", "devstral")),
        ("Moonshot", ("moonshot", "kimi")),
        ("MiniMax", ("minimax",)),
        ("ByteDance", ("bytedance", "doubao", "seed")),
        ("Xiaomi", ("xiaomi", "mimo")),
        ("Amazon", ("amazon", "nova", "ergo")),
        ("StepFun", ("stepfun", "step 5", "step-")),
    ]
    for vendor, needles in rules:
        if any(n in combined for n in needles):
            return vendor
    return "Other"


def canonicalize_model_name(raw_name: str) -> tuple[str, str]:
    """Return (canonical_id, detected_effort_tier).

    Strips reasoning effort levels, coding-agent harness names, and date/preview markers
    while preserving distinct product tiers (Opus vs Sonnet, Carbon vs Neon) and non-reasoning.
    """
    text = (raw_name or "").replace("*", "").replace("\n", " ").strip()
    if not text:
        return "", ""

    detected_tiers: list[str] = []
    is_non_reasoning = False

    def _clean_paren(match: re.Match[str]) -> str:
        nonlocal is_non_reasoning
        inner = match.group(1).strip()
        low = inner.lower()
        if "non-reasoning" in low or "non reasoning" in low or "no thinking" in low or "non-thinking" in low:
            is_non_reasoning = True
            return ""
        parts = [p.strip() for p in re.split(r"[,;/]", inner) if p.strip()]
        kept: list[str] = []
        for p in parts:
            pl = p.lower()
            if any(w == pl or w in pl for w in _EFFORT_OR_HARNESS_WORDS):
                if pl in ("xhigh", "max", "high", "medium", "low", "minimal", "default fallback"):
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

    if re.search(r"\bnon[-\s]?(?:reasoning|thinking)\b", s, re.IGNORECASE):
        is_non_reasoning = True
        s = re.sub(r"\bnon[-\s]?(?:reasoning|thinking)\b", " ", s, flags=re.IGNORECASE)

    s = s.lower()
    s = re.sub(r"(?<=\d)-(?=\d\b)", ".", s)
    s = re.sub(r"[_/]+", " ", s)
    s = re.sub(r"(?<=[a-z])-|-+(?=[a-z])", " ", s)
    s = re.sub(
        r"\b(\d+)\s+(\d)\b",
        lambda m: f"{m.group(1)}.{m.group(2)}" if int(m.group(1)) <= 9 else m.group(0),
        s,
    )

    # Remove vendor prefixes & shorthand normalization
    s = re.sub(r"^(?:google|anthropic|openai|deepseek ai|meta llama|xai|alibaba|zhipu|amazon)\s+", "", s)
    s = re.sub(r"^fable\s+(\d+(?:\.\d+)?)\b", r"claude fable \1", s)
    s = re.sub(r"^opus\s+(\d+(?:\.\d+)?)\b", r"claude opus \1", s)
    s = re.sub(r"^sonnet\s+(\d+(?:\.\d+)?)\b", r"claude sonnet \1", s)
    s = re.sub(r"\bmuse\s+wonder\s+1\.0\b", "muse wonder", s)
    s = re.sub(r"\bergo\s+1\.0\b", "amazon ergo", s)
    s = re.sub(r"^ergo$", "amazon ergo", s)

    s = _DATE_RE.sub(" ", s)
    s = _CTX_TOKEN_RE.sub(" ", s)

    # Strip effort suffix tokens (including Qwen4 (Max) vs Qwen4-Max -> both normalize cleanly to qwen4)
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

    s = _CLAUDE_VER_FIRST_RE.sub(r"claude \2 \1", s)
    s = re.sub(r"[^a-z0-9.\s]+", " ", s)
    s = re.sub(r"\s+", " ", s).strip()

    s = re.sub(r"\bgpt\s+(\d+(?:\.\d+)?)\b", r"gpt-\1", s)
    s = re.sub(r"\bglm\s+(\d+(?:\.\d+)?v?)\b", r"glm-\1", s)
    s = re.sub(r"\bdeepseek\s+(r\d+|v\d+(?:\.\d+)?)\b", r"deepseek-\1", s)
    s = re.sub(r"\bqwen\s+(\d+(?:\.\d+)?)\b", r"qwen\1", s)
    s = re.sub(r"\bminimax\s+m(\d+(?:\.\d+)?)\b", r"minimax-m\1", s)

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
        if v is not None and math.isfinite(v) and (reference_keys is None or k in reference_keys)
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


def _pct(val: Any) -> float | None:
    f = _safe_float(val)
    if f is None:
        return None
    return round(f * 100.0, 2) if 0.0 <= f <= 1.0 else round(f, 2)


def _extract_next_rsc(html: str) -> str:
    chunks: list[str] = []
    for m in re.finditer(r'self\.__next_f\.push\(\[1,"((?:\\.|[^"\\])*)"\]\)', html or ""):
        try:
            chunks.append(json.loads('"' + m.group(1) + '"'))
        except Exception:
            continue
    return "".join(chunks)


def parse_aa_official_html(html: str) -> list[dict[str, Any]]:
    """Parse live Artificial Analysis models directly from official SSR Next.js RSC stream."""
    rsc = _extract_next_rsc(html)
    if not rsc:
        return []
    dec = json.JSONDecoder()
    raw_models: list[dict[str, Any]] = []
    pos = 0
    seen_ids: set[str] = set()

    for m_idx in re.finditer(r'"intelligenceIndex"\s*:', rsc):
        idx = m_idx.start()
        if idx < pos:
            continue
        start_m = None
        for cand in re.finditer(r'\{\s*"id"\s*:', rsc[max(0, idx - 1600) : idx]):
            start_m = cand
        if start_m is not None:
            start = max(0, idx - 1600) + start_m.start()
            try:
                obj, end = dec.raw_decode(rsc, start)
                if isinstance(obj, dict) and "intelligenceIndex" in obj and "name" in obj:
                    mid = str(obj.get("id") or obj.get("name"))
                    if mid not in seen_ids:
                        seen_ids.add(mid)
                        raw_models.append(obj)
                    pos = end
                    continue
            except Exception:
                pass
        pos = idx + 20

    entries: list[dict[str, Any]] = []
    for m in raw_models:
        intel = _safe_float(m.get("intelligenceIndex"))
        if intel is None:
            continue
        name = str(m.get("name") or m.get("shortName") or "").strip()
        if not name:
            continue
        creator = str(m.get("modelCreatorName") or "")
        vendor = infer_vendor(name, creator)
        cid, tier = canonicalize_model_name(name)
        if not tier and m.get("suffix"):
            tier = str(m.get("suffix"))
        scores = m.get("scores") or {}

        p_in = _safe_float(m.get("price1mInputTokens"))
        p_out = _safe_float(m.get("price1mOutputTokens"))
        blended = round((3.0 * p_in + p_out) / 4.0, 2) if (p_in is not None and p_out is not None) else None

        coding = _pct(scores.get("frontiercode-2-0")) or _pct(scores.get("frontiercode")) or _pct(scores.get("scicode"))
        agentic = (
            _pct(scores.get("terminalbench-4-1"))
            or _pct(scores.get("terminalbench-4-0"))
            or _pct(scores.get("terminalbench-hard"))
        )
        hle = _pct(scores.get("hle-diamond")) or _pct(scores.get("humanitys-last-exam"))
        gpqa = _pct(scores.get("gpqa-diamond")) or _pct(scores.get("gpqa"))
        omni = _safe_float(m.get("omniscience"))

        rel_obj = m.get("release") if isinstance(m.get("release"), dict) else {}
        release_date = str(rel_obj.get("releaseDate") or m.get("releaseDate") or "")

        entries.append(
            {
                "id": str(m.get("id") or cid),
                "canonical_id": cid,
                "name": name,
                "vendor": vendor,
                "creator": creator or vendor,
                "tier": tier,
                "intelligence": round(intel, 2),
                "coding": coding,
                "agentic": agentic,
                "hle": hle,
                "gpqa": gpqa,
                "terminal_bench": agentic,
                "mmmu_pro": omni,
                "tps": _safe_float(m.get("outputSpeed")),
                "price_blended": blended,
                "open_weights": bool(m.get("isOpenWeights")),
                "reasoning": bool(m.get("isReasoning")),
                "deprecated": bool(m.get("deprecated")),
                "release_date": release_date,
            }
        )

    entries.sort(key=lambda x: x["intelligence"], reverse=True)
    for idx, e in enumerate(entries, start=1):
        e["rank"] = idx
    return entries


def _fetch_aa_maicarons_fallback() -> dict[str, Any]:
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


def fetch_aa_board() -> dict[str, Any]:
    """Fetch LIVE official Artificial Analysis leaderboard directly (fallback to mirror only on error)."""
    try:
        html = fetch_text("https://artificialanalysis.ai/leaderboards/models", timeout=25, retries=3)
        entries = parse_aa_official_html(html)
        if len(entries) >= 30:
            today = datetime.now(timezone.utc).strftime("%Y-%m-%d")
            return {"updated_at": today, "entries": entries}
    except Exception:
        pass
    return _fetch_aa_maicarons_fallback()


def parse_seal_leaderboard_html(html: str) -> dict[str, Any]:
    """Parse full leaderboard entries from Scale SEAL subpage Next.js RSC stream."""
    rsc = _extract_next_rsc(html)
    if not rsc:
        return {"updated_at": "", "entries": []}
    dec = json.JSONDecoder()
    best_arr: list[dict[str, Any]] = []
    pos = 0
    for m_ent in re.finditer(r'"entries"\s*:\s*\[', rsc):
        idx = m_ent.start()
        if idx < pos:
            continue
        arr_start = rsc.find("[", idx)
        try:
            arr, end = dec.raw_decode(rsc, arr_start)
            if (
                isinstance(arr, list)
                and len(arr) > len(best_arr)
                and arr
                and isinstance(arr[0], dict)
                and "model" in arr[0]
            ):
                best_arr = arr
            pos = end
        except Exception:
            pos = idx + 12

    entries: list[dict[str, Any]] = []
    latest_date = ""
    seen: set[str] = set()
    for r in best_arr:
        raw_name = str(r.get("model") or "").replace("\n", " ").strip()
        score = _safe_float(r.get("score"))
        if not raw_name or score is None:
            continue
        dt = str(r.get("createdAt") or "")[:10]
        if dt > latest_date:
            latest_date = dt
        company = str(r.get("company") or "")
        cid, tier = canonicalize_model_name(raw_name)
        dedup_k = f"{raw_name.lower()}|{score}"
        if dedup_k in seen:
            continue
        seen.add(dedup_k)
        entries.append(
            {
                "canonical_id": cid,
                "name": raw_name.replace("*", "").strip(),
                "vendor": infer_vendor(raw_name, company),
                "company": company,
                "tier": tier,
                "score": round(score, 2),
                "ci": _safe_float(r.get("confidenceInterval_upper")),
                "date": dt,
                "deprecated": bool(r.get("deprecated")),
            }
        )
    entries.sort(key=lambda x: x["score"], reverse=True)
    for idx, e in enumerate(entries, start=1):
        e["rank"] = idx
    return {"updated_at": latest_date, "entries": entries}


def fetch_seal_hle_board() -> dict[str, Any]:
    """Fetch Scale SEAL Humanity's Last Exam (Diamond) + MultiChallenge live frontier benchmarks."""
    hle_html = fetch_text("https://scale.com/leaderboard/hle-diamond", timeout=22, retries=3)
    hle = parse_seal_leaderboard_html(hle_html)
    mc_entries: list[dict[str, Any]] = []
    try:
        mc_html = fetch_text("https://scale.com/leaderboard/multichallenge", timeout=20, retries=2)
        mc = parse_seal_leaderboard_html(mc_html)
        mc_entries = mc["entries"]
    except Exception:
        mc_entries = []

    mc_by_cid = {}
    for e in mc_entries:
        cid = e["canonical_id"]
        if cid and (cid not in mc_by_cid or e["score"] > mc_by_cid[cid]):
            mc_by_cid[cid] = e["score"]
    for e in hle["entries"]:
        if e["canonical_id"] in mc_by_cid:
            e["multichallenge"] = mc_by_cid[e["canonical_id"]]

    return {
        "updated_at": hle["updated_at"],
        "entries": hle["entries"],
        "multichallenge": mc_entries,
    }


def fetch_swe_atlas_board() -> dict[str, Any]:
    """Fetch Scale SEAL SWE Atlas live 2026 software engineering agent benchmark."""
    html = fetch_text("https://scale.com/leaderboard/swe-atlas", timeout=22, retries=3)
    return parse_seal_leaderboard_html(html)


def _fetch_hf_parquet_rows(config: str) -> list[dict[str, Any]] | None:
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


def _parse_arena_rows(
    rows: list[dict[str, Any]], target_category: str | None = "overall"
) -> tuple[str, list[dict[str, Any]]]:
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

    webdev_date = ""
    webdev_entries: list[dict[str, Any]] = []
    try:
        wd_rows = _fetch_hf_parquet_rows("webdev") or _fetch_hf_dataset_api_rows(
            "webdev", stop_after_overall=True, max_rows=100
        )
        webdev_date, webdev_entries = _parse_arena_rows(wd_rows, target_category="overall")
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

    latest_date = max(text_date, webdev_date)
    return {
        "updated_at": latest_date,
        "text_updated_at": text_date,
        "webdev_updated_at": webdev_date,
        "entries": text_overall,
        "webdev": webdev_entries,
        "vision": vision_entries,
    }


def build_composite(boards: dict[str, dict[str, Any]]) -> list[dict[str, Any]]:
    """Align models across 4 live 2026 boards (AA, LMArena Text/WebDev, SEAL HLE, SWE Atlas)."""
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

    arena_text_map: dict[str, dict[str, Any]] = {}
    for e in (boards.get("lmarena_text") or {}).get("entries", []):
        cid = e.get("canonical_id") or canonicalize_model_name(e.get("name", ""))[0]
        elo = _safe_float(e.get("elo"))
        if not cid or elo is None:
            continue
        prev = arena_text_map.get(cid)
        if prev is None or elo > prev["elo"]:
            arena_text_map[cid] = {**e, "canonical_id": cid, "elo": elo}

    webdev_map: dict[str, dict[str, Any]] = {}
    for e in (boards.get("lmarena_webdev") or {}).get("entries", []):
        cid = e.get("canonical_id") or canonicalize_model_name(e.get("name", ""))[0]
        elo = _safe_float(e.get("elo"))
        if not cid or elo is None:
            continue
        prev = webdev_map.get(cid)
        if prev is None or elo > prev["elo"]:
            webdev_map[cid] = {**e, "canonical_id": cid, "elo": elo}

    vision_by_cid: dict[str, float] = {}
    for e in (boards.get("lmarena_vision") or {}).get("entries", []):
        cid = e.get("canonical_id") or canonicalize_model_name(e.get("name", ""))[0]
        elo = _safe_float(e.get("elo"))
        if cid and elo is not None and (cid not in vision_by_cid or elo > vision_by_cid[cid]):
            vision_by_cid[cid] = elo

    hle_map: dict[str, dict[str, Any]] = {}
    for e in (boards.get("seal_hle") or {}).get("entries", []):
        cid = e.get("canonical_id") or canonicalize_model_name(e.get("name", ""))[0]
        sc = _safe_float(e.get("score"))
        if not cid or sc is None:
            continue
        prev = hle_map.get(cid)
        if prev is None or sc > prev["score"]:
            hle_map[cid] = {**e, "canonical_id": cid, "score": sc}

    mc_by_cid: dict[str, float] = {}
    for e in (boards.get("seal_mc") or {}).get("entries", []):
        cid = e.get("canonical_id") or canonicalize_model_name(e.get("name", ""))[0]
        sc = _safe_float(e.get("score"))
        if cid and sc is not None and (cid not in mc_by_cid or sc > mc_by_cid[cid]):
            mc_by_cid[cid] = sc

    swe_map: dict[str, dict[str, Any]] = {}
    for e in (boards.get("swe_atlas") or {}).get("entries", []):
        cid = e.get("canonical_id") or canonicalize_model_name(e.get("name", ""))[0]
        sc = _safe_float(e.get("score"))
        if not cid or sc is None:
            continue
        prev = swe_map.get(cid)
        if prev is None or sc > prev["score"]:
            swe_map[cid] = {**e, "canonical_id": cid, "score": sc}

    aa_norm = normalize_p10_max(
        {k: v["intelligence"] for k, v in aa_map.items()},
        reference_keys=aa_active_cids or None,
    )
    arena_text_norm = normalize_p10_max({k: v["elo"] for k, v in arena_text_map.items()})
    arena_webdev_norm = normalize_p10_max({k: v["elo"] for k, v in webdev_map.items()})
    hle_norm = normalize_p10_max({k: v["score"] for k, v in hle_map.items()})
    swe_norm = normalize_p10_max({k: v["score"] for k, v in swe_map.items()})

    def _rank_map(d: dict[str, float]) -> dict[str, int]:
        return {k: idx for idx, (k, _) in enumerate(sorted(d.items(), key=lambda x: x[1], reverse=True), start=1)}

    aa_ranks = _rank_map({k: v["intelligence"] for k, v in aa_map.items()})
    arena_text_ranks = _rank_map({k: v["elo"] for k, v in arena_text_map.items()})
    arena_webdev_ranks = _rank_map({k: v["elo"] for k, v in webdev_map.items()})
    hle_ranks = _rank_map({k: v["score"] for k, v in hle_map.items()})
    swe_ranks = _rank_map({k: v["score"] for k, v in swe_map.items()})

    all_cids = set(aa_map) | set(arena_text_map) | set(webdev_map) | set(hle_map) | set(swe_map)
    composite: list[dict[str, Any]] = []

    for cid in all_cids:
        board_scores: dict[str, dict[str, Any]] = {}
        weighted_sum = 0.0
        weight_total = 0.0
        tags: list[str] = []

        aa = aa_map.get(cid)
        ar = arena_text_map.get(cid)
        wd = webdev_map.get(cid)
        hl = hle_map.get(cid)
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

        if ar or wd:
            if ar:
                n = arena_text_norm[cid]
                score_val = round(ar["elo"], 1)
                rank_val = arena_text_ranks[cid]
                sub_mode = "text"
            else:
                assert wd is not None
                n = arena_webdev_norm[cid]
                score_val = round(wd["elo"], 1)
                rank_val = arena_webdev_ranks[cid]
                sub_mode = "webdev"
            weighted_sum += n * BOARD_WEIGHTS["lmarena"]
            weight_total += BOARD_WEIGHTS["lmarena"]
            board_scores["lmarena"] = {
                "score": score_val,
                "norm": n,
                "rank": rank_val,
                "sub_mode": sub_mode,
                "ci": (ar or wd).get("ci"),
                "votes": (ar or wd).get("votes"),
                "coding_elo": ar.get("coding_elo") if ar else None,
                "hard_elo": ar.get("hard_elo") if ar else None,
                "webdev_elo": wd["elo"] if wd else None,
                "vision_elo": vision_by_cid.get(cid),
            }

        if hl:
            n = hle_norm[cid]
            weighted_sum += n * BOARD_WEIGHTS["seal_hle"]
            weight_total += BOARD_WEIGHTS["seal_hle"]
            cats: dict[str, float] = {"HLE-Diamond": round(hl["score"], 2)}
            mc_val = hl.get("multichallenge") or mc_by_cid.get(cid)
            if mc_val is not None:
                cats["MultiChallenge"] = round(float(mc_val), 2)
            board_scores["livebench"] = {
                "score": round(hl["score"], 2),
                "norm": n,
                "rank": hle_ranks[cid],
                "categories": cats,
            }

        if sw:
            n = swe_norm[cid]
            weighted_sum += n * BOARD_WEIGHTS["swe_atlas"]
            weight_total += BOARD_WEIGHTS["swe_atlas"]
            board_scores["swebench"] = {
                "score": round(sw["score"], 2),
                "norm": n,
                "rank": swe_ranks[cid],
                "agent_model": sw.get("name") or "",
                "date": sw.get("date") or "",
            }

        if weight_total <= 0:
            continue

        display_name = ""
        if aa:
            display_name = _PAREN_RE.sub("", aa["name"]).strip() or aa["name"]
            if "[non-reasoning]" in cid and "non-reasoning" not in display_name.lower():
                display_name = f"{display_name} (Non-reasoning)"
        elif ar:
            display_name = _PAREN_RE.sub("", ar["name"]).strip() or ar["name"]
        elif wd:
            display_name = _PAREN_RE.sub("", wd["name"]).strip() or wd["name"]
        elif hl:
            display_name = re.sub(r"\b(high|xhigh|max|medium|low)\b", "", hl["name"], flags=re.IGNORECASE).strip()
        elif sw:
            display_name = _PAREN_RE.sub("", sw["name"]).strip()

        vendor = (
            (aa and aa.get("vendor"))
            or (ar and ar.get("vendor"))
            or (wd and wd.get("vendor"))
            or (hl and hl.get("vendor"))
            or (sw and sw.get("vendor"))
            or infer_vendor(display_name)
        )
        if vendor == "Other":
            vendor = infer_vendor(display_name)

        aa_tier = ""
        if aa:
            aa_tier = aa.get("tier") or canonicalize_model_name(aa.get("name", ""))[1]
        release_date = (
            (aa and aa.get("release_date"))
            or (ar and ar.get("publish_date"))
            or (wd and wd.get("publish_date"))
            or (hl and hl.get("date"))
            or (sw and sw.get("date"))
            or ""
        )

        # Pure score-based ranking across fresh official boards; small confidence bonus for multi-board ties
        raw_comp = round(weighted_sum / weight_total, 2)
        is_dep_only = bool(aa.get("deprecated")) if (aa and len(board_scores) == 1) else False

        composite.append(
            {
                "canonical_id": cid,
                "display_name": display_name,
                "vendor": vendor,
                "composite_score": raw_comp,
                "coverage": len(board_scores),
                "deprecated": is_dep_only,
                "aa_deprecated": bool(aa.get("deprecated")) if aa else False,
                "aa_tier": aa_tier,
                "release_date": release_date,
                "tags": list(dict.fromkeys(tags)),
                "boards": board_scores,
            }
        )

    composite.sort(
        key=lambda x: (
            0 if x["deprecated"] else 1,
            1 if x["coverage"] >= 2 else 0,
            x["composite_score"],
            x["coverage"],
        ),
        reverse=True,
    )
    for idx, item in enumerate(composite, start=1):
        item["rank"] = idx
    return composite
