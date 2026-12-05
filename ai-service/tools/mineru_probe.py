"""MinerU 公共 API 小样本探针。

默认只检查本地 MinerU 结果 ZIP；本机 YAML 配置 Token 并指定 PDF 后才执行真实上传。
探针不写业务数据库，输出目录只保存元数据摘要和供应商结果包。
"""
from __future__ import annotations

import argparse
import hashlib
import json
import sys
import time
import zipfile
from pathlib import Path

import httpx
import yaml


API = "https://mineru.net/api/v4"


def sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def inspect_zip(path: Path) -> dict:
    """只读取清单和受限 JSON 摘要，不解压覆盖本地文件。"""
    with zipfile.ZipFile(path) as archive:
        names = archive.namelist()
        json_names = [name for name in names if name.lower().endswith(".json")]
        image_names = [name for name in names if name.lower().endswith((".png", ".jpg", ".jpeg", ".webp", ".svg"))]
        summaries = []
        for name in json_names:
            info = archive.getinfo(name)
            if info.file_size > 20 * 1024 * 1024:
                continue
            try:
                value = json.loads(archive.read(name))
            except (UnicodeDecodeError, json.JSONDecodeError):
                continue
            summaries.append({"name": name, "kind": type(value).__name__, "keys": sorted(value) if isinstance(value, dict) else None})
        return {"zipSha256": sha256(path), "entries": len(names), "images": image_names, "json": summaries}


def api_probe(pdf: Path, token: str, output: Path, timeout: float) -> dict:
    """按官方 v4 三阶段协议上传并保存原始结果 ZIP。"""
    if pdf.stat().st_size > 200 * 1024 * 1024:
        raise ValueError("样本超过 MinerU 公共 API 单文件 200 MB 限额")
    headers = {"Authorization": f"Bearer {token}"}
    with httpx.Client(timeout=timeout, follow_redirects=True) as client:
        response = client.post(f"{API}/file-urls/batch", headers=headers, json={"files": [{"name": pdf.name}]})
        if response.is_error:
            raise RuntimeError(f"MinerU batch HTTP {response.status_code}")
        body = response.json()
        if body.get("code") != 0:
            raise RuntimeError(f"MinerU batch rejected: {body.get('code')}")
        batch_id = body["data"]["batch_id"]
        upload_url = body["data"]["file_urls"][0]
        with pdf.open("rb") as stream:
            upload = client.put(upload_url, content=stream)
        if upload.is_error:
            raise RuntimeError(f"MinerU upload HTTP {upload.status_code}")
        for _ in range(60):
            result = client.get(f"{API}/extract-results/batch/{batch_id}", headers=headers)
            if result.is_error:
                raise RuntimeError(f"MinerU status HTTP {result.status_code}")
            result_body = result.json()
            if result_body.get("code") != 0:
                raise RuntimeError(f"MinerU result rejected: {result_body.get('code')}")
            item = (result_body.get("data") or {}).get("extract_result") or [{}]
            status = item[0].get("state")
            if status == "done":
                zip_url = item[0].get("full_zip_url")
                if not zip_url:
                    raise RuntimeError("MinerU completed without full_zip_url")
                archive = client.get(zip_url)
                if archive.is_error:
                    raise RuntimeError(f"MinerU result download HTTP {archive.status_code}")
                if len(archive.content) > 512 * 1024 * 1024:
                    raise RuntimeError("MinerU result ZIP exceeds 512 MiB probe limit")
                output.parent.mkdir(parents=True, exist_ok=True)
                output.write_bytes(archive.content)
                return {"batchId": batch_id, "state": status, "result": inspect_zip(output)}
            if status in {"failed", "error"}:
                raise RuntimeError(f"MinerU extraction failed: {item[0]}")
            time.sleep(5)
    raise TimeoutError(f"MinerU task did not finish: {batch_id}")


def main() -> int:
    parser = argparse.ArgumentParser(description="执行 MinerU 公共 API 小样本探针")
    parser.add_argument("--zip", type=Path, help="检查已有 MinerU 结果 ZIP")
    parser.add_argument("--pdf", type=Path, help="真实测试 PDF；Token从本机YAML读取")
    parser.add_argument("--config", type=Path, default=Path("config/application-local.yaml"),
                        help="复用AI服务现有本机配置文件")
    parser.add_argument("--output", type=Path, default=Path(".local/mineru-probe/result.zip"))
    parser.add_argument("--timeout", type=float, default=60)
    args = parser.parse_args()
    if args.zip:
        print(json.dumps(inspect_zip(args.zip), ensure_ascii=False, indent=2))
        return 0
    config = yaml.safe_load(args.config.read_text(encoding="utf-8")) if args.config.exists() else {}
    token = config.get("mineru", {}).get("apiToken") if isinstance(config, dict) else None
    if not args.pdf or not token:
        parser.error("真实 API 测试需要PDF及 config/application-local.yaml 中的 mineru.apiToken")
    print(json.dumps(api_probe(args.pdf, token, args.output, args.timeout), ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    sys.exit(main())
