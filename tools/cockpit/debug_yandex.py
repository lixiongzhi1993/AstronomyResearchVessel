"""Print the raw markup around the first Yandex image-result payload.

Only used while developing the scraper; not part of any production path.
"""

from __future__ import annotations

import os

import requests

UA = (
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
    "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
)
PROXY = os.environ.get("HTTPS_PROXY", "http://127.0.0.1:7897")


def main() -> int:
    """Dump text around the first origUrl occurrence."""
    proxies = {"http": PROXY, "https": PROXY} if PROXY else None
    text = requests.get(
        "https://yandex.com/images/search",
        params={"text": "thrustmaster warthog throttle", "isize": "large"},
        headers={"User-Agent": UA, "Accept-Language": "en-US,en;q=0.9"},
        proxies=proxies,
        timeout=30,
    ).text
    print("len", len(text), "origUrl count", text.count("origUrl"))
    index = text.find("origUrl")
    print(repr(text[max(0, index - 600) : index + 400]))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
