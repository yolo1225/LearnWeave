# 本地运行与环境配置

> 文档状态（2026-11-16）：现有 Python 后端的本地演示操作参考，未在本轮重新运行验收。
> 对外部署与 Java/Python 迁移见 [系统设计](design.md)。当前默认前端 API 使用 localhost、容器运行 Vite 开发服务器，需完成生产构建与同源入口后再供远程使用。
> 下文清空卷的命令只适用于确认可丢弃的演示数据；已有学习记录应使用备份和迁移，不能通过重置卷完成产品升级。

> 最近同步：2026-08-29。默认演示环境为 Docker Compose；服务启动后不会自动构建真实
> Candidate 索引，避免未授权的 embedding 调用。

## 可视化模型配置

模型接入信息不必再手动编辑 `.env`。以管理员账号登录后，进入左侧「管理与质量 → 模型配置」页面，可可视化编辑：

- `OPENAI_API_BASE`：API 地址
- `OPENAI_API_KEY`：API Key（数据库中加密存储，接口不回显明文）
- `PRIMARY_LLM_MODEL` / `PRIMARY_REVIEW_MODEL` / `SECONDARY_REVIEW_MODEL`：生成与双审核模型
- `EMBEDDING_MODEL`：Embedding 模型

保存后写入数据库并立即生效，重启后也从数据库恢复；运行中的服务不直接改写 `.env`。

### 首次启动（可延后向量化）

`start.bat`（完整比赛夹具）和 `./scripts/demo.ps1 start`（开发种子）在缺少模型配置时都会**跳过候选索引向量化并给出警告**，前端照常启动。此时按下面顺序完成配置即可：

1. 管理员登录，进入「管理与质量 → 模型配置」页，填写并保存模型 6 项。
2. 宿主机执行 `./scripts/demo.ps1 rebuild-index` 重建候选索引。
3. `./scripts/demo.ps1 verify` 确认 `rag.ready=true`、`ready_for_live_demo=true`。

如需把模型配置同步回根目录 `.env`（例如 `down -v` 重置前作为兜底），执行：

```powershell
./scripts/sync-model-env.ps1
```

其余超时、并发等高级参数仍通过 `.env` 控制。

## 必需环境变量

参考根目录 `.env.example`。下面两类里，**基础设施必须先在 `.env` 配好**，模型 6 项可留空、改走可视化页面。

基础设施（必需）：

- `DATABASE_URL`: MySQL 连接字符串
- `CHROMA_HOST`: ChromaDB 独立服务地址（Docker 内为 `chromadb`）
- `CHROMA_PORT`: ChromaDB 服务端口（Docker 内为 `8000`）
- `REDIS_URL`、`JWT_SECRET_KEY`、`INITIAL_ADMIN_*` 等登录与加密所需项

模型（可选，可走 UI）：

- `OPENAI_API_BASE`: OpenAI 兼容模型服务地址
- `OPENAI_API_KEY`: 模型服务密钥
- `PRIMARY_LLM_MODEL`: 主生成模型
- `PRIMARY_REVIEW_MODEL`: 主审核模型
- `SECONDARY_REVIEW_MODEL`: 次审核模型
- `EMBEDDING_MODEL`: Embedding 模型
- `ALLOW_FIXTURE_LLM`: 仅本地/测试可设为 `true`；`APP_ENV=production` 时强制要求真实模型配置

正式演示示例：

```env
OPENAI_API_BASE=https://your-provider.example/v1
OPENAI_API_KEY=your-secret-key
PRIMARY_LLM_MODEL=your-generation-model
PRIMARY_REVIEW_MODEL=your-primary-review-model
SECONDARY_REVIEW_MODEL=your-secondary-review-model
ALLOW_FIXTURE_LLM=false
```

两个审核模型名必须不同。`GET /api/v1/health/dependencies` 只显示是否配置和模型名，不显示密钥；只有 `ready_for_live_demo=true` 才能运行 live 评测。

## 数据与导出目录

- `data/seed`: 领域包和种子数据
- `storage/exports`: 学习资源导出目录
- `reports/evaluation`: 离线评测报告目录

