"""Check Wikipedia lead images (semantic match) for a spread of vocabulary."""
import asyncio
import time

import httpx

WORDS = ["dog", "photosynthesis", "resilient", "jerk", "abort", "harbor", "mortgage",
         "fragile", "negotiate", "drought", "apprentice", "threshold"]


async def main():
    async with httpx.AsyncClient(timeout=httpx.Timeout(20.0, connect=10.0),
                                 headers={"User-Agent": "WordFlowAI/1.6 (probe)"}) as client:
        for word in WORDS:
            start = time.time()
            r = await client.get("https://en.wikipedia.org/w/api.php", params={
                "action": "query", "format": "json", "titles": word, "redirects": 1,
                "prop": "pageimages", "piprop": "thumbnail|name", "pithumbsize": 800,
            })
            pages = (r.json().get("query") or {}).get("pages") or {}
            page = next(iter(pages.values()))
            thumb = (page.get("thumbnail") or {}).get("source")
            print(f"{word:<15} {time.time() - start:4.1f}s page={page.get('title','-')[:22]:<22} "
                  f"{'IMG ' + thumb[:70] if thumb else 'no image'}")


asyncio.run(main())
