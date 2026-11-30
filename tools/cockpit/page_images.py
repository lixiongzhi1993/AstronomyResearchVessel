"""List image URLs found on a product page (official vendor assets).

Vendor CDNs return their real images only through the local proxy on this
network, so the request always goes through ``HTTPS_PROXY``.

Usage:
    python tools/cockpit/page_images.py <page_url> [filter_substring]
"""

from __future__ import annotations

import os
import re
import sys

import requests

UA = (
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
    "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
)
PROXY = os.environ.get("HTTPS_PROXY", "http://127.0.0.1:7897")


def main() -> int:
    """Print de-duplicated image URLs from the page, optionally filtered."""
    url = sys.argv[1]
    needle = sys.argv[2].lower() if len(sys.argv) > 2 else ""
    proxies = {"http": PROXY, "https": PROXY} if PROXY else None
    response = requests.get(
        url,
        headers={"User-Agent": UA, "Accept-Language": "en-US,en;q=0.9"},
        proxies=proxies,
        timeout=45,
    )
    print("status", response.status_code, "len", len(response.text), "final", response.url)
    found: list[str] = []
    for raw in re.findall(r'https?://[^"\'\s<>]+?\.(?:jpg|jpeg|png|webp)', response.text):
        if needle and needle not in raw.lower():
            continue
        if raw not in found:
            found.append(raw)
    print(f"{len(found)} images")
    for item in found[:60]:
        print(" ", item[:160])
    return 0


if __name__ == "__main__":
    sys.exit(main())
