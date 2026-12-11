"""Persist PDF attempt identity and supplier submission checkpoints."""
from alembic import op
import sqlalchemy as sa
from sqlalchemy.dialects.mysql import DATETIME

revision = "0005"
down_revision = "0004"


def upgrade():
    op.create_table(
        "pdf_executions",
        sa.Column("job_id", sa.String(36), primary_key=True),
        sa.Column("attempt", sa.Integer(), primary_key=True),
        sa.Column("input_hash", sa.String(64), nullable=False),
        sa.Column("config_hash", sa.String(64), nullable=False),
        sa.Column("config_version", sa.Integer(), nullable=False),
        sa.Column("state", sa.String(24), nullable=False),
        sa.Column("batch_id", sa.String(200), nullable=True),
        sa.Column("failure_code", sa.String(64), nullable=True),
        sa.Column("payload", sa.JSON(), nullable=True),
        sa.Column("execution_lease_hash", sa.String(64), nullable=True),
        sa.Column("result_lease_hash", sa.String(64), nullable=True),
        sa.Column("task_token_hash", sa.String(64), nullable=False),
        sa.Column("config_payload", sa.JSON(), nullable=True),
        sa.Column("updated_at_epoch", sa.Integer(), nullable=False, server_default="0"),
        sa.Column("ready_at_epoch", sa.Integer(), nullable=False, server_default="0"),
        sa.Column("vendor_cost_bytes", sa.Integer(), nullable=False, server_default="0"),
    )
    op.create_table("pdf_execution_artifacts",
        sa.Column("job_id", sa.String(36), primary_key=True),
        sa.Column("attempt", sa.Integer(), primary_key=True),
        sa.Column("artifact_id", sa.String(36), primary_key=True),
        sa.Column("payload", sa.JSON(), nullable=False),
        sa.Column("data", sa.LargeBinary(), nullable=False))


def downgrade():
    op.drop_table("pdf_execution_artifacts")
    op.drop_table("pdf_executions")
