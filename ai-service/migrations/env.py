from pathlib import Path
from alembic import context
from app.config import Settings
from app.db import Base, sessions

# 配置文件路径通过 -x config=... 指定，不使用环境变量和含密码命令串。
args = context.get_x_argument(as_dictionary=True)
settings = Settings.load(Path(args.get("config", "config/application-local.yaml")))
engine = sessions(settings).kw["bind"]
with engine.connect() as connection:
    context.configure(connection=connection, target_metadata=Base.metadata)
    with context.begin_transaction():
        context.run_migrations()
