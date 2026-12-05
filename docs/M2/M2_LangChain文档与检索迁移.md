# M2 使用 LangChain 迁移文档处理与向量检索

TXT/Markdown 导入和文本检索迁移已接入代码。PDF/MinerU 仍处于 S2 设计阶段，真实服务联调待执行。上游是 Java 登记的 OSS 原件和持久化解析任务，下游是集合搜索和原文引用。迁移覆盖当前 Python AI 服务的文档对象、切块、向量模型调用与检索编排，为新格式提供统一适配入口。后续资源生成采用 LangChain 的模型与结构化输出接口，复杂流程由 LangGraph 编排，按路线图进入 S6。

## 角色与用例

- 学习者导入、阅读和搜索自己的资料。

```mermaid
flowchart LR
  U[学习者] --> A
  U --> B
  U --> D
  subgraph L[LearnWeave 目标能力]
    A([导入并读取资料])
    B([检索并定位原文])
    D([查看解析与索引状态])
  end
```

## 目标链路

```mermaid
flowchart TD
  A[浏览器上传] --> B[Java 授权与私有 OSS]
  B --> P[Python 按任务授权读取原件]
  P --> L[LangChain Loader 加载文本 · PDF/MinerU 待实施]
  L --> C[解析候选经 Java 校验并发布]
  C --> D[任务租约读取正式修订]
  D --> E[LangChain 文档对象与结构分块]
  E --> F[向量模型接口与批次持久化]
  F --> G[Chroma 预计算向量写入]
  F --> X[失败保留检查点]
  X --> D
  G --> H[Java 校验清单并发布索引]
  Q[集合搜索] --> I[Java 固定授权范围]
  I --> J[LangChain 检索适配器查询范围内向量]
  H --> J
  J --> K[Java 校验范围并还原引用]
  R[删除或撤权] --> S[移出授权范围并异步清理]
```

## 目标与约束

