"""Multi-source daily AI news aggregator, HTML cleaner, and deduplicator."""

from __future__ import annotations

import email.utils
import hashlib
import html
import re
import urllib.parse
import xml.etree.ElementTree as ET
from datetime import datetime, timedelta, timezone
from html.parser import HTMLParser
from typing import Any

from scraper.http_util import fetch_json, fetch_text

NEWS_SOURCES: list[dict[str, Any]] = [
    {
        "id": "aibase_daily",
        "name": "AIbase 每日简报",
        "category": "digest",
        "lang": "zh",
        "kind": "aibase_daily",
        "url": "https://news.aibase.com/zh/daily",
        "filter_ai": False,
        "limit": 4,
    },
    {
        "id": "rundown_ai",
        "name": "The Rundown AI",
        "category": "digest",
        "lang": "en",
        "kind": "rss",
        "url": "https://rss.beehiiv.com/feeds/2R3C6Bt5wj.xml",
        "filter_ai": False,
        "limit": 10,
    },
    {
        "id": "tldr_ai",
        "name": "TLDR AI",
        "category": "digest",
        "lang": "en",
        "kind": "rss",
        "url": "https://bullrich.dev/tldr-rss/ai.rss",
        "filter_ai": False,
        "limit": 18,
    },
    {
        "id": "buzzing",
        "name": "Buzzing (X/HN热议)",
        "category": "community",
        "lang": "auto",
        "kind": "rss",
        "url": "https://www.buzzing.cc/feed.xml",
        "filter_ai": True,
        "limit": 25,
    },
    {
        "id": "bestblogs",
        "name": "BestBlogs 精选",
        "category": "community",
        "lang": "auto",
        "kind": "rss",
        "url": "https://www.bestblogs.dev/feeds/rss",
        "filter_ai": True,
        "filter_title_only": True,
        "limit": 25,
    },
    {
        "id": "hn_ai",
        "name": "Hacker News AI",
        "category": "community",
        "lang": "en",
        "kind": "hn_api",
        "url": (
            "https://hn.algolia.com/api/v1/search_by_date"
            "?tags=story&numericFilters=points%3E%3D40&hitsPerPage=80"
        ),
        "filter_ai": True,
        "limit": 20,
    },
    {
        "id": "simonw",
        "name": "Simon Willison",
        "category": "community",
        "lang": "en",
        "kind": "rss",
        "url": "https://simonwillison.net/atom/everything/",
        "filter_ai": True,
        "limit": 15,
    },
    {
        "id": "theverge_ai",
        "name": "The Verge AI",
        "category": "community",
        "lang": "en",
        "kind": "rss",
        "url": "https://www.theverge.com/rss/ai-artificial-intelligence/index.xml",
        "filter_ai": False,
        "limit": 12,
    },
    {
        "id": "deepmind",
        "name": "Google DeepMind",
        "category": "labs",
        "lang": "en",
        "kind": "rss",
        "url": "https://deepmind.google/blog/rss.xml",
        "filter_ai": False,
        "limit": 10,
    },
    {
        "id": "openai",
        "name": "OpenAI News",
        "category": "labs",
        "lang": "en",
        "kind": "rss",
        "url": "https://openai.com/news/rss.xml",
        "filter_ai": False,
        "limit": 10,
    },
    {
        "id": "anthropic",
        "name": "Anthropic News",
        "category": "labs",
        "lang": "en",
        "kind": "rss",
        "url": "https://raw.githubusercontent.com/Olshansk/rss-feeds/main/feeds/feed_anthropic_news.xml",
        "filter_ai": False,
        "limit": 10,
    },
    {
        "id": "hf_blog",
        "name": "HuggingFace Blog",
        "category": "labs",
        "lang": "en",
        "kind": "rss",
        "url": "https://huggingface.co/blog/feed.xml",
        "filter_ai": False,
        "limit": 10,
    },
    {
        "id": "hf_papers",
        "name": "HF Daily Papers",
        "category": "labs",
        "lang": "en",
        "kind": "hf_papers",
        "url": "https://huggingface.co/api/daily_papers?limit=15",
        "filter_ai": False,
        "limit": 12,
    },
    {
        "id": "qbitai",
        "name": "量子位 QbitAI",
        "category": "cn",
        "lang": "zh",
        "kind": "rss",
        "url": "https://www.qbitai.com/feed",
        "filter_ai": False,
        "limit": 15,
    },
]

