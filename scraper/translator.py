"""Incremental free English-to-Chinese pre-translator with chunking and cache reuse."""

from __future__ import annotations

import json
import re
import time
import urllib.error
import urllib.parse
from typing import Any, Callable

from scraper.http_util import fetch_text

MYMEMORY_CONTACT = "aipulse@users.noreply.github.com"
_SENTENCE_SPLIT_RE = re.compile(r"(?<=[.!?。！？])\s+")


def chunk_text(text: str, max_len: int = 450) -> list[str]:
    text = (text or "").strip()
    if not text:
        return []
    if len(text) <= max_len:
        return [text]

    chunks: list[str] = []
    paragraphs = [p.strip() for p in re.split(r"\n{2,}", text) if p.strip()]
    buf = ""

    def _flush() -> None:
        nonlocal buf
        if buf.strip():
            chunks.append(buf.strip())
        buf = ""

    for para in paragraphs:
        if len(para) <= max_len:
            candidate = f"{buf}\n\n{para}" if buf else para
            if len(candidate) <= max_len:
                buf = candidate
            else:
                _flush()
                buf = para
            continue

        # Split oversized paragraph on lines, then sentences, then spaces
        _flush()
        sub_lines = [ln.strip() for ln in para.splitlines() if ln.strip()]
        for ln in sub_lines:
            sentences = _SENTENCE_SPLIT_RE.split(ln) if len(ln) > max_len else [ln]
            for sent in sentences:
                sent = sent.strip()
                if not sent:
                    continue
                if len(sent) <= max_len:
                    cand = f"{buf} {sent}".strip() if buf else sent
                    if len(cand) <= max_len:
                        buf = cand
                    else:
                        _flush()
                        buf = sent
                else:
                    _flush()
                    words = sent.split(" ")
                    cur = ""
                    for w in words:
                        if len(w) > max_len:
                            if cur:
                                chunks.append(cur)
                                cur = ""
                            for i in range(0, len(w), max_len):
                                chunks.append(w[i : i + max_len])
                            continue
                        cand = f"{cur} {w}".strip() if cur else w
                        if len(cand) <= max_len:
                            cur = cand
                        else:
                            if cur:
                                chunks.append(cur)
                            cur = w
                    if cur:
                        chunks.append(cur)
            _flush()
    _flush()
    return chunks


def _translate_google_gtx(chunk: str, timeout: int = 7) -> str | None:
    url = (
        "https://translate.googleapis.com/translate_a/single"
        "?client=gtx&sl=en&tl=zh-CN&dt=t&q=" + urllib.parse.quote(chunk)
    )
    raw = fetch_text(url, timeout=timeout, retries=0)
    data = json.loads(raw)
    if not isinstance(data, list) or not data or not isinstance(data[0], list):
        return None
    parts = [str(seg[0]) for seg in data[0] if isinstance(seg, list) and seg and seg[0]]
    out = "".join(parts).strip()
    return out or None


def _translate_mymemory(chunk: str, timeout: int = 8) -> str | None:
    url = (
        "https://api.mymemory.translated.net/get?q="
        + urllib.parse.quote(chunk)
        + "&langpair=en|zh-CN&de="
        + urllib.parse.quote(MYMEMORY_CONTACT)
    )
    raw = fetch_text(url, timeout=timeout, retries=0)
    data = json.loads(raw)
    status = int(data.get("responseStatus") or 0)
    if status != 200:
        return None
    translated = str((data.get("responseData") or {}).get("translatedText") or "").strip()
    if not translated:
        return None
    upper = translated.upper()
    if "MYMEMORY WARNING" in upper or "QUERY LENGTH LIMIT" in upper or "PLEASE SELECT TWO DISTINCT" in upper:
        return None
    return translated


def translate_with_providers(
    text: str,
    providers: list[Callable[[str], str | None]],
    max_chunk_len: int = 450,
) -> str | None:
    chunks = chunk_text(text, max_len=max_chunk_len)
    if not chunks:
        return ""
    out_chunks: list[str] = []
    for ch in chunks:
        translated: str | None = None
        for provider in providers:
            try:
                res = provider(ch)
                if res and res.strip():
                    translated = res.strip()
                    break
            except Exception:
                continue
        if not translated:
            return None
        out_chunks.append(translated)
    return "\n\n".join(out_chunks) if "\n" in text else " ".join(out_chunks)


