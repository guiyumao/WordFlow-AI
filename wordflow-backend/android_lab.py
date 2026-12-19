"""Local Android integration server. One uncached lesson per run, no public listener."""
import os
import secrets
from pathlib import Path

if __name__ == "__main__":
    import uvicorn
    from fastapi.responses import JSONResponse
    root = Path(os.environ["LOCALAPPDATA"]) / "WordFlowAI"
    root.mkdir(exist_ok=True)
    os.environ.update(DATABASE_URL="sqlite:///" + (root / "android-lab.db").as_posix(),
                      JWT_SECRET=secrets.token_hex(32), SERVER_INSTANCE_ID="wordflow-android-lab-20261213")
    from app.main import app
    from app.services.ai import memory
    from app.core.exceptions import AppBusinessError

    provider = memory.get_llm_provider()
    if not provider:
        raise SystemExit("No model configured")

    class SingleLesson:
        used = False

        async def generate_json(self, system_prompt, user_prompt):
            if self.used:
                raise AppBusinessError(42901, "Test quota used", 429)
            self.used = True
            return await provider.generate_json(system_prompt, user_prompt)

    limited = SingleLesson()
    memory.get_llm_provider = lambda: limited

    @app.middleware("http")
    async def restrict_ai(request, call_next):
        path = request.url.path.rstrip("/")
        if path.startswith("/api/v1/ai") and path != "/api/v1/ai/memory":
            return JSONResponse({"message": "Memory test only"}, status_code=403)
        return await call_next(request)

    uvicorn.run(app, host="127.0.0.1", port=8002)
