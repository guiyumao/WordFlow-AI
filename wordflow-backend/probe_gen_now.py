"""Probe the current free generation channel: does it answer, how fast, with a watermark?"""
import time
import urllib.parse

import httpx

PROMPT = "flat vector illustration of an office presentation scene, soft palette, no text"

URLS = [
    ("pollinations_image", "https://image.pollinations.ai/prompt/" + urllib.parse.quote(PROMPT)
     + "?width=800&height=600&nologo=true&seed=7"),
    ("pollinations_legacy", "https://pollinations.ai/p/" + urllib.parse.quote(PROMPT)
     + "?width=800&height=600&nologo=true&seed=7"),
]

for name, url in URLS:
    started = time.time()
    try:
        with httpx.Client(timeout=90, follow_redirects=True) as client:
            response = client.get(url, headers={"User-Agent": "WordFlow/2.0 (learning app; contact: dev@wordflow.local)"})
        ctype = response.headers.get("content-type", "")
        elapsed = time.time() - started
        print(f"{name}: HTTP {response.status_code} {ctype} {len(response.content)}B {elapsed:.1f}s")
        if response.status_code == 200 and ctype.startswith("image"):
            with open(f"probe_gen_{name}.jpg", "wb") as handle:
                handle.write(response.content)
    except Exception as error:  # noqa: BLE001 - probe script
        print(f"{name}: ERROR {type(error).__name__} {error} after {time.time() - started:.1f}s")