沿用 R9、R18 与 S3 验收。正文位置、引用授权、原件归属、处理任务状态、批次幂等和删除语义属于 LearnWeave。加载器选择由格式决定，新 TXT/Markdown 由 Python 加载授权原件，PDF 消费 MinerU 的结构化页与块，历史修订可直接作为索引输入。新增格式应提供相同内部对象以及可验证的定位信息。 [S3 设计](../design.md#s3-text-retrieval)

## 演进与裁剪

脚本验证档用合成文本跑通 Document 和分块。最小可用档接入正式修订并复用当前协议。可恢复档保留模型批次检查点、幂等写入和撤销门禁，解决调用成功但写入中断的风险。并发与生产档按实际队列和负载证据扩展。文本切片实现持久任务、短期候选恢复与向量批次检查点。幂等与清理是通用工程成本，按集合授权、固定修订和精确引用是本项目的业务成本。

## 组件选择与版本

初始查证日期为2026-12-03；当前依赖基线于2026-12-05更新。使用 `langchain-core` 的 Document、Embeddings 接口及 Runnable，候选切分器来自 `langchain-text-splitters`。已锁定 LangChain Core 1.9.0、Text Splitters 1.2.0、LangSmith SDK 0.16.8 和 Chroma 1.5.8。检索禁用外部调用链追踪。MinerU采用官方公共API，保留结构化中间结果（待实现）。此组合适合当前阶段，能统一 AI 组件接口，同时保留调用账本和定位验证。直接使用通用 Loader 上手更快，但须逐项验证它保留块坐标与所有权边界。向量库使用当前 Chroma SDK 写入预计算向量与距离查询，在 LangChain 检索边界封装它。迁入 `langchain-chroma` 的前提是公开接口支持现有无正文向量写入和余弦距离查询。 [LangChain 向量模型](https://docs.langchain.com/oss/python/integrations/embeddings) · [Chroma 集成](https://docs.langchain.com/oss/python/integrations/vectorstores/chroma) · [切分示例](https://docs.langchain.com/oss/python/langchain/knowledge-base)

### 按格式选择 Loader

Java 授权的 OSS 原件先由 Python 下载并校验，再按已核验的媒体类型选择加载器。LangChain 的 Loader 通过 load() 或 lazy_load() 输出 Document。具体加载器可在内部调用对应格式的解析库，因此加载和解析可在一次调用中完成。

- TXT 和 Markdown 共用保留原始标记的 UTF-8 文本加载器。实现时按官方目录核对维护状态，选择能通过 BOM、非法编码、换行和代码围栏回归的组件。缺少满足要求的现成组件时，用 langchain-core 的 BaseLoader 封装严格解码。
- PDF 走 PDF 加载器。当前设计选 MinerU 作为 PDF 解析引擎。已有 MinerU 集成如能保留所需页、块、坐标和顺序，可直接使用。否则在 PDF 加载器内调用 MinerU 并读取结构化 JSON，再产出含定位元数据的 Document。
- 后续格式按各自的解析能力选择 Loader，通过同一候选协议发布。索引阶段从 Java 读取正式修订，以该正文为切分和引用坐标基准。

官方目录已将 langchain-community 的 TextLoader 等标为停止维护，新增实现优先选受维护的组件。[LangChain 文档加载器](https://docs.langchain.com/oss/python/integrations/document_loaders)

## 接口设计

内部接口采用服务身份，私有引用通过 Java 会话与归属检查。线上路径和错误响应见现行契约。 [Java API](../api-java.md) · [AI 服务 Schema](../../ai-service/openapi.json)

### 浏览器调用 Java

Vue 通过以下业务接口完成导入、处理状态展示和检索。浏览器取得上传授权后直传私有 OSS，再向 Java 确认。LangChain 迁移复用这些接口契约。

| 方法与路径 | 调用方与鉴权 | 重点入参 | 输出与错误 |
| --- | --- | --- | --- |
| POST `/api/v1/collections/{collectionId}/source-uploads` | 学习者，集合归属校验 | 集合 UUID、文件名和大小 | 上传授权。格式不支持返回 415 |
| POST `/api/v1/collections/{collectionId}/source-uploads/{uploadId}/complete` | 学习者，集合和上传归属校验 | 集合与上传 UUID | 来源及处理任务。无权访问返回 404 |
| GET `/api/v1/sources/{sourceId}/versions/{versionId}/processing-jobs/{jobId}` | 学习者，来源归属校验 | 来源、版本和任务 UUID | 200 处理状态。无权访问返回 404 |
| GET `/api/v1/sources/{source}/versions/{version}/index-builds` | 学习者，来源归属校验 | 来源与版本 UUID | 200 索引状态。无权访问返回 404 |
| POST `/api/v1/collections/{collection}/search` | 学习者，集合归属校验 | collection UUID、query 字符串、topK 可选 | 200 命中与引用，404 集合不可访问，409 检索范围变化 |
| GET `/api/v1/sources/{source}/versions/{version}/parsing-revisions/{revision}/chunks/{chunk}` | 学习者，来源及引用归属校验 | 来源、版本及修订 UUID、片段标识、buildId | 200 引用定位及文本。无权访问返回 404 |

### Java 与 Python 的内部调用

下表列出迁移直接涉及的解析和索引接口。Java 提交任务及检索请求，Python 按租约向 Java 读取正文。LangChain 组件在 Python 进程内调用。

| 方法与路径 | 调用方与鉴权 | 重点入参 | 输出与错误 |
| --- | --- | --- | --- |
| POST `/internal/v1/source-processing-tasks` | Java，服务凭据 | jobId、sourceVersionId、attempt、leaseToken、mediaType、processorVersion、configHash、inputHash、byteSize，均必填 | 200 候选、正文摘要和任务上下文，409 相同任务参数冲突，422 文件不合规 |
| GET `/internal/v1/source-processing-inputs/{job}` | Python，服务凭据与任务租约 | job UUID、attempt 正整数、X-Task-Token UUID | 200 原件字节，401 服务鉴权失败，404 原件授权失效 |
| GET `/internal/v1/source-processing-tasks/{job_id}/{attempt}/result` | Java，服务凭据与任务租约 | job_id UUID、attempt 正整数、X-Task-Token UUID | 200 短期持久候选，404 无有效候选 |
| POST `/internal/v1/index-tasks` | Java，服务凭据 | buildId、attempt、inputHash、profile、leaseToken 必填 | 202 任务状态，409 配置或输入冲突，422 无效请求 |
| GET `/internal/v1/index-inputs/{build}` | Python，服务凭据与任务租约 | build UUID、attempt 正整数 | 200 正式解析块，401 鉴权失败，404 输入不可用 |
| GET `/internal/v1/index-tasks/{task_id}/result` | Java，服务凭据 | task_id UUID | 200 清单、摘要与片段数，404 任务不存在，409 结果未就绪 |
| POST `/internal/v1/retrievals` | Java，服务凭据 | owner、query、profile、scopes 必填，topK 可选 | 200 片段 ID 和距离，409 作用域或配置变化，422 无效请求 |

## 实施步骤

1. **授权解析并发布**。[`SourceProcessingDispatcher`](../../business-backend/src/main/java/com/example/learnweave/content/task/SourceProcessingDispatcher.java) 领取持久任务。Python 的 [文本 Loader](../../ai-service/app/source_processing.py) 下载授权原件至临时目录，复核原字节大小和 SHA-256，严格解码，去除 BOM 并统一换行，保留 Markdown 标记与围栏。Java 校验任务、摘要及连续码点范围，事务内发布解析修订并登记索引请求。Java 本地文本解析路径已移除。
2. **按正式修订切块**。[`chunking.py`](../../ai-service/app/indexing/chunking.py) 将超出预算的普通段落交给 LangChain 递归切分器。切分器返回的起点相对于段落，逐段与正式正文核对后再转换为全文坐标。原子句、代码及边界无法验证的段落使用结构切分规则。相同正文切分结果由索引 profile 约束。
3. **向量化和检索**。[`TrackedEmbeddings`](../../ai-service/app/indexing/embedding.py) 通过 LangChain Embeddings 接口复用阿里云批次校验与用量记录。查询组合见 [AI HTTP 入口](../../ai-service/app/main.py)，先核验索引范围，再按现有 Chroma 余弦距离排序。Java 根据候选标识还原正式正文和引用。Chroma 保存预计算向量及标量元数据。
4. **更新本地开发环境**。按 [AI 服务启动步骤](../../ai-service/README.md) 安装锁定依赖并执行 Alembic 到 `0004`。Java 启动时应用 Flyway `V12`，重新登记现有活动修订的索引请求，复用正式正文。确认现有的 Java AI 服务开关、双方服务地址和 Token 配置。启动 AI 服务后再启动 Java，等待旧资料的索引切换到新 profile。

## 时序与恢复

Java 建立解析租约后在后台调用 Python 文本执行接口。成功候选按任务与次数持久化，90 秒后过期，清理循环定期删除。提交响应丢失时 Java 查询持久候选，租约过期及删除后的结果受 Java 发布门禁约束。索引阶段，Python 使用索引租约读取正式修订并切块，先保存向量批次再写 Chroma。同批次重试复用已保存向量。Java 校验清单后更新活动索引。搜索提交时固定授权范围，回传前再核对。撤权先移出范围，后台按原构建标识清理物理集合。

## 验收记录

以下是升级前历史验收，依赖为Core 0.3.84、Text Splitters 0.3.8、LangSmith SDK 0.7.33，不能作为1.x的验证证据。基线提交为 `a877fc2`，迁移位于当前工作区。独立 Python 3.12 环境按锁文件安装后执行 `python -m unittest discover -s tests -v`，13 项通过，1 项依赖隔离 MySQL 的测试跳过。Java 测试 69 项通过，23 项依赖 MySQL 或 Redis 的测试跳过。Chroma 1.5.8 使用独立内存库和合成向量通过检索 HTTP 验证，同向候选距离为 0，正交候选为 1，结果按距离升序返回。测试覆盖带 BOM、CRLF 和 emoji 的 Markdown、原件摘要及定位、同任务重复提交、命令变更和持有正确租约的候选恢复。真实 OSS、供应商模型、浏览器引用和 MinerU 验收待执行。

- R9/S3：使用合成 TXT/Markdown 检查 UTF-8、重复段落、SQL 围栏、emoji、码点和原文引用。运行 `python -m unittest discover -s tests -v` 并对照迁移前清单。
- S3：用固定向量验证新链路的读写、排序、余弦距离、topK 和片段 ID。使用独立集合复现批次写入失败、重复执行和恢复。
- R18：检查删除后退出搜索范围、旧引用拒绝、后台清理和同文件重导入。账号隔离沿用双账号现场清单。
- S2：普通、纯扫描、页间混合和同页混合 PDF 在 MinerU 切片核对页码、坐标和 OCR 来源。

## 2026-12-05：统一升级到 LangChain 1.x

本次是已授权的依赖升级，不包含PDF功能实现。直接依赖固定为 `langchain-core==1.9.0`、`langchain-text-splitters==1.2.0`、`langsmith==0.16.8`。Python仍为3.12，未引入完整 `langchain` 或LangGraph包。依赖约束来自本次pip读取的发布包元数据：Core要求LangSmith `>=0.14.9,<1`，Text Splitters要求Core `>=1.4.7,<2`。保留原锁文件其他版本进行解析后，仅额外补入 `langchain-protocol==0.0.22`、`distro==1.9.0` 和 `sniffio==1.3.1`。

LangSmith在这里是Python SDK依赖，不要求开通云端平台或配置密钥。检索入口继续使用 `tracing_context(enabled=False)`。升级包不会把“未开启云端追踪”变成“没有SDK”。MinerU公共API仍未接入；满足Loader版本下限也不能补回其丢失的图片、表格和坐标。

变更入口为 `ai-service/requirements.txt`、`ai-service/requirements.lock` 和Java的 `SourceImportServiceImpl.textConfigHash()`。后者记录Core 1.9.0，使新处理任务的配置指纹反映新基线。Java仍生产 `source-processing-1` 命令，Python仍消费原字段并回传任务中的configHash；没有修改API、数据库结构、历史任务、历史修订或检查点。已有任务保留当时的指纹，不批量改写索引。切块兼容性检查使用合成样本，不代表任意真实文档都已验收。

在仓库根目录安装隔离验证环境，并从AI服务目录运行现有测试：

```powershell
# 使用隔离环境验证完整锁文件，避免先改变本机运行环境。
python -m venv ai-service/.venv
ai-service/.venv/Scripts/python.exe -m pip install -r ai-service/requirements.lock
ai-service/.venv/Scripts/python.exe -m pip check
Set-Location ai-service
# 无真实MySQL测试配置时，相应集成用例会跳过。
.venv/Scripts/python.exe -m unittest discover -s tests -v
```

回退时使用本次升级前保存的完整锁文件，恢复Core 0.3.84、Text Splitters 0.3.8、LangSmith SDK 0.7.33及Java旧版本指纹，并重建专用环境。历史任务保留自己的配置快照；若发布新构建前后输出存在差异，应通过既有新profile/索引构建流程发布，不覆盖旧修订或复用不兼容的向量。

本轮验证基于 `91ed16b` 工作区，Python3.12.4、Java21.0.9：完整锁文件安装与 `pip check` 通过；Python 15项中14项通过、1项MySQL集成跳过；Java 92项中68项通过、24项集成跳过，无失败。10组TXT/Markdown合成样本的新旧切块JSON逐字节一致，包括文本、码点、块跨度和片段ID。内存SQLite/Chroma与模型替身经真实HTTP检索入口返回余弦距离0和1；即使环境变量要求开启追踪，受控socket检查也观测到0次外部连接。未验证真实模型质量、PDF或生产环境。脚本、原始测试记录、压缩切块结果和包元数据见[本轮验证证据](evidence/langchain-upgrade-2026-12-05/verification.json)。该目录的 `.py.txt` 脚本可由Python直接执行；切块脚本应分别在新旧环境从ai-service目录运行并比较JSON，不以单版本运行代替跨版本比较。

## 术语表

- **Document**：LangChain 中承载文本和元数据的对象。
- **Embeddings**：统一文档批次与单条查询向量化的接口。
- **Runnable**：把处理函数接入 LangChain 调用链的组合接口。
- **profile**：标识模型、切块等索引兼容条件的配置指纹。

## 设计原理自检

1. 为什么索引读取正式修订，而源文件仍由资料处理链管理？
2. 如何证明切分后的码点仍能定位到正式正文？
3. 哪些变更需要新 profile 并重建测试索引？
4. 如何在接入 LangChain 后保留批次恢复和账号隔离？
