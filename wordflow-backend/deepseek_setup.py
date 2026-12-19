"""Verify a WordFlow key from a private pipe. Do not pass secrets as arguments."""
import asyncio
import os
import sys
from app.core.deepseek_key import save, read


async def main():
    import httpx
    key = sys.stdin.readline().strip() if "--input" in sys.argv else read()
    if not key:
        print("NO_KEY")
        return
    async with httpx.AsyncClient(timeout=15) as client:
        response = await client.get("https://api.deepseek.com/models",
                                    headers={"Authorization":"Bearer "+key})
        if response.status_code != 200:
            print("HTTP_"+str(response.status_code))
            return
        if "deepseek-flash" not in {r["id"] for r in response.json()["data"]}:
            print("MODEL_UNAVAILABLE")
            return
    if "--input" in sys.argv:
        save(key)
    if "--probe" not in sys.argv:
        print("SAVED")
        return
    os.environ["DATABASE_URL"] = "sqlite:///:memory:"
    from app.core.config import settings
    if not (settings.llm_windows_key and settings.llm_provider=="deepseek"
            and settings.llm_model=="deepseek-flash" and settings.llm_api_key==key):
        print("SETTINGS_MISMATCH")
        return
    from app.database.base import Base
    from app.database.session import engine, SessionLocal
    from app.services.ai.memory import generate_memory, MemoryRequest
    from app.core.exceptions import AppBusinessError
    Base.metadata.create_all(engine)
    with SessionLocal() as db:
        try:
            result = await generate_memory(db,MemoryRequest(target="look forward to",scene="第一次校园面试"),"test")
        except AppBusinessError as exc:
            print("PROBE_"+str(exc.code))
            return
        print("VERIFIED" if result.get("source")=="ai" else "INVALID")


if __name__=="__main__":
    try:
        asyncio.run(main())
    except Exception:
        print("ERROR")
