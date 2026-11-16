# 系统设计与迁移方向

> 文档版本：0.5；状态：草案（架构方向与技术栈已明确，按学习流程细化，尚未实施）；更新：2026-11-16。
> 维护角色：技术维护者；适用范围：目标架构、关键业务设计与迁移边界。

现状是 Vue + FastAPI/Python + LangGraph；Java + Python 是目标架构。本轮细化资源切片的正文结构、接口字段、表约束、执行时序、验收数据设计与迁移步骤；尚未生成和实施 OpenAPI、数据库迁移脚本或业务测试。范围与剩余缺口见 [资源开发细化清单](#resource-design-readiness)，PDF/OCR 仍见 [文档处理设计](#document-processing)；文档检查不构成业务验收。

## 当前运行架构

| 层 | 当前实现 | 入口或职责 |
| --- | --- | --- |
| 浏览器 | Vue 3、TypeScript | `frontend/src/router/index.ts` 组织页面，`frontend/src/api/` 对接接口 |
| HTTP API | FastAPI、Python 3.12 | `backend/app/api/v1/router.py` 汇总业务与管理接口 |
| 业务服务 | Python services | `backend/app/services/` 处理诊断、路径、资源、学情和内容管理 |
| AI 执行 | LangGraph、worker | `backend/app/agents/` 与 `backend/app/workers/generation_worker.py` 执行生成等工作流 |
| 持久化与检索 | MySQL 8、Redis、ChromaDB | 保存业务数据、会话与任务状态，提供向量检索；具体用法以代码为准 |
| 本地部署 | Docker Compose、REST、SSE | 启动与服务地址见 [部署说明](deployment.md) |

当前业务和 AI 能力仍在同一 Python 后端代码库中；下文 Java/Python 分工是目标设计，尚未完成迁移。

## 目标架构与取舍

以 Java 21 + Spring Boot 业务应用、Python + FastAPI + LangGraph AI 服务为本次整体重构的目标方向，保留有价值的 Vue/TypeScript 实现。该目标尚未落地。业务采用模块化单体，AI 服务独立部署，业务模块通过应用内接口协作。

Java 承接账号、学习内容、学习记录、练习、报告和管理事务。Python 承担模型调用、知识处理、检索、AI 评分建议及 AI 工作流。双语言有利于分工，也增加部署、协议和排障成本；短期验证教学价值时可以先在现有 Python 中划清同样边界。

技术栈目标统一见下表，具体依赖版本在首个实现切片锁定并验证兼容性。Java 持久层收敛为 MyBatis，便于明确控制查询、事务内更新与版本 CAS；不同时引入 JPA。MySQL、Redis、ChromaDB 优先复用，首版不引入 Spring Cloud、Kafka、Neo4j 或 Kubernetes；后续变更须有具体问题和验证依据。

技术重构允许重新设计低价值流程和混乱模型，不要求逐文件翻译 Python。数据库迁移与业务写入所有权必须清楚；有价值的数据、经过独立验证的算法与测试按兼容计划迁移，旧实现只作为事实参考。

<a id="target-stack"></a>

## 技术栈目标与实施状态

本表是重构选型的单一维护入口，不代表 Java 服务或生产环境已经部署。当前运行架构见上文，现有启动与依赖以 [部署说明](deployment.md)、构建文件和 Compose 为准。

| 层次 | 目标选型 | 用途与实施边界 |
| --- | --- | --- |
| 前端 | Vue 3、TypeScript、Vite、Pinia、Axios | 复用现有能力；现有图表组件按页面需要使用，不重做前端框架 |
| Java 业务应用 | Java 21、Spring Boot、Spring Security、Bean Validation、Spring 事务 | 模块化单体，承接身份/内容/学习过程/测评和业务事务；尚未实施迁移 |
| Java 数据访问与构建 | MyBatis、Flyway、Maven Wrapper | MyBatis 负责数据访问，Flyway 管理 Java 所有表的迁移；首次建立 Java 工程时固定依赖与构建版本 |
| Python AI 服务 | Python 3.12、FastAPI、Pydantic、LangGraph | 接收内部任务，执行检索、生成、检查和补救；原 Python 栈继续运行，新服务边界与工作流待实现 |
| Python 持久化 | SQLAlchemy、Alembic | 沿用现有生态，仅管理 Python 所有的执行/候选数据；不与 Flyway 同时管理相同表 |
| 后台执行 | 独立 Python worker、数据库任务表 | FastAPI 先受理返回任务 ID，worker 执行长任务；查询/取消/恢复按资源协议落实，暂不增加 Celery 或通用消息平台 |
| 关系数据库 | MySQL 8 | 业务状态与任务数据；Java/Python 写入归属明确，教学 SQL 使用独立隔离评测实例 |
| 会话与向量检索 | Redis、ChromaDB | 先沿用现有刷新会话与向量检索能力；Redis 不默认承担通用任务队列，是否扩展缓存按实测决定 |
| 服务通信与进度 | 内部 HTTP/JSON API、前端 SSE | Java 使用 Spring HTTP 客户端，Python 用 FastAPI 提供接口；长任务受理后查询进度，不保持同步请求等待全部生成 |
| 模型访问 | OpenAI-compatible API、Python 模型适配器 | 可按供应商兼容性使用 OpenAI Python SDK；模型配置、重试、用量与错误封装在适配器，不散落于业务代码 |
| 部署入口 | Docker Compose、Nginx | Compose 沿用本地运行方式；Nginx 作为目标同源静态资源/REST/SSE 入口，HTTPS 与生产配置待实施验证 |

**SDK 边界：** Java/Python 协作不要求自制 SDK；初期直接调用内部 HTTP 接口。接口稳定后可从 OpenAPI 生成 Java 客户端以减少协议偏差。Python 直接使用 LangGraph 库，自建服务不要求 LangGraph Platform SDK，也不依赖托管平台才能运行。模型供应商 SDK 与内部服务通信是不同层次。

**首次实现时仍需锁定：** Spring Boot、MyBatis/Spring 集成、Flyway 的 MySQL 支持组件、Maven Wrapper 和容器镜像版本；Python/模型 SDK/SQLAlchemy/LangGraph 依赖的兼容组合；新工作流的检查点适配器与持久化位置。检查点必须可跨进程恢复并隔离旧 V10 数据，不能只用内存保存后声称任务可恢复。这些是实现前的版本/适配验证，不重新开启核心框架选型。

**向量存储决定（2026-11-16）：** 用户确认当前继续使用 ChromaDB，不开展向 Qdrant、Milvus 或 pgvector 的迁移。理由是复用现有索引、检索和部署能力，优先验证学习流程；这不是经过完整性能对比得出的最优结论。Python 负责向量检索，MySQL 保存资料归属、正式来源版本与业务记录；服务端实施授权和版本过滤，不能以向量库元数据标签代替权限控制。后续结合实际召回质量、过滤正确性、删除同步、容量、时延及恢复结果决定是否需要替换。

认证迁移保持单一会话与权限来源，Spring Security 的引入不自动授权新增一套登录系统。Redis、ChromaDB 的替换须根据实际兼容、容量或检索问题评估，当前不因 Java 迁移一并更换。技术栈合理性以学习流程、协议/并发测试、恢复及部署结果验证，不以组件数量判断。

<a id="architecture-boundaries"></a>

## 目标部署边界

```text
浏览器 / Vue
    -> 同源 HTTPS 入口（静态资源、REST、SSE）
        -> Java 业务应用 -> 内部 HTTP -> Python AI 服务 / LangGraph 执行进程
        -> 按迁移路由暂留现有 FastAPI 业务接口
```

迁移完成后，浏览器通过业务入口访问平台；模型凭据与 Python 内部接口不暴露给浏览器。过渡期逐路由切换，保持一个身份和权限来源，避免两套后端维护冲突的登录会话。

**当前采用的架构方向：** Java 是模块化单体，M1–M7 是逻辑职责分类，不是七个独立微服务；Python AI API 与 worker 可独立运行，worker 执行长任务，API 负责受理/查询/取消。Java 与 Python 经内部 HTTP 协作，LangGraph 组织 AI 执行流程，业务事务留在 Java。MySQL 的业务与执行表各有唯一写入方，Redis 沿用会话能力，ChromaDB 提供可重建检索索引；SQL 教学评测单独隔离。

**架构完成边界：** 上述是整体架构方向，资源切片已有更具体的数据与调用设计；它不代表所有模块的详细设计或部署验证完成。首个流程实施时继续落实统一身份/来源授权、检查点持久化、预算控制、HTTPS/SSE 代理配置和数据恢复，按对应业务切片验证，不以先设计全平台全部细节作为开工条件。

## LangGraph 使用范围

用于需要多步推理、条件路由、补检索、重试和恢复的 AI 任务，如诊断解释、补救内容、复杂导学和知识导入辅助。课程查询、账号操作、客观题提交和进度持久化由普通业务服务完成；纯规则计算无需包装为模型 Agent。

按个性化资源生成、资料问答、路线草案、错因补救和导入辅助划分场景能力，复用检索、读取来源和证据查询工具；所有场景共享任务状态、费用及错误协议。资源生成支持初次生成、局部补救和后续调整，输入绑定目标、基础证据、路线节点、来源与已有资源版本。简单问答无需强制进入整包资源生成链路。阅读和基础笔记不依赖 AI 服务成功，诊断是否需要由业务场景决定。

工作流可按场景拆分，Agent 数量、图拓扑和审核通道依据验证结果调整。现有 `build_learning_graph()`、V10 Schema 与持久化检查点继续约束当前生成链路的兼容；新增流程单独标识，涉及旧契约时明确版本迁移，保留历史任务恢复能力。

## 数据所有权

| 数据 | 目标写入方 | 约束 |
| --- | --- | --- |
| 用户、角色、目录、阅读位置、笔记、进度、答题、错题和报告投影 | Java 业务模块 | 业务侧执行权限与验证规则，阅读权限与掌握认证分开 |
| 来源资料元数据、归属、版本、知识条目、正式题库与发布状态 | Java 内容模块 | Python 执行解析并提取候选；个人使用与共享发布分开 |
| 个性化学习资源、正式版本与可用状态 | Java 内容模块 | Python 生成、检查和修订候选，业务侧校验后持久化；节点关联与学习记录引用明确资源版本 |
| Chunk、Embedding、检索索引 | Python AI 服务 | 绑定来源版本，索引可重建 |
| AI 任务、Agent Run、检查点与模型调用记录 | Python AI 服务 | 可查询、幂等执行，模型输出视为不可信输入 |
| 画像、学习记忆与学习路线 | Java 保存版本，Python 返回分析建议 | 路线草案需确认，生效前校验证据、来源版本、权限及并发版本 |

可复用同一 MySQL 实例，但每个切片必须声明表、字段和写入方。迁移完成的业务表由 Java 写入，Python 通过内部协议请求变更；SQLAlchemy 与 Java ORM 不得同时拥有同一表的迁移和写入职责。历史表由现有应用维护至切换完成。

AI 结果在业务侧验证任务身份、学习者归属、数据版本和结构后生效。保留模型评分原始值及理由；确定性发布策略不能冒充独立质量测量。

资源候选及任务执行数据由 Python 保存，用户可重新打开的正式资源由 Java 内容模块管理，两者以任务 ID 和业务资源版本关联。复用前检查权限、来源有效性和适用范围；局部修订产生可追溯版本，不能覆盖旧作答所引用的内容。该边界是迁移目标，当前资源仍由现有 Python 服务维护。

原始文件、解析副本和外部来源快照的物理存储在接入切片设计时明确，元数据归属不等于 Python 拥有业务授权。删除/撤销需使读取与检索立即拒绝，再以可查询清理任务处理副本、索引、缓存及历史正文；扫描件渲染图、预处理图像和 OCR 中间结果同样受控。未实现清理与备份保留策略前不能承诺全量擦除。

<a id="resource-lifecycle"></a>

## 个性化学习资源详细设计（目标，尚未实现）

### 1. 范围与设计约束

本节落实 [产品需求 R19](requirements.md#requirement-r19)，并关联 R3、R4–R8、R9–R11、R18。覆盖一个节点的首次生成、持久保存、打开与复用、反馈补充、局部修订和独立验证后的调整。复杂教材编辑器不是依赖；首版使用结构化正文与现有可复用的阅读组件。

Java 是业务资源、权限、节点关联和学习状态的唯一写入方；Python 是 AI 执行、候选与检查过程的写入方。模型只能给候选和建议，不能自行发布资源或更新掌握状态。所有表名、字段和接口均为目标设计名称，实施前同步生成协议与迁移；本节不是现有 V10 Schema 的补充字段。

### 2. 对象、标识与数据归属

| 逻辑对象 | 关键标识与数据 | 唯一写入方 |
| --- | --- | --- |
| Resource（资源） | `resource_id`、owner/授权范围、领域、类型、用途、`current_revision_id`、父资源/补救关系 | Java M2 |
| ResourceRevision（资源版本） | `revision_id`、资源 ID、版本号、基础版本、结构化正文、正文 Schema 版本/摘要、适用目标与基础、来源快照引用、生成依据、质量报告、可用状态 | Java M2 |
| ResourceRequest（业务请求） | `resource_request_id`、幂等键/请求摘要、用户与学习者、触发原因、输入快照、基础版本、预期节点关联版本、AI 任务 ID、结果应用状态 | Java M2，通过 M3 应用节点关联 |
| AiTask（执行任务） | `ai_task_id`、业务请求 ID、工作流版本、输入摘要、租约/执行轮次、检查点、候选、检查报告、用量和终态 | Python M6 |
| NodeResourceBinding（节点资源关联） | 路线/节点 ID、资源版本 ID、主资源/补救用途、关联版本号 | Java M3 |
| ResourceProgress（个人使用记录） | 学习者、资源版本、阅读位置、完成标记、并发版本与更新时间 | Java M3 |
| LearningEvidence（学习证据） | 原始提交、题目/任务版本、资源版本、知识范围、提示/答案暴露与独立性、结果和时间 | Java M4；M5 基于证据形成分析投影 |
| AdjustmentProposal（调整建议） | 触发反馈/证据 ID、目标资源版本、建议动作、受影响范围、理由、接受/拒绝状态 | Java 业务模块保存；Python 提供建议 |

这些是逻辑对象。首批持久化至少独立管理资源、不可变版本、业务请求、节点关联和个人进度；证据与调整建议优先演进现有模型。不得仅以文件名、任务 ID 或 JSON 数组位置代替稳定业务标识。

- `resource_id` 表示同一份资源的身份，`revision_id` 精确标识正文与出处；正文、来源引用和生成依据发布后不原地覆盖。重新生成形成新版本，状态及后续复核以审计记录关联，不改写旧检查结果。
- 版本正文使用带 `schema_version` 的结构，包含目标、基础假设、分节讲解、例子、练习/实践入口和引用映射；普通文字可用 Markdown。基础结构不要求富文本块编辑器。
- 正文类型区分讲解、练习和实操任务；首次学习、补救和挑战属于用途，不要求每个任务生成所有类型。此分类属于新工作流设计，不替换当前 V10 资源枚举。
- 引用至少包含来源 ID、来源版本、解析/OCR 版本、片段 ID、适用页码/区域及内容摘要；网页引用保存快照与抓取时间，不能只保存可变 URL。
- 个性化依据保存实际使用的证据 ID/版本及最小必要摘要；自述基础与测评结果分开标记。未诊断可以生成，但不能编造能力分。
- 练习答案与解析在服务端受控保存，作答接口只返回当前允许展示的部分；资源列表或正文接口不得直接泄露独立验证题、答案和测试数据。
- `UNIQUE(resource_id, revision_number)`、按用户/操作范围唯一的幂等键、每请求唯一的结果应用记录作为数据库约束；进度、节点绑定和当前版本引用使用乐观锁。具体 DDL 在对应迁移切片生成。

### 3. 分离状态与转换规则

| 对象 | 状态/阶段 | 生效规则 |
| --- | --- | --- |
| Python 执行任务 | `queued → running → succeeded / failed / cancelled / timed_out` | `succeeded` 仅表示候选和最终检查结果已持久化；检查未通过可作为 `failed`，仍保留诊断候选 |
| Java 业务请求 | `pending_dispatch → processing → applied`，或 `failed / cancelled / superseded` | 只有 Java 事务提交资源版本及必要关联后才是 `applied`；`superseded` 表示相关输入/基础版本已改变，结果不能自动应用 |
| 资源版本 | `candidate → available`；后续可转 `review_needed / withdrawn` | 必要检查通过且业务验证成功才可用；候选不作为正式学习内容展示，复核后保留依据再恢复可用 |
| 个人学习过程 | `not_started / in_progress / read_completed` | 阅读完成只反映个人操作；练习完成与掌握证据另外统计 |
| 掌握验证 | 未测、证据不足、验证通过或未通过 | 从 M4 原始证据和规则得出，不能因资源可用或已读直接通过 |

`review_needed` 用于来源变化、质量争议等情况；界面能说明原因，不能仍以“最新已核实”展示。可保留仍允许访问的历史版本供追溯，已知事实错误、失去权限或来源被删除时停止相关正文和新练习使用。删除同时触发派生清理，保留不含私人正文的必要关联。

状态转移均带预期版本；终态不被普通进度事件回退。重试与恢复记录新的执行轮次，但不能重复应用业务结果。用户对失败/超时任务主动重试创建关联原请求的新业务请求，以便分别审计输入、费用和结果。

### 4. 生成输入与复用判断

Java 先校验用户身份、学习者归属、目标/节点、资料权限和使用额度。读取已确认目标、路线及当前节点；直接资料学习可不绑定路线，但必须记录本次明确的学习范围和请求理由，普通问答不自动落成整份学习资源。

输入快照包含：目标与范围、基础证据、自述/假设标记、路线与节点版本、选定来源及解析/索引版本、请求类型、基础资源版本、适用质量规则和联网选择。外部模型只接收必要片段与摘要，不能把完整画像和私人资料无差别发送。

复用须同时满足：当前用户仍有权限、目标/知识范围及基础适配、质量状态允许、来源仍有效、使用方式一致。初期只复用同一学习者已有资源或其被授权的公共示例，不建立跨用户私人生成缓存。未满足时明确生成原因；算法输入摘要相同可复用结果，但缓存命中不能绕过权限和版本检查。

读取资源只返回现有可用版本，不隐式触发收费生成。首次进入节点可以提出生成请求，接受后显示任务；需要用户补资料、处理额度或确认范围时，在执行前返回明确动作。

### 5. 生成、检查与有界修订

目标工作流逻辑为：

```text
prepare_context -> retrieve_evidence -> generate_candidate -> check_candidate
check_candidate -> finalize_candidate                         必要检查通过
check_candidate -> targeted_retrieve_or_revise -> check_candidate 仍可局部修复
check_candidate -> fail_with_reason                           不可修复或达到上限
```

- `prepare_context` 验证输入完整性、执行授权和快照一致性；资料不足可返回明确缺口，不能靠默认内容填满目标。
- `retrieve_evidence` 仅在授权来源范围内召回，保留页码/区域映射；低质量 OCR 片段不作为正式事实依据。开启额外联网时才走对应检索工具。
- `generate_candidate` 产出结构化内容、适用说明、引用和练习候选。正文段落与引用保持可定位关联，不能由模型伪造来源 ID。
- `check_candidate` 分别运行结构、来源存在/支持、覆盖、基础适配和任务可验证性检查；SQL 示例与参考答案调用隔离评测能力。SQL 验证是确定性工具，事实与教学适配采用独立检查步骤，保留每项结果与未知项。
- 有局部问题时，只补检索或修订对应部分；上限与质量规则统一引用需求第 10.6 节。失败返回问题、影响范围及建议动作，其他仍适用资源不受破坏。
- 正式题库/独立验证题不由这个工作流直接发布，M4 另行复核与管理。资源检查报告也不替代独立质量抽检。

每次执行保存工作流、Prompt、模型配置、来源/索引、数据集和检查规则版本及实际用量。恢复沿用相同快照；关键依赖无法恢复时失败并说明，不能自动换成新资料继续旧任务。

### 6. 提交、执行与结果应用

1. Java 在本地事务中创建 ResourceRequest、预占任务额度并写入 outbox。相同幂等键和请求正文返回原请求，正文不同返回冲突。额度预占必须覆盖整个逻辑任务的检查、修订和重试上限；无法在剩余额度执行时先返回限制。
2. 投递器提交内部 AI 任务，Python 以业务请求 ID 去重，同一 ID 不同输入摘要拒绝。网络超时后按业务请求 ID 查询或重新投递，不能认为未收到响应就没有执行。
3. Python 获取执行租约并运行工作流，按执行轮次保存状态、候选和检查报告。失去租约的旧执行轮次不能提交新终态或覆盖接管者结果；外部模型可能已经产生的调用成本仍需记录。
4. Java 首版轮询结果，受认证的回调可以作为后续通知方式。内部结果必须匹配业务请求、执行任务、输入摘要、工作流/协议版本、检查报告和候选摘要，不能信任前端转发的候选正文。
5. Java 应用前再次检查权限、来源有效性、目标范围、基础资源版本及节点关联的预期版本。阅读位置变化不导致生成作废；目标、关键基础证据、来源、基础资源或目标节点变更导致输入不再适用时标记 `superseded`，提供重新生成入口。
6. M2 和 M3 在同一 Java 应用数据库事务内写入资源/版本、节点关联、结果应用记录和请求终态；事务内校验或锁定 Java 持有的授权、来源有效性与预期业务版本，避免检查后撤销却仍应用结果。更新版本引用使用 CAS；唯一约束防止重复应用。事务失败只重试应用，不重新调用模型。初次生成或用户已确认的修订可按请求目的应用；改变目标/路线范围必须先形成待确认建议。
7. 用量按实际调用流水单独对账并结算/释放剩余预占，不把资源事务失败解释为调用免费。不确定是否已计费时保留可追溯预占与对账状态，不能立即释放后无限重试。读取结果、事件重放和重复通知不重复结算。

浏览器看到任务“执行完成”后，还需看到“资源已保存/可打开”的业务结果；AI 已成功但 Java 尚未应用时展示“正在保存”，不能提前跳转到不存在的资源。

### 7. 打开、学习和作答

- 资源详情解析到明确 `revision_id`，同时返回当前可用版本和历史状态提示；来源引用仍需服务端鉴权。重开同一版本不生成新任务。
- 阅读位置以稳定分节/内容锚点保存，使用进度版本避免多个标签页互相覆盖；冲突返回最新位置与可选择的继续位置，不能默默丢失已保存进度。
- 练习会话固定资源版本、题目版本、数据集和评分规则。用户修改资源或切换新版本后，已开始的作答仍可追溯原版；原内容被撤回时停止受影响会话并说明。
- 看提示、看答案和重复原题记录为辅助或巩固，不计作新的独立验证。独立验证使用 M4 受控题集，题目暴露记录同样适用。
- 资源修订不自动把旧版阅读位置复制成新版已读，也不删除旧成绩。可给出位置迁移建议；能力证据按知识范围与有效性保留，撤销证据必须有明确原因及记录。

### 8. 反馈、补充与修订

| 情况 | 处理动作 | 业务结果 |
| --- | --- | --- |
| 局部不理解、练习暴露薄弱点 | `supplement`：生成相关解释、例子或练习 | 新 Resource，关联父资源版本、反馈/证据和知识点；原主资源不变 |
| 正文错误、难度明显不适或需修正来源 | `revise`：针对指定基础版本修订 | 原 Resource 的新版本；检查通过及并发校验成功后切换当前引用，旧版仍可追溯 |
| 验证结果表明后续顺序/目标需调整 | `adjust_plan`：提出影响与理由 | M3 保存建议，用户确认后更新路线，再生成或复用后续资源 |
| 用户只是评分、表达偏好或说“懂了” | 保存反馈或偏好，必要时追问 | 不直接改变正式掌握，不无条件重生成资源 |

用户主动请求重新解释可直接发起补充；系统根据证据自动提出建议时可显示“生成补救内容”入口，由用户触发收费任务。已明确请求范围内的自动修订遵循预算与轮数限制，不要求用户逐轮点击。

每个调整记录触发类型、原始反馈/证据、受影响知识点、基础版本和原因。模型输出中的动作只是建议，由业务规则判断能否执行及是否需要确认。答案内容不写入普通日志。

### 9. 接口边界与并发约束

以下为拟议接口，尚未发布。静态核对发现现有 `GET /api/v1/resources` 返回数组，前端也按旧整包资源结构读取；新切片使用 `/api/v1/study/...` 路由，避免改变旧接口语义，不引入 `/api/v2`。详细字段见 [资源接口协议](#resource-http-contract)。

| 业务操作 | 拟议接口/职责 | 主要约束 |
| --- | --- | --- |
| 请求生成、补充或修订 | `POST /api/v1/study/resource-requests` | `Idempotency-Key`，明确操作、目标范围、基础版本和预期关联版本；受理返回 202 和业务请求 ID，复用返回 200 和资源版本 |
| 查询/取消请求 | `GET /api/v1/study/resource-requests/{id}`；`POST /api/v1/study/resource-requests/{id}/cancel` | 展示执行与应用状态，取消命令幂等；任务已应用返回冲突，不伪装为已撤销资源 |
| 列表、详情与历史 | `GET /api/v1/study/resources`；`GET /api/v1/study/resources/{id}`；`GET /api/v1/study/resources/{id}/revisions/{revision_id}` | 沿用鉴权，详情显式带版本；不能跨资源查询版本或泄露候选与隐藏答案 |
| 保存阅读进度 | `PUT /api/v1/study/resource-revisions/{revision_id}/progress` | 当前身份推导学习者，携带 `expected_version`；冲突返回 409 及可恢复信息 |
| 资源反馈 | `POST /api/v1/study/resource-revisions/{revision_id}/feedback` | 关联稳定版本、选段与可选作答证据；反馈保存不隐式扣额 |
| 服务内部 AI 执行 | 提交、按业务请求查询、查询任务、取消、拉取候选与有序事件 | 受限网络与服务认证，协议携带身份范围、输入摘要、版本和事件序号；不能接收浏览器凭据冒充服务身份 |

保留 `schema_version`、`request_id`、`data/error` 响应约定。前端为核心操作提供等待、空状态、失败、复用、保存中和过期提示。SSE 从 Java 业务入口提供授权事件，使用事件 ID 断线恢复；事件仅通知状态，资源详情以 Java 已应用记录为准。

### 10. 取消、异常与可恢复行为

| 异常 | 处理与可观察结果 |
| --- | --- |
| 重复点击、请求超时或重复投递 | 相同幂等输入返回原请求/任务；唯一约束防重复资源、绑定与扣额 |
| Worker 中断或租约过期 | 按需求恢复目标识别与接管；有检查点则从已完成步骤恢复，否则明确失败或受限重试；旧执行轮次无写入权 |
| AI 成功但落库失败 | 轮询已保存候选，重试 Java 应用事务；不重新生成正文 |
| 用户取消与结果同时到达 | 以 Java 请求状态 CAS 决定先后；取消先提交则阻止后续应用，应用先提交则取消返回冲突。Python 取消为尽力执行，迟到结果只留受控审计 |
| 两个修订基于同一旧版本 | 最多一个通过预期版本更新，另一个标记过期；保留其候选并允许用户基于最新版本重新请求，不静默覆盖 |
| 来源/OCR 版本改变或权限撤销 | 标记影响并重新校验；禁止失效依据继续作为最新来源，权限撤销立即阻止读取与应用 |
| 检查失败或额度不足 | 返回失败项目或限额原因，保留已有仍有效资源和学习进度；无需为阅读旧资源调用模型 |

任务恢复和数据恢复不同：候选保留用于执行恢复，业务数据库/文件/索引备份用于灾难恢复。所有私人候选、输入快照、引用正文、OCR 副本和检查报告纳入删除与备份策略，历史追溯不作为保留已删除私人正文的理由。

### 11. JOIN 示例与验收映射

示例用户选择学习多表关联，平台使用有授权且解析可靠的 MySQL 资料和自建订单数据。零基础用户先获得关联键、匹配过程与简单 `INNER JOIN` 示例；已有基础用户可以获得较少基础回顾及 `LEFT JOIN`/空值边界练习，实际区别需独立抽检验证。

生成并检查后保存版本 A，用户打开、阅读和提交练习。若误把 `LEFT JOIN` 右表条件放在 `WHERE` 导致丢失未匹配行，保存实际作答与执行差异，生成关联的补充资源 B；B 解释过滤位置并提供新练习，不重写 A 的原题与作答。M4 使用未暴露的独立任务验证，通过后 M5 提出后续建议；路线变化由用户确认。

验收标准统一在需求中维护，下表仅描述对应设计和拟用验证方法。**本表新验收均未执行，测试数据和执行入口待实现时补齐。**

| 验收编号/关联需求 | 设计位置 | 拟用验证方法与证据 |
| --- | --- | --- |
| AC-R19-01；Q6 | 第 4、5 节：输入依据、适配与检查 | 固定相同目标/来源、不同基础的样本，保存生成依据和结果，由独立抽检记录实质差异是否合理 |
| AC-R19-02；R11 | 第 4、7 节：读取与进度 | 浏览器退出重进，核对版本/位置；对照任务和调用记录确认重开没有新生成 |
| AC-R19-03；R10、Q3 | 第 6、9 节：提交、结果应用、用量 | 真实数据库并发与协议重放，核对唯一请求/应用记录和用量流水；相同键不同正文验证冲突 |
| AC-R19-04；R5 | 第 7、8 节：作答引用与补充 | 完成 JOIN 错误作答再请求补救，核对父版本、知识点与证据关联及原记录 |
| AC-R19-05；Q3 | 第 6、8、10 节：版本 CAS 与修订 | 基于同一旧版本并发修订，保存事务结果、过期提示和修订差异；只允许一个切换 |
| AC-R19-06；Q4 | 第 6、10 节：失败、取消与恢复 | 注入模型/检查失败、落库失败、取消竞态和迟到结果，核对终态、资源未被错误应用和恢复调用记录 |
| AC-R19-07；Q6 | 第 5 节：必要质量规则 | 注入伪造引用、不受支持的断言及不可判分任务，保存检查项目与拦截结果；独立抽检与自动检查分别记录 |
| AC-R19-08；R1、R18、Q2 | 第 4、6、10 节：授权复核与删除 | 撤销权限/删除来源后尝试读取、复用及应用候选，检查拒绝结果、缓存和清理记录 |
| R3、R8、R11 | 第 7 节：个人状态 | 多标签保存位置冲突、版本切换后进度解释和已读不等于掌握的场景验证 |
| R4、R6、R8 | 第 5、7 节及 MySQL 评测设计 | 验证提示/答案暴露隔离及 SQL 多数据集执行，保存确定性结果与独立证据 |

检查采用规则单元测试、真实数据库的事务/并发集成测试、Java/Python 协议与故障注入、浏览器完整流程以及独立 AI 质量抽检；数据规模、费用与性能沿用需求第 10 节，不在本节复制目标数值。

每次实际验证记录 AC 编号、实现提交、环境/数据及规则版本、执行步骤、预期与实际结果、通过/失败/未执行和证据位置。此处未列实际运行文件，不能将现有旧域测试或文档一致性测试作为新 AC 的通过记录。

### 12. 现有实现映射与迁移

现有 `LearningResource`/`GenerationTask` 位于 `backend/app/models/resource.py`，资源 API 为 `backend/app/api/v1/resources.py`，生成图为 `backend/app/agents/graphs.py`，执行入口为 `backend/app/workers/generation_worker.py`。其资源、任务和整包发布仍按 [Python 运行参考](runtime-current.md) 与 V10 执行，不能把上述状态、类型和 API 原样塞入旧契约。

先在明确隔离的命名空间/迁移范围内实现新的业务请求、资源版本与接口。Java 新表由 Java 迁移工具维护，Python 只写其候选和执行表；旧表继续由现有后端维护。迁移方案需要逐项给出旧资源与新版本的 ID 映射、题目/作答引用、来源快照、唯一写入方及可回退路由，不把旧审核自动提升为新检查已通过。

使用 `mysql_basics` 的独立数据完成上述 JOIN 闭环，验收通过再按路由切换；保留旧 `ai_app_dev` 数据和历史成绩。新版本新增的学习记录必须有明确保留或兼容读取方案，回退不能仅把请求路由改回旧服务。本轮只编写设计，不创建数据库表、修改 V10、发布接口或宣称迁移完成。

<a id="resource-design-readiness"></a>

### 13. 细化范围与交付缺口

当前以完整 MySQL 学习流程决定设计深度，不把 M1–M7 逐个写成完整详细设计后才开发。第 14–20 节提供资源链路的具体方案，其中的表、协议和迁移步骤按实际切片采用；它们不是每次交付都必须全量完成的任务清单。

| 处理方式 | 当前边界 |
| --- | --- |
| 当前流程必须明确 | 目标/资料选择、简明路线确认、生成保存与读取、练习与原始证据、反馈补救、独立验证和下一步确认；以及相关权限、来源、版本、幂等、费用上限与失败恢复 |
| 最小实现即可 | 路线先用受控模板/规则形成并由学习者确认；报告先展示证据与理由；费用先实现受限调用、实际用量和并发安全控制，不先建设通用计费产品 |
| 条件触发时实施 | Java/Python 共存时采用身份桥接和跨服务协议；存在多 Worker 时落实租约接管；确需导入旧记录时实施历史映射/回填。条件尚未出现时记录边界，不先建设通用框架 |
| 后续按问题扩展 | 复杂自动推荐、学习记忆、跨用户资源缓存、通用消息平台、完整费用运营后台、批量历史迁移。不能成为学习主流程的前置条件 |

简化实现不得省略归属校验、来源追溯、真实费用记录和必要质量检查；对外试用仍按需求中的安全、恢复和数据管理要求验收。已确认首版范围不变，PDF/OCR 等能力按对应切片补齐。阶段性内部验证与首版对外可用分别说明，不把一个节点跑通视为整个平台完成。

第 14–20 节继续细化资源生成与管理。首个验证切片使用有明确授权的 MySQL 示例来源，完成一个 JOIN 节点的生成、保存、重开、补救及修订；不要求先迁移整个账号、路线和题库模块。个人扫描件接入仍由 R9 切片完成，不能因为先用示例资料验证便宣称私有上传已交付。

| 内容 | 维护角色/模块 | 本轮设计与实施缺口 |
| --- | --- | --- |
| 正文与接口 | M2、M3、M6 | 第 14、15 节给出字段与条件规则；待生成 OpenAPI/JSON Schema、服务校验器和独立前端类型 |
| 物理数据模型 | M2、M3、M7 | 第 16、18 节给出表、类型、约束与事务；待编写 Flyway/Alembic 脚本并验证 MySQL 语义 |
| 执行与费用 | M6、M7 | 第 17、18 节给出协议、租约和结算流程；待实现检查点、用量账本、受控内容读取和恢复测试 |
| 迁移与回退 | 涉及旧表和新表的技术维护者 | 第 20 节给出隔离、切换和回退步骤；待提供身份/来源适配与实际演练记录 |
| 示例与验收数据 | 内容与技术维护者，可由同一人承担 | 第 19 节给出双数据集及用例设计；待准备有权使用的来源快照、标注集、可执行夹具及浏览器/故障测试 |

实施过程中同步维护协议、迁移和测试，不以文档“基线”状态替代可执行约束。某项对当前切片不适用时说明理由，后续能力保持待细化。

<a id="resource-body-contract"></a>

### 14. 资源正文与质量协议

新工作流使用 `resource-flow-1`，正文使用 `resource-body-1`，两者独立于现有 V10。新资源类型为 `lesson / practice / sql_task`，用途为 `initial / remedial / challenge`；补救讲解可为 `lesson + remedial`。一个请求只产生一份资源或一个资源新版本，正文可以包含多个分节及练习入口，不要求固定三类整包生成。

新建资源、版本、请求、反馈、分节和活动的 ID 使用服务端生成的 UUID 字符串；已有用户、学习者、知识点和来源标识接受 1–64 字符的引用 ID，节点引用最多 128 字符。所有 ID 区分大小写。版本号使用非负整数，时间使用 UTC ISO 8601；新旧标识通过显式映射衔接，不尝试把旧 public_id 当 UUID 解析。

**学习者正文投影：** 除明确可选字段外均必填，不接受未知字段；数组内 ID 不重复。下列长度为拟议协议防护上限，实施时随 Schema 固定，不作为已测容量声明。

| 字段 | 类型与约束 | 业务含义 |
| --- | --- | --- |
| `schema_version` | 常量字符串 `resource-body-1` | 正文格式版本 |
| `title`、`objectives` | 标题 1–200 字符；1–8 条目标，每条 1–300 字符 | 明确本份资源的学习任务 |
| `knowledge_ids` | 非空引用 ID 数组 | 属于请求知识范围，不能由模型发明正式知识点 |
| `basis` | `{kind, evidence_ids, assumptions, adaptation_reason}` | kind 为 `unknown/self_report/assessment/mixed`；依据只能来自输入快照，未知起点保留假设，无证据不出现测评能力分 |
| `sections` | 1–32 个分节；每节 `{section_id, kind, title, markdown, citation_ids, activity_ids}` | kind 为 `concept/example/checkpoint/summary`；分节 ID 稳定，用于进度、反馈与差异定位 |
| `activities` | 活动数组，可为空；每项 `{activity_id, kind, prompt_md, options, public_dataset_ref}` | kind 为 `objective/sql_query`；客观题提供选项，SQL 提供公开表结构/示例数据引用，其他条件不适用时字段省略 |
| `citations` | 非空引用数组；每项 `{citation_id, source_id, source_version, parsing_version, chunk_id, locator}` | 所有正文引用必须在本数组存在，服务端再与实际召回证据核对 |
| `limitations` | 字符串数组，可为空 | 来源缺口、适用范围或需要核验的限制，不用笼统免责声明替代失败处理 |

`locator` 以 `kind=page` 保存从 1 开始的物理页码和可选归一化区域 `[x0,y0,x1,y1]`；区域坐标在 `[0,1]` 内且起点不大于终点。文本/网页使用 `kind=section`、章节路径与块标识，不伪造页码；扫描图片按一页处理。网页可变 URL 由内容服务解析为快照，模型只引用受控来源 ID。

资源正文的规范 JSON 上限建议为 256 KiB；服务端执行结构、UTF-8 大小与引用完整性校验。Markdown 渲染禁用原始 HTML，链接限制协议并经安全过滤；正文中的 SQL 只显示，执行须经过 M4 独立受控入口。来源文档和用户反馈均作为不可信数据，不能授予工具权限。

答案、解析解锁规则、SQL 参考答案、隐藏测试集和评分配置保存在 `private_payload` 中，仅检查器与 M4 可读取。详情、导出和 SSE 均从显式白名单投影生成，不能序列化完整持久化对象再靠前端隐藏字段。查看提示/答案通过测评接口写入暴露记录；普通资源内已讲解的示例不能充作独立验证题。

补充内容获得新资源与分节 ID，并关联父版本；修订对语义未变的分节保留 ID，新加或替换分节使用新 ID。反馈选段保存版本、分节、选段摘要及可选偏移；版本不匹配时不把同一偏移套到新正文。差异摘要由基础版本和新版本确定性比较生成，记录新增/改写/移除分节与来源变化，模型给出的修改理由单独保存。

局部修订显式携带 target_section_ids。生成器仅返回受影响分节及其活动/引用变更，服务端以基础版本组装完整候选；未授权修改的分节、活动和出处必须保持一致。需要扩大范围时先返回原因，不能把“局部修订”实现成整份无差别重生成；用户明确选中全部分节时才允许整份修订。检查仍覆盖组合后的完整候选及变更依赖，避免局部正确却破坏其他引用。

**质量结果：** `rule_version`、`checks[]`、`decision` 必填。每项检查包含 `name`、`status=passed/failed/unknown/not_applicable`、`required`、受影响分节/活动/引用 ID、理由和工具/模型版本。只有当前场景全部必要检查为 passed 才可应用；必要检查为 unknown 也不能放行。检查原始结果不可为了发布阈值改分。结构/权限/来源存在性由规则完成，事实支持和适配由独立检查完成，SQL 结果由隔离执行完成；规则及轮数引用需求第 10.6 节。

必要检查集合及适用条件由业务侧锁定的 rule_version 推导，不能信任候选自行把 required 改为 false 或省略检查。Java 校验报告项目齐全、检查版本/摘要一致、所有必要项实际通过；缺项、未知规则版本或候选摘要不匹配均拒绝应用，不能仅判断 producer 返回的 decision=passed。

<a id="resource-http-contract"></a>

### 15. 外部接口字段、错误与交互

本节均为拟议接口。前缀固定为 `/api/v1/study`；写操作沿用登录 Cookie、CSRF 和服务端归属校验，客户端不提交 `learner_id`、角色、费用、质量通过标记或候选正文。跨用户不可见 ID 统一返回 404，已认证但无此类操作权限返回 403；可见对象的版本冲突返回 409。

响应沿用现有信封：`schema_version="1.0"`、`request_id`、UTC `timestamp`，以及互斥的 `data`/`error`。错误含 `code/message/details`；details 只放允许客户端看到的字段名、冲突版本与后续动作，不返回私人正文或模型凭据。以下示例中的业务 ID 为占位符，实施夹具使用真实 UUID。

#### 15.1 创建与复用

`POST /resource-requests` 必须带 16–128 个 ASCII 字符的 `Idempotency-Key`。请求体防护上限建议 16 KiB，未知字段或显式 null 均拒绝；可选字段用省略表示。

| 字段 | 类型/默认值 | 条件与校验 |
| --- | --- | --- |
| `operation` | `generate/supplement/revise`，必填 | 改路线走 M3 建议确认，不把 `adjust_plan` 当生成操作 |
| `scope` | 对象，必填 | `{domain_code, knowledge_ids, source_version_ids, goal_id?, goal_version?, learning_goal?, path?}`；goal_id 与其版本成对，否则提供 1–1000 字符 learning_goal；知识范围与来源数组非空且去重 |
| `scope.path` | 可选对象 | `{path_id, node_id, path_version, expected_binding_version}` 全部必填；路径/节点必须属于当前学习者，绑定尚不存在时版本为 0 |
| `resource_kind`、`purpose` | 第 14 节枚举，必填 | 由业务规则核对操作、目标及是否适用 SQL 验证 |
| `self_report` | 可选字符串，最多 1000 字符 | 只形成自述依据，不允许提交任意能力分；测评证据由服务端取得 |
| `base_revision_id` | 可选 ID | supplement/revise 必填且属于可访问资源，generate 时禁止；修订必须基于当前可修订版本 |
| `target_section_ids` | 分节 ID 数组，可选 | revise 必填且非空；supplement 可选；generate 禁止。均须属于基础版本，限定修订/补救范围 |
| `feedback_id`、`evidence_id` | 可选引用 ID | 校验归属、范围及与基础版本的关联；反馈自身不直接触发扣费 |
| `expected_resource_version` | 正整数，可选 | revise 必填，其他操作禁止；用于当前版本引用 CAS |
| `allow_reuse` | 布尔，默认 true | 仅 generate 可复用；false 明确请求重新生成并参与摘要，不用于绕过限额 |
| `allow_external_search` | 布尔，默认 false | 须有可用配置和明确选择，不因来源不足自动开启 |
| `retry_of_request_id` | 可选 ID | 仅引用本人的失败/超时/已取消终态请求，使用新幂等键；输入可变但重新快照，不自动复制过期依据 |

所有枚举、数组与长度在生成的 Schema 中固定；知识/来源数组各最多 64 个引用作为初始协议上限。服务端检查来源确实覆盖当前范围，不能只依据数组非空受理。`scope.path` 的版本改变或关键依据失效可使请求过期；单纯阅读位置变化不在输入摘要中。

revise 继承原资源 kind/purpose，传入值不一致拒绝；其路径槽必须当前绑定该资源，不能借修订请求替换别的主资源。supplement 可选择讲解/练习等新类型，但基础版本与目标节点范围必须相容，新的补救槽 expected_binding_version=0。自述、评分或单次错误反馈只作为依据；事实问题经检查确认后才按业务规则将受影响版本标为 review_needed/withdrawn，不由任意反馈直接改写正文或掌握。

无路线的初次学习请求示例（知识/来源引用仅为示意，尚未导入）：

```json
{
  "operation": "generate",
  "scope": {
    "domain_code": "mysql_basics",
    "learning_goal": "理解多表关联，并保留没有订单的客户",
    "knowledge_ids": ["mysql_join"],
    "source_version_ids": ["mysql-guide-v1"]
  },
  "resource_kind": "lesson",
  "purpose": "initial",
  "self_report": "会写单表 SELECT，还没有学过 JOIN",
  "allow_reuse": true,
  "allow_external_search": false
}
```

幂等的 `command_hash` 只包含补齐默认值、规范排序后的客户端命令，不包含受理时变化的画像/来源状态。第一次受理另存服务端 `input_hash` 与完整快照；同键重放先检查当前访问权限，再返回原请求，不重新取最新证据计算命令是否相同。相同键不同命令返回 409。复用也创建已应用的请求记录，但不创建 AI 任务或预算预占；复用前重新检查权限、范围、依据适配和来源状态，首版只做明确匹配规则，不建立向量相似度自动跨人复用。

首次受理返回 202；同步复用或已应用请求重放返回 200。响应 `data` 为：

```json
{
  "resource_request_id": "<request-id>",
  "state": "pending_dispatch",
  "state_version": 0,
  "execution_state": null,
  "stage": "accepted",
  "result": null,
  "reused": false,
  "status_url": "/api/v1/study/resource-requests/<request-id>"
}
```

应用后的 `result` 为 `{resource_id, revision_id, resource_version, binding_version}`；无路线时 binding_version 为 null。查询可增加 `failure={code,message,retryable}` 和 `updated_at`，不返回内部任务输入、检查点或隐藏答案。state_version 对应业务请求 lock_version，每次业务状态/可见阶段改变递增，终态不回退。原请求进入失败/取消等终态后用原键重放只查询该结果，不隐式重新收费。

首版复用指纹包含 learner_id、领域/知识范围、目标内容与版本、实际基础证据/自述、来源/解析/索引版本、kind/purpose 及质量规则版本；不包含请求 ID、阅读位置和 allow_reuse。仅完全匹配且当前仍可用的版本可复用，保存 `reuse_fingerprint` 便于确定性查询。复用指纹是缩小候选范围的索引，最终仍检查归属、授权、内容有效性与目标节点兼容，不以哈希命中直接放行。

#### 15.2 读取、进度、反馈与取消

| 接口 | 输入/输出 | 规则 |
| --- | --- | --- |
| `GET /resources` | domain_code、可选 goal_id、limit 默认 20/最多 50、cursor；返回 `{items,next_cursor}` | 按 `(created_at,id)` 倒序游标分页，游标绑定身份与过滤条件，不混入旧资源数组或候选 |
| `GET /resources/{id}` | 返回资源身份、当前版本和 resource_version，已保存正文、引用、质量摘要及个人进度 | 当前不可用时返回原因与允许的动作，不能自动回退到被撤回版本或触发生成；无权限不暴露元数据 |
| `GET /resources/{id}/revisions` | 同样游标分页，返回版本摘要/状态/差异，不含全部正文 | 版本归属必须匹配资源；历史版本仍受当前授权约束 |
| `GET /resources/{id}/revisions/{revision_id}` | 返回该版本的学习者投影，`is_current` 明示 | 已知错误/撤回不供新学习，允许的追溯与正文可读性分开 |
| `GET /resource-revisions/{id}/progress` | 返回 `{progress_version, section_id, offset, read_completed}` | 未开始时版本为 0、位置为空，不创建能力证据 |
| `PUT /resource-revisions/{id}/progress` | `{expected_version, section_id, offset, read_completed, client_event_id}` | offset 为非负整数且在该分节规范文本范围内；事件 ID 为 UUID。相同事件重放成功，不同正文同事件冲突；版本过期返回最新进度供选择 |
| `POST /resource-revisions/{id}/feedback` | 幂等键；`{kind, section_id?, selected_text?, comment?, evidence_id?}` | kind 为 `confusing/too_easy/too_hard/factual_issue/other`；选段/评论分别最多 1000/2000 字符。校验选段对应当前版本；返回 feedback_id 与建议动作，保存反馈不创建付费任务 |
| `POST /resource-requests/{id}/cancel` | 无正文；返回请求状态 | 同一取消可重复；应用先提交返回 409，取消先提交则迟到结果不得应用；已经失败/取消的终态直接返回原状态 |
| `GET /resource-requests/{id}/events` | SSE，支持 Last-Event-ID | 仅状态/阶段、版本和结果 ID；事件过期发送 resync 提示再查询状态，不发送正文/候选/答案，断线不影响执行 |

详情使用 `Cache-Control: no-store`，首次切片不引入私人正文的 CDN/浏览器持久缓存。只保存响应进度到界面不等于保存到服务器；前端显示“保存中/已保存/保存失败”，版本冲突由用户选择后重新提交。读取和相同事件重放均不产生新的学习掌握证据。

| HTTP/业务错误 | 场景与客户端动作 |
| --- | --- |
| 400 `INVALID_REQUEST`；413 `PAYLOAD_TOO_LARGE` | Schema/条件/长度不合法；显示字段问题，不自动重试 |
| 401 `AUTH_REQUIRED`；403 `FORBIDDEN`；404 `NOT_FOUND` | 重新登录或说明无法访问；不泄露对象归属 |
| 409 `IDEMPOTENCY_CONFLICT / VERSION_CONFLICT / ALREADY_APPLIED` | 更换错误复用的键、核对新版本或停止取消；不能自动覆盖 |
| 409 `SOURCE_NOT_READY / INPUT_STALE / EVIDENCE_INSUFFICIENT` | 处理资料状态、确认范围或基于新快照提交；现有内容继续按其有效性使用 |
| 429 `QUOTA_EXCEEDED / CAPACITY_EXCEEDED` | 显示预算/并发/队列限制与允许的重试时间，不自动无限排队 |
| 503 `DEPENDENCY_UNAVAILABLE` | 身份/内容依赖不可用时拒绝新增生成；网络结果不确定先按原幂等键查询/重放 |

已受理后的生成失败、检查失败、过期或执行超时通过 GET 返回 200 和业务终态/失败码，不把查询成功混同为生成成功。幂等记录随业务请求管理；正文删除后保留不含正文的必要占位，清理策略不得导致旧键自动变成一次新收费生成。

<a id="resource-storage"></a>

### 16. 表结构、索引与数据保留

以下是拟议物理模型，尚未建表。Java 首批使用独立 schema `learnweave_study`、Flyway 管理迁移；Python 新工作流使用 `learnweave_ai`、Alembic 管理，账户仅访问各自 schema。现有表与迁移继续由旧后端维护。可共用 MySQL 实例，但不建立跨 schema 外键；跨服务引用由协议和服务校验。

现有 Python 原型继续使用历史 schema `yunchuan_zhihui`。切换 schema 前必须通过显式迁移复制并核验数据；不能只改连接串，否则现有数据会不可见。

新表 ID 为 `CHAR(36)`，引用旧用户/来源 ID 为 `VARCHAR(64)`，均采用 ASCII 二进制比较；文本使用 utf8mb4。时间为 UTC `DATETIME(6)`，业务版本为 `INT UNSIGNED`，钱为 CNY `DECIMAL(18,6)`，摘要为 `BINARY(32)`。下表字段默认 NOT NULL；`?` 表示可空，其余默认值显式说明；JSON 必须经过对应版本 Schema 校验，不用 JSON 隐藏需要索引的权限和状态字段。通用 created_at/updated_at 在插入/更新时由服务赋值，不依赖隐式默认时间。

| Java 表 | 字段（除通用 id、时间外） | 约束与主要索引 |
| --- | --- | --- |
| `study_resources` | owner_user_id/learner_id/domain_code `VARCHAR(64)`；kind/purpose `VARCHAR(24)`；current_revision_id? `CHAR(36)`；resource_version `INT` 默认 0；parent_revision_id?；deleted_at? | `(owner_user_id,created_at,id)`、`(learner_id,domain_code)`；版本只在事务内 CAS 增加，不使用 is_current 多行真值 |
| `study_resource_revisions` | resource_id；revision_number `INT`；base_revision_id?；created_by_request_id；title `VARCHAR(200)`；state `VARCHAR(24)`；body_schema `VARCHAR(32)`；body_json?/private_payload?/basis_json?/quality_json? `JSON`；body_hash/reuse_fingerprint；change_summary_json?；deleted_at? | UNIQUE(resource_id,revision_number)、UNIQUE(created_by_request_id)、UNIQUE(resource_id,id)；INDEX(reuse_fingerprint,state)；FK resource_id；正文及检查结果发布后不可变，清理时可擦除正文并保留墓碑 |
| `study_resource_requests` | owner_user_id/learner_id；operation `VARCHAR(16)`；idempotency_hash/command_hash/input_hash；input_json?；state `VARCHAR(24)`；lock_version `INT` 默认 0；last_event_seq `BIGINT` 默认 0；target_resource_id；base_revision_id?；expected_resource_version?；binding_key? `BINARY(32)`；expected_binding_version?；ai_task_id?；result_resource_id?/result_revision_id?；reused `BOOLEAN` 默认 false；retry_of_request_id?；failure_code? `VARCHAR(64)`；reservation_id? | UNIQUE(owner_user_id,operation,idempotency_hash)、UNIQUE(ai_task_id)；`(state,updated_at)`、`(owner_user_id,created_at,id)`；applied 请求本身作为唯一应用记录，无需再建重复应用表 |
| `study_node_resources` | learner_id/path_id `VARCHAR(64)`；node_id `VARCHAR(128)`；role `VARCHAR(16)`；slot_key `VARCHAR(64)`；resource_id/revision_id；binding_version `INT` 初始 1 | UNIQUE(learner_id,path_id,node_id,role,slot_key)；主资源 role=primary/slot_key=main，补救 role=supplement/slot_key=资源 ID，可有多份；复合 FK(resource_id,revision_id) 引用版本所属资源 |
| `study_resource_progress` | learner_id；revision_id；section_id?；offset `INT` 默认 0；read_completed `BOOLEAN` 默认 false；progress_version `INT` 初始 1 | UNIQUE(learner_id,revision_id)；不跨正文版本复用位置，不以此表推导掌握 |
| `study_resource_commands` | learner_id；revision_id；client_event_id；command_hash；response_json；command_kind `VARCHAR(24)` | UNIQUE(learner_id,client_event_id)；保存进度幂等结果；只存最小位置/状态，不存正文，保留窗口按数据策略管理 |
| `study_resource_dependencies` | revision_id；source_id/source_version/parsing_version/chunk_id `VARCHAR(64)`；citation_id `VARCHAR(64)` | UNIQUE(revision_id,citation_id)；`(source_id,source_version,revision_id)` 用于失效/删除影响查询；不可只把依赖藏在正文 JSON |
| `study_resource_feedback` | owner_user_id/learner_id；revision_id；kind `VARCHAR(24)`；section_id?；selected_text?/comment? `TEXT`；evidence_id?；idempotency_hash/command_hash | UNIQUE(owner_user_id,idempotency_hash)；`(revision_id,created_at)`；正文相关字段纳入删除，反馈不直接更新画像 |
| `study_outbox` | request_id；command_kind `VARCHAR(24)`；payload_json?；state `VARCHAR(16)`；attempt `INT` 默认 0；next_attempt_at；locked_until?；lease_token?；last_error_code? | UNIQUE(request_id,command_kind)，submit/cancel 各一条；`(state,next_attempt_at)`；锁事务提交后才发 HTTP，不持有数据库锁等待网络 |
| `study_request_events` | request_id；seq `BIGINT`；state_version `INT`；event_type `VARCHAR(32)`；payload_json `JSON` | UNIQUE(request_id,seq)；每次从请求 last_event_seq 在事务内分配；只放阶段/状态/结果 ID，作为可重放 SSE 事件源 |

`study_resources.current_revision_id` 以复合外键 `(id,current_revision_id)` 引用版本 `(resource_id,id)`，防止指到别的资源；通过第二阶段 ALTER 建立循环引用约束，创建资源时当前引用为空。base_revision、parent_revision、反馈、进度和依赖使用明确外键；不级联删除学习证据。target_resource_id 在受理时分配，generate/supplement 为新 ID，revise/复用为已有 ID，创建前不设到资源表的外键。绑定键按完整绑定元组计算摘要，仍以表中元组唯一约束判定冲突；supplement 的新槽预期版本为 0。共享示例作为被授权来源输入，首次生成结果仍归当前学习者，暂不增加私人资源跨用户 ACL 表。

| Python 表/组件 | 字段与约束 |
| --- | --- |
| `resource_ai_tasks` | id；business_request_id UNIQUE；protocol/workflow_version；input_hash/input_json?；state；attempt `INT`；lease_token?；lease_until?；heartbeat_at?；candidate_json?/private_payload?/quality_json?；candidate_hash?；last_event_seq `BIGINT`；failure_code?；开始/结束时间。任务状态与候选终态在同一事务写入 |
| `resource_ai_events` | task_id、seq `BIGINT`、event_type、最小 payload、created_at；UNIQUE(task_id,seq)，不包含全文；过期后终态仍从 task 查询 |
| LangGraph 检查点 | 独立持久化命名空间，thread_id=ai_task_id；保存工作流版本、输入摘要与已完成节点，不复用旧 V10 thread |

费用沿用 M7 的预算账户/预占和用量账本能力，未实现时必须作为首片依赖建设，不在请求表里用一个“已扣费”布尔值代替。预占记录按 request_id 唯一；实际调用记录含不可复用的 invocation_id、任务/步骤/轮次、模型价格版本、输入输出 token、金额和确认状态。Java 结算流水以 invocation_id 唯一，Python 同一调用重报不重复结算；未知费用保留对账状态，计量字段不使用浮点数。

撤销或删除先使来源授权/资源读取不可用，再按依赖表清理正文、private_payload、输入快照、候选、选段、检索副本与受影响缓存，保留不含私人正文的必要 ID/状态/成本。备份恢复先重放撤销/删除墓碑，再开放服务；保留窗口引用需求第 10.8 节。正文哈希不能成为绕过删除取得历史正文的入口。

<a id="resource-ai-protocol"></a>

### 17. Java/Python 执行协议与图状态

内部服务使用受限网络和独立轮换的服务凭据；权限主体仍来自 Java，不接受浏览器直连。协议版本为 `resource-flow-1`，字段不兼容时拒绝受理并说明支持版本，不把它当作 V10 的新字段。

| 内部接口 | 请求与结果 |
| --- | --- |
| `POST /internal/v1/resource-tasks` | `{protocol_version,workflow_version,business_request_id,input_hash,context,budget_grant}`；context 含归属、目标/基础/路线版本、来源 manifest、必要学习证据、操作与基础版本；同 business_request_id/hash 返回同 ai_task_id，hash 不同 409 |
| `GET /internal/v1/resource-tasks/by-request/{id}` | Java 投递超时后查询；404 仅表示当前未查到，可按同 ID 重投，不据此新建业务请求 |
| `GET /internal/v1/resource-tasks/{id}` | 返回业务请求关联、input_hash、workflow_version、状态/轮次、candidate_hash、检查结果、用量对账状态；无业务归属的服务请求拒绝 |
| `GET /internal/v1/resource-tasks/{id}/result` | 仅 succeeded 可取 `{candidate,private_payload,quality_report,candidate_hash}`；候选与检查报告绑定同一摘要，未就绪 409；通过服务授权获取，不产生公开下载 URL |
| `POST /internal/v1/resource-tasks/{id}/cancel` | 幂等取消；已终态返回原状态；取消与获取任务 ID 交错时先查询业务请求映射，Java 应用门禁独立生效 |
| `POST /internal/v1/content/evidence:resolve`（Java 内容入口） | Python 提交 business_request_id、来源/片段引用与预期版本；Java 根据当前主体授权和来源 manifest 返回允许内容或拒绝；不是让 Python 查业务表 |

`context` 必须由服务端快照构建，保存目标/知识范围、basis、来源与解析/索引版本、操作/基础版本、正文/质量规则版本和联网选择；原始命令和执行上下文分别摘要。摘要采用约定的规范 JSON（对象键排序、禁止 NaN、UTF-8），双方以测试向量验证；客户端摘要不能作为可信依据。候选摘要覆盖正文、隐藏负载与检查所依赖的输入标识，不能只比较标题。

Java 发放有限额/有效期的预算授权，Python 每次模型/embedding 调用前向 M7 领取 invocation_id 并确认剩余额度与当前业务请求可执行；调用最大输出、模型价格和重试/修订范围都受授权约束。无法确认权限或预算时停止新调用。外部调用已经发出后不能保证撤回或免费，记录不确定用量并进入对账，不将取消等同于费用归零。

检索先使用授权范围与版本筛选索引，片段正文通过受控内容入口取得；每次重新读取、补检索及新模型调用都重新校验请求和来源授权。撤销事务提交后阻止后续授权读取/应用；已经发送给供应商的数据无法靠任务取消收回，界面不承诺撤回既有传输。索引、授权或内容服务不可用时失败关闭，不静默扩大资料范围。

图 State 至少包括：不可变 input_hash/context_ref、evidence_refs、candidate_ref/hash、quality_report_ref、revision_count、issue_ids、下一动作和错误分类。普通进度与费用存任务/调用记录，不由模型改写。prepare/retrieve/generate/check/finalize 各有结构化输入输出及独立运行记录；生成和事实检查使用分开的提示与调用，SQL 工具独立执行。图仅产生候选，不写 Java 正式资源和画像。

Worker 用数据库时间获取租约并增加 attempt，所有检查点关联和终态提交都校验 lease_token/attempt。建议初始心跳间隔 10 秒、租约 30 秒，失联扫描每 10 秒执行；这些是为满足需求恢复目标的待测实现参数，扫描器故障也要监控。接管时先验证快照/预算/检查点兼容，再恢复已完成节点；调用状态未知时先对账，不立即重复请求。旧轮次失去写终态权限，但已发生的调用费用仍以独立流水入账。

网络投递和结果轮询采用有上限的退避，受任务截止时间、队列和预算约束；模型适配器的单调用重试与局部内容修订分别计数，不能层层嵌套成无限调用。工作流版本不兼容的检查点明确失败，不能自动换成另一拓扑继续。

### 18. 事务顺序与竞态处理

业务侧采用短事务，数据库死锁可在有界范围重试事务，不能把重试事务变成重新生成。统一锁顺序为：身份/来源授权与版本 → 目标/路径版本 → 预算账户（固定顺序）→ 请求 → 资源 → 节点关联 → 进度/事件。每条路径只锁所需行，但不得逆序；实施以真实 MySQL 并发测试检查该顺序。

1. **受理事务：** 校验身份和命令；先查幂等请求，相同命令返回原结果。新请求解析服务端快照并校验来源/关键版本；复用可用资源时写已应用请求和必要节点绑定，否则同事务写请求、预算预占和 submit outbox。幂等唯一约束冲突时整个新事务回滚，再读取胜出请求并比较 command_hash，不保留失败竞争者的预占。任何网络发送在提交后执行。
2. **投递与取消：** outbox 领取采用短锁/租约；发送前检查请求尚可执行，收到结果后关联 ai_task_id 时也重新检查终态。取消先提交但任务恰好已投递时仍关联任务用于审计，并保证 cancel outbox 最终可找到任务；迟到受理不把 cancelled 改回 processing。
3. **结果应用：** 读取并验证受认证候选及摘要后进入事务，按锁顺序重新校验授权、来源/基础证据、路径与资源版本。请求已 applied 返回原 result，已 cancelled/failed/superseded 拒绝应用；版本不再适用写 superseded。检查未通过不创建正式版本。
4. **创建或修订：** 首次/补充插入 resource 与 revision；修订锁资源行，确认 resource_version 与 base_revision_id，分配递增 revision_number 并插入新版本。更新 current_revision_id 时执行 `WHERE resource_version = expected` 的 CAS。正文、依赖、节点关联、请求 result/state 及可恢复业务事件在同一事务提交，失败整体回滚。
5. **节点绑定：** 首次绑定预期版本 0，以唯一键插入竞争；已有绑定按 binding_version CAS。主资源槽只有一个，补救使用资源 ID 独立槽，新增补救不替换主资源。任意绑定冲突回滚整次应用，不留孤立的“已生效”版本；回滚后以新短事务 CAS 标记仍未终结的请求 superseded，若取消已提交则保持 cancelled。
6. **进度保存：** 同一事务先检查 client_event_id/command_hash，再插入或 CAS 更新进度并保存幂等响应；冲突不更新位置。重放旧成功事件返回当时确认的版本，客户端不得用较低 progress_version 覆盖已显示的新确认状态；恢复页面仍以 GET 最新进度为准。
7. **结算：** 与资源应用分开，以 invocation_id 去重入账，对任务全部用量确认后释放剩余预占。保存失败、取消、检查拒绝或输入过期都可能已有实际费用。源事件重复、SSE 重连或读取旧资源不得新增用量。

资源切片的来源授权、版本 manifest 和路径版本必须由 Java 可在上述事务内校验的元数据承载。第一片仅导入已明确授权、锁定版本的 MySQL 示例 manifest；现有 `uploaded_by` 字符串不是学习者私有授权依据。私人上传接入前先交付来源归属/撤销能力，不能依赖异步缓存完成“立即撤销”。

SSE 的业务事件写入 study_request_events，与请求状态/阶段变更同事务持久化；初期 SSE 从此表按请求序号读取，不为状态通知额外引入消息中间件。Python 阶段经授权轮询同步成业务可见阶段，终态不接受迟到阶段回退。网络交付允许重复，客户端用请求 ID/事件序号去重，state_version 只前进；终态与正式结果始终可经 GET 恢复。事件被清理时走 resync，不以事件流作为唯一业务状态源。

<a id="resource-acceptance-fixtures"></a>

### 19. 页面动作与 JOIN 验收数据设计

| 学习者动作 | 页面反馈与业务调用 |
| --- | --- |
| 打开节点/资源 | 读取已有资源及位置；没有可用内容时展示生成入口、范围与基础假设，不自动收费 |
| 点击生成 | 发送一次稳定幂等键，显示排队/检索/生成/检查/保存阶段；刷新后按请求 ID 恢复，保存成功才进入正文 |
| 阅读、换标签页 | 显示服务端保存状态；冲突展示两处位置，由用户选择，不能以最后抵达的网络包覆盖新位置 |
| 提交“看不懂”反馈 | 先保存反馈并显示补救建议；点击生成补救后新建请求，旧主资源和作答可继续查看 |
| 报告事实错误 | 显示受影响部分和质量状态；修订成功后展示差异，确认范围内切换，不重置旧证据 |
| 任务失败/取消/额度不足 | 显示可恢复动作及已保留内容；主动重试创建新键并关联旧请求，普通重开不重试 |

以下为自行构造的验收数据设计，尚未创建评测库或执行 SQL。任务是：按客户 ID 升序，列出每位客户金额至少 100 的订单数与总额，包括没有符合条件订单的客户，结果列为 customer_id、order_count、total_amount。

```sql
CREATE TABLE customers (id INT PRIMARY KEY, name VARCHAR(40) NOT NULL);
CREATE TABLE orders (
    id INT PRIMARY KEY,
    customer_id INT NOT NULL,
    total DECIMAL(10,2) NULL,
    FOREIGN KEY (customer_id) REFERENCES customers(id)
);
-- 数据集 A（练习可见样例）
INSERT INTO customers VALUES (1,'阿青'),(2,'小林'),(3,'小周');
INSERT INTO orders VALUES (101,1,100.00),(102,1,50.00),(103,2,200.00);
-- 参考答案，仅供检查器/M4 使用，不随待验证题返回
SELECT c.id AS customer_id, COUNT(o.id) AS order_count,
       COALESCE(SUM(o.total),0) AS total_amount
FROM customers c
LEFT JOIN orders o ON o.customer_id=c.id AND o.total>=100
GROUP BY c.id
ORDER BY c.id;
```

A 的预期行依次为 `(1,1,100.00)`、`(2,1,200.00)`、`(3,0,0.00)`。数据集 B 在独立空库使用相同表结构，客户为 `(10,'同名')`、`(11,'同名')`、`(12,'无订单')`，订单为 `(201,10,100.00)`、`(202,10,100.00)`、`(203,11,0.00)`、`(204,11,99.99)`、`(205,11,NULL)`；预期为 `(10,2,200.00)`、`(11,0,0.00)`、`(12,0,0.00)`。两个数据集不混入同一轮夹具；B 在实际测评中隐藏。

这组数据用于检出把过滤放 WHERE、COUNT(*)、SUM(DISTINCT)、按姓名分组和 `>100` 等错误，不能代表完整 SQL 正确性。独立掌握验证另用未暴露任务和锁定题集；已经展示参考答案的题只算练习或巩固。SQL mode/排序/Decimal 比较及隔离执行规则以 MySQL 评测切片固定，平台业务库不运行此 SQL。

| 场景 | 验收与拟用证据 |
| --- | --- |
| 同目标、不同基础 | AC-R19-01：固定来源快照；零基础自述与有基础独立证据两组，标注前置解释、步骤细度、例子/迁移任务差异；规模沿用需求，不伪造画像分 |
| 正常保存/重开 | AC-R19-02、03：任务/版本/进度查询和模型调用计数，重复幂等键及结果重放前后数据库行数 |
| JOIN 出错后补救 | AC-R19-04：保留实际错误 SQL、结果差异、原 revision 与新补救父关联；答案暴露后不提升独立掌握 |
| 并发修订 | AC-R19-05：两个基于相同版本的候选竞争，唯一胜出与过期请求、差异记录、历史证据 |
| 生成后落库故障、取消及旧 Worker | AC-R19-06：事务回滚、只重试应用、取消先后顺序、租约过期接管和迟到写入拒绝记录 |
| 引用伪造/错误 SQL/来源撤销 | AC-R19-07、08：确定性拦截与独立检查记录、授权负例、失效派生正文清理及恢复后墓碑重放 |

这些是待执行场景与数据定义，不是已通过结果。实现时将 SQL、预期行、来源 manifest、Prompt/规则版本和故障注入操作固化为可运行夹具/脚本；使用替身验证流程，再经明确配置和预算进行真实模型抽检。抽检人员/规则与生成步骤分离，失败样本保留原始分母。

### 20. 首片依赖、迁移与回退步骤

首片的支撑依赖是：唯一身份来源、有授权版本的内容 manifest、预算预占/用量对账、目标/节点版本及隔离 SQL 检查工具。可通过适配器复用旧能力，但不能假装这些能力仅靠新资源表就存在。

| 步骤 | 实施与校验要求 | 回退方式 |
| --- | --- | --- |
| 身份衔接 | 旧后端暂为登录会话唯一校验方；Java 经受认证的内部会话校验接口取得最小 user/learner/roles/session_version，写请求仍验证 CSRF。浏览器 Cookie 只发送给受控身份入口，不转发给 AI；身份接口尚未存在，需实现及测撤销 | Java 入口关闭时旧登录/路由保持；不引入另一份密码/refresh 会话 |
| 新 schema 与适配 | Flyway 创建独立 Java 表/约束，Alembic 创建 AI 执行表；记录旧 user/learner/source 到 manifest 的映射，示例授权明确配置；先禁用新入口部署迁移 | 旧 schema 不变；新 schema 保留供核查，不以 DROP 表作为默认回退 |
| 单节点内部验证 | 从固定 MySQL manifest 运行生成、质量检查、应用、重开、补救、修订和取消；完成 AC、协议、越权、恢复及费用测试 | 关闭新提交开关，保留可授权读取的新资源与进度；在途任务收敛后释放未用预占 |
| 定向开放新页面 | 仅 `/api/v1/study/...` 路由交给 Java，前端使用独立 API 类型/页面入口，旧 resources.ts 和原页面继续旧协议 | 恢复旧页面默认入口；新页可只读访问已有新数据，不能把新请求投到旧图执行 |
| 历史资源迁移（后续） | 按旧 series_id/public_id 显式映射资源/版本，迁移表保留旧引用；缺来源快照/检查证据的记录标为历史、待复核，不升格为新质量通过 | 原数据只读保留；映射和新增作答可追溯，迁移单元验证前不停止旧写入 |

上线前锁定 Spring Boot/构建/持久层及 LangGraph 检查点适配器版本，生成 OpenAPI/正文 Schema、迁移脚本和前端类型，再用新环境完整验证。回退要保留新产生的资源、位置、反馈、作答和费用流水的可读/导出路径；如需关闭全部新服务，先做可验证的数据导出/恢复安排，不能只切旧路由就宣称无损回退。

<a id="document-processing"></a>

## PDF 与扫描件处理边界（目标，尚未实现）

对应 [R9 资料导入与验收](requirements.md#requirement-r9)。本节定义处理边界和验证方法，物理存储、页级协议、引擎选择及样本集仍待细化。

首版支持文本 PDF、扫描 PDF、混合 PDF 和 JPEG/PNG 扫描图片。Java 内容模块持有权限、来源版本、页级处理状态、校对与正式解析版本；Python 文档处理 worker 按页选择文本提取或 OCR，执行方向校正和必要预处理，输出文本块、阅读顺序、可用的坐标及质量信号。任务默认使用本地 CPU OCR，具体引擎在实现时以中英文、混合页和代码/表格样本验证后选择，不在需求中固定供应商。

文档转换/OCR 是可恢复的处理任务，不必包装成多模型 Agent。逐页保存进度、失败及缓存，任务身份与权限沿用受控内部协议；页级结果与所用引擎/配置绑定，断点恢复不得混用版本。OCR 与语言模型生成使用独立的资源并发和超时设置，具体限额以需求第 10.2 节为准。

检索片段保留来源版本、页码/区域和解析方法。低质量块等待核验或明确跳过后才形成对应可用范围，人工修正产生新解析版本并重建受影响索引。引用可定位回原页，模型补全与 OCR 原文分开，不能由生成模型自行“修正”后当作原始事实发布。文件读取、临时图像和中间输出遵循同一授权及删除策略，外部 OCR 需明确启用。

当前 `knowledge_parser_service.py` 使用 `pypdf` 提取 PDF 文本；本轮没有安装 OCR 引擎、运行扫描样本或修改解析代码。实现时补充真实文档样本、质量标注、资源测量和暂停/重试验证后才能声明扫描件支持完成。

| 验收编号 | 对应设计与拟用验证方法 |
| --- | --- |
| AC-R9-01 | 用文本/扫描/混合、中英文及旋转/拍照样本核对逐页解析方式、文本/阅读顺序、去重与原页映射；SQL/数据关键符号单独对照 |
| AC-R9-02 | 用人工标注的疑难、空白与缺失迹象样本验证待校对/跳过流程及正式检索隔离；不把引擎分数直接当作统一准确率 |
| AC-R9-03 | 页级成功后中断或取消再主动重试，核对缓存键、引擎/配置版本、成功页是否复用及旧执行结果是否受控 |
| AC-R9-04 | 校正 SQL 符号或数字后建立新解析/索引版本，验证新旧引用映射和未就绪状态；不以可执行 SQL 代替原文核对 |
| AC-R9-05 | 按需求额度边界导入超限/损坏文件及部分失败批次，重复提交与重试，核对拒绝、去重和各阶段状态 |

上述新验收均未执行。切片实现前/过程中需要补齐：M2 的原文件与解析版本数据结构、文件/渲染图的受控存储与访问协议、页级状态转换及取消竞态；M6 的引擎选择依据、质量判定/路由规则、可恢复结果 Schema、像素/内存/临时空间限制和索引发布协议；内容维护者与技术维护者共同固定校对样本和通过判据。记录环境、页数、识别差异、失败率、耗时与峰值资源，限额引用需求第 10.2 节，不复制为另一套参数。恢复及删除策略同时验证原文、图像和中间数据，不只检查数据库行。

## MySQL 教学评测边界（目标，尚未实现）

首个领域为 `mysql_basics`，范围与额度以需求第 10 节为准。MySQL 教学资料、题目、合成业务数据和评测实例独立于平台业务数据库；保留现有 `ai_app_dev` 运行夹具，不批量改名。

Java 测评模块管理题目版本、用户提交、提示/答案暴露记录与业务判定。独立 Python 评测 worker 在隔离环境执行确定性 SQL 检查，返回执行状态、数据集版本和结果比较证据；不经过 LLM 或 LangGraph 决定查询正确性。工作进程仅持有评测库的最小权限凭据，不能访问平台库和私人来源正文。

SQL AST 与允许语句/函数范围、只读数据库权限、结果行数及执行时间限制共同生效；评测实例无平台数据或文件访问权限。题目固定排序、字符集、SQL mode、时区和数值比较规则，比较结果时保留重复行，不能用 SQL 文本相似度判分。教学镜像升级需重新验证参考答案和边界数据。

模型生成的练习经自动检查可以进入个人练习；正式独立验证使用维护者复核并锁定的独立题集。执行测试通过只说明指定任务结果，模型对解释的评价另存为建议，不覆盖确定性结果。

资料接入默认公开网页和手动同步，额外搜索需用户明确开启；预算、容量、数据保留与恢复目标统一引用需求，避免配置与两套文档数值冲突。实现时补齐资源配置、抓取安全和删除后恢复演练，不能把本节当作部署完成记录。

## 服务间最小协议（尚未实现）

- 提交任务携带 `request_id`、幂等键、业务关联 ID、工作流版本、输入版本和最小必要上下文。
- AI 服务返回任务 ID，支持查询与取消或超时终态；结果、状态事件带版本和有序事件 ID，以便去重和恢复。
- 首次整合优先轮询终态并持久化结果；使用回调时必须有服务认证、重试及幂等落库。
- 服务间使用独立凭据和受限网络，不能信任浏览器传入的 learner ID，不能把登录 Cookie 直接当作服务授权。
- SSE 使用统一用户权限，支持断线恢复；接口返回任务 ID 的耗时与资源可用时延分开统计。
- AI 执行与 Web 请求生命周期分开，可先使用数据库任务表、执行租约与有界 worker；队列按实际积压需求引入。

上述要求属于跨语言边界，不是现有 Agent V10 字段，也不表示新 API 已发布。

## 迁移兼容与回退要求

- 保留当前接口、运行参考、学习流程冒烟基线与原始数据报告。
- Java 与 Python 共存时使用同源入口、明确路由归属、统一身份及健康检查。
- 每个迁移范围同时明确页面、API、表/字段、迁移工具、唯一写入方和兼容窗口。
- AI 任务协议必须验证提交、等待、结果生效、失败恢复和幂等行为。
- 完成验收后才停止旧写入入口；切换和回退均有可执行的数据处理方案。

切换后新增数据需有可读兼容方案或回退迁移，不能仅切回旧路由。迁移与大型业务规则重写分开验证。

## 对外运行

生产前端构建、HTTPS、同源 API、受控数据库端口、独立密钥、容量限制、费用额度、数据与索引恢复、日志脱敏和多设备验收需逐项落地。当前 Compose 是本地演示环境，现有启动方式见 [部署说明](deployment.md)。

## 关键工程设计与验证边界

### 事务与任务一致性

本地事务处理业务变更。跨 Java/Python 调用不能视为一个数据库事务：业务侧持久化任务请求及待发送状态，执行端以幂等键接收，结果按任务 ID 与输入版本幂等落库。可使用同库 outbox 和轮询投递，投递与消费允许重复，业务效果去重；不能承诺外部模型只被调用一次。

答题提交和画像应用使用唯一约束及版本校验，验证重复请求、并发请求和事务回滚。取消或超时使用明确状态及版本判断；模型请求无法即时停止时，迟到结果可保留审计，但不能静默覆盖当前业务状态。

### 检索与内容发布

检索索引是可重建派生数据，正式学习内容与其来源版本由内容模块管理。索引重建形成新版本，通过冒烟后切换活动引用；记录回退所需的旧引用与保存期限。查询与 AI 任务绑定来源/索引版本，避免学习中途混用不同知识快照。

检索评估与生成评估分开，先验证基础检索与来源映射，再根据漏召回、噪声和成本决定是否增加混合检索或重排。用户输入和来源文档不作为系统指令；工具权限及业务变更由服务端确定性校验。

### 可观测性与成本

跨业务请求、AI 任务及模型调用传递关联 ID。指标至少区分 API 请求时延、任务排队与执行耗时、恢复次数、失败类型、模型 token、费用和额度占用。日志记录 ID 与状态，必要内容通过受控调试保存；不在日志或指标标签中复制学习者正文。

可使用 Spring Boot Actuator/Micrometer 和 Prometheus/Grafana 实现指标，OpenTelemetry 用于需要跨服务追踪的链路；依赖在实施时选择，不能以安装面板替代告警、排障与恢复验证。

### 交付与测试

业务核心规则做单元测试，MySQL/Redis 等真实语义用集成测试，Java/Python 边界做协议及故障测试，核心学习流程做浏览器验收。模型适配器使用确定性测试替身验证流程，另以独立标注集和受控 live 调用验证 AI 质量。

CI 在合并前执行适用检查和镜像构建，发布执行数据库迁移、健康检查及冒烟。数据库恢复与不可逆迁移需要专门回退策略，不能把镜像回滚当成数据回滚。性能和故障报告记录提交版本、资源、负载及测量方式。

以学习目录/进度和 AI 补救任务构成首批验证边界，随后扩展其他模块。先证明鉴权、事务、跨服务任务与运维链路可用，再依据实测决定是否拆出更多服务或引入消息中间件；具体组件的增加应有可复现的问题依据。

## 变更记录

- 2026-11-16，0.1：首次建立统一文档版本，明确当前架构与目标方案；为资源生命周期和 PDF/OCR 关联稳定 AC 编号、验证方法及开发细化缺口。所有新增业务验收标为未执行，本轮不改变运行栈或 V10 契约。
- 2026-11-16，0.2：细化资源正文/隐藏答案边界、独立 study 路由、条件字段与错误、双 schema 表约束、执行租约和预算协议、事务竞态、JOIN 双数据集及首片迁移/回退；与旧接口保持隔离，协议/迁移/业务测试尚未实现。
- 2026-11-16，0.3：按用户确认收敛设计深度，区分当前流程必要设计、最小实现、条件方案与后续扩展；保留必要权限/质量/费用/恢复约束，不将全模块详细设计或资源方案全量落地作为开发前置条件。
- 2026-11-16，0.4：收敛目标技术栈，明确 MyBatis/Flyway/Maven、FastAPI/LangGraph/worker、内部 HTTP 与 SDK 边界、Compose/Nginx 的目标状态；保留现有运行栈，依赖版本和检查点适配器在首次实现时锁定验证。
- 2026-11-16，0.5：按用户决定继续沿用 ChromaDB，不开展向量库迁移；明确 Java 模块化单体、独立 Python AI API/worker 的架构方向，以及整体架构、切片详设与实际运行验证的区别。
