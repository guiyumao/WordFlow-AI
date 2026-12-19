"""Why do words that obviously have photos still fail? Walk the stages one by one."""
import asyncio
import sys

import httpx

sys.path.insert(0, ".")
from app.services.ai.scene_image import (  # noqa: E402
    SceneImageRequest,
    _openverse,
    _wikimedia,
    _wikipedia,
    _download,
)

WORDS = ["victim", "club", "fuel", "criminal", "hardware", "penny", "equator", "robber",
         "recorder", "greeting", "fragrance", "miracle"]


async def main() -> None:
    for word in WORDS:
        print(f"\n== {word}")
        for searcher, name in ((_wikipedia, "wiki"), (_wikimedia, "commons"), (_openverse, "openverse")):
            try:
                found = await searcher(word)
            except Exception as error:  # noqa: BLE001
                print(f"  {name}: ERROR {type(error).__name__} {str(error)[:80]}")
                continue
            print(f"  {name}: {len(found)} candidates")
            for candidate in found[:3]:
                try:
                    data, ext = await _download(candidate)
                    print(f"    ok {len(data)}B {ext} {candidate.width}x{candidate.height}")
                except Exception as error:  # noqa: BLE001
                    detail = str(error)[:60]
                    status = ""
                    if isinstance(error, httpx.HTTPStatusError):
                        status = f" {error.response.status_code}"
                    print(f"    fail{status} {type(error).__name__} {detail} <- {candidate.url[:90]}")


asyncio.run(main())
