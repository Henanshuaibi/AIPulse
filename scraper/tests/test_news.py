import unittest
from datetime import datetime, timedelta, timezone

from scraper.news import (
    clean_html_to_text,
    detect_lang,
    is_ai_relevant,
    make_summary,
    merge_and_dedupe_news,
    parse_aibase_daily_page,
    parse_feed_xml,
)


class TestNews(unittest.TestCase):
    def test_clean_html_caps_length_and_deduplicates(self):
        big_para = "<p>Gemini 4 &amp; Claude&#8217;s new reasoning benchmark results.</p>"
        raw_html = (
            "<html><head><style>body{color:red}</style></head><body>"
            "<script>alert('xss')</script>"
            "<h2>Today&#8217;s Highlights</h2>"
            "<ul><li>First bullet about OpenAI</li><li>Second bullet about DeepSeek</li></ul>"
            + (big_para * 400)
            + "</body></html>"
        )
        cleaned = clean_html_to_text(raw_html, max_chars=2500)
        self.assertLessEqual(len(cleaned), 2500)
        self.assertNotIn("<script", cleaned.lower())
        self.assertNotIn("alert('xss')", cleaned)
        self.assertNotIn("<p>", cleaned)
        self.assertIn("Gemini 4 & Claude’s", cleaned.replace("'", "’"))
        self.assertIn("First bullet about OpenAI", cleaned)

        summary = make_summary(cleaned, max_chars=240)
        self.assertLessEqual(len(summary), 240)
        self.assertTrue(len(summary) > 20)

        now = datetime.now(timezone.utc)
        old = (now - timedelta(days=10)).isoformat()
        recent = (now - timedelta(hours=2)).isoformat()
        items = [
            {
                "id": "a1",
                "title": "Google launches Gemini 4",
                "url": "https://example.com/post/1?utm_source=twitter&ref=abc",
                "published_at": recent,
                "source_id": "s1",
            },
            {
                "id": "a2",
                "title": "Google launches Gemini 4",
                "url": "https://example.com/post/1",
                "published_at": recent,
                "source_id": "s2",
            },
            {
                "id": "a3",
                "title": "Old news from 10 days ago",
                "url": "https://example.com/old",
                "published_at": old,
                "source_id": "s1",
            },
        ]
        merged = merge_and_dedupe_news(items, max_days=7, max_items=150)
        self.assertEqual(len(merged), 1)
        self.assertEqual(merged[0]["title"], "Google launches Gemini 4")

    def test_ai_relevance_filter(self):
        self.assertTrue(is_ai_relevant("Gemini 4 Carbon tops LMArena leaderboard", ""))
        self.assertTrue(is_ai_relevant("DeepSeek-R2 open weights released", ""))
        self.assertTrue(is_ai_relevant("字节跳动发布全新大模型与 Agent 框架", ""))
        self.assertFalse(is_ai_relevant("New coffee shop opens in downtown Seattle", "Best espresso"))
        self.assertFalse(is_ai_relevant("PostgreSQL 18 vacuum tuning guide", "Database internals"))

    def test_rss_and_atom_parsing(self):
        rss = """<?xml version="1.0" encoding="UTF-8"?>
        <rss version="2.0"><channel><title>Test</title>
        <item>
          <title>OpenAI releases GPT-6 update</title>
          <link>https://openai.com/news/gpt-6</link>
          <pubDate>Tue, 08 Dec 2026 18:00:00 GMT</pubDate>
          <description><![CDATA[<p>Major reasoning boost for developers.</p>]]></description>
        </item>
        </channel></rss>"""
        src = {"id": "openai", "name": "OpenAI", "category": "labs", "lang": "en", "filter_ai": False}
        parsed = parse_feed_xml(rss, src)
        self.assertEqual(len(parsed), 1)
        self.assertEqual(parsed[0]["lang"], "en")
        self.assertEqual(parsed[0]["category"], "labs")
        self.assertTrue(parsed[0]["published_at"].startswith("2026-12-08T18:00:00"))

        atom = """<?xml version="1.0" encoding="utf-8"?>
        <feed xmlns="http://www.w3.org/2005/Atom"><title>Atom</title>
        <entry>
          <title>Ask HN: Claude 5.5 编程体验如何？</title>
          <link href="https://buzzing.cc/post/123"/>
          <updated>2026-12-09T11:56:27Z</updated>
          <summary>社区热议 Claude 5.5 与 Gemini 4 的代码能力对比。</summary>
        </entry></feed>"""
        src2 = {"id": "buzzing", "name": "Buzzing", "category": "community", "lang": "auto", "filter_ai": True}
        parsed2 = parse_feed_xml(atom, src2)
        self.assertEqual(len(parsed2), 1)
        self.assertEqual(parsed2[0]["lang"], "zh")
        self.assertEqual(detect_lang("Hello world AI news"), "en")
        self.assertEqual(detect_lang("谷歌发布全新图像模型"), "zh")

    def test_aibase_daily_html_parsing(self):
        html = """<!DOCTYPE html><html><head>
        <title>AI日报：谷歌发布 Nano Banana 3；苹果推 FastFrames | AIBase</title>
        </head><body>
        <article>
          <h1>AI日报：谷歌发布 Nano Banana 3；苹果推 FastFrames</h1>
          <p>欢迎来到 AIbase 每日快报，今日核心热点速览：</p>
          <p>1、谷歌发布图像模型 Nano Banana 3，支持更精准的创意控制。</p>
          <p>2、苹果推出 FastFrames 实时视频生成模型，大幅降低推理延迟。</p>
        </article>
        </body></html>"""
        item = parse_aibase_daily_page(html, "https://news.aibase.com/zh/daily/32804")
        self.assertIsNotNone(item)
        assert item is not None
        self.assertIn("Nano Banana 3", item["title"])
        self.assertEqual(item["lang"], "zh")
        self.assertEqual(item["category"], "digest")
        self.assertIn("FastFrames", item["content"])


if __name__ == "__main__":
    unittest.main()
