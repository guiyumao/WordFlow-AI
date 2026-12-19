"""Diagnose the stragglers: how many candidates each source returns and why download dies."""
import asyncio
import sys

sys.path.insert(0, ".")
from app.services.ai import scene_image as scene  # noqa: E402

WORDS = ["victim", "club", "fuel", "criminal", "penny", "robber", "recorder", "greeting",
         "fragrance", "equator", "mirror", "painful", "lonely", "congestion"]


async def main() -> None:
    for word in WORDS:
        found, notes = await scene.search(word)
        print(f"\n== {word}: {len(found)} candidates notes={notes}")
        for candidate in found[:6]:
            try:
                data, ext = await scene._download(candidate)
                print(f"   ok {candidate.provider_name} {len(data)}B {ext}")
            except Exception as error:  # noqa: BLE001
                status = getattr(getattr(error, "response", None), "status_code", "")
                print(f"   fail {candidate.provider_name}{status} {type(error).__name__} "
                      f"{str(error)[:40]} {candidate.url[:70]}")


asyncio.run(main())