_AI_KEYWORDS_EN = re.compile(
    r"\b("
    r"ai|a\.i\.|llm|llms|gpt|gpt-\d|chatgpt|openai|anthropic|claude|gemini|deepmind|"
    r"deepseek|llama|qwen|mistral|grok|xai|x\.ai|hugging\s*face|diffusion|transformer|"
    r"neural|agent|agents|agentic|mcp|vibe\s*coding|cursor|copilot|codex|sora|veo|"
    r"benchmark|lmarena|livebench|swebench|swe-bench|reasoning\s+model|multimodal|"
    r"open\s+weights|fine-tun\w*|rag|embedding\w*|inference|token\w*|nvidia|tpu|gpu\s+cluster"
    r")\b",
    re.IGNORECASE,
)

_AI_KEYWORDS_ZH = (
    "人工智能",
    "大模型",
    "大语言模型",
    "智能体",
    "多模态",
    "推理模型",
    "文生图",
    "文生视频",
    "开源模型",
    "算力",
    "智算",
    "具身智能",
    "通义",
    "千问",
    "豆包",
    "智谱",
    "月之暗面",
    "混元",
    "文心",
    "昆仑万维",
)

_TRACKING_PARAMS = {
    "utm_source",
    "utm_medium",
    "utm_campaign",
    "utm_term",
    "utm_content",
    "ref",
    "ref_src",
    "fbclid",
    "gclid",
    "spm",
}


class _PlainTextHTMLParser(HTMLParser):
    _SKIP_TAGS = {"script", "style", "noscript", "svg", "iframe", "template"}
    _BLOCK_TAGS = {"p", "div", "section", "article", "h1", "h2", "h3", "h4", "h5", "blockquote", "tr"}

    def __init__(self) -> None:
        super().__init__(convert_charrefs=True)
        self._skip_depth = 0
        self._parts: list[str] = []

    def handle_starttag(self, tag: str, attrs: list[tuple[str, str | None]]) -> None:
        t = tag.lower()
        if t in self._SKIP_TAGS:
            self._skip_depth += 1
            return
        if self._skip_depth > 0:
            return
        if t == "br":
            self._parts.append("\n")
        elif t == "li":
            self._parts.append("\n• ")
        elif t in self._BLOCK_TAGS:
            self._parts.append("\n")

    def handle_endtag(self, tag: str) -> None:
        t = tag.lower()
        if t in self._SKIP_TAGS and self._skip_depth > 0:
            self._skip_depth -= 1
            return
        if self._skip_depth > 0:
            return
        if t in self._BLOCK_TAGS or t == "li":
            self._parts.append("\n")

    def handle_data(self, data: str) -> None:
        if self._skip_depth > 0:
            return
        self._parts.append(data)

    def get_text(self) -> str:
        raw = "".join(self._parts)
        lines = []
        for line in raw.splitlines():
            clean_line = re.sub(r"[ \t\r\f\v]+", " ", line).strip()
            if clean_line:
                lines.append(clean_line)
        return "\n\n".join(lines)


