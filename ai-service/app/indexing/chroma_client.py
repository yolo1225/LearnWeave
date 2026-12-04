import argparse
from dataclasses import dataclass
from pathlib import Path
import subprocess
import sys
import uuid

import chromadb
import yaml


@dataclass(frozen=True)
class ChromaConfig:
    host: str
    port: int
    ssl: bool
    data_directory: Path


def load_chroma_config(path: Path) -> ChromaConfig:
    # 应用配置由明确文件路径加载，不读取或合并进程环境变量。
    root = yaml.safe_load(path.read_text(encoding="utf-8"))
    if not isinstance(root, dict) or not isinstance(root.get("chroma"), dict):
        raise ValueError("配置缺少chroma对象")
    data = root["chroma"]
    expected = {"host", "port", "ssl", "dataDirectory"}
    if set(data) != expected:
        raise ValueError("Chroma配置字段缺失或包含未知字段")
    host, port, ssl, directory = (data[k] for k in
                                ("host", "port", "ssl", "dataDirectory"))
    if (not isinstance(host, str) or not host.strip()
            or type(port) is not int or not 1 <= port <= 65535
            or type(ssl) is not bool
            or not isinstance(directory, str) or not directory.strip()):
        raise ValueError("Chroma连接或持久目录配置非法")
    data_path = Path(directory)
    if not data_path.is_absolute():
        data_path = (path.resolve().parent.parent / data_path).resolve()
    return ChromaConfig(host.strip(), port, ssl, data_path)


def create_chroma_client(config: ChromaConfig):
    # API/worker启动时创建并注入依赖；不为每个chunk重复建立客户端。
    client = chromadb.HttpClient(host=config.host, port=config.port, ssl=config.ssl)
    client.heartbeat()
    return client


def verify_collection(client, name: str) -> None:
    # 同一合成样例既用于即时读写验证，也用于服务重启后的持久化检查。
    collection = client.get_collection(name=name, embedding_function=None)
    assert collection.count() == 2
    result = collection.query(
        query_embeddings=[[1.0, 0.0, 0.0]], n_results=2,
        include=["distances", "metadatas"],
    )
    assert result["ids"][0][0] == "chunk-join"
    assert abs(result["distances"][0][0]) < 1e-5


def main() -> None:
    parser = argparse.ArgumentParser(description="从YAML配置启动或验证本地Chroma")
    parser.add_argument("action", choices=["start", "heartbeat", "smoke",
                                           "persist-create", "persist-check"])
    parser.add_argument("--config", type=Path, required=True)
    parser.add_argument("--collection")
    args = parser.parse_args()
    config = load_chroma_config(args.config)
    if args.action == "start":
        # 本地工具只支持回环地址和明文HTTP；生产TLS由独立部署方案提供。
        if config.host not in {"127.0.0.1", "localhost"} or config.ssl:
            raise ValueError("本地启动仅支持回环地址且ssl=false")
        config.data_directory.mkdir(parents=True, exist_ok=True)
        executable = Path(sys.executable).with_name("chroma.exe")
        if not executable.is_file():
            raise FileNotFoundError("当前Python环境缺少chroma.exe，请检查安装")
        subprocess.run([str(executable), "run", "--host", config.host,
                        "--port", str(config.port), "--path",
                        str(config.data_directory)], check=True)
        return
    client = create_chroma_client(config)
    if args.action == "heartbeat":
        print("Chroma连接成功：", client.heartbeat())
        return
    if args.action == "persist-check":
        # 只允许检查和删除本教程的测试集合，不接受任意业务集合名。
        if not args.collection or not args.collection.startswith("lw-persist-"):
            raise ValueError("请提供persist-create返回的测试集合名")
        verify_collection(client, args.collection)
        client.delete_collection(name=args.collection)
        print("重启持久化验证通过，测试集合已删除")
        return
    prefix = "lw-persist-" if args.action == "persist-create" else "lw-smoke-"
    name = prefix + uuid.uuid4().hex
    created, keep = False, False
    try:
        collection = client.create_collection(
            name=name, embedding_function=None,
            configuration={"hnsw": {"space": "cosine"}},
        )
        created = True
        for _ in range(2):
            # 手工合成三维向量；不下载模型、不发送正文、不调用Embedding。
            collection.upsert(
                ids=["chunk-join", "chunk-null"],
                embeddings=[[1.0, 0.0, 0.0], [0.0, 1.0, 0.0]],
                metadatas=[{"buildId": "smoke", "parentId": "parent-join"},
                           {"buildId": "smoke", "parentId": "parent-null"}],
            )
        verify_collection(client, name)
        keep = args.action == "persist-create"
        print("连接、写入、重复upsert及查询通过；测试集合：", name)
        if keep:
            print("请记录集合名，重启服务后用persist-check检查并删除")
    finally:
        if created and not keep:
            # 只清理本次随机测试集合，禁止reset或清空数据目录。
            client.delete_collection(name=name)
            print("已删除测试集合：", name)


if __name__ == "__main__":
    main()
