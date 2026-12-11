"""扩大PDF派生图像暂存容量；业务层仍执行单图与总量限制。"""
from alembic import op
import sqlalchemy as sa
from sqlalchemy.dialects.mysql import LONGBLOB

revision = "0007"
down_revision = "0006"


def upgrade():
    op.alter_column("pdf_execution_artifacts", "data", existing_type=sa.LargeBinary(),
                    type_=LONGBLOB(), existing_nullable=False)


def downgrade():
    # 禁止把超过旧容量的数据静默截断。
    connection = op.get_bind()
    if connection.execute(sa.text(
            "SELECT COUNT(*) FROM pdf_execution_artifacts WHERE OCTET_LENGTH(data)>65535")).scalar():
        raise RuntimeError("PDF_ARTIFACTS_EXCEED_OLD_CAPACITY")
    op.alter_column("pdf_execution_artifacts", "data", existing_type=LONGBLOB(),
                    type_=sa.LargeBinary(), existing_nullable=False)
