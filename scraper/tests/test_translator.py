import unittest

from scraper.translator import chunk_text, pretranslate_news_items, translate_with_providers


class TestTranslator(unittest.TestCase):
    def test_chunk_text_respects_limit_and_boundaries(self):
        para = "OpenAI and Google DeepMind released new models with improved coding scores. "
        long_text = "\n\n".join([para * 6, para * 6, para * 4])
        chunks = chunk_text(long_text, max_len=450)
        self.assertGreaterEqual(len(chunks), 3)
        for c in chunks:
            self.assertLessEqual(len(c), 450)
        # Ensure content is preserved
        self.assertIn("Google DeepMind", " ".join(chunks))

    def test_fallback_chunking_cache_and_preserve_original(self):
        # 1. Primary 429 fails -> falls back to secondary
        calls = []

        def primary_fail(txt: str) -> str | None:
            calls.append(("primary", txt))
            raise RuntimeError("HTTP 429 Too Many Requests")

        def secondary_ok(txt: str) -> str | None:
            calls.append(("secondary", txt))
            return f"译:{txt[:12]}"

        res = translate_with_providers("Hello AI benchmark world.", [primary_fail, secondary_ok])
        self.assertIsNotNone(res)
        assert res is not None
        self.assertTrue(res.startswith("译:"))
        self.assertEqual(calls[0][0], "primary")
        self.assertEqual(calls[1][0], "secondary")

        # 2. Cross-run cache reuse -> translator_fn called 0 times for unchanged cached item
        cached_item = {
            "id": "item_cached",
            "lang": "en",
            "title": "Gemini 4 launches",
            "title_zh": "Gemini 4 发布",
            "summary": "Big update to Gemini.",
            "summary_zh": "Gemini 重大更新。",
            "content": "Full English body here.",
            "content_zh": "完整中文正文。",
        }
        new_item_unchanged = {
            "id": "item_cached",
            "lang": "en",
            "title": "Gemini 4 launches",
            "title_zh": "",
            "summary": "Big update to Gemini.",
            "summary_zh": "",
            "content": "Full English body here.",
            "content_zh": "",
        }
        new_item_failing = {
            "id": "item_fail",
            "lang": "en",
            "title": "Claude 5.5 details",
            "title_zh": "",
            "summary": "Details about Claude.",
            "summary_zh": "",
            "content": "Original English content must never be overwritten.",
            "content_zh": "",
        }
        zh_item = {
            "id": "item_zh",
            "lang": "zh",
            "title": "量子位中文新闻",
            "title_zh": "",
            "summary": "中文摘要",
            "summary_zh": "",
            "content": "中文正文",
            "content_zh": "",
        }

        called_texts: list[str] = []

        def failing_translator(txt: str) -> str | None:
            called_texts.append(txt)
            return None

        updated, stats = pretranslate_news_items(
            [new_item_unchanged, new_item_failing, zh_item],
            previous_items=[cached_item],
            max_new_translations=20,
            translator_fn=failing_translator,
        )
        by_id = {x["id"]: x for x in updated}
        # Cached item reused all zh fields without calling translator
        self.assertEqual(by_id["item_cached"]["title_zh"], "Gemini 4 发布")
        self.assertEqual(by_id["item_cached"]["summary_zh"], "Gemini 重大更新。")
        self.assertEqual(by_id["item_cached"]["content_zh"], "完整中文正文。")
        self.assertEqual(stats["reused"], 1)
        # Failing item preserved original English untouched and left *_zh empty
        self.assertEqual(by_id["item_fail"]["title"], "Claude 5.5 details")
        self.assertEqual(by_id["item_fail"]["content"], "Original English content must never be overwritten.")
        self.assertEqual(by_id["item_fail"]["title_zh"], "")
        # Chinese item never sent to translator
        self.assertTrue(all("量子位" not in t for t in called_texts))


if __name__ == "__main__":
    unittest.main()