ChromaDB 固定作为 Docker 独立服务运行，持久化数据由 Compose 的 `chroma_data` volume 管理；`data/chroma` 不是运行目录。

## Docker Compose

```powershell
.\start.bat
```

`start.bat` 使用空库加载提交夹具 `ai_app_dev_submission_fixture_v1`（75 条知识点、106 条关系、465 道活动题）。它不会覆盖普通开发种子或其他领域数据；需切换基线时，先执行 `docker compose down -v`。`./scripts/demo.ps1 start` 保留为开发用的轻量种子启动入口。

MySQL keeps port `3306` inside Docker. Host tools and IDE database connections use
`localhost:13306` by default; override it with `MYSQL_HOST_PORT` in `.env` when needed.

启动后访问：

- 前端：http://localhost:5173
- 后端文档：http://localhost:8000/docs
- 健康检查：http://localhost:8000/api/v1/health/dependencies

首次演示前，配置 `.env` 中的 OpenAI-compatible 生成、双审核与 embedding 模型后，显式构建
主领域索引：

```powershell
docker compose exec backend python -m app.scripts.build_chroma_candidate_index --domain-code ai_app_dev --reset --live --json
```

当 `rag.ready=false` 或索引版本/模型版本不一致时，诊断和知识管理仍可用，但资源生成会返回
`CANDIDATE_RAG_NOT_READY`，不会回退到 mock 索引。

## 本地运行检查

1. `./scripts/demo.ps1 verify` 显示 MySQL、Chroma 和后端状态。
2. 使用提交夹具时核对夹具记录的数据规模；其他领域按自身 readiness 检查，不套用比赛配额。
3. `ready_for_live_demo=true`、`evaluation_overrides_enabled=false`，且活动 Candidate RAG 就绪。
4. 前端工作台可完成首次建档；资源、报告、错题巩固和领域管理页面均可打开。
5. 领域管理按“知识导入”完成 Candidate 发布后，进入“题库”下载 XLSX 缺口模板并导入正式题目。
   每行须通过模板、知识点、用途、结构、答案和解析的确定性校验；整份模板确认发布后领域才可从 `preparing` 进入 `ready`。题目来源在资源生成时按关联知识点动态检索。
   已就绪领域的增量资料会先形成变更集：知识、关系和候选索引保持暂存，题目可分批导入；全部
   缺口通过后点击“一次启用变更”，才会切换学习者可见的知识、索引和题库。
   来源文档的删除操作实际为“撤回来源”：历史题目、答题记录和导入证据会保留，失去全部来源的
   知识点被标为 retired，随后重建索引。
6. 生成任务 SSE、诊断 SSE 与导学 SSE 使用真实任务/运行记录；Agent 运行摘要通过受控任务 API
   留痕，学习者页面不展示原始 Agent payload。
7. 活动任务使用 `agent-contract-v10`；审核补检索为空不会单独导致任务失败，最终发布按整包三项
   官方指标判定。

题库导入规则升级后，未发布的旧批次会取消，需重新下载 v3 模板并上传：

```powershell
docker compose exec backend python -m app.scripts.recertify_question_bank_v2 --domain-code ai_app_dev --dry-run
docker compose exec backend python -m app.scripts.recertify_question_bank_v2 --domain-code ai_app_dev
```

脚本只升级通过题目的认证版本；未通过题目变为 `stale` 并形成替换缺口，不覆盖题目内容或历史答题记录。

重置会删除 MySQL、Chroma 和前端依赖卷，必须输入 `RESET` 二次确认：

```powershell
./scripts/demo.ps1 reset
```

代码质量与离线评测建议在容器内执行：

```powershell
docker compose exec backend python -m ruff check app tests
docker compose exec backend python -m compileall -q app tests
docker compose exec backend python -m pytest -q
docker compose exec backend python -m app.scripts.evaluate_rag --split development --live --json
```

真实 `--live` 评测会调用外部 embedding/模型服务，应仅在已获得授权且需要刷新评测基线时运行。