class _AdaptiveTranslator:
    """Tracks provider rate-limits within one sync run to avoid repeated 429 waits."""

    def __init__(self, timeout: int = 7) -> None:
        self.timeout = timeout
        self.google_failures = 0
        self.mymemory_failures = 0

    def __call__(self, text: str) -> str | None:
        providers: list[Callable[[str], str | None]] = []

        def run_google(ch: str) -> str | None:
            try:
                res = _translate_google_gtx(ch, timeout=self.timeout)
                if res:
                    self.google_failures = 0
                return res
            except urllib.error.HTTPError as err:
                if err.code in (429, 403):
                    self.google_failures += 2
                else:
                    self.google_failures += 1
                raise
            except Exception:
                self.google_failures += 1
                raise

        def run_mymemory(ch: str) -> str | None:
            try:
                res = _translate_mymemory(ch, timeout=self.timeout + 1)
                if res:
                    self.mymemory_failures = 0
                else:
                    self.mymemory_failures += 1
                return res
            except Exception:
                self.mymemory_failures += 1
                raise

        if self.google_failures < 2:
            providers.append(run_google)
        if self.mymemory_failures < 4:
            providers.append(run_mymemory)
        if not providers:
            return None

        res = translate_with_providers(text, providers, max_chunk_len=450)
        if res:
            time.sleep(0.12)
        return res


def translate_en_to_zh(text: str, timeout: int = 7) -> str | None:
    return _AdaptiveTranslator(timeout=timeout)(text)


def pretranslate_news_items(
    items: list[dict[str, Any]],
    previous_items: list[dict[str, Any]] | None = None,
    max_new_translations: int = 45,
    translator_fn: Callable[[str], str | None] | None = None,
    max_seconds: float = 45.0,
) -> tuple[list[dict[str, Any]], dict[str, int]]:
    """Populate title_zh, summary_zh, content_zh for lang=='en' items without altering originals."""
    prev_by_id = {str(p.get("id") or ""): p for p in (previous_items or []) if p.get("id")}
    tx = translator_fn or _AdaptiveTranslator()
    deadline = time.monotonic() + max_seconds

    stats = {"reused": 0, "translated": 0, "failed": 0, "skipped_budget": 0}
    updated: list[dict[str, Any]] = []
    pending_indices: list[int] = []

    # Pass 1: reuse cross-run cached translations with zero network calls
    for item in items:
        copy = dict(item)
        if copy.get("lang") != "en":
            updated.append(copy)
            continue

        prev = prev_by_id.get(str(copy.get("id") or ""))
        reused_any = False
        if prev:
            if prev.get("title") == copy.get("title") and prev.get("title_zh"):
                copy["title_zh"] = str(prev["title_zh"])
                reused_any = True
            if prev.get("summary") == copy.get("summary") and prev.get("summary_zh"):
                copy["summary_zh"] = str(prev["summary_zh"])
                reused_any = True
            if prev.get("content") == copy.get("content") and prev.get("content_zh"):
                copy["content_zh"] = str(prev["content_zh"])
                reused_any = True

        need_any = (
            (bool(copy.get("title")) and not copy.get("title_zh"))
            or (bool(copy.get("summary")) and not copy.get("summary_zh"))
            or (bool(copy.get("content")) and not copy.get("content_zh"))
        )
        idx = len(updated)
        updated.append(copy)
        if not need_any:
            if reused_any:
                stats["reused"] += 1
        else:
            pending_indices.append(idx)

    # Pass 2: translate title & summary first for newest items (instant card flips), then content
    new_count = 0
    for idx in pending_indices:
        copy = updated[idx]
        if new_count >= max_new_translations or (translator_fn is None and time.monotonic() > deadline):
            stats["skipped_budget"] += 1
            continue
        new_count += 1
        ok = False
        if copy.get("title") and not copy.get("title_zh"):
            tz = tx(str(copy["title"]))
            if tz:
                copy["title_zh"] = tz
                ok = True
        if copy.get("summary") and not copy.get("summary_zh"):
            if copy.get("summary") == copy.get("title") and copy.get("title_zh"):
                copy["summary_zh"] = copy["title_zh"]
                ok = True
            elif translator_fn is not None or time.monotonic() <= deadline:
                sz = tx(str(copy["summary"]))
                if sz:
                    copy["summary_zh"] = sz
                    ok = True
        if copy.get("content") and not copy.get("content_zh"):
            if copy.get("content") == copy.get("summary") and copy.get("summary_zh"):
                copy["content_zh"] = copy["summary_zh"]
                ok = True
            elif copy.get("content") == copy.get("title") and copy.get("title_zh"):
                copy["content_zh"] = copy["title_zh"]
                ok = True
            elif len(str(copy["content"])) <= 1200 and (translator_fn is not None or time.monotonic() <= deadline):
                cz = tx(str(copy["content"]))
                if cz:
                    copy["content_zh"] = cz
                    ok = True

        if ok:
            stats["translated"] += 1
        else:
            stats["failed"] += 1

    return updated, stats