def clean_html_to_text(raw_html: str, max_chars: int = 2500) -> str:
    if not raw_html:
        return ""
    parser = _PlainTextHTMLParser()
    try:
        parser.feed(raw_html)
        parser.close()
        text = parser.get_text()
    except Exception:
        no_scripts = re.sub(r"(?is)<(script|style)[^>]*>.*?</\1>", " ", raw_html)
        text = html.unescape(re.sub(r"<[^>]+>", " ", no_scripts))
        text = re.sub(r"\s+", " ", text).strip()

    if len(text) <= max_chars:
        return text
    cut = text[: max_chars - 1]
    # Prefer cutting cleanly at paragraph or sentence boundary
    for sep in ("\n\n", "\n", "。", ". ", "！", "! ", "？", "? "):
        idx = cut.rfind(sep)
        if idx >= int(max_chars * 0.65):
            return cut[: idx + len(sep)].strip() + "…"
    return cut.rstrip() + "…"


def make_summary(text: str, max_chars: int = 240) -> str:
    if not text:
        return ""
    flat = re.sub(r"\s+", " ", text).strip()
    if len(flat) <= max_chars:
        return flat
    cut = flat[: max_chars - 1]
    for sep in ("。", ". ", "；", "; ", "！", "! ", " "):
        idx = cut.rfind(sep)
        if idx >= int(max_chars * 0.6):
            return cut[: idx + len(sep)].strip() + "…"
    return cut.rstrip() + "…"


def detect_lang(text: str) -> str:
    if not text:
        return "en"
    cjk = len(re.findall(r"[\u4e00-\u9fff]", text))
    return "zh" if cjk >= 4 else "en"


def is_ai_relevant(title: str, summary: str = "") -> bool:
    clean_sum = re.sub(r"(?i)bestblogs|ai\s*评分|ai\s*摘要", " ", summary[:240])
    combined = f"{title} {clean_sum}"
    if _AI_KEYWORDS_EN.search(combined):
        return True
    return any(k in combined for k in _AI_KEYWORDS_ZH)


def canonicalize_url(url: str) -> str:
    if not url:
        return ""
    try:
        parsed = urllib.parse.urlsplit(url.strip())
        qs = [
            (k, v)
            for k, v in urllib.parse.parse_qsl(parsed.query, keep_blank_values=False)
            if k.lower() not in _TRACKING_PARAMS
        ]
        clean_path = parsed.path.rstrip("/") or "/"
        return urllib.parse.urlunsplit(
            (parsed.scheme.lower() or "https", parsed.netloc.lower(), clean_path, urllib.parse.urlencode(qs), "")
        )
    except Exception:
        return url.strip()


def make_item_id(url: str, source_id: str, title: str) -> str:
    key = canonicalize_url(url) or f"{source_id}:{title.strip().lower()}"
    return hashlib.sha1(key.encode("utf-8", errors="ignore")).hexdigest()[:16]


def parse_timestamp(raw: str | None) -> str:
    if not raw:
        return datetime.now(timezone.utc).replace(microsecond=0).isoformat().replace("+00:00", "Z")
    s = raw.strip()
    # Try ISO-8601 first
    try:
        iso = s.replace("Z", "+00:00")
        dt = datetime.fromisoformat(iso)
        if dt.tzinfo is None:
            dt = dt.replace(tzinfo=timezone.utc)
        return dt.astimezone(timezone.utc).replace(microsecond=0).isoformat().replace("+00:00", "Z")
    except Exception:
        pass
    # Try RFC 2822 (RSS pubDate)
    try:
        dt = email.utils.parsedate_to_datetime(s)
        if dt.tzinfo is None:
            dt = dt.replace(tzinfo=timezone.utc)
        return dt.astimezone(timezone.utc).replace(microsecond=0).isoformat().replace("+00:00", "Z")
    except Exception:
        pass
    # Try YYYY-MM-DD / YYYY年MM月DD日
    m = re.search(r"(202\d)[-/.年](\d{1,2})[-/.月](\d{1,2})", s)
    if m:
        dt = datetime(int(m.group(1)), int(m.group(2)), int(m.group(3)), 8, 0, tzinfo=timezone.utc)
        return dt.isoformat().replace("+00:00", "Z")
    return datetime.now(timezone.utc).replace(microsecond=0).isoformat().replace("+00:00", "Z")


