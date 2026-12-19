"""Live probe: call the real search/generation services for a handful of words."""
import asyncio
import os
import sys
import time

os.environ.setdefault("SCENE_IMAGE_DIR", ".work/scene-probe")

from app.services.ai.scene_image import SceneImageRequest, provide, search_query, generation_prompt  # noqa: E402

CASES = [
    ("dog", "狗", "", "The dog ran across the park."),
    ("abort", "中止", "控制室警报", "Captain! We have to abort!"),
    ("resilient", "有韧性的", "", "She stayed resilient after the setback."),
    ("photosynthesis", "光合作用", "", "Plants use photosynthesis to make food."),
    ("jerk", "混蛋", "工作室争吵", "You're a jerk, Thom."),
]


async def main() -> int:
    failed = 0
    for word, zh, scene, sentence in CASES:
        request = SceneImageRequest(word=word, meaning_zh=zh, scene_zh=scene, sentence=sentence)
        started = time.time()
        print(f"--- {word}\n    query={search_query(request)!r}\n    prompt={generation_prompt(request)[:110]!r}")
        try:
            meta = await provide(request)
        except Exception as exc:  # noqa: BLE001 - probe wants the message
            failed += 1
            print(f"    FAIL {type(exc).__name__}: {str(exc)[:140]}")
            continue
        print(f"    {meta['provider']}/{meta['provider_name']} {meta['bytes']}B "
              f"{meta['width']}x{meta['height']} {time.time() - started:.1f}s cached={meta['cached']}")
        print(f"    {meta['license']} | {meta['author'][:40]} | {meta['file']}")
    return failed


if __name__ == "__main__":
    sys.exit(1 if asyncio.run(main()) else 0)
