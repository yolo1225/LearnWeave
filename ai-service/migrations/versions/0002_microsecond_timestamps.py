"""任务/预算/清理时间统一保留UTC微秒。"""
from alembic import op
from sqlalchemy.dialects.mysql import DATETIME
revision = "0002"
down_revision = "0001"
COLUMNS = {"index_tasks": {"lease_until": True, "updated_at": False},
           "embedding_calls": {"created_at": False},
           "index_cleanups": {"next_check": False, "fence_until": False}}


def upgrade():
    for table, columns in COLUMNS.items():
        for column, nullable in columns.items():
            op.alter_column(table, column, existing_type=DATETIME(), type_=DATETIME(fsp=6), existing_nullable=nullable)


def downgrade():
    for table, columns in COLUMNS.items():
        for column, nullable in columns.items():
            op.alter_column(table, column, existing_type=DATETIME(fsp=6), type_=DATETIME(), existing_nullable=nullable)
