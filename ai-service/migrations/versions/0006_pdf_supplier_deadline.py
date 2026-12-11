"""Persist the configured supplier processing deadline."""
from alembic import op
import sqlalchemy as sa

revision = "0006"
down_revision = "0005"


def upgrade():
    op.add_column("pdf_executions", sa.Column("supplier_deadline_epoch", sa.Integer(), nullable=True))


def downgrade():
    op.drop_column("pdf_executions", "supplier_deadline_epoch")
