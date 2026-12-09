import json
import unittest

from scraper.leaderboards import (
    build_composite,
    canonicalize_model_name,
    infer_vendor,
    normalize_p10_max,
    parse_aa_official_html,
    parse_seal_leaderboard_html,
)


class TestLeaderboards(unittest.TestCase):
    def test_canonicalization_merges_effort_and_harness_but_preserves_tiers(self):
        c1, t1 = canonicalize_model_name("Claude Opus 5.5 (Max, Default Fallback)")
        c2, t2 = canonicalize_model_name("Claude Opus 5.5 (High)")
        c3, _ = canonicalize_model_name("Claude Sonnet 5.5 (High)")
        g1, _ = canonicalize_model_name("Gemini 4 Carbon (High)")
        g2, _ = canonicalize_model_name("Gemini 4 Neon (High)")
        g3, _ = canonicalize_model_name("Gemini 4 Neon (Antigravity CLI) xhigh")
        f1, _ = canonicalize_model_name("Claude Fable 5.2 (Max, Default Fallback)")
        f2, _ = canonicalize_model_name("Claude Fable 5.2 (Claude Code) max")
        f3, _ = canonicalize_model_name("Fable-5.2")
        gpt1, _ = canonicalize_model_name("GPT-6.2 Astra (Max)")
        gpt2, _ = canonicalize_model_name("GPT 6.2 Astra (Codex) max")
        nr, _ = canonicalize_model_name("GLM-4.5V (Non-reasoning)")
        rs, _ = canonicalize_model_name("GLM-4.5V")

        self.assertEqual(c1, c2)
        self.assertIn("max", t1.lower())
        self.assertIn("high", t2.lower())
        self.assertNotEqual(c1, c3)
        self.assertNotEqual(g1, g2)
        self.assertEqual(g2, g3)
        self.assertEqual(f1, f2)
        self.assertEqual(f1, f3)
        self.assertEqual(gpt1, gpt2)
        self.assertNotEqual(nr, rs)

    def test_parse_aa_official_html_extracts_live_models(self):
        sample_obj = {
            "id": "m1",
            "release": {"slug": "gemini-4-neon", "name": "Gemini 4 Neon"},
            "name": "Gemini 4 Neon (Xhigh)",
            "suffix": "Xhigh",
            "deprecated": False,
            "isReasoning": True,
            "isOpenWeights": False,
            "modelCreatorName": "Google",
            "contextWindowTokens": 1000000,
            "intelligenceIndex": 61.55,
            "omniscience": 64.2,
            "scores": {
                "frontiercode-2-0": 0.78,
                "terminalbench-4-1": 0.71,
                "hle-diamond": 0.65,
                "humanitys-last-exam": 0.58,
                "scicode": 0.52,
            },
            "price1mInputTokens": 2.0,
            "price1mOutputTokens": 12.0,
            "outputSpeed": 62.5,
        }
        payload = json.dumps(json.dumps([sample_obj]))
        html = f"<script>self.__next_f.push([1,{payload}])</script>"
        entries = parse_aa_official_html(html)
        self.assertEqual(len(entries), 1)
        self.assertEqual(entries[0]["canonical_id"], "gemini 4 neon")
        self.assertEqual(entries[0]["vendor"], "Google")
        self.assertAlmostEqual(entries[0]["intelligence"], 61.55, places=2)
        self.assertAlmostEqual(entries[0]["coding"], 78.0, places=1)
        self.assertAlmostEqual(entries[0]["agentic"], 71.0, places=1)
        self.assertAlmostEqual(entries[0]["price_blended"], 4.5, places=2)

    def test_parse_seal_leaderboard_html_extracts_entries(self):
        seal_obj = {
            "leaderboardTitle": "HLE Diamond",
            "variants": [
                {
                    "key": "default",
                    "entries": [
                        {"model": "Claude Fable 5.2 high", "rank": 1, "score": 72.4, "company": "anthropic", "createdAt": "2026-11-11T00:00:00Z"},
                        {"model": "GPT 6.2 Astra high", "rank": 2, "score": 66.9, "company": "openai", "createdAt": "2026-11-19T00:00:00Z"},
                    ],
                }
            ],
        }
        payload = json.dumps(json.dumps(seal_obj))
        html = f"<script>self.__next_f.push([1,{payload}])</script>"
        res = parse_seal_leaderboard_html(html)
        self.assertEqual(res["updated_at"], "2026-11-19")
        self.assertEqual(len(res["entries"]), 2)
        self.assertEqual(res["entries"][0]["canonical_id"], "claude fable 5.2")
        self.assertEqual(res["entries"][1]["canonical_id"], "gpt-6.2 astra")

    def test_p10_max_normalization_bounds(self):
        scores = {
            "top": 100.0,
            "mid": 80.0,
            "low": 60.0,
            "p10_like": 50.0,
            "outlier": 5.0,
            "m5": 70.0,
            "m6": 75.0,
            "m7": 85.0,
            "m8": 90.0,
            "m9": 95.0,
        }
        norm = normalize_p10_max(scores)
        self.assertAlmostEqual(norm["top"], 100.0, places=2)
        self.assertEqual(norm["outlier"], 0.0)
        self.assertGreater(norm["m9"], norm["m8"])

    def test_composite_fuses_4_fresh_boards_and_keeps_new_flagships(self):
        boards = {
            "aa": {
                "updated_at": "2026-12-09",
                "entries": [
                    {"name": "Claude Fable 5.2 (Max)", "vendor": "Anthropic", "intelligence": 64.8, "deprecated": False},
                    {"name": "GPT-6.2 Astra (Max)", "vendor": "OpenAI", "intelligence": 62.2, "deprecated": False},
                    {"name": "Gemini 4 Neon (Xhigh)", "vendor": "Google", "intelligence": 61.6, "deprecated": False},
                    {"name": "Base Model", "vendor": "Other", "intelligence": 25.0, "deprecated": False},
                ],
            },
            "lmarena_text": {
                "updated_at": "2026-11-22",
                "entries": [
                    {"name": "Gemini 4 Neon (High)", "vendor": "Google", "elo": 1522.9, "rank": 1},
                    {"name": "Base Model", "vendor": "Other", "elo": 1350.0, "rank": 2},
                ],
            },
            "lmarena_webdev": {
                "updated_at": "2026-12-08",
                "entries": [
                    {"name": "Claude Fable 5.2 (xHigh)", "vendor": "Anthropic", "elo": 1817.2, "rank": 1},
                    {"name": "Base Model", "vendor": "Other", "elo": 1400.0, "rank": 2},
                ],
            },
            "seal_hle": {
                "updated_at": "2026-11-24",
                "entries": [
                    {"name": "Claude Fable 5.2 high", "vendor": "Anthropic", "score": 72.4},
                    {"name": "GPT 6.2 Astra high", "vendor": "OpenAI", "score": 66.9},
                    {"name": "Gemini 4 Neon high", "vendor": "Google", "score": 65.3},
                    {"name": "Base Model", "vendor": "Other", "score": 15.0},
                ],
            },
            "swe_atlas": {
                "updated_at": "2026-11-23",
                "entries": [
                    {"name": "Claude Fable 5.2 (Claude Code) max", "vendor": "Anthropic", "score": 80.55},
                    {"name": "Gemini 4 Neon (Antigravity CLI) xhigh", "vendor": "Google", "score": 72.01},
                    {"name": "Base Model", "vendor": "Other", "score": 40.0},
                ],
            },
        }
        comp = build_composite(boards)
        by_cid = {m["canonical_id"]: m for m in comp}
        # Claude Fable 5.2 bridges AA + Arena WebDev + SEAL HLE + SWE Atlas -> 4/4 coverage!
        self.assertEqual(by_cid["claude fable 5.2"]["coverage"], 4)
        self.assertEqual(by_cid["gemini 4 neon"]["coverage"], 4)
        self.assertEqual(by_cid["gpt-6.2 astra"]["coverage"], 2)
        self.assertEqual(comp[0]["canonical_id"], "claude fable 5.2")
        self.assertEqual(infer_vendor("Qwen4 Max"), "Qwen")
        self.assertEqual(infer_vendor("MiniMax-M4"), "MiniMax")


if __name__ == "__main__":
    unittest.main()
