"""Refetch a few words after the brand-name ranking fix, so the sheet shows the new picks."""
import asyncio
import sys

sys.path.insert(0, ".")
from app.services.ai import scene_image as scene  # noqa: E402

WORDS = ["penny", "fuel", "trade", "criminal", "victim", "dog", "hardware"]


async def main() -> None:
    for word in WORDS:
        try:
            meta = await scene.provide(scene.SceneImageRequest(word=word))
        except Exception as error:  # noqa: BLE001
            print(f"{word:10s} failed {type(error).__name__}")
            continue
        print(f"{word:10s} {meta['provider_name']:10s} {meta['title'][:60]!r}")


asyncio.run(main())