def _extract_tag_text(elem: ET.Element, names: tuple[str, ...]) -> str:
    for name in names:
        found = elem.find(name)
        if found is not None and found.text:
            return found.text.strip()
    # Namespace-agnostic fallback
    for child in elem:
        local = child.tag.split("}")[-1].lower()
        if local in {n.split("}")[-1].lower() for n in names} and child.text:
            return child.text.strip()
    return ""


def parse_feed_xml(xml_text: str, source: dict[str, Any]) -> list[dict[str, Any]]:
    sanitized = re.sub(r"[\x00-\x08\x0b\x0c\x0e-\x1f]", "", xml_text or "").lstrip("\ufeff \t\r\n")
    # Some feeds prepend stray text before <?xml or <rss/<feed
    start_idx = sanitized.find("<")
    if start_idx > 0:
        sanitized = sanitized[start_idx:]
    root = ET.fromstring(sanitized)

    rss_items = root.findall(".//item")
    atom_entries = root.findall(".//{http://www.w3.org/2005/Atom}entry")
    nodes = rss_items if rss_items else atom_entries

    limit = int(source.get("limit") or 20)
    filter_ai = bool(source.get("filter_ai"))
    declared_lang = str(source.get("lang") or "en")
    out: list[dict[str, Any]] = []

    for node in nodes:
        if len(out) >= limit:
            break
        title = html.unescape(_extract_tag_text(node, ("title", "{http://www.w3.org/2005/Atom}title"))).strip()
        title = re.sub(r"\s+", " ", title)
        if not title or "(sponsor)" in title.lower():
            continue

        # Extract link (RSS <link> text vs Atom <link href="..."/>)
        link = _extract_tag_text(node, ("link",))
        if not link:
            for child in node:
                if child.tag.split("}")[-1].lower() == "link":
                    href = child.attrib.get("href")
                    rel = child.attrib.get("rel", "alternate")
                    if href and rel in ("alternate", ""):
                        link = href.strip()
                        break
                    if href and not link:
                        link = href.strip()

        raw_content = (
            _extract_tag_text(
                node,
                (
                    "{http://purl.org/rss/1.0/modules/content/}encoded",
                    "{http://www.w3.org/2005/Atom}content",
                    "description",
                    "{http://www.w3.org/2005/Atom}summary",
                ),
            )
            or ""
        )
        raw_desc = _extract_tag_text(node, ("description", "{http://www.w3.org/2005/Atom}summary"))
        content = clean_html_to_text(raw_content or raw_desc, max_chars=2500)
        summary = make_summary(clean_html_to_text(raw_desc or raw_content, max_chars=800), max_chars=240)
        if not summary:
            summary = make_summary(content, max_chars=240)

        if filter_ai and not is_ai_relevant(title, "" if source.get("filter_title_only") else summary):
            continue

        pub_raw = _extract_tag_text(
            node,
            (
                "pubDate",
                "{http://www.w3.org/2005/Atom}published",
                "{http://www.w3.org/2005/Atom}updated",
                "{http://purl.org/dc/elements/1.1/}date",
            ),
        )
        pub_iso = parse_timestamp(pub_raw)
        lang = detect_lang(f"{title} {summary}") if declared_lang == "auto" else declared_lang

        out.append(
            {
                "id": make_item_id(link, source["id"], title),
                "title": title,
                "title_zh": "",
                "summary": summary,
                "summary_zh": "",
                "content": content or summary,
                "content_zh": "",
                "url": link,
                "source_id": source["id"],
                "source_name": source["name"],
                "category": source["category"],
                "lang": lang,
                "published_at": pub_iso,
                "tags": [],
            }
        )
    return out


