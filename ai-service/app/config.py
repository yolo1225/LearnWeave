from dataclasses import dataclass
from pathlib import Path
import hashlib
import json
from urllib.parse import urlparse

import yaml


def canonical(value) -> str:
    return json.dumps(value, ensure_ascii=False, sort_keys=True, separators=(",", ":"), allow_nan=False)


def digest(value) -> str:
    return hashlib.sha256(canonical(value).encode("utf-8")).hexdigest()


@dataclass(frozen=True)
class Settings:
    data: dict

    @classmethod
    def load(cls, path: Path):
        data = yaml.safe_load(path.read_text(encoding="utf-8"))
        if not isinstance(data, dict):
            raise ValueError("配置必须是YAML对象")
        for key in ("server", "java", "mysql", "chroma", "embedding", "chunking"):
            if not isinstance(data.get(key), dict):
                raise ValueError(f"缺少配置对象：{key}")
        for key in ("server", "mysql", "chroma"):
            if type(data[key]["port"]) is not int or not 1 <= data[key]["port"] <= 65535:
                raise ValueError("端口配置无效")
        for url in (data["java"]["baseUrl"], data["embedding"]["baseUrl"]):
            parsed = urlparse(url)
            if parsed.scheme not in {"http", "https"} or parsed.username or parsed.password:
                raise ValueError("服务地址配置无效")
        if type(data["chroma"]["ssl"]) is not bool:
            raise ValueError("ssl必须为布尔值")
        if len(data["server"]["serviceToken"]) < 32:
            raise ValueError("请配置至少32字符的内部服务凭据")
        e, c = data["embedding"], data["chunking"]
        if (e["provider"] != "aliyun" or type(e["dimensions"]) is not int or e["dimensions"] < 1
                or type(e["batchSize"]) is not int or not 1 <= e["batchSize"] <= 10
                or type(e["maxInputTokens"]) is not int or e["maxInputTokens"] < 1
                or not 1 <= c["childTokenLimit"] <= c["parentTokenLimit"]
                or c["childTokenLimit"] > e["maxInputTokens"]):
            raise ValueError("向量模型或分块配置无效")
        if urlparse(e["baseUrl"]).scheme != "https":
            raise ValueError("外部Embedding必须使用HTTPS")
        return cls(data)

    @property
    def profile(self):
        e = self.data["embedding"]
        # 凭据不进入向量空间指纹；改用量记录策略不需要重建向量。
        return digest({k: e[k] for k in ("provider", "baseUrl", "model", "dimensions")} | {
            "chunking": self.data["chunking"], "structureVersion": "structure-1", "metric": "cosine"})

    @property
    def blocked(self):
        e = self.data["embedding"]
        if not e["model"] or not e["apiKey"]:
            return "EMBEDDING_NOT_CONFIGURED"
        if not e["externalProcessingAllowed"]:
            return "EXTERNAL_PROCESSING_DISABLED"
        return None
