from datetime import datetime, timedelta, timezone
import json
import tempfile
import unittest
from pathlib import Path

from scraper.sync_all import run_sync


class TestSyncAll(unittest.TestCase):
    def test_source_failure_carries_forward_previous_data(self):
        now = datetime.now(timezone.utc).replace(microsecond=0)
        iso = lambda dt: dt.isoformat().replace("+00:00", "Z")
        prev_updated = iso(now - timedelta(days=1))
        prev_1_pub = iso(now - timedelta(hours=5))
        prev_empty_pub = iso(now - timedelta(hours=6))
        fresh_1_pub = iso(now - timedelta(hours=1))

        with tempfile.TemporaryDirectory() as tmp:
            prev_dir = Path(tmp) / "prev"
            out_dir = Path(tmp) / "out"
            prev_dir.mkdir()
            out_dir.mkdir()

            prev_lb = {
                "updated_at": "2026-12-08T10:00:00Z",
                "boards_meta": {
                    "aa": {"updated_at": "2026-12-08"},
                    "lmarena": {"updated_at": "2026-12-08"},
                    "seal_hle": {"updated_at": "2026-11-24"},
                    "swe_atlas": {"updated_at": "2026-11-23"},
                },
                "boards": {
                    "aa": [{"name": "Gemini 4 Neon (Xhigh)", "canonical_id": "gemini 4 neon", "vendor": "Google", "intelligence": 61.5, "deprecated": False}],
                    "lmarena_text": [{"name": "Gemini 4 Neon (High)", "canonical_id": "gemini 4 neon", "vendor": "Google", "elo": 1522.9, "rank": 1}],
                    "lmarena_webdev": [],
                    "lmarena_vision": [],
                    "seal_hle": [{"name": "Old SEAL Model", "canonical_id": "old seal model", "vendor": "Other", "score": 65.0}],
                    "swe_atlas": [{"name": "Gemini 4 Neon (Antigravity CLI)", "canonical_id": "gemini 4 neon", "vendor": "Google", "score": 72.0, "date": "2026-11-23"}],
                },
            }
            prev_news = {
                "updated_at": prev_updated,
                "items": [
                    {
                        "id": "prev_1",
                        "title": "Cached Good News",
                        "title_zh": "缓存的好新闻",
                        "summary": "Saved summary",
                        "summary_zh": "缓存摘要",
                        "content": "Saved body",
                        "content_zh": "缓存正文",
                        "url": "https://example.com/cached",
                        "source_id": "src_fail",
                        "source_name": "Failing Source",
                        "category": "digest",
                        "lang": "en",
                        "published_at": prev_1_pub,
                        "tags": [],
                    },
                    {
                        "id": "prev_empty",
                        "title": "Empty Fallback News",
                        "title_zh": "",
                        "summary": "Keep me",
                        "summary_zh": "",
                        "content": "Keep me",
                        "content_zh": "",
                        "url": "https://example.com/empty",
                        "source_id": "src_empty",
                        "source_name": "Empty Source",
                        "category": "cn",
                        "lang": "zh",
                        "published_at": prev_empty_pub,
                        "tags": [],
                    },
                ],
            }
            (prev_dir / "leaderboards.json").write_text(json.dumps(prev_lb), encoding="utf-8")
            (prev_dir / "news.json").write_text(json.dumps(prev_news), encoding="utf-8")

            def fail_board():
                raise RuntimeError("Upstream 503")

            def ok_aa():
                return {
                    "updated_at": "2026-12-09",
                    "entries": [{"name": "Gemini 4 Neon (Xhigh)", "canonical_id": "gemini 4 neon", "vendor": "Google", "intelligence": 61.6, "deprecated": False}],
                }

            def ok_arena():
                return {
                    "updated_at": "2026-12-08",
                    "entries": [{"name": "Gemini 4 Neon (High)", "canonical_id": "gemini 4 neon", "vendor": "Google", "elo": 1522.9, "rank": 1}],
                    "webdev": [],
                    "vision": [],
                }

            def ok_swe():
                return {
                    "updated_at": "2026-11-23",
                    "entries": [{"name": "Gemini 4 Neon (Antigravity CLI)", "canonical_id": "gemini 4 neon", "vendor": "Google", "score": 72.0, "date": "2026-11-23"}],
                }

            fake_news_sources = [
                {"id": "src_ok", "name": "Healthy Source", "category": "labs", "lang": "en"},
                {"id": "src_fail", "name": "Failing Source", "category": "digest", "lang": "en"},
                {"id": "src_empty", "name": "Empty Source", "category": "cn", "lang": "zh"},
            ]

            def fake_fetch_news(src):
                if src["id"] == "src_fail":
                    raise RuntimeError("Timeout")
                if src["id"] == "src_empty":
                    return []
                return [
                    {
                        "id": "fresh_1",
                        "title": "Fresh AI Paper",
                        "title_zh": "",
                        "summary": "Fresh abstract",
                        "summary_zh": "",
                        "content": "Fresh abstract",
                        "content_zh": "",
                        "url": "https://example.com/fresh",
                        "source_id": "src_ok",
                        "source_name": "Healthy Source",
                        "category": "labs",
                        "lang": "en",
                        "published_at": fresh_1_pub,
                        "tags": [],
                    }
                ]

            run_sync(
                out_dir=out_dir,
                prev_dir=prev_dir,
                skip_translate=True,
                board_fetchers={
                    "aa": ok_aa,
                    "lmarena": ok_arena,
                    "seal_hle": fail_board,
                    "swe_atlas": ok_swe,
                },
                news_sources=fake_news_sources,
                news_fetcher=fake_fetch_news,
            )

            meta = json.loads((out_dir / "meta.json").read_text(encoding="utf-8"))
            lb_out = json.loads((out_dir / "leaderboards.json").read_text(encoding="utf-8"))
            news_out = json.loads((out_dir / "news.json").read_text(encoding="utf-8"))

            self.assertEqual(meta["leaderboards"]["seal_hle"]["status"], "cached_fallback")
            self.assertEqual(len(lb_out["boards"]["seal_hle"]), 1)
            self.assertEqual(lb_out["boards"]["seal_hle"][0]["name"], "Old SEAL Model")
            self.assertEqual(meta["leaderboards"]["aa"]["status"], "ok")
            self.assertGreaterEqual(len(lb_out["composite"]), 1)

            self.assertEqual(meta["news_sources"]["src_fail"]["status"], "cached_fallback")
            self.assertEqual(meta["news_sources"]["src_empty"]["status"], "cached_fallback")
            self.assertEqual(meta["news_sources"]["src_ok"]["status"], "ok")
            news_ids = {x["id"] for x in news_out["items"]}
            self.assertEqual(news_ids, {"fresh_1", "prev_1", "prev_empty"})


if __name__ == "__main__":
    unittest.main()
