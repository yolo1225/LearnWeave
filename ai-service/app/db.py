from datetime import datetime, UTC
from decimal import Decimal
from sqlalchemy import (create_engine, String, Integer, Text, DateTime, Numeric, JSON, LargeBinary,
                        UniqueConstraint, ForeignKey, URL)
from sqlalchemy.dialects.mysql import DATETIME, LONGBLOB
from sqlalchemy.orm import DeclarativeBase, Mapped, mapped_column, sessionmaker


# MySQL保留微秒，避免默认DATETIME四舍五入让到期检查提前/延后。
UTCDateTime = DateTime().with_variant(DATETIME(fsp=6), "mysql")


def now():
    return datetime.now(UTC).replace(tzinfo=None)


class Base(DeclarativeBase):
    pass


class Task(Base):
    __tablename__ = "index_tasks"
    id: Mapped[str] = mapped_column(String(36), primary_key=True)
    build_id: Mapped[str] = mapped_column(String(36))
    attempt: Mapped[int] = mapped_column(Integer)
    input_hash: Mapped[str] = mapped_column(String(64))
    payload: Mapped[dict] = mapped_column(JSON)
    state: Mapped[str] = mapped_column(String(24), default="queued")
    lease_until: Mapped[datetime | None] = mapped_column(UTCDateTime, nullable=True)
    worker_token: Mapped[str | None] = mapped_column(String(36), nullable=True)
    failure_code: Mapped[str | None] = mapped_column(String(64), nullable=True)
    result: Mapped[dict | None] = mapped_column(JSON, nullable=True)
    cancelled: Mapped[int] = mapped_column(Integer, default=0)
    updated_at: Mapped[datetime] = mapped_column(UTCDateTime, default=now)
    __table_args__ = (UniqueConstraint("build_id", "attempt"),)


class Chunk(Base):
    __tablename__ = "index_chunks"
    task_id: Mapped[str] = mapped_column(ForeignKey("index_tasks.id"), primary_key=True)
    chunk_id: Mapped[str] = mapped_column(String(64), primary_key=True)
    payload: Mapped[dict] = mapped_column(JSON)


class ProcessingResult(Base):
    __tablename__ = "source_processing_results"
    job_id: Mapped[str] = mapped_column(String(36), primary_key=True)
    attempt: Mapped[int] = mapped_column(Integer, primary_key=True)
    command_hash: Mapped[str] = mapped_column(String(64))
    token_hash: Mapped[str] = mapped_column(String(64))
    expires_at: Mapped[datetime] = mapped_column(UTCDateTime, index=True)
    payload: Mapped[dict] = mapped_column(JSON)


class PdfExecution(Base):
    """执行库身份与供应商 checkpoint；绝不保存 API Token 或签名 URL。"""
    __tablename__ = "pdf_executions"
    job_id: Mapped[str] = mapped_column(String(36), primary_key=True)
    attempt: Mapped[int] = mapped_column(Integer, primary_key=True)
    input_hash: Mapped[str] = mapped_column(String(64))
    config_hash: Mapped[str] = mapped_column(String(64))
    config_version: Mapped[int] = mapped_column(Integer)
    state: Mapped[str] = mapped_column(String(24), default="accepted")
    batch_id: Mapped[str | None] = mapped_column(String(200), nullable=True)
    failure_code: Mapped[str | None] = mapped_column(String(64), nullable=True)
    payload: Mapped[dict | None] = mapped_column(JSON, nullable=True)
    execution_lease_hash: Mapped[str | None] = mapped_column(String(64), nullable=True)
    result_lease_hash: Mapped[str | None] = mapped_column(String(64), nullable=True)
    task_token_hash: Mapped[str] = mapped_column(String(64))
    config_payload: Mapped[dict | None] = mapped_column(JSON, nullable=True)
    updated_at_epoch: Mapped[int] = mapped_column(Integer, default=0)
    ready_at_epoch: Mapped[int] = mapped_column(Integer, default=0)
    supplier_deadline_epoch: Mapped[int | None] = mapped_column(Integer, nullable=True)
    vendor_cost_bytes: Mapped[int] = mapped_column(Integer, default=0)


class PdfArtifact(Base):
    __tablename__ = "pdf_execution_artifacts"
    job_id: Mapped[str] = mapped_column(String(36), primary_key=True)
    attempt: Mapped[int] = mapped_column(Integer, primary_key=True)
    artifact_id: Mapped[str] = mapped_column(String(36), primary_key=True)
    payload: Mapped[dict] = mapped_column(JSON)
    data: Mapped[bytes] = mapped_column(LargeBinary().with_variant(LONGBLOB(), "mysql"))


class Batch(Base):
    __tablename__ = "index_batches"
    task_id: Mapped[str] = mapped_column(ForeignKey("index_tasks.id"), primary_key=True)
    ordinal: Mapped[int] = mapped_column(Integer, primary_key=True)
    vectors: Mapped[list | None] = mapped_column(JSON, nullable=True)
    written: Mapped[int] = mapped_column(Integer, default=0)


class BudgetLock(Base):
    __tablename__ = "ai_budget_lock"
    id: Mapped[int] = mapped_column(Integer, primary_key=True)


class Call(Base):
    __tablename__ = "embedding_calls"
    id: Mapped[str] = mapped_column(String(36), primary_key=True)
    owner: Mapped[str] = mapped_column(String(64), index=True)
    reference: Mapped[str] = mapped_column(String(80))
    state: Mapped[str] = mapped_column(String(16), default="pending")
    reserved: Mapped[Decimal | None] = mapped_column(Numeric(18, 8), nullable=True)
    charged: Mapped[Decimal | None] = mapped_column(Numeric(18, 8), nullable=True)
    tokens: Mapped[int | None] = mapped_column(Integer, nullable=True)
    provider_id: Mapped[str | None] = mapped_column(String(200), nullable=True)
    price: Mapped[Decimal | None] = mapped_column(Numeric(18, 8), nullable=True)
    created_at: Mapped[datetime] = mapped_column(UTCDateTime, default=now, index=True)


class Cleanup(Base):
    __tablename__ = "index_cleanups"
    id: Mapped[str] = mapped_column(String(36), primary_key=True)
    build_id: Mapped[str] = mapped_column(String(36), unique=True)
    state: Mapped[str] = mapped_column(String(16), default="queued")
    next_check: Mapped[datetime] = mapped_column(UTCDateTime, default=now)
    fence_until: Mapped[datetime] = mapped_column(DateTime)
    failure_code: Mapped[str | None] = mapped_column(String(64), nullable=True)


def sessions(settings):
    data = settings.data["mysql"]
    url = URL.create("mysql+pymysql", username=data["username"], password=data["password"],
                     host=data["host"], port=data["port"], database=data["database"],
                     query={"charset": "utf8mb4"})
    return sessionmaker(create_engine(url, pool_pre_ping=True, hide_parameters=True), expire_on_commit=False)
