"""Probe Bing image search through the local proxy and print candidate hits.

Kept separate from ``fetch_refs.py`` so the parsing can be verified without
writing files. Prints title + media URL for the first N hits.
"""

from __future__ import annotations

import html
import json
import os
import re
import sys

import requests

USER_AGENT = (
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
    "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
)
PROXY = os.environ.get("HTTPS_PROXY", "http://127.0.0.1:7897")


def main() -> int:
    """Print parsed hits for the query given as the first argument."""
    query = sys.argv[1]
    proxies = {"http": PROXY, "https": PROXY} if PROXY else None
    response = requests.get(
        "https://www.bing.com/images/search",
        params={"q": query, "cc": "us", "setlang": "en", "form": "HDRSC2"},
        headers={"User-Agent": USER_AGENT, "Accept-Language": "en-US,en;q=0.9"},
        proxies=proxies,
        timeout=30,
    )
    print("status", response.status_code, "len", len(response.text))
    blobs = re.findall(r'm="(\{.*?\})"', response.text)
    print("blobs", len(blobs))
    for blob in blobs[:15]:
        try:
            meta = json.loads(html.unescape(blob))
        except json.JSONDecodeError:
            continue
        print("-", meta.get("t", "")[:70])
        print("   ", meta.get("mediaurl", "")[:130])
    return 0


if __name__ == "__main__":
    sys.exit(main())
