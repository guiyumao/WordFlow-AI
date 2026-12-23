from pathlib import Path
import uvicorn
from fastapi.responses import FileResponse
from fastapi.staticfiles import StaticFiles
from app.main import app

dist = Path(__file__).resolve().parents[1] / "web" / "dist"

@app.get("/login", include_in_schema=False)
@app.get("/learn", include_in_schema=False)
@app.get("/admin", include_in_schema=False)
def entry():
    return FileResponse(dist / "index.html")

app.mount("/", StaticFiles(directory=dist, html=True), name="web")

if __name__ == "__main__":
    import sys
    if "--open" in sys.argv:
        import threading
        import time
        import webbrowser
        from urllib.request import urlopen

        def open_when_ready():
            for _ in range(40):
                try:
                    with urlopen("http://127.0.0.1:8019/api/v1/health", timeout=1) as response:
                        if response.status == 200:
                            webbrowser.open("http://127.0.0.1:8019/login")
                            return
                except OSError:
                    time.sleep(0.5)

        threading.Thread(target=open_when_ready, daemon=True).start()
    uvicorn.run(app, host="127.0.0.1", port=8019)
