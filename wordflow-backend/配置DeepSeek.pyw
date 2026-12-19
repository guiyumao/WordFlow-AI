import tkinter as tk
from tkinter import ttk
from pathlib import Path
import subprocess
import threading
from queue import Queue

base = Path(__file__).resolve().parent
window = tk.Tk()
window.title("WordFlow AI  ·  配置 DeepSeek")
window.geometry("560x345")
window.resizable(False, False)
window.attributes("-topmost",True)
window.after(3000,lambda: window.attributes("-topmost",False))
box = ttk.Frame(window,padding=22)
box.pack(fill="both",expand=True)
ttk.Label(box,text="DeepSeek 官方  /  deepseek-flash",font=("Microsoft YaHei",14,"bold")).pack(anchor="w")
ttk.Label(box,text="密钥仅提交到 api.deepseek.com 验证，用 Windows 当前用户加密保存。\n请在下方粘贴 API Key，不要发到聊天里。",padding=(0,12)).pack(anchor="w")
entry = ttk.Entry(box,show="●",font=("Consolas",13),exportselection=False)
entry.pack(fill="x",ipady=5)
entry.focus_set()
probe = tk.BooleanVar(value=False)
opt = ttk.Checkbutton(box,variable=probe,text="同时生成一组场景练习验证效果（会消耗 API 额度）")
opt.pack(anchor="w",pady=12)
status = ttk.Label(box,text="只保存时会验证模型列表，不生成练习。",wraplength=500)
status.pack(anchor="w",pady=6)
result = Queue()
def worker(key,run):
    cmd = [str(base/".venv/Scripts/python.exe"),"-X","utf8","deepseek_setup.py","--input"]
    if run:
        cmd.append("--probe")
    try:
        p = subprocess.run(cmd,input=key+"\n",text=True,encoding="utf-8",cwd=base,
                           capture_output=True,timeout=155,creationflags=subprocess.CREATE_NO_WINDOW)
        result.put(p.stdout.strip() if p.returncode==0 else "ERROR")
    except Exception:
        result.put("ERROR")
def poll():
    if result.empty():
        window.after(250,poll)
        return
    code = result.get()
    message = {"SAVED":"官方密钥与模型验证通过，已加密保存。","VERIFIED":"验证成功，已生成并校验真实场景练习。",
               "HTTP_401":"密钥无效，请核对后重新输入。","HTTP_402":"账户余额不足，请检查 DeepSeek 账户。",
               "HTTP_429":"请求过于频繁，请稍后再试。","MODEL_UNAVAILABLE":"此账号未返回指定模型，请检查账号权限。",
               "PROBE_50212":"已保存，生成的练习未通过格式检查。","PROBE_50202":"已保存，生成失败，请检查账户余额及服务状态。",
               "PROBE_50201":"已保存，场景生成超时。"}
    status.config(text=message.get(code,"连接或验证失败，请检查网络与后端环境后再试。"))
    if code in {"SAVED","VERIFIED"}:
        submit.config(text="完成",command=window.destroy,state="normal")
    else:
        submit.config(state="normal")
        entry.config(state="normal")
        opt.config(state="normal")
def verify():
    key = entry.get().strip()
    if not key.startswith("sk-") or len(key)<16 or not key.isascii() or any(c.isspace() for c in key):
        status.config(text="请输入完整的 DeepSeek API Key。")
        return
    entry.delete(0,"end")
    for widget in (entry,opt,submit):
        widget.config(state="disabled")
    status.config(text="正在验证，请稍候…")
    threading.Thread(target=worker,args=(key,probe.get()),daemon=True).start()
    window.after(250,poll)
submit = ttk.Button(box,text="验证并保存",command=verify)
submit.pack(fill="x",ipady=5,pady=6)
window.mainloop()
