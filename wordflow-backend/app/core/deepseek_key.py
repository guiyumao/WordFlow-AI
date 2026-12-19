import ctypes
import os
import tempfile
from pathlib import Path


class Blob(ctypes.Structure):
    _fields_ = [("size", ctypes.c_uint32), ("data", ctypes.c_void_p)]


def _crypt(data: bytes, protect: bool) -> bytes:
    buf = ctypes.create_string_buffer(data)
    source = Blob(len(data), ctypes.addressof(buf))
    dest = Blob()
    api = ctypes.WinDLL("crypt32", use_last_error=True)
    call = api.CryptProtectData if protect else api.CryptUnprotectData
    if not call(ctypes.byref(source), None, None, None, None, 1, ctypes.byref(dest)):
        raise ctypes.WinError(ctypes.get_last_error())
    try:
        return ctypes.string_at(dest.data, dest.size)
    finally:
        ctypes.memset(dest.data, 0, dest.size)
        ctypes.windll.kernel32.LocalFree(ctypes.c_void_p(dest.data))


def keyfile():
    return Path(os.environ["LOCALAPPDATA"]) / "WordFlowAI" / "deepseek.dpapi"


def save(key: str):
    if not key.startswith("sk-") or len(key)<16 or not key.isascii() or any(c.isspace() for c in key):
        raise ValueError("invalid key format")
    path = keyfile()
    path.parent.mkdir(parents=True, exist_ok=True)
    encrypted = _crypt(key.encode(), True)
    if _crypt(encrypted, False) != key.encode():
        raise OSError("cannot decrypt")
    with tempfile.NamedTemporaryFile(dir=path.parent, delete=False) as temp:
        temp.write(encrypted)
    try:
        os.replace(temp.name, path)
    finally:
        Path(temp.name).unlink(missing_ok=True)


def read():
    if os.name != "nt":
        return ""
    try:
        return _crypt(keyfile().read_bytes(), False).decode()
    except (OSError, UnicodeError, KeyError):
        return ""
