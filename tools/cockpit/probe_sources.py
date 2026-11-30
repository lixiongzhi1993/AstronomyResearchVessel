"""Probe which image sources are reachable and return usable product photos.

Run with no arguments to print status codes for the candidate endpoints.
"""

from __future__ import annotations

import re

import requests

UA = (
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
    "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
)

TARGETS = [
    ("baidu-json", "https://image.baidu.com/search/acjson?tn=resultjson_com&word=hotas&pn=0&rn=10"),
    ("jd-search", "https://search.jd.com/Search?keyword=hotas"),
    ("aliexpress", "https://www.aliexpress.com/w/wholesale-hotas.html"),
    ("yandex", "https://yandex.com/images/search?text=hotas"),
    ("bing-cn", "https://cn.bing.com/images/search?q=hotas"),
    ("sogou", "https://pic.sogou.com/pics?query=hotas"),
]


def main() -> int:
    """Print status, size and a rough URL count for each probe target."""
    for name, url in TARGETS:
        try:
            response = requests.get(url, headers={"User-Agent": UA}, timeout=20)
            urls = re.findall(r"https?://[^\"'\\\s<>]+?\.(?:jpg|jpeg|png|webp)", response.text)
            print(f"{name:14} {response.status_code} len={len(response.text):7d} imgurls={len(urls)}")
            if urls:
                print("   e.g.", urls[0][:120])
        except Exception as error:  # noqa: BLE001 - probe helper
            print(f"{name:14} FAIL {type(error).__name__}: {error}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
