"""Check the concept fallback on the words that were still failing."""
import asyncio
import sys

sys.path.insert(0, ".")
from app.services.ai import scene_image as scene  # noqa: E402

WORDS = ["painful", "lonely", "naval", "enthusiastic", "passive", "printed", "inverse",
         "reticent", "unit", "criminal", "miracle", "caution", "clearing", "shortfall",
         "consist", "reproduce", "restrain", "resilient", "jerk", "skill"]


async def main() -> None:
    for word in WORDS:
        try:
            found = await scene._wikipedia_concept(word)
        except Exception as error:  # noqa: BLE001
            print(f"{word:14s} ERROR {type(error).__name__}")
            continue
        if found:
            item = found[0]
            print(f"{word:14s} -> {item.title!r} {item.width}x{item.height} {item.license}")
        else:
            print(f"{word:14s} -> none")


asyncio.run(main())
