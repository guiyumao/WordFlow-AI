import asyncio, time, httpx
from urllib.parse import quote, urlencode

PROMPTS = [
 "flat illustration: a person yelling in an office, no text",
 'editorial flat illustration in a calm muted palette, the concept of "jerk" (混蛋), scene: You\'re a jerk, Thom., clear subject, soft light, no text, no letters, no watermark',
]
async def one(p, seed):
    q = urlencode({"width":800,"height":600,"nologo":"true","seed":seed})
    url = f"https://image.pollinations.ai/prompt/{quote(p)}?{q}"
    start=time.time()
    async with httpx.AsyncClient(timeout=httpx.Timeout(70.0, connect=10.0)) as c:
        r = await c.get(url, headers={"User-Agent":"WordFlowAI/1.6"})
        print(f"{len(p):3d} chars seed={seed} -> {r.status_code} {len(r.content)}B {r.headers.get('content-type')} {time.time()-start:.1f}s")
        if r.status_code != 200: print("   body:", r.text[:200])
for i,p in enumerate(PROMPTS):
    for s in (1000, 4242):
        try: asyncio.run(one(p,s))
        except Exception as e: print("FAIL", type(e).__name__, str(e)[:120])
