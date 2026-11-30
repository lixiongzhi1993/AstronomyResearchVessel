"""DuckDuckGo image search helper (used only to collect art references).

Bing silently returns unrelated cached results from this network, so DDG's
JSON image endpoint is used instead. The proxy is required for egress.
"""

from __future__ import annotations

import json
import os
import re
import sys
import urllib.parse

import requests

USER_AGENT = (
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
    "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
)
PROXY = os.environ.get("HTTPS_PROXY", "http://127.0.0.1:7897")


def _session() -> requests.Session:
    """Build a session with the browser-ish headers DDG expects."""
    session = requests.Session()
    session.headers.update(
        {
            "User-Agent": USER_AGENT,
            "Accept-Language": "en-US,en;q=0.9",
            "Referer": "https://duckduckgo.com/",
        }
    )
    if PROXY:
        session.proxies.update({"http": PROXY, "https": PROXY})
    return session


def search_images(query: str, limit: int = 20) -> list[dict]:
    """Return DDG image hits: ``image``, ``thumbnail``, ``width``, ``height``, ``title``."""
    session = _session()
    landing = session.get(
        "https://duckduckgo.com/",
        params={"q": query, "iax": "images", "ia": "images"},
        timeout=30,
    )
    landing.raise_for_status()
    match = re.search(r'vqd=(4-[\d-]+)', landing.text)
    if not match:
        raise RuntimeError("vqd token not found; DDG layout changed")
    vqd = match.group(1)
    response = session.get(
        "https://duckduckgo.com/i.js",
        params={
            "l": "us-en",
            "o": "json",
            "q": query,
            "vqd": vqd,
            "f": ",,,",
            "p": "1",
        },
        timeout=30,
    )
    response.raise_for_status()
    try:
        payload = response.json()
    except ValueError:
        raise RuntimeError(f"i.js returned non-JSON: {response.text[:160]}")
    print("payload keys", list(payload)[:10], "results", len(payload.get("results", [])))
    hits = []
    for item in payload.get("results", [])[:limit]:
        hits.append(
            {
                "image": item.get("image"),
                "thumbnail": item.get("thumbnail"),
                "width": item.get("width"),
                "height": item.get("height"),
                "title": (item.get("title") or "")[:90],
            }
        )
    return hits


def main() -> int:
    """Print hits for the query given as the first argument."""
    query = sys.argv[1]
    session = _session()
    landing = session.get(
        "https://duckduckgo.com/",
        params={"q": query, "iax": "images", "ia": "images"},
        timeout=30,
    )
    print("landing", landing.status_code, len(landing.text))
    print("vqd matches", re.findall(r"vqd=[^,;&\"]{0,40}", landing.text)[:6])
    hits = search_images(query, int(sys.argv[2]) if len(sys.argv) > 2 else 20)
    print("hits", len(hits))
    for hit in hits:
        print(f"{hit['width']}x{hit['height']}  {hit['title']}")
        print(f"   {hit['image']}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
