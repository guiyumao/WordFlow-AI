"""Burst test: how many free generations can we get back to back before it pushes back?"""
import time
import urllib.parse
import concurrent.futures as futures

import httpx

PROMPTS = [
    "an abstract word meaning courage, shown as a lone climber silhouette on a ridge at dawn",
    "a person politely refusing an invitation, flat illustration",
    "close up of a hand sorting paper files on a desk",
    "a clock melting to suggest wasted time",
    "two friends arguing, flat illustration",
    "a signed contract on a table with a pen",
    "a plant growing out of cracked concrete",
    "a crowded subway platform at rush hour",
]


def one(index: int, prompt: str):
    url = ("https://image.pollinations.ai/prompt/" + urllib.parse.quote(prompt)
           + f"?width=800&height=600&nologo=true&seed={index}")
    started = time.time()
    try:
        with httpx.Client(timeout=120, follow_redirects=True) as client:
            response = client.get(url, headers={"User-Agent": "WordFlow/2.0"})
        size = len(response.content)
        ctype = response.headers.get("content-type", "")
        return index, response.status_code, ctype, size, time.time() - started
    except Exception as error:  # noqa: BLE001
        return index, "ERR", type(error).__name__, 0, time.time() - started


with futures.ThreadPoolExecutor(max_workers=4) as pool:
    rows = list(pool.map(lambda pair: one(*pair), enumerate(PROMPTS)))

for row in sorted(rows):
    print(f"#{row[0]}: {row[1]} {row[2]} {row[3]}B {row[4]:.1f}s")
