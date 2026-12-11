"""管理员配置持久化；运行中的向量空间只在进程重启时切换。"""
from copy import deepcopy
from hashlib import sha256
import os
from pathlib import Path
import tempfile
import threading

from fastapi import Depends, HTTPException
from pydantic import BaseModel, ConfigDict, Field
import yaml

from app.config import Settings


class EmbeddingChange(BaseModel):
    model_config = ConfigDict(extra="forbid")
    expectedVersion: str = Field(pattern=r"^[0-9a-f]{64}$")
    model: str = Field(min_length=1, max_length=128, pattern=r"^[a-zA-Z0-9._-]+$")
    dimensions: int = Field(strict=True, ge=1, le=4096)
    batchSize: int = Field(strict=True, ge=1, le=10)
    maxInputTokens: int = Field(strict=True, ge=1, le=32768)
    externalProcessingAllowed: bool
    apiKey: str | None = Field(default=None, max_length=2048)


class RuntimeConfig:
    def __init__(self, settings, path):
        self.active = settings
        self.path = Path(path).resolve() if path else None
        self.lock = threading.Lock()

    def read(self):
        if self.path is None:
            raise HTTPException(503, "RUNTIME_CONFIG_READ_ONLY")
        try:
            raw = self.path.read_bytes()
            return raw, yaml.safe_load(raw)
        except (OSError, yaml.YAMLError):
            raise HTTPException(503, "RUNTIME_CONFIG_UNAVAILABLE") from None

    def view(self):
        raw, data = self.read()
        e = data["embedding"]
        return {"version": sha256(raw).hexdigest(), "provider": e["provider"],
                "baseUrl": e["baseUrl"],
                **{k: e[k] for k in ("model", "dimensions", "batchSize", "maxInputTokens", "externalProcessingAllowed")},
                "apiKeyConfigured": bool(e["apiKey"]),
                "activeModel": self.active.data["embedding"]["model"],
                "activeDimensions": self.active.data["embedding"]["dimensions"],
                "activeProfile": self.active.profile,
                "blockedReason": self.active.blocked,
                "restartRequired": e != self.active.data["embedding"]}

    def save(self, change):
        with self.lock:
            raw, data = self.read()
            if sha256(raw).hexdigest() != change.expectedVersion:
                raise HTTPException(409, "RUNTIME_CONFIG_VERSION_CONFLICT")
            data = deepcopy(data)
            e = data["embedding"]
            for key in ("model", "dimensions", "batchSize", "maxInputTokens", "externalProcessingAllowed"):
                e[key] = getattr(change, key)
            if change.apiKey and change.apiKey.strip():
                e["apiKey"] = change.apiKey.strip()
            if data["chunking"]["childTokenLimit"] > e["maxInputTokens"]:
                raise HTTPException(422, "EMBEDDING_TOKEN_LIMIT_TOO_SMALL")
            # 复用完整配置校验；失败时不修改原文件。
            temporary = None
            try:
                with tempfile.NamedTemporaryFile(mode="w", encoding="utf-8", dir=self.path.parent,
                                                 prefix=".runtime-", suffix=".yaml", delete=False) as f:
                    temporary = Path(f.name)
                    yaml.safe_dump(data, f, allow_unicode=True, sort_keys=False)
                    f.flush()
                    os.fsync(f.fileno())
                Settings.load(temporary)
                os.replace(temporary, self.path)
            except ValueError:
                raise HTTPException(422, "INVALID_EMBEDDING_CONFIG") from None
            except OSError:
                raise HTTPException(503, "RUNTIME_CONFIG_WRITE_FAILED") from None
            finally:
                if temporary and temporary.exists():
                    temporary.unlink()
            return self.view()


def register_runtime_config(app, settings, path, auth):
    runtime = RuntimeConfig(settings, path)

    @app.get("/internal/v1/runtime/embedding", dependencies=[Depends(auth)])
    def get_embedding_config():
        with runtime.lock:
            return runtime.view()

    @app.put("/internal/v1/runtime/embedding", dependencies=[Depends(auth)])
    def save_embedding_config(change: EmbeddingChange):
        return runtime.save(change)
