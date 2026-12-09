"""Fault-isolated sync orchestrator for AI Pulse leaderboards and daily AI news."""

from __future__ import annotations

import argparse
import concurrent.futures
import json
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Callable

from scraper.leaderboards import (
    build_composite,
    fetch_aa_board,
    fetch_lmarena_board,
    fetch_seal_hle_board,
    fetch_swe_atlas_board,
)
from scraper.news import NEWS_SOURCES, fetch_single_news_source, merge_and_dedupe_news
from scraper.translator import pretranslate_news_items


def _utc_now_iso() -> str:
    return datetime.now(timezone.utc).replace(microsecond=0).isoformat().replace("+00:00", "Z")


def _load_json_safe(path: Path) -> dict[str, Any]:
    if not path.is_file():
        return {}
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except Exception:
        return {}


def _write_compact_json(path: Path, payload: dict[str, Any]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(
        json.dumps(payload, ensure_ascii=False, separators=(",", ":")),
        encoding="utf-8",
    )


def run_sync(
    out_dir: str | Path,
    prev_dir: str | Path | None = None,
    skip_translate: bool = False,
    max_new_translations: int = 55,
    board_fetchers: dict[str, Callable[[], dict[str, Any]]] | None = None,
    news_sources: list[dict[str, Any]] | None = None,
    news_fetcher: Callable[[dict[str, Any]], list[dict[str, Any]]] | None = None,
) -> dict[str, Any]:
    out_path = Path(out_dir)
    prev_path = Path(prev_dir) if prev_dir else None
    out_path.mkdir(parents=True, exist_ok=True)

    prev_lb = _load_json_safe(prev_path / "leaderboards.json") if prev_path else {}
    prev_news = _load_json_safe(prev_path / "news.json") if prev_path else {}
    prev_boards = prev_lb.get("boards") or {}
    prev_boards_meta = prev_lb.get("boards_meta") or {}
    prev_news_items: list[dict[str, Any]] = list(prev_news.get("items") or [])
    prev_news_by_src: dict[str, list[dict[str, Any]]] = {}
    for it in prev_news_items:
        sid = str(it.get("source_id") or "")
        if sid:
            prev_news_by_src.setdefault(sid, []).append(it)

    now_iso = _utc_now_iso()

    # --- 1. Leaderboards (concurrent + isolated per board) ---
    fetchers = board_fetchers or {
        "aa": fetch_aa_board,
        "lmarena": fetch_lmarena_board,
        "seal_hle": fetch_seal_hle_board,
        "swe_atlas": fetch_swe_atlas_board,
    }
    lb_meta_report: dict[str, dict[str, Any]] = {}
    boards_meta: dict[str, dict[str, Any]] = {}
    raw_boards: dict[str, dict[str, Any]] = {}

    def _run_one_board(
        item: tuple[str, Callable[[], dict[str, Any]]]
    ) -> tuple[str, dict[str, Any] | None, str | None]:
        bname, fn = item
        try:
            res = fn()
            if not list(res.get("entries") or []):
                return bname, None, "empty entries"
            return bname, res, None
        except Exception as err:
            return bname, None, str(err)[:160]

    with concurrent.futures.ThreadPoolExecutor(max_workers=4) as bpool:
        board_results = list(bpool.map(_run_one_board, fetchers.items()))

    for bname, res, err in board_results:
        if res is not None:
            entries = list(res.get("entries") or [])
            updated_at = str(res.get("updated_at") or "")
            if bname == "lmarena":
                raw_boards["lmarena_text"] = {"updated_at": updated_at, "entries": entries}
                raw_boards["lmarena_webdev"] = {
                    "updated_at": str(res.get("webdev_updated_at") or updated_at),
                    "entries": list(res.get("webdev") or prev_boards.get("lmarena_webdev") or []),
                }
                raw_boards["lmarena_vision"] = {
                    "updated_at": updated_at,
                    "entries": list(res.get("vision") or prev_boards.get("lmarena_vision") or []),
                }
            elif bname == "seal_hle":
                raw_boards["seal_hle"] = {"updated_at": updated_at, "entries": entries}
                raw_boards["seal_mc"] = {
                    "updated_at": updated_at,
                    "entries": list(res.get("multichallenge") or prev_boards.get("seal_mc") or []),
                }
            else:
                raw_boards[bname] = {"updated_at": updated_at, "entries": entries}

            boards_meta[bname] = {"updated_at": updated_at, "count": len(entries)}
            lb_meta_report[bname] = {
                "status": "ok",
                "count": len(entries),
                "source_updated_at": updated_at,
            }
        else:
            prev_updated = str((prev_boards_meta.get(bname) or {}).get("updated_at") or "")
            if bname == "lmarena":
                fallback_entries = list(prev_boards.get("lmarena_text") or [])
                raw_boards["lmarena_text"] = {"updated_at": prev_updated, "entries": fallback_entries}
                raw_boards["lmarena_webdev"] = {
                    "updated_at": prev_updated,
                    "entries": list(prev_boards.get("lmarena_webdev") or []),
                }
                raw_boards["lmarena_vision"] = {
                    "updated_at": prev_updated,
                    "entries": list(prev_boards.get("lmarena_vision") or []),
                }
            elif bname == "seal_hle":
                fallback_entries = list(prev_boards.get("seal_hle") or prev_boards.get("livebench") or [])
                raw_boards["seal_hle"] = {"updated_at": prev_updated, "entries": fallback_entries}
                raw_boards["seal_mc"] = {
                    "updated_at": prev_updated,
                    "entries": list(prev_boards.get("seal_mc") or []),
                }
            elif bname == "swe_atlas":
                fallback_entries = list(prev_boards.get("swe_atlas") or prev_boards.get("swebench") or [])
                raw_boards["swe_atlas"] = {"updated_at": prev_updated, "entries": fallback_entries}
            else:
                fallback_entries = list(prev_boards.get(bname) or [])
                raw_boards[bname] = {"updated_at": prev_updated, "entries": fallback_entries}

            status = "cached_fallback" if fallback_entries else "error"
            boards_meta[bname] = {"updated_at": prev_updated, "count": len(fallback_entries)}
            lb_meta_report[bname] = {
                "status": status,
                "count": len(fallback_entries),
                "source_updated_at": prev_updated,
                "error": err or "failed",
            }

    # Mirror board meta under legacy keys too so v1.0.0 and v1.1.0 both parse cleanly
    if "seal_hle" in boards_meta:
        boards_meta["livebench"] = boards_meta["seal_hle"]
    if "swe_atlas" in boards_meta:
        boards_meta["swebench"] = boards_meta["swe_atlas"]

    composite_all = build_composite(raw_boards)
    composite_trimmed = composite_all[:220]
    for idx, m in enumerate(composite_trimmed, start=1):
        m["rank"] = idx
    multi_count = sum(1 for m in composite_trimmed if m["coverage"] >= 2)

    aa_entries = (raw_boards.get("aa") or {}).get("entries") or []
    aa_active = [e for e in aa_entries if not e.get("deprecated")][:220]
    aa_dep = [e for e in aa_entries if e.get("deprecated")][:40]
    aa_compact = sorted(aa_active + aa_dep, key=lambda x: x.get("intelligence", 0), reverse=True)
    for idx, e in enumerate(aa_compact, start=1):
        e["rank"] = idx

    # Format SEAL HLE & SWE Atlas rows compatible with SingleBoardRow in Android client
    seal_hle_rows = []
    for idx, e in enumerate(((raw_boards.get("seal_hle") or {}).get("entries") or [])[:80], start=1):
        cats = {"HLE-Diamond": e.get("score", 0.0)}
        if e.get("multichallenge") is not None:
            cats["MultiChallenge"] = e["multichallenge"]
        seal_hle_rows.append(
            {
                "rank": idx,
                "canonical_id": e.get("canonical_id", ""),
                "name": e.get("name", ""),
                "vendor": e.get("vendor", "Other"),
                "global_avg": e.get("score", 0.0),
                "score": e.get("score", 0.0),
                "ci": e.get("ci"),
                "date": e.get("date", ""),
                "categories": cats,
            }
        )

    seal_mc_rows = []
    for idx, e in enumerate(((raw_boards.get("seal_mc") or {}).get("entries") or [])[:80], start=1):
        seal_mc_rows.append(
            {
                "rank": idx,
                "canonical_id": e.get("canonical_id", ""),
                "name": e.get("name", ""),
                "vendor": e.get("vendor", "Other"),
                "global_avg": e.get("score", 0.0),
                "score": e.get("score", 0.0),
                "ci": e.get("ci"),
                "date": e.get("date", ""),
                "categories": {"MultiChallenge": e.get("score", 0.0)},
            }
        )

    swe_atlas_rows = []
    for idx, e in enumerate(((raw_boards.get("swe_atlas") or {}).get("entries") or [])[:80], start=1):
        swe_atlas_rows.append(
            {
                "rank": idx,
                "canonical_id": e.get("canonical_id", ""),
                "agent_model": e.get("name", ""),
                "base_model": e.get("name", ""),
                "vendor": e.get("vendor", "Other"),
                "resolved": e.get("score", 0.0),
                "score": e.get("score", 0.0),
                "date": e.get("date", ""),
                "open_weights": False,
            }
        )

    leaderboards_payload = {
        "updated_at": now_iso,
        "boards_meta": boards_meta,
        "composite": composite_trimmed,
        "boards": {
            "aa": aa_compact,
            "lmarena_text": ((raw_boards.get("lmarena_text") or {}).get("entries") or [])[:160],
            "lmarena_webdev": ((raw_boards.get("lmarena_webdev") or {}).get("entries") or [])[:80],
            "lmarena_vision": ((raw_boards.get("lmarena_vision") or {}).get("entries") or [])[:80],
            "livebench": seal_hle_rows,
            "seal_hle": seal_hle_rows,
            "seal_mc": seal_mc_rows,
            "swebench": swe_atlas_rows,
            "swe_atlas": swe_atlas_rows,
        },
    }

    # --- 2. News sources (concurrent + isolated per source) ---
    sources = news_sources if news_sources is not None else NEWS_SOURCES
    nfetch = news_fetcher or fetch_single_news_source
    news_meta_report: dict[str, dict[str, Any]] = {}
    collected_news: list[dict[str, Any]] = []

    def _run_one_source(src: dict[str, Any]) -> tuple[dict[str, Any], list[dict[str, Any]] | None, str | None]:
        try:
            items = nfetch(src)
            if not items:
                return src, None, "empty items"
            return src, items, None
        except Exception as err:
            return src, None, str(err)[:160]

    with concurrent.futures.ThreadPoolExecutor(max_workers=6) as pool:
        results = list(pool.map(_run_one_source, sources))

    for src, items, err in results:
        sid = src["id"]
        if items:
            collected_news.extend(items)
            newest_pub = max((str(x.get("published_at") or "") for x in items), default="")
            news_meta_report[sid] = {
                "name": src["name"],
                "category": src["category"],
                "status": "ok",
                "count": len(items),
                "source_updated_at": newest_pub,
            }
        else:
            fallback = prev_news_by_src.get(sid) or []
            collected_news.extend(fallback)
            newest_pub = max((str(x.get("published_at") or "") for x in fallback), default="")
            news_meta_report[sid] = {
                "name": src["name"],
                "category": src["category"],
                "status": "cached_fallback" if fallback else "error",
                "count": len(fallback),
                "source_updated_at": newest_pub,
                "error": err or "empty",
            }

    merged_news = merge_and_dedupe_news(collected_news, max_days=7, max_items=150)

    # --- 3. Incremental free pre-translation ---
    if not skip_translate:
        merged_news, tx_stats = pretranslate_news_items(
            merged_news,
            previous_items=prev_news_items,
            max_new_translations=max_new_translations,
        )
    else:
        merged_news, tx_stats = pretranslate_news_items(
            merged_news,
            previous_items=prev_news_items,
            max_new_translations=0,
        )

    news_payload = {
        "updated_at": now_iso,
        "items": merged_news,
    }

    meta_payload = {
        "schema_version": 2,
        "generated_at": now_iso,
        "leaderboards": lb_meta_report,
        "news_sources": news_meta_report,
        "counts": {
            "composite_models": len(composite_trimmed),
            "multi_board_models": multi_count,
            "news_items": len(merged_news),
        },
        "translation_stats": tx_stats,
    }

    _write_compact_json(out_path / "leaderboards.json", leaderboards_payload)
    _write_compact_json(out_path / "news.json", news_payload)
    _write_compact_json(out_path / "meta.json", meta_payload)
    return meta_payload


def main() -> None:
    parser = argparse.ArgumentParser(description="Sync AI Pulse leaderboards and daily AI news.")
    parser.add_argument("--out-dir", required=True, help="Output directory for JSON files")
    parser.add_argument("--prev-dir", default=None, help="Previous JSON directory for cache & fallback")
    parser.add_argument("--skip-translate", action="store_true", help="Skip live free pre-translation")
    parser.add_argument("--max-translate", type=int, default=55, help="Max new EN items to pre-translate")
    args = parser.parse_args()

    meta = run_sync(
        out_dir=args.out_dir,
        prev_dir=args.prev_dir,
        skip_translate=args.skip_translate,
        max_new_translations=args.max_translate,
    )
    print(json.dumps(meta, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
