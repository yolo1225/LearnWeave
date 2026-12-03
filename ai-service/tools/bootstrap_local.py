"""只用于本机初始化；不将Java业务库凭据提供给Python运行进程。"""
import argparse
from pathlib import Path
import secrets
import sys
import yaml
import pymysql


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--java-config", type=Path, required=True)
    parser.add_argument("--java-base", type=Path, required=True)
    args = parser.parse_args()
    base = yaml.safe_load(args.java_base.read_text(encoding="utf-8"))
    local = yaml.safe_load(args.java_config.read_text(encoding="utf-8"))
    admin = base["spring"]["datasource"] | local.get("spring", {}).get("datasource", {})
    config_path = Path("config/application-local.yaml")
    migration_path = Path("config/application-migration.local.yaml")
    if config_path.exists() or migration_path.exists():
        raise SystemExit("本机AI配置已存在，保留现有配置，不自动覆盖或轮换数据库密码。")
    config = yaml.safe_load(Path("config/application.example.yaml").read_text(encoding="utf-8"))
    config["server"]["serviceToken"] = secrets.token_urlsafe(48)
    runtime_password, migration_password = secrets.token_urlsafe(32), secrets.token_urlsafe(32)
    # 初始化账号只在loopback执行；管理员凭据不写入AI配置。
    connection = pymysql.connect(host="127.0.0.1", port=3306, user=admin["username"], password=str(admin["password"]), autocommit=True)
    with connection:
        with connection.cursor() as cursor:
            cursor.execute("SELECT User FROM mysql.user WHERE User IN ('learnweave_ai','learnweave_ai_migrate')")
            if cursor.fetchone():
                raise SystemExit("AI数据库账号已存在，请核对现有配置，不自动改密码。")
            cursor.execute("CREATE DATABASE IF NOT EXISTS learnweave_ai CHARACTER SET utf8mb4")
            cursor.execute("CREATE USER 'learnweave_ai'@'localhost' IDENTIFIED BY %s", (runtime_password,))
            cursor.execute("CREATE USER 'learnweave_ai_migrate'@'localhost' IDENTIFIED BY %s", (migration_password,))
            cursor.execute("GRANT SELECT,INSERT,UPDATE,DELETE ON learnweave_ai.* TO 'learnweave_ai'@'localhost'")
            cursor.execute("GRANT ALL PRIVILEGES ON learnweave_ai.* TO 'learnweave_ai_migrate'@'localhost'")
    config["mysql"]["password"] = runtime_password
    config_path.write_text(yaml.safe_dump(config, allow_unicode=True, sort_keys=False), encoding="utf-8")
    config["mysql"].update(username="learnweave_ai_migrate", password=migration_password)
    migration_path.write_text(yaml.safe_dump(config, allow_unicode=True, sort_keys=False), encoding="utf-8")
    # 保留Java本机配置的其他键，只补本片的服务连接和独立凭据。
    local.setdefault("learnweave", {})["index"] = {
        "enabled": True, "base-url": "http://127.0.0.1:8001",
        "service-token": config["server"]["serviceToken"],
    }
    args.java_config.write_text(yaml.safe_dump(local, allow_unicode=True, sort_keys=False), encoding="utf-8")
    print("本机AI库及最小权限账号已初始化，受保护配置已生成；模型与API Key仍为空。")


if __name__ == "__main__":
    try:
        main()
    except Exception as error:
        # 数据库异常可能包含连接细节，只给分类，不打印配置或异常原文。
        raise SystemExit("本机初始化失败：" + type(error).__name__) from None
