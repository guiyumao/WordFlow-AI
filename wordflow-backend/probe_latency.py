"""Measure where the seconds go: metadata API vs thumbnail download."""
import asyncio
import time

import httpx

TIMEOUT = httpx.Timeout(30.0, connect=10.0)


async def timed(label, fn):
    start = time.time()
    try:
        result = await fn()
        print(f"{label:<34} {time.time() - start:6.1f}s  {result}")
    except Exception as exc:  # noqa: BLE001
        print(f"{label:<34} {time.time() - start:6.1f}s  FAIL {type(exc).__name__}: {str(exc)[:80]}")


async def main():
    async with httpx.AsyncClient(timeout=TIMEOUT, follow_redirects=True,
                                 headers={"User-Agent": "WordFlowAI/1.6 (probe)"}) as client:
        async def openverse():
            r = await client.get("https://api.openverse.org/v1/images/",
                                 params={"q": "dog", "page_size": 5, "size": "large"})
            data = r.json()
            first = (data.get("results") or [{}])[0]
            return f"{r.status_code} n={data.get('result_count')} keys={sorted(first)[:6]} thumb={str(first.get('thumbnail'))[:60]}"

        async def commons(limit, width):
            r = await client.get("https://commons.wikimedia.org/w/api.php", params={
                "action": "query", "format": "json", "generator": "search",
                "gsrsearch": "dog filetype:bitmap", "gsrnamespace": 6, "gsrlimit": limit,
                "prop": "imageinfo", "iiprop": "url|size|mime|extmetadata", "iiurlwidth": width})
            pages = (r.json().get("query") or {}).get("pages") or {}
            thumb = next(iter(pages.values()))["imageinfo"][0]["thumburl"]
            return f"{r.status_code} n={len(pages)} thumb={thumb[:80]}"

        await timed("openverse list", openverse)
        await timed("commons list limit=20", lambda: commons(20, 900))
        await timed("commons list limit=5 w=640", lambda: commons(5, 640))

        async def thumb(url):
            r = await client.get(url)
            return f"{r.status_code} {len(r.content)}B {r.headers.get('content-type')}"

        r = await client.get("https://commons.wikimedia.org/w/api.php", params={
            "action": "query", "format": "json", "generator": "search",
            "gsrsearch": "dog filetype:bitmap", "gsrnamespace": 6, "gsrlimit": 5,
            "prop": "imageinfo", "iiprop": "url|size", "iiurlwidth": 640})
        pages = (r.json().get("query") or {}).get("pages") or {}
        url = next(iter(pages.values()))["imageinfo"][0]["thumburl"]
        await timed("commons thumb download", lambda: thumb(url))


asyncio.run(main())
