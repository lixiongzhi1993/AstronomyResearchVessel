"""Search Wikimedia Commons for freely licensed HOTAS / flight-sim hardware photos.

Wikimedia is reachable only through the local proxy on this machine, so the
proxy is hard-wired there while staying overridable through ``HTTPS_PROXY``.
Only metadata is fetched here; the caller downloads the selected originals.
"""

from __future__ import annotations

import json
import os
import sys
import urllib.parse

import requests

USER_AGENT = (
    "SpaceTravelerAssetResearch/1.0 "
    "(offline art reference collection; contact: dev@spacetraveler.local)"
)
PROXY = os.environ.get("HTTPS_PROXY", "http://127.0.0.1:7897")


def search(term: str, limit: int = 15) -> list[dict]:
    """Return Commons file hits (title / size / thumb url) for one search term."""
    params = {
        "action": "query",
        "generator": "search",
        "gsrsearch": term,
        "gsrnamespace": "6",
        "gsrlimit": str(limit),
        "prop": "imageinfo",
        "iiprop": "url|size|extmetadata",
        "iiurlwidth": "1280",
        "format": "json",
    }
    url = "https://commons.wikimedia.org/w/api.php?" + urllib.parse.urlencode(params)
    response = requests.get(
        url,
        headers={"User-Agent": USER_AGENT},
        proxies={"http": PROXY, "https": PROXY},
        timeout=30,
    )
    response.raise_for_status()
    pages = response.json().get("query", {}).get("pages", {})
    hits = []
    for page in pages.values():
        info = (page.get("imageinfo") or [{}])[0]
        if not info.get("thumburl"):
            continue
        meta = info.get("extmetadata", {})
        hits.append(
            {
                "title": page["title"],
                "width": info["width"],
                "height": info["height"],
                "thumb": info["thumburl"].split("?")[0],
                "license": meta.get("LicenseShortName", {}).get("value", "?"),
                "artist": meta.get("Artist", {}).get("value", "?")[:120],
            }
        )
    return hits


def main() -> int:
    """Print search hits for every term given on the command line."""
    terms = sys.argv[1:] or ["HOTAS throttle", "flight simulator joystick"]
    for term in terms:
        print(f"\n=== {term}")
        try:
            hits = search(term)
        except requests.RequestException as error:
            print("  failed:", error)
            continue
        for hit in hits:
            print(
                f"  {hit['width']}x{hit['height']} [{hit['license']}] {hit['title']}\n"
                f"      {hit['thumb']}"
            )
    return 0


if __name__ == "__main__":
    sys.exit(main())
