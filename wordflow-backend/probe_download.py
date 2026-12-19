"""Diagnose thumbnail downloads: status codes and timings per candidate."""
import asyncio
import time

import httpx

from app.services.ai.scene_image import search, USER_AGENT


async def main():
    for word in ("resilient", "jerk", "dog"):
        found, notes = await search(word)
        print(f"== {word} candidates={len(found)} notes={notes}")
        for cand in found[:4]:
            start = time.time()
            try:
                async with httpx.AsyncClient(timeout=httpx.Timeout(25.0, connect=10.0),
                                             follow_redirects=True) as client:
                    resp = await client.get(cand.url, headers={"User-Agent": USER_AGENT,
                                                               "Accept": "image/avif,image/webp,image/*,*/*;q=0.8"})
                print(f"   {resp.status_code} {len(resp.content):>7}B {time.time() - start:5.1f}s "
                      f"{resp.headers.get('content-type')} {cand.url[:110]}")
            except Exception as exc:  # noqa: BLE001
                print(f"   FAIL {type(exc).__name__} {time.time() - start:5.1f}s {cand.url[:110]}")


asyncio.run(main())
