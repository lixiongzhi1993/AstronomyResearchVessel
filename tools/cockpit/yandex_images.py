"""Yandex Images scraper used to collect hardware reference photos.

Yandex is the only general image search that returns real results from this
network (Bing serves unrelated cached feeds, DDG answers with a bot challenge,
Google returns a JS shell). Each result card embeds ``origUrl`` (full-size) and
``thumb.url`` inside JSON blobs.

Usage:
    python tools/cockpit/yandex_images.py "thrustmaster warthog throttle" 20
"""

from __future__ import annotations

import html
import json
import os
import re
import sys

import requests

UA = (
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
    "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
)
PROXY = os.environ.get("HTTPS_PROXY", "http://127.0.0.1:7897")


def collect(query: str, limit: int, extra: dict | None = None) -> list[dict]:
    """Return reference-photo hits with original URL, size and page title."""
    proxies = {"http": PROXY, "https": PROXY} if PROXY else None
    params = {"text": query, "isize": "large"}
    if extra:
        params.update(extra)
    response = requests.get(
        "https://yandex.com/images/search",
        params=params,
        headers={"User-Agent": UA, "Accept-Language": "en-US,en;q=0.9"},
        proxies=proxies,
        timeout=30,
    )
    response.raise_for_status()
    # The result cards are HTML-escaped JSON (&quot;), so unescape first, then
    # parse each data-bem blob to recover URL, size and the page title.
    text = html.unescape(response.text)
    hits: list[dict] = []
    seen: set[str] = set()
    pattern = re.compile(
        r'"origWidth":(\d+),"origHeight":(\d+),"origUrl":"(.*?)",'
        r'"snippet":\{"title":"(.*?)"',
        re.S,
    )
    for width, height, url, title in pattern.findall(text):
        if url in seen:
            continue
        seen.add(url)
        hits.append(
            {
                "url": url.replace("\\/", "/"),
                "width": int(width),
                "height": int(height),
                "title": title[:100],
            }
        )
        if len(hits) >= limit:
            break
    return hits


def main() -> int:
    """Print hits for the query in argv[1]."""
    query = sys.argv[1]
    limit = int(sys.argv[2]) if len(sys.argv) > 2 else 20
    extra = {}
    if len(sys.argv) > 3:
        for pair in sys.argv[3].split("&"):
            key, _, value = pair.partition("=")
            extra[key] = value
    hits = collect(query, limit, extra)
    print(f"{len(hits)} hits")
    for hit in hits:
        print(f"{hit['width']}x{hit['height']} {hit['title']}")
        print("   ", hit["url"][:150])
    return 0


if __name__ == "__main__":
    sys.exit(main())