def parse_aibase_daily_page(page_html: str, url: str) -> dict[str, Any] | None:
    if not page_html:
        return None
    title_m = re.search(r"<h1[^>]*>(.*?)</h1>", page_html, re.IGNORECASE | re.DOTALL)
    if not title_m:
        title_m = re.search(r"<title[^>]*>(.*?)</title>", page_html, re.IGNORECASE | re.DOTALL)
    if not title_m:
        return None
    title = clean_html_to_text(title_m.group(1), max_chars=160)
    title = re.sub(r"\s*[|\-–]\s*AIBase.*$", "", title, flags=re.IGNORECASE).strip()
    if not title:
        return None

    # Prefer <article> or main content container
    body_html = ""
    art_m = re.search(r"(?is)<article\b[^>]*>(.*?)</article>", page_html)
    if art_m:
        body_html = art_m.group(1)
    else:
        main_m = re.search(r'(?is)<div[^>]+class="[^"]*(?:post-content|article-content|daily-content|prose)[^"]*"[^>]*>(.*?)</div>', page_html)
        if main_m:
            body_html = main_m.group(1)
        else:
            body_html = page_html

    content = clean_html_to_text(body_html, max_chars=2500)
    # Trim AIbase page breadcrumbs before 核心要点 if present
    kp_idx = content.find("核心要点")
    if 0 < kp_idx < 500:
        content = content[kp_idx:]
    elif content.startswith(title):
        content = content[len(title) :].lstrip(" \n:-—")

    date_m = re.search(r'(202\d[-/年]\d{1,2}[-/月]\d{1,2}(?:[T\s]\d{2}:\d{2}(?::\d{2})?Z?)?)', page_html)
    pub_iso = parse_timestamp(date_m.group(1) if date_m else None)
    summary = make_summary(content or title, max_chars=240)

    return {
        "id": make_item_id(url, "aibase_daily", title),
        "title": title,
        "title_zh": "",
        "summary": summary,
        "summary_zh": "",
        "content": content or summary,
        "content_zh": "",
        "url": url,
        "source_id": "aibase_daily",
        "source_name": "AIbase 每日简报",
        "category": "digest",
        "lang": "zh",
        "published_at": pub_iso,
        "tags": ["每日简报"],
    }


def _fetch_aibase_daily(source: dict[str, Any]) -> list[dict[str, Any]]:
    index_html = fetch_text(source["url"], timeout=15)
    ids = sorted(set(re.findall(r"/zh/daily/(\d+)", index_html)), key=lambda x: int(x), reverse=True)
    limit = int(source.get("limit") or 3)
    items: list[dict[str, Any]] = []
    for daily_id in ids[:limit]:
        detail_url = f"https://news.aibase.com/zh/daily/{daily_id}"
        try:
            page_html = fetch_text(detail_url, timeout=15)
            parsed = parse_aibase_daily_page(page_html, detail_url)
            if parsed:
                items.append(parsed)
        except Exception:
            continue
    return items


def _fetch_hn_ai(source: dict[str, Any]) -> list[dict[str, Any]]:
    data = fetch_json(source["url"], timeout=15)
    limit = int(source.get("limit") or 20)
    out: list[dict[str, Any]] = []
    for hit in data.get("hits", []):
        if len(out) >= limit:
            break
        title = str(hit.get("title") or "").strip()
        if not title or not is_ai_relevant(title):
            continue
        oid = str(hit.get("objectID") or "")
        hn_url = f"https://news.ycombinator.com/item?id={oid}" if oid else ""
        url = str(hit.get("url") or hn_url).strip()
        points = int(hit.get("points") or 0)
        comments = int(hit.get("num_comments") or 0)
        author = str(hit.get("author") or "")
        story_text = clean_html_to_text(str(hit.get("story_text") or ""), max_chars=2000)
        summary = f"HN 热度 {points} 赞 · {comments} 条评论" + (f" · {make_summary(story_text, 160)}" if story_text else "")
        content = (
            f"Hacker News Discussion ({points} points, {comments} comments, by {author})\n"
            f"Discussion: {hn_url}\n\n"
            + (story_text or f"Original link: {url}")
        )
        out.append(
            {
                "id": make_item_id(url, source["id"], title),
                "title": title,
                "title_zh": "",
                "summary": summary,
                "summary_zh": "",
                "content": content,
                "content_zh": "",
                "url": url,
                "source_id": source["id"],
                "source_name": source["name"],
                "category": source["category"],
                "lang": "en",
                "published_at": parse_timestamp(str(hit.get("created_at") or "")),
                "tags": [f"▲{points}"],
            }
        )
    return out


