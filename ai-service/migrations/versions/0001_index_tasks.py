"""AI执行库初始结构：冻结DDL，不随运行模型变更。"""
from alembic import op
revision = "0001"
down_revision = None

DDL = ['CREATE TABLE ai_budget_lock (\n\tid INTEGER NOT NULL AUTO_INCREMENT, \n\tPRIMARY KEY (id)\n)', 'CREATE TABLE embedding_calls (\n\tid VARCHAR(36) NOT NULL, \n\towner VARCHAR(64) NOT NULL, \n\treference VARCHAR(80) NOT NULL, \n\tstate VARCHAR(16) NOT NULL, \n\treserved NUMERIC(18, 8) NOT NULL, \n\tcharged NUMERIC(18, 8), \n\ttokens INTEGER, \n\tprovider_id VARCHAR(200), \n\tprice NUMERIC(18, 8) NOT NULL, \n\tcreated_at DATETIME NOT NULL, \n\tPRIMARY KEY (id)\n)', 'CREATE INDEX ix_embedding_calls_created_at ON embedding_calls (created_at)', 'CREATE INDEX ix_embedding_calls_owner ON embedding_calls (owner)', 'CREATE TABLE index_cleanups (\n\tid VARCHAR(36) NOT NULL, \n\tbuild_id VARCHAR(36) NOT NULL, \n\tstate VARCHAR(16) NOT NULL, \n\tnext_check DATETIME NOT NULL, \n\tfence_until DATETIME NOT NULL, \n\tfailure_code VARCHAR(64), \n\tPRIMARY KEY (id), \n\tUNIQUE (build_id)\n)', 'CREATE TABLE index_tasks (\n\tid VARCHAR(36) NOT NULL, \n\tbuild_id VARCHAR(36) NOT NULL, \n\tattempt INTEGER NOT NULL, \n\tinput_hash VARCHAR(64) NOT NULL, \n\tpayload JSON NOT NULL, \n\tstate VARCHAR(24) NOT NULL, \n\tlease_until DATETIME, \n\tworker_token VARCHAR(36), \n\tfailure_code VARCHAR(64), \n\tresult JSON, \n\tcancelled INTEGER NOT NULL, \n\tupdated_at DATETIME NOT NULL, \n\tPRIMARY KEY (id), \n\tUNIQUE (build_id, attempt)\n)', 'CREATE TABLE index_batches (\n\ttask_id VARCHAR(36) NOT NULL, \n\tordinal INTEGER NOT NULL, \n\tvectors JSON, \n\twritten INTEGER NOT NULL, \n\tPRIMARY KEY (task_id, ordinal), \n\tFOREIGN KEY(task_id) REFERENCES index_tasks (id)\n)', 'CREATE TABLE index_chunks (\n\ttask_id VARCHAR(36) NOT NULL, \n\tchunk_id VARCHAR(64) NOT NULL, \n\tpayload JSON NOT NULL, \n\tPRIMARY KEY (task_id, chunk_id), \n\tFOREIGN KEY(task_id) REFERENCES index_tasks (id)\n)']


def upgrade():
    for statement in DDL:
        op.execute(statement)
    op.execute("INSERT INTO ai_budget_lock (id) VALUES (1)")


def downgrade():
    # 仅隔离测试回退；生产保留调用账本，按恢复流程处理。
    op.drop_table('index_chunks')
    op.drop_table('index_batches')
    op.drop_table('index_tasks')
    op.drop_table('index_cleanups')
    op.drop_table('embedding_calls')
    op.drop_table('ai_budget_lock')
