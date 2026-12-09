import json
import tempfile
import unittest
from pathlib import Path

from scraper.sync_all import run_sync


class TestSyncAll(unittest.TestCase):
    def test_source_failure_carries_forward_previous_data(self):
        with tempfile.TemporaryDirectory() as tmp:
            prev_dir = Path(tmp) / "prev"
            out_dir = Path(tmp) / "out"
            prev_dir.mkdir()
            out_dir.mkdir()

            # Seed prior good snapshot
            prev_lb = {
                "updated_at": "2026-12-08T10:00:00Z",
                "boards_meta": {
                    "aa": {"updated_at": "2026-12-08"},
                    "lmarena": {"updated_at": "2026-12-08"},
                    "livebench": {"updated_at": "2026-06-25"},
                    "swebench": {"updated_at": "2026-12-05"},
                },
                "boards": {
                    "aa": [{"name": "Gemini 4 Argon (High)", "canonical_id": "gemini 4 argon", "vendor": "Google", "intelligence": 52.5, "deprecated": False}],
                    "lmarena_text": [{"name": "Gemini 4 Argon (High)", "canonical_id": "gemini 4 argon", "vendor": "Google", "elo": 1527.0, "rank": 1}],
                    "lmarena_webdev": [],
                    "lmarena_vision": [],
                    "livebench": [{"name": "Old LB Model", "canonical_id": "old lb model", "vendor": "Other", "global_avg": 75.0}],
                    "swebench": [{"agent_model": "Agent + Gemini 4 Argon", "base_model": "Gemini 4 Argon", "canonical_id": "gemini 4 argon", "vendor": "Google", "resolved": 78.0, "date": "2026-12-05"}],
                },
            }
            prev_news = {
                "updated_at": "2026-12-08T10:00:00Z",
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
                        "published_at": "2026-12-09T09:00:00Z",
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
                        "published_at": "2026-12-09T08:00:00Z",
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
                    "entries": [{"name": "Gemini 4 Argon (High)", "canonical_id": "gemini 4 argon", "vendor": "Google", "intelligence": 53.0, "deprecated": False}],
                }

            def ok_arena():
                return {
                    "updated_at": "2026-12-09",
                    "entries": [{"name": "Gemini 4 Argon (High)", "canonical_id": "gemini 4 argon", "vendor": "Google", "elo": 1530.0, "rank": 1}],
                    "webdev": [],
                    "vision": [],
                }

            def ok_swe():
                return {
                    "updated_at": "2026-12-09",
                    "entries": [{"agent_model": "Agent + Gemini 4 Argon", "base_model": "Gemini 4 Argon", "canonical_id": "gemini 4 argon", "vendor": "Google", "resolved": 79.0, "date": "2026-12-09"}],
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
                        "published_at": "2026-12-09T11:00:00Z",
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
                    "livebench": fail_board,
                    "swebench": ok_swe,
                },
                news_sources=fake_news_sources,
                news_fetcher=fake_fetch_news,
            )

            meta = json.loads((out_dir / "meta.json").read_text(encoding="utf-8"))
            lb_out = json.loads((out_dir / "leaderboards.json").read_text(encoding="utf-8"))
            news_out = json.loads((out_dir / "news.json").read_text(encoding="utf-8"))

            # LiveBench failed -> carried forward previous entry & marked cached_fallback
            self.assertEqual(meta["leaderboards"]["livebench"]["status"], "cached_fallback")
            self.assertEqual(len(lb_out["boards"]["livebench"]), 1)
            self.assertEqual(lb_out["boards"]["livebench"][0]["name"], "Old LB Model")
            self.assertEqual(meta["leaderboards"]["aa"]["status"], "ok")
            self.assertGreaterEqual(len(lb_out["composite"]), 1)

            # Failing & empty news sources carried forward prior items instead of wiping
            self.assertEqual(meta["news_sources"]["src_fail"]["status"], "cached_fallback")
            self.assertEqual(meta["news_sources"]["src_empty"]["status"], "cached_fallback")
            self.assertEqual(meta["news_sources"]["src_ok"]["status"], "ok")
            news_ids = {x["id"] for x in news_out["items"]}
            self.assertEqual(news_ids, {"fresh_1", "prev_1", "prev_empty"})


if __name__ == "__main__":
    unittest.main()
