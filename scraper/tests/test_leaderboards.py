import unittest

from scraper.leaderboards import (
    build_composite,
    canonicalize_model_name,
    extract_swebench_base_model,
    infer_vendor,
    normalize_p10_max,
)


class TestLeaderboards(unittest.TestCase):
    def test_canonicalization_merges_effort_but_preserves_tiers(self):
        c1, t1 = canonicalize_model_name("Claude Opus 5.5 (Max, Default Fallback)")
        c2, t2 = canonicalize_model_name("Claude Opus 5.5 (High)")
        c3, _ = canonicalize_model_name("Claude Sonnet 5.5 (High)")
        g1, _ = canonicalize_model_name("Gemini 4 Carbon (High)")
        g2, _ = canonicalize_model_name("Gemini 4 Neon (High)")
        g3, _ = canonicalize_model_name("gemini-4-carbon-preview-20261115")
        nr, _ = canonicalize_model_name("GLM-4.5V (Non-reasoning)")
        rs, _ = canonicalize_model_name("GLM-4.5V")
        c45a, _ = canonicalize_model_name("claude-opus-4-5-20251101-thinking-64k-high-effort")
        c45b, _ = canonicalize_model_name("Claude 4.5 Opus")

        self.assertEqual(c1, c2)
        self.assertIn("max", t1.lower())
        self.assertIn("high", t2.lower())
        self.assertNotEqual(c1, c3)
        self.assertNotEqual(g1, g2)
        self.assertEqual(g1, g3)
        self.assertNotEqual(nr, rs)
        self.assertEqual(c45a, c45b)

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
        self.assertGreater(norm["m8"], norm["mid"])

    def test_composite_separates_single_board_from_multi_board(self):
        boards = {
            "aa": {
                "updated_at": "2026-12-08",
                "entries": [
                    {"name": "Niche King", "vendor": "Other", "intelligence": 60.0, "deprecated": False},
                    {"name": "Gemini 4 Carbon (High)", "vendor": "Google", "intelligence": 55.0, "deprecated": False},
                    {"name": "Claude Opus 5.5 (Max)", "vendor": "Anthropic", "intelligence": 57.0, "deprecated": False},
                    {"name": "Claude Opus 5.5 (High)", "vendor": "Anthropic", "intelligence": 53.0, "deprecated": False},
                    {"name": "Base Model", "vendor": "OpenAI", "intelligence": 30.0, "deprecated": False},
                ],
            },
            "lmarena_text": {
                "updated_at": "2026-12-08",
                "entries": [
                    {"name": "Gemini 4 Carbon (High)", "vendor": "Google", "elo": 1538.0, "rank": 1},
                    {"name": "Claude Opus 5.5 (High)", "vendor": "Anthropic", "elo": 1514.0, "rank": 2},
                    {"name": "Base Model", "vendor": "OpenAI", "elo": 1350.0, "rank": 3},
                ],
            },
            "livebench": {
                "updated_at": "2026-06-25",
                "entries": [
                    {"name": "Claude Opus 5.5 (High)", "vendor": "Anthropic", "global_avg": 82.0},
                    {"name": "Gemini 4 Carbon", "vendor": "Google", "global_avg": 80.0},
                    {"name": "Base Model", "vendor": "OpenAI", "global_avg": 50.0},
                ],
            },
            "swebench": {
                "updated_at": "2026-12-05",
                "entries": [
                    {"agent_model": "live-SWE-agent + Claude Opus 5.5", "base_model": "Claude Opus 5.5", "resolved": 84.0, "date": "2026-12-05"},
                    {"agent_model": "Sonar + Claude Opus 5.5", "base_model": "Claude Opus 5.5", "resolved": 79.0, "date": "2026-12-01"},
                    {"agent_model": "mini-SWE + Base Model", "base_model": "Base Model", "resolved": 55.0, "date": "2026-10-01"},
                ],
            },
        }
        composite = build_composite(boards)
        # Multi-board models MUST precede single-board models even when single-board has 100.0
        niche_idx = next(i for i, m in enumerate(composite) if m["display_name"] == "Niche King")
        gemini_idx = next(i for i, m in enumerate(composite) if "Gemini 4 Carbon" in m["display_name"])
        claude_idx = next(i for i, m in enumerate(composite) if "Claude Opus 5.5" in m["display_name"])

        self.assertLess(claude_idx, niche_idx)
        self.assertLess(gemini_idx, niche_idx)
        self.assertEqual(composite[niche_idx]["coverage"], 1)
        self.assertEqual(composite[claude_idx]["coverage"], 4)
        # AA effort dedup must pick Max (57.0) over High (53.0) and record aa_tier
        self.assertAlmostEqual(composite[claude_idx]["boards"]["aa"]["score"], 57.0, places=2)
        self.assertIn("Max", composite[claude_idx]["aa_tier"])
        # SWE-bench must pick best agent score (84.0) over 79.0
        self.assertAlmostEqual(composite[claude_idx]["boards"]["swebench"]["score"], 84.0, places=2)

    def test_swebench_extracts_base_model_and_vendor(self):
        self.assertEqual(
            extract_swebench_base_model("live-SWE-agent + Claude 4.5 Opus medium (20251101)"),
            "Claude 4.5 Opus",
        )
        self.assertEqual(
            extract_swebench_base_model("Sonar Foundation Agent + Gemini 3 Pro Preview (2025-11-18)"),
            "Gemini 3 Pro",
        )
        self.assertEqual(infer_vendor("Gemini 4 Carbon (High)"), "Google")
        self.assertEqual(infer_vendor("Claude Opus 5.5"), "Anthropic")
        self.assertEqual(infer_vendor("GPT-6 Astra"), "OpenAI")
        self.assertEqual(infer_vendor("DeepSeek-R2"), "DeepSeek")


if __name__ == "__main__":
    unittest.main()