def _fetch_hf_papers(source: dict[str, Any]) -> list[dict[str, Any]]:
    papers = fetch_json(source["url"], timeout=15)
    limit = int(source.get("limit") or 12)
    out: list[dict[str, Any]] = []
    for p in papers[:limit]:
        paper = p.get("paper") or {}
        title = str(p.get("title") or paper.get("title") or "").strip()
        if not title:
            continue
        pid = str(paper.get("id") or "")
        url = f"https://huggingface.co/papers/{pid}" if pid else "https://huggingface.co/papers"
        abstract = str(p.get("summary") or paper.get("summary") or "").strip()
        upvotes = int(paper.get("upvotes") or 0)
        pub = parse_timestamp(str(p.get("publishedAt") or paper.get("publishedAt") or ""))
        out.append(
            {
                "id": make_item_id(url, source["id"], title),
                "title": title,
                "title_zh": "",
                "summary": make_summary(abstract or title, max_chars=240),
                "summary_zh": "",
                "content": clean_html_to_text(abstract, max_chars=2500) or title,
                "content_zh": "",
                "url": url,
                "source_id": source["id"],
                "source_name": source["name"],
                "category": source["category"],
                "lang": "en",
                "published_at": pub,
                "tags": [f"论文 ▲{upvotes}"] if upvotes else ["论文"],
            }
        )
    return out


def fetch_single_news_source(source: dict[str, Any]) -> list[dict[str, Any]]:
    kind = source.get("kind", "rss")
    if kind == "aibase_daily":
        return _fetch_aibase_daily(source)
    if kind == "hn_api":
        return _fetch_hn_ai(source)
    if kind == "hf_papers":
        return _fetch_hf_papers(source)
    xml_text = fetch_text(source["url"], timeout=18)
    return parse_feed_xml(xml_text, source)


def _parse_iso_dt(iso_str: str) -> datetime:
    try:
        dt = datetime.fromisoformat(iso_str.replace("Z", "+00:00"))
        if dt.tzinfo is None:
            dt = dt.replace(tzinfo=timezone.utc)
        return dt.astimezone(timezone.utc)
    except Exception:
        return datetime.now(timezone.utc)


def merge_and_dedupe_news(
    items: list[dict[str, Any]], max_days: int = 7, max_items: int = 150
) -> list[dict[str, Any]]:
    cutoff = datetime.now(timezone.utc) - timedelta(days=max_days)
    # Sort newest first before dedup so fresher/richer versions win
    ordered = sorted(items, key=lambda x: _parse_iso_dt(str(x.get("published_at") or "")), reverse=True)

    seen_urls: set[str] = set()
    seen_titles: set[str] = set()
    result: list[dict[str, Any]] = []

    for it in ordered:
        dt = _parse_iso_dt(str(it.get("published_at") or ""))
        if dt < cutoff:
            continue
        curl = canonicalize_url(str(it.get("url") or ""))
        norm_title = re.sub(r"[\W_]+", "", str(it.get("title") or "").lower())
        if not norm_title:
            continue
        if (curl and curl in seen_urls) or norm_title in seen_titles:
            continue
        if curl:
            seen_urls.add(curl)
        seen_titles.add(norm_title)
        result.append(it)
        if len(result) >= max_items:
            break

    return result
