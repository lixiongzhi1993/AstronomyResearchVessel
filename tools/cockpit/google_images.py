"""Google Images scraper for collecting reference photos (art research only).

Google embeds the original image URLs inside the result page's script payloads.
This helper extracts them, de-duplicates, and prints them so a human/agent can
pick the clean product shots.

Usage:
    python tools/cockpit/google_images.py "thrustmaster warthog throttle" 15
"""

from __future__ import annotations

import html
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
IMAGE_URL = re.compile(r'https?://[^"\\\s<>]+?\.(?:jpg|jpeg|png|webp)')


def search(query: str, limit: int) -> list[str]:
    """Return up to ``limit`` original image URLs from Google image results."""
    session = requests.Session()
    session.headers.update(
        {
            "User-Agent": USER_AGENT,
            "Accept-Language": "en-US,en;q=0.9",
        }
    )
    if PROXY:
        session.proxies.update({"http": PROXY, "https": PROXY})
    response = session.get(
        "https://www.google.com/search",
        params={"q": query, "tbm": "isch", "udm": "2", "hl": "en", "gl": "us"},
        timeout=30,
    )
    response.raise_for_status()
    text = html.unescape(response.text)
    if len(sys.argv) > 3:
        print("status", response.status_code, "len", len(text))
        print("title", re.findall(r"<title>(.*?)</title>", text)[:1])
    seen: list[str] = []
    for raw in IMAGE_URL.findall(text):
        url = raw.replace("\\u003d", "=").replace("\\u0026", "&")
        if url in seen or "gstatic.com" in url or "googleusercontent" in url:
            continue
        seen.append(url)
        if len(seen) >= limit:
            break
    return seen


def main() -> int:
    """Print candidate URLs for the query in argv[1]."""
    query = sys.argv[1]
    limit = int(sys.argv[2]) if len(sys.argv) > 2 else 15
    urls = search(query, limit)
    print(f"{len(urls)} candidates")
    for url in urls:
        print(" ", url[:160])
    return 0


if __name__ == "__main__":
    sys.exit(main())
