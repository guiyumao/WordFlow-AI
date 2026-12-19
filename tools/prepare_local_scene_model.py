"""Fetch pinned model in verified resumable chunks, then run the local pilot."""
import concurrent.futures as cf
import hashlib
import json
import os
import re
from pathlib import Path
import subprocess
import time
from urllib.parse import quote

BASE=Path(__file__).resolve().parents[1]
STATE=BASE/"outputs/scene-batch-work"
RUNTIME=STATE/"runtime"
TARGET=RUNTIME/"wordflow-qwen-verified.gguf"
PART=RUNTIME/"wordflow-model.part"
SIZE=2497281120
SHA="3605803b982cb64aead44f6c1b2ae36e3acdb41d8e46c8a94c6533bc4c67e597"
URL="https://huggingface.co/unsloth/Qwen3-4B-Instruct-2507-GGUF/resolve/main/Qwen3-4B-Instruct-2507-Q4_K_M.gguf?download=true"
BITS=RUNTIME/"parts"
BITS.mkdir(exist_ok=True)
CHUNK=16*1024*1024
CURL=Path(os.environ["SystemRoot"])/"System32/curl.exe"
MARK=STATE/"setup-status.json"


def status(**opts):
    opts["updated_epoch"]=time.time()
    tmp=MARK.with_suffix(".tmp")
    tmp.write_text(json.dumps(opts),encoding="utf-8")
    tmp.replace(MARK)


def chunk(start,end):
    f=BITS/f"{start}.bin"
    h=BITS/f"{start}.http"
    expected=end-start+1
    range_value=f"bytes {start}-{end}/{SIZE}"
    for n in range(3):
        if ((STATE/"pause-local.txt").exists()):
            raise RuntimeError("paused by pause-local.txt")
        if (f.exists() and f.stat().st_size==expected and h.exists()
            and range_value in h.read_text(encoding="latin-1").lower()):
            return f
        u=URL+f"&wf_chunk={start}"
        result=subprocess.run([str(CURL),"--fail","--silent","--show-error","--location",
            "--range",f"{start}-{end}","--max-time","180","--max-filesize",str(expected),
            "--dump-header",str(h),"--output",str(f),u],capture_output=True,
            creationflags=subprocess.CREATE_NO_WINDOW)
        if (result.returncode == 0 and f.exists() and f.stat().st_size==expected
            and range_value in h.read_text(encoding="latin-1").lower()):
            return f
        time.sleep(n+1)
    raise RuntimeError(f"download stalled or server refused byte range {start}-{end}")


def verified(path):
    if not path.is_file() or path.stat().st_size != SIZE:
        return False
    with path.open("rb") as f:
        return hashlib.file_digest(f,"sha256").hexdigest()==SHA


def main():
    if not verified(TARGET):
        status(phase="downloading",downloaded=0,total=SIZE)
        # Stream downloads a window at a time, avoiding simultaneous second full model copies.
        assembled=PART.stat().st_size if PART.exists() else 0
        if assembled > SIZE or (assembled < SIZE and assembled % CHUNK):
            raise RuntimeError("Partial output length is inconsistent; keep for inspection")
        windows=list(range(assembled,SIZE,CHUNK))
        with PART.open("ab") as out, cf.ThreadPoolExecutor(max_workers=8) as pool:
            for i in range(0,len(windows),8):
                items=[(start,pool.submit(chunk,start,min(start+CHUNK,SIZE)-1)) for start in windows[i:i+8]]
                for start, future in items:
                    f=future.result()
                    out.write(f.read_bytes())
                    out.flush()
                    os.fsync(out.fileno())
                    assembled=out.tell()
                    f.unlink()
                    status(phase="downloading",downloaded=assembled,total=SIZE)
                    print(f"{assembled}/{SIZE}",flush=True)
        if not verified(PART):
            raise RuntimeError("Model SHA-256 verification failed")
        PART.replace(TARGET)
    status(phase="running_pilot",downloaded=SIZE,total=SIZE)
    shell=Path(os.environ["ProgramFiles"])/"PowerShell/7/pwsh.exe"
    if not shell.exists():
        shell=Path(os.environ["SystemRoot"])/"System32/WindowsPowerShell/v1.0/powershell.exe"
    result=subprocess.run([str(shell),"-NoProfile","-File",str(BASE/"tools/run_local_scene_pack.ps1")],
                          cwd=BASE,creationflags=subprocess.CREATE_NO_WINDOW)
    if result.returncode:
        raise RuntimeError(f"Pilot launcher exit code {result.returncode}")
    status(phase="pilot_finished",downloaded=SIZE,total=SIZE)


if __name__=="__main__":
    try:
        main()
    except Exception as exc:
        status(phase="blocked",error=str(exc))
        raise
