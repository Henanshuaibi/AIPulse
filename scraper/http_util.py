"""Pure-stdlib HTTP helper with retries, timeouts, and optional GitHub token auth."""

from __future__ import annotations

import json
import os
import ssl
import time
import urllib.error
import urllib.request
from typing import Any

DEFAULT_UA = (
    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 "
    "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36 AIPulse/1.0"
)
_SSL_CTX = ssl.create_default_context()


def fetch_bytes(
    url: str,
    timeout: int = 20,
    headers: dict[str, str] | None = None,
    retries: int = 2,
) -> bytes:
    req_headers = {"User-Agent": DEFAULT_UA}
    if "api.github.com" in url:
        token = os.environ.get("GITHUB_TOKEN") or os.environ.get("GH_TOKEN")
        if token:
            req_headers["Authorization"] = f"Bearer {token}"
        req_headers["Accept"] = "application/vnd.github+json"
    if headers:
        req_headers.update(headers)

    last_err: Exception | None = None
    for attempt in range(retries + 1):
        try:
            req = urllib.request.Request(url, headers=req_headers)
            with urllib.request.urlopen(req, timeout=timeout, context=_SSL_CTX) as resp:
                return resp.read()
        except urllib.error.HTTPError as err:
            last_err = err
            if err.code in (400, 401, 403, 404, 410):
                raise
        except Exception as err:
            last_err = err
        if attempt < retries:
            time.sleep(0.8 * (attempt + 1))
    assert last_err is not None
    raise last_err


def fetch_text(
    url: str,
    timeout: int = 20,
    headers: dict[str, str] | None = None,
    retries: int = 2,
) -> str:
    raw = fetch_bytes(url, timeout=timeout, headers=headers, retries=retries)
    return raw.decode("utf-8", errors="replace")


def fetch_json(
    url: str,
    timeout: int = 20,
    headers: dict[str, str] | None = None,
    retries: int = 2,
) -> Any:
    text = fetch_text(url, timeout=timeout, headers=headers, retries=retries)
    return json.loads(text)
