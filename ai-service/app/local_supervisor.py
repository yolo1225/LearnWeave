"""本机前台同时管理Chroma和AI服务；Ctrl+C时只停止本脚本创建的进程。"""
from pathlib import Path
import argparse
import queue
import socket
import subprocess
import sys
import threading
import time
import httpx
from urllib.parse import urlsplit

from sqlalchemy import select, func
from app.config import Settings
from app.db import Task, sessions
from app.indexing.chroma_client import create_chroma_client, load_chroma_config


def port_open(host: str, port: int) -> bool:
    # 只判断本机监听状态，不结束不认识的进程。
    try:
        with socket.create_connection((host, port), timeout=0.5):
            return True
    except OSError:
        return False


def stream_output(name: str, stream, messages: queue.Queue, finished: threading.Event):
    try:
        for line in iter(stream.readline, b""):
            messages.put((name, line.decode("utf-8", errors="replace").rstrip()))
    finally:
        finished.set()


def stop_owned(process: subprocess.Popen | None, name: str):
    # 仅停止本脚本直接创建的子进程，绝不按端口杀未知进程。
    if process is None or process.poll() is not None:
        return
    print(f"[{name}] 正在停止…", flush=True)
    process.terminate()
    try:
        process.wait(timeout=8)
    except subprocess.TimeoutExpired:
        process.kill()
        process.wait(timeout=3)


def main():
    parser = argparse.ArgumentParser(description="单终端启动LearnWeave Chroma与AI服务")
    parser.add_argument("--config", type=Path, default=Path("config/application-local.yaml"))
    args = parser.parse_args()
    settings = Settings.load(args.config)
    chroma = load_chroma_config(args.config)
    data = settings.data
    python = Path(sys.executable).resolve()
    chroma_executable = python.with_name("chroma.exe")
    if not chroma_executable.is_file():
        raise SystemExit("找不到当前Python环境的chroma.exe，请检查依赖安装。")

    java = urlsplit(data["java"]["baseUrl"])
    if not java.hostname or not port_open(java.hostname, java.port or (443 if java.scheme == "https" else 80)):
        print("[提示] Java业务后端当前未监听；AI会启动，但无法处理真实来源任务。", flush=True)

    factory = sessions(settings)
    with factory() as db:
        pending = db.scalar(select(func.count()).select_from(Task).where(Task.state.in_(["queued", "running"]))) or 0
    if pending and not settings.blocked:
        answer = input(f"发现{pending}个待处理索引任务；启动worker可能调用阿里云Embedding。继续？[y/N] ").strip().lower()
        if answer not in {"y", "yes"}:
            raise SystemExit("已取消启动，未消费索引任务。")

    api_host, api_port = data["server"]["host"], data["server"]["port"]
    if port_open(api_host, api_port):
        raise SystemExit(f"AI服务端口{api_port}已被占用；请检查现有服务窗口，不重复启动。")

    processes: dict[str, subprocess.Popen] = {}
    messages: queue.Queue = queue.Queue()
    readers: list[threading.Thread] = []
    finished: dict[str, threading.Event] = {}
    try:
        if port_open(chroma.host, chroma.port):
            raise RuntimeError(f"Chroma端口{chroma.port}已被独立进程占用；先在旧Chroma窗口按Ctrl+C，再重新启动。")
        processes["Chroma"] = subprocess.Popen(
                [str(chroma_executable), "run", "--host", chroma.host, "--port", str(chroma.port),
                 "--path", str(chroma.data_directory)],
                cwd=str(Path.cwd()), stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                creationflags=subprocess.CREATE_NEW_PROCESS_GROUP,
            )
        finished["Chroma"] = threading.Event()
        thread = threading.Thread(target=stream_output, args=("Chroma", processes["Chroma"].stdout,
                                  messages, finished["Chroma"]), daemon=True)
        thread.start(); readers.append(thread)
        print(f"[启动] ChromaDB {chroma.host}:{chroma.port}", flush=True)
        client = None
        for _ in range(60):
            if processes["Chroma"].poll() is not None:
                raise RuntimeError("Chroma进程已退出；查看上方日志。")
            try:
                client = create_chroma_client(chroma)
                break
            except Exception:
                time.sleep(0.5)
        if client is None:
            raise RuntimeError("等待Chroma健康检查超时；查看上方日志。")
        print("[就绪] Chroma健康检查通过。", flush=True)

        processes["AI"] = subprocess.Popen(
            [str(python), "-m", "app.main", "--config", str(args.config)],
            cwd=str(Path.cwd()), stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
            creationflags=subprocess.CREATE_NEW_PROCESS_GROUP,
        )
        finished["AI"] = threading.Event()
        thread = threading.Thread(target=stream_output, args=("AI", processes["AI"].stdout,
                                  messages, finished["AI"]), daemon=True)
        thread.start(); readers.append(thread)
        print(f"[启动] AI API/worker {api_host}:{api_port}", flush=True)
        print("两个服务共用此终端日志；按Ctrl+C停止本次启动的服务并返回命令提示符。", flush=True)

        api_ready = False
        for _ in range(40):
            if processes["AI"].poll() is not None:
                raise RuntimeError("AI服务进程已退出；查看上方日志。")
            while not messages.empty():
                name, line = messages.get()
                print(f"[{name}] {line}", flush=True)
            try:
                response = httpx.get(f"http://{api_host}:{api_port}/internal/v1/capabilities",
                    headers={"Authorization": "Bearer " + data["server"]["serviceToken"]}, timeout=0.5)
                if response.status_code == 200:
                    api_ready = True
                    break
            except httpx.HTTPError:
                time.sleep(0.25)
        if not api_ready:
            raise RuntimeError("AI服务未在预期端口就绪；查看上方日志。")
        print("[就绪] AI服务已监听。", flush=True)

        while True:
            while not messages.empty():
                name, line = messages.get()
                print(f"[{name}] {line}", flush=True)
            for name, process in processes.items():
                if process.poll() is not None:
                    raise RuntimeError(f"{name}进程已退出，返回码{process.returncode}。")
            time.sleep(0.1)
    except KeyboardInterrupt:
        print("\n收到Ctrl+C。", flush=True)
    finally:
        for name in ("AI", "Chroma"):
            stop_owned(processes.get(name), name)


if __name__ == "__main__":
    try:
        main()
    except Exception as error:
        print(f"[错误] {type(error).__name__}: {error}", file=sys.stderr, flush=True)
        raise SystemExit(1)
