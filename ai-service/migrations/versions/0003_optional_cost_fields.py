"""停止要求模型单价；保留历史金额，新调用金额未知为NULL。"""
from alembic import op
import sqlalchemy as sa
revision = "0003"
down_revision = "0002"


def upgrade():
    for name in ("reserved", "price"):
        op.alter_column("embedding_calls", name, existing_type=sa.Numeric(18, 8), nullable=True)


def downgrade():
    # 不把未知金额改为0来强行回退，避免伪造计费记录。
    count = op.get_bind().execute(sa.text("SELECT COUNT(*) FROM embedding_calls WHERE reserved IS NULL OR price IS NULL")).scalar()
    if count:
        raise RuntimeError("存在无单价调用记录，需先确定数据保留/恢复方案后回退")
    for name in ("reserved", "price"):
        op.alter_column("embedding_calls", name, existing_type=sa.Numeric(18, 8), nullable=False)
