# 系统设计与迁移方向

> 文档版本：1.36；状态：设计基线（S3文本首片已落地；S2 PDF主链已接入，真实集成验收待执行）；更新：2026-12-11。

> 维护角色：技术维护者；适用范围：目标架构、关键业务设计与迁移边界。
当前工作区包含 Java 业务应用、Vue 前端与独立 Python 索引服务；完整学习闭环及 LangGraph 生成工作流仍待实现。

## 当前运行架构

- 前端：当前 Web 客户端位于 `frontend/`，通过 Java API 访问业务能力；未接入业务接口的学习能力仍标记为样例。界面与实现细则见[前端开发规范](frontend-design-direction.md)。
- Java：`business-backend/`，Spring Boot 模块化业务应用，承载身份、集合、来源导入、处理与索引编排，默认端口 8080。
- Python：`ai-service/`，FastAPI API/worker，承载来源处理、文本索引与检索，默认端口 8001；独立 MySQL 执行库及 Chroma 8002。
- 业务能力以代码、现行接口和测试为准；真实模型质量、完整端到端流程和生产部署仍待验证。

## 目标架构与取舍

以 Java 21 + Spring Boot 业务应用、Python + FastAPI + LangGraph AI 服务为本次整体重构的目标方向。前端实现方向遵循[前端开发规范](frontend-design-direction.md)，不构成后端设计前提。该目标尚未落地。业务采用模块化单体，AI 服务独立部署，业务模块通过应用内接口协作。

Java 承接账号、学习内容、学习记录、练习、报告和管理事务。Python 承担模型调用、知识处理、检索、AI 评分建议及 AI 工作流。双语言有利于分工，也增加部署、协议和排障成本；短期验证教学价值时可以先在现有 Python 中划清同样边界。

技术栈目标统一见下表，具体依赖版本在首个实现切片锁定并验证兼容性。Java 持久层收敛为 MyBatis，便于明确控制查询、事务内更新与版本 CAS；不同时引入 JPA。MySQL、Redis、ChromaDB 优先复用，首版不引入 Spring Cloud、Kafka、Neo4j 或 Kubernetes；后续变更须有具体问题和验证依据。

技术设计允许重做低价值流程和混乱模型，不要求逐文件翻译既有实现。数据库迁移与业务写入所有权必须清楚；有价值的数据、经过独立验证的算法与测试按明确方案处理。

<a id="target-stack"></a>

## 技术栈目标与实施状态

Java 公共接口使用 `/api/v1` 与 camelCase JSON，身份授权以服务端会话为准。完整字段以 [Java API](api-java.md) 与实际代码为准。

| 层次 | 目标选型 | 用途与实施边界 |
| --- | --- | --- |
| 前端 | 见[前端开发规范](frontend-design-direction.md) | 当前 Web 客户端位于 `frontend/`；部分学习能力仍为标注样例 |
| Java 业务应用 | Java 21、Spring Boot、Spring Security、Bean Validation、Spring 事务 | 当前模块化单体位于 `business-backend/`，承载身份、资料和来源业务；学习闭环模块逐片建设 |
| Java 数据访问与构建 | MyBatis、Flyway、Maven Wrapper | MyBatis 负责数据访问，Flyway 管理 Java 所有表的迁移；首次建立 Java 工程时固定依赖与构建版本 |
| Python AI 服务 | Python 3.12、FastAPI、Pydantic、LangGraph | 当前 `ai-service/` 提供来源处理、索引任务与检索；学习资源生成尚未实现 |
| Python 持久化 | SQLAlchemy、Alembic | `ai-service/` 管理执行数据迁移；不与 Flyway 同时管理相同表 |
| 后台执行 | 独立 Python worker、数据库任务表 | FastAPI 先受理返回任务 ID，worker 执行长任务；查询/取消/恢复按资源协议落实，暂不增加 Celery 或通用消息平台 |
| 关系数据库 | MySQL 8 | 业务状态与任务数据；Java/Python 写入归属明确，教学 SQL 使用独立隔离评测实例 |
| 会话与向量检索 | Redis、ChromaDB | 先沿用现有刷新会话与向量检索能力；Redis 不默认承担通用任务队列，是否扩展缓存按实测决定 |
| 服务通信与进度 | 内部 HTTP/JSON API、前端 SSE | Java 使用 Spring HTTP 客户端，Python 用 FastAPI 提供接口；长任务受理后查询进度，不保持同步请求等待全部生成 |
| 模型访问 | OpenAI-compatible API、Python 模型适配器 | 可按供应商兼容性使用 OpenAI Python SDK；模型配置、重试、用量与错误封装在适配器，不散落于业务代码 |
| 部署入口 | 本地进程、Nginx | Nginx 作为目标同源静态资源/REST/SSE 入口，HTTPS 与生产配置待实施验证 |

**SDK 边界：** Java/Python 协作不要求自制 SDK；初期直接调用内部 HTTP 接口。接口稳定后可从 OpenAPI 生成 Java 客户端以减少协议偏差。Python 直接使用 LangGraph 库，自建服务不要求 LangGraph Platform SDK，也不依赖托管平台才能运行。模型供应商 SDK 与内部服务通信是不同层次。

**后续工作流实现需验证：** Python/模型 SDK/SQLAlchemy/LangGraph 依赖组合，以及检查点适配器与持久化位置。检查点必须可跨进程恢复并使用独立命名空间，不能只用内存保存后声称任务可恢复。

**向量存储决定（2026-11-16）：** 用户确认当前继续使用 ChromaDB，不开展向 Qdrant、Milvus 或 pgvector 的迁移。理由是复用现有索引、检索和部署能力，优先验证学习流程；这不是经过完整性能对比得出的最优结论。Python 负责向量检索，MySQL 保存资料归属、不可变原件快照与业务记录；服务端实施授权和快照过滤，不能以向量库元数据标签代替权限控制。后续结合实际召回质量、过滤正确性、删除同步、容量、时延及恢复结果决定是否需要替换。

认证迁移保持单一会话与权限来源，Spring Security 的引入不自动授权新增一套登录系统。Redis、ChromaDB 的替换须根据实际兼容、容量或检索问题评估，当前不因 Java 迁移一并更换。技术栈合理性以学习流程、协议/并发测试、恢复及部署结果验证，不以组件数量判断。

<a id="architecture-boundaries"></a>

## 目标部署边界

![LearnWeave 目标架构（尚未实施）](diagrams/target-architecture.svg)
[查看 HTML 图源](diagrams/target-architecture.html)。本图概括目标职责与依赖，不代表部署或迁移验收完成；M4 评测入口属于 Java 应用内部。

```text
浏览器 / 前端客户端
    -> 同源 HTTPS 入口（静态资源、REST、SSE）
        -> Java 业务应用 -> 内部 HTTP -> Python AI 服务 / LangGraph 执行进程
        -> 按迁移路由暂留现有 FastAPI 业务接口
```

浏览器通过业务入口访问平台；模型凭据与 Python 内部接口不暴露给浏览器。Java 是身份和权限来源，Python 索引服务只处理受控内部请求。

**当前采用的架构方向：** Java 是模块化单体，M1–M7 是逻辑职责分类，不是七个独立微服务；Python AI API 与 worker 可独立运行，worker 执行长任务，API 负责受理/查询/取消。Java 与 Python 经内部 HTTP 协作，LangGraph 组织 AI 执行流程，业务事务留在 Java。MySQL 的业务与执行表各有唯一写入方，Redis 沿用会话能力，ChromaDB 提供可重建检索索引；SQL 教学评测单独隔离。

**架构完成边界：** 上述是整体架构方向，资源切片已有更具体的数据与调用设计；它不代表所有模块的详细设计或部署验证完成。首个流程实施时继续落实统一身份/来源授权、检查点持久化、预算控制、HTTPS/SSE 代理配置和数据恢复，按对应业务切片验证，不以先设计全平台全部细节作为开工条件。
<a id="identity-access"></a>
**2026-11-29 实施增量：** Java身份及管理接口以[Java API契约](api-java.md)核对；新增账号管理、安全事件、本人改密及管理操作。安全变更递增数据库auth_version；用户会话集合、outbox物理清理和注销仍未实现。注册实际仅创建账号、随后登录。测试结果见[修复验收记录](testing/audit-fixes.md)，不将功能增量等同R1全量验收完成。

## M1 账号与访问详细设计（实现状态按路线图维护）

### M1.1 现状、范围与结构

当前身份实现位于 `business-backend/src/main/java/com/example/learnweave/identity/`，以 Java API、配置、迁移和测试为准。
M1 功能实现已由用户确认完成；全项目路线图将其列为已完成模块。当前章节保留身份、授权、迁移与回退设计依据，不能单凭设计内容替代实际运行/部署验收证据。实现范围及后续集成门槛见[项目开发路线图](development-roadmap.md)。Java HTTP 入口、账号/会话应用服务、授权策略、MyBatis 持久化与 Redis 会话适配器共同形成身份边界；对象权限继续由各业务模块执行，普通账号操作不进入 LangGraph。
本次细化注册、登录/刷新/退出、本人身份与改密、管理员账号管理、跨后端身份和注销交接。账号仅有两个互斥角色：普通用户 `user` 和管理员 `admin`；每个账号只有一个 role，公开注册固定为 user。管理员兼具普通用户的学习能力，并负责内容与平台管理；learnerId 是学习主体关联，不是角色。初始管理员由离线初始化命令建立，无内置密码；后续角色变更走受控管理操作。首版不开放私人正文调试授权 API，需要该能力时另行设计明确同意、范围和审计。
### M1.2 身份、权限与状态

`userId` 是稳定账号公共 ID，`learnerId` 是稳定学习主体 ID，两者不能互换。自助注册在一个事务中创建用户、学习者及关联，不依赖任何教学领域；已有管理账号允许没有 learner 关联，不能因此伪造学习者。客户端传入的角色、账号状态和 learner ID 不能成为授权依据。
| 身份/操作 | 允许范围 | 服务端判断 |
| --- | --- | --- |
| 未登录 | 注册、登录、初始化 CSRF、最小健康检查 | 来源检查、校验与限流；其他入口拒绝 |
| 普通用户 | 自己的账号和学习对象、被授权且可用的示例 | 当前会话 + 本人关联 + 对象归属/内容授权 |
| 管理员 | 自己的学习空间、示例/模板/共享内容维护、账号与平台运行管理 | 管理操作白名单及对象授权；不自动取得他人私人记录 |
| 内部服务 | 指定任务的最小授权输入 | 服务认证、任务范围及当前内容授权；不是管理员身份 |
权限公式为“账号有效且会话有效且有操作权限且有对象访问权”。M1 提供身份和角色，M2/M3/M4 等拥有对象授权规则；不能仅凭某个全局角色或 ChromaDB 元数据放行。接口类别无权限返回 403；私人不可见对象统一 404；无有效身份返回 401。既有接口的 403/404 变化通过迁移适配和前端检查显式处理。
账号状态为 `active ↔ disabled`、`active/disabled → closing → closed`。disabled 可启用，closing/closed 不允许登录或普通启用。会话为 `active → rotated/revoked/expired`，终态不恢复。每个用户持久化单调递增 `auth_version`；改密、重置、停用、角色变更、全部撤销及注销均在数据库事务中递增。每次受保护请求核对当前账号状态、版本与会话归属；不以 JWT 中的旧角色作为当前权限。已经提交完成的请求不被撤销追溯回滚，安全变更后的新请求必须拒绝；敏感写操作在同一数据库事务中锁定账号并重新验证，避免检查后被停用仍提交。
### M1.3 会话与浏览器防护

目标沿用 access JWT + 不透明 refresh token，Redis 是在线会话状态存储。JWT 只包含 `sub/sid/ver/iss/aud/iat/exp/jti`，不含姓名、学习正文或密码；固定允许算法并验证签发者、受众和时间。Java 接管后使用独立新密钥与 token 版本，不向 AI worker 分发签名密钥。refresh 为 `sid.secret`，secret 使用至少 32 字节密码学随机值，Redis 仅存 SHA-256 摘要。CSRF token 同样使用随机值并绑定当前会话，比较采用恒定时间方法。同一会话刷新 access 时保留 CSRF token，登录建立新会话时轮换，避免在途写请求因刷新被无故拒绝。
建议默认 access 15 分钟，session 绝对有效期 7 天；刷新不延长这一起始期限，与旧刷新重新计期的行为区别在迁移时说明。Cookie 使用 `HttpOnly`（CSRF Cookie 除外）、生产 `Secure`、`SameSite=Lax`、不设置 Domain；access/CSRF path 为 `/`，refresh path 为 `/api/v1/auth`。本地 HTTP 仅开发配置可关闭 Secure；不将 token 写入 localStorage、URL 或日志。
所有非安全方法检查允许的 Origin（缺失时核对 Referer），不能来自允许同源则拒绝；部署代理只信任配置的转发来源。登录/注册也执行来源和 JSON Content-Type 检查，防止登录 CSRF。`GET /api/v1/auth/csrf` 为匿名浏览器设置预登录 CSRF Cookie 并返回相同值；登录/注册要求请求头与之匹配，建立会话时重新生成并绑定 token。已登录写请求及 refresh/logout 同时要求 `X-CSRF-Token`、Cookie 和会话绑定匹配。预登录 token 不能替代有效会话；CORS 不允许任意源携带凭据。GET 无副作用，身份/CSRF 响应 `Cache-Control: no-store`。
登录失败按规范化用户名和可信客户端 IP 分别计数。建议首版沿用 15 分钟内 5 次失败暂停 15 分钟，成功仅清除该用户名失败计数，不清除 IP 限制；计数和首次过期设置原子完成。用户名/IP 键使用服务端 HMAC 摘要，普通日志不存原值。注册和匿名 CSRF 初始化另设 IP 请求限流，实施时固定边界并记录配置。429 带 `Retry-After`；错误密码、不存在和停用账号统一 401 文案，采用 dummy hash 校验减少明显时序差异。所有这些值是建议配置，未做负载或攻击测量。
### M1.4 核心流程、并发与故障

1. 注册：规范化并验证 → 唯一约束竞争 → 事务创建账号（role=user）及 learner → 提交 → 建立 Redis 会话。会话失败返回 503 `SESSION_UNAVAILABLE`，明确账号已创建、可稍后登录；不回滚已提交账号，不自动重放注册。重复用户名 409，不能遗留孤立 learner。
2. 登录：来源/限流/密码校验 → 读取 active 状态和 auth_version → 写入 Redis → 再核对版本 → 成功后设置 Cookie。并发安全变更发生时，新会话旧版本不可用；Redis 不可用返回 503，不回退到进程内会话。
3. 刷新：校验来源、CSRF、session 归属、用户状态/版本与绝对期限 → Lua 原子比较旧摘要并替换新摘要、增加 refresh_generation → 签发 access 和新 refresh Cookie。沿用同一个 sid 和绝对期限；只有当前 generation 可用。相同旧 refresh 并发请求最多一个成功，其他返回 401 `REFRESH_INVALID`，不清除赢家新 Cookie。旧 access 在自身到期前仍可使用，但必须通过在线会话及版本校验。身份恢复和普通业务 401 共用一个刷新入口与 Promise，多标签页通过同一浏览器锁协调；401 不循环刷新。轮换成功但响应丢失时需重新登录，不复用旧令牌或静默创建第二会话。
4. 退出：原子删除当前 sid 并清理本用户 session 集合；随后清除同路径 Cookie。无会话的重复退出返回成功；存在会话但 Redis 故障时返回 503，不能宣称服务端已撤销。退出不影响其他设备。
5. 改密/管理安全变更：锁定目标用户，验证旧密码或管理权限，更新密码/状态/角色与 auth_version，并同事务写安全事件和待清理事件 → 提交 → 撤销用户 Redis 会话。Redis 清理失败不会恢复权限，因为每次请求仍读数据库版本；M7 重试清理。本人改密后退出全部设备并重新登录。数据库不可用时所有受保护操作返回 503，不能接受缓存旧版本。
6. 注销：本人再次提交密码及明确确认，事务将用户置为 closing、递增版本并建立唯一清理请求，然后撤销会话；M7 编排各模块幂等清理，完成后置 closed。失败保持 closing、显示清理进度；时限、备份窗口和删除清单重放以需求第 10.8 节为准。不会因为 AI 任务迟到而重新创建用户数据。
最后一个 active 管理员保护使用数据库单行管理锁，管理员状态/角色变更均按“管理锁 → 目标用户锁”顺序，在事务内重新统计；禁止自停用与将自己的 admin 角色降为 user。并发操作只能在仍有另一 active 管理员时成功。密码重置与角色变更需要管理员重新输入本人密码，不接收客户端自报的已验证标记；审计记录操作者、目标 ID、动作、结果及 requestId，排除密码和 token。
### M1.5 拟议外部接口与字段

Java 公共接口使用 `/api/v1` 与 camelCase JSON，身份授权以服务端会话为准。完整字段以 [Java API](api-java.md) 与实际代码为准。
| 方法与路径 | 请求（JSON，列出者均必填） | 成功 data / 规则 |
| --- | --- | --- |
| GET `/auth/csrf` | 无 | `{csrfToken:string}`；设置预登录 Cookie |
| POST `/auth/register` | `username,password,displayName` | 201 Identity + Cookie；公开注册固定 user |
| POST `/auth/login` | `username,password` | 200 Identity + Cookie |
| POST `/auth/refresh` | 无 body，使用 refresh Cookie | 200 `{refreshed:true}` + 轮换 Cookie |
| POST `/auth/logout` | 无 body | 200 `{loggedOut:true}`；幂等 |
| GET `/auth/me` | 无 | 200 Identity；服务端当前身份 |
| PUT `/auth/password` | `currentPassword,newPassword` | 200 `{changed:true,reloginRequired:true}`，清 Cookie |
| GET `/admin/users` | 可选 query：`status,after,limit` | `{items:(Identity + version:integer)[],nextCursor:string|null}`；limit 默认 20、1～100，按 ID 稳定游标 |
| PATCH `/admin/users/{userId}/status` | `status,expectedVersion,adminPassword` | `{user:Identity,version:integer}`；status 仅 active/disabled |
| PUT `/admin/users/{userId}/role` | `role,expectedVersion,adminPassword` | 同上；role 只能是 user 或 admin |
| POST `/admin/users/{userId}/reset-password` | `password,adminPassword` | `{reset:true}`；全会话失效 |
| POST `/admin/users/{userId}/revoke-sessions` | `adminPassword` | `{revoked:true}`；递增 auth_version 并撤销全部会话 |
| POST `/auth/account-closure` | `password,confirm:true` | 202 `{requestId:string,status:"closing"}`；按账号唯一，重复不创建新清理请求 |
新增管理账号表示需额外返回整数 `version`（列表项和管理详情），用于 expectedVersion；不向普通 me 响应暴露密码时间或内部主键。username 去除首尾空白后转 ASCII 小写，再校验 `[a-z0-9_]{3,32}`；displayName 去空白后 1～128 字符，拒绝控制字符。密码不 trim，至少 8 字符且 UTF-8 最多 72 字节；与旧 bcrypt 存量兼容，不能仅做字符上限检查。所有新 body 拒绝额外字段，密码错误信息不包含具体输入。expectedVersion 是非负整数，管理字段并发更新不匹配返回 409。role 仅允许 user/admin；注册提交 role、roles 或 learnerId 直接 422。
公共错误：400 `INVALID_REQUEST`（无效游标等）；401 `AUTH_REQUIRED/INVALID_CREDENTIALS/REFRESH_INVALID`；403 `FORBIDDEN/CSRF_INVALID`；404 `NOT_FOUND`；409 `USERNAME_TAKEN/VERSION_CONFLICT/LAST_ADMIN/ACCOUNT_STATE_CONFLICT`；422 `VALIDATION_ERROR`；429 `RATE_LIMITED`；503 `IDENTITY_UNAVAILABLE/SESSION_UNAVAILABLE`。前端 401 回登录并保留非敏感返回路径，403 说明操作受限，409 重新获取状态，503 提示稍后重试；不自动重试密码、注册或刷新写请求。
### M1.6 数据结构与唯一写入方

以下是目标表约束草案，建表 SQL/Flyway 与集成测试尚未生成。使用独立 Java identity schema；旧 `users/learners` 不由 Flyway 接管。Java 接管后 M1 独占 identity 写入，learner 业务数据仍由其归属模块维护。
| 表 | 必要字段与约束 |
| --- | --- |
| `identity_user` | `id BIGINT PK`；`public_id VARCHAR(64) NOT NULL UNIQUE` 保留旧 ID；`username VARCHAR(32) NOT NULL UNIQUE`，规范化并用 ASCII binary 比较；`password_hash VARCHAR(255) NOT NULL`；`display_name VARCHAR(128) NOT NULL`；`status VARCHAR(16) NOT NULL DEFAULT 'active'`；`role VARCHAR(16) NOT NULL DEFAULT 'user' CHECK (role IN ('user','admin'))`；索引 `(role,status,id)`；`auth_version BIGINT NOT NULL DEFAULT 0`；`version BIGINT NOT NULL DEFAULT 0`；`password_changed_at DATETIME(6) NOT NULL`；`created_at/updated_at DATETIME(6) NOT NULL` |
| `identity_learner_link` | `user_id BIGINT PK/FK`、`learner_public_id VARCHAR(64) NOT NULL UNIQUE`；不跨 schema 声明旧 learner 数值主键 FK；迁移校验真实对象存在，不以外部输入建立关联 |
| `identity_admin_guard` | 固定 `id=1` 主键行；管理员变更统一 `SELECT FOR UPDATE`，不得绕过 |
| `identity_security_event` | `id BIGINT PK`、`event_id VARCHAR(64) UNIQUE NOT NULL`、`actor_id/target_id VARCHAR(64)` 可空、`action/result VARCHAR(32) NOT NULL`、`request_id VARCHAR(64) NOT NULL`、`created_at DATETIME(6) NOT NULL`；索引 `(target_id,created_at)`；无正文/凭据 |
| `identity_outbox` | `event_id VARCHAR(64) PK`、`user_id VARCHAR(64) NOT NULL`、`auth_version BIGINT NOT NULL`、`kind/status VARCHAR(32) NOT NULL`、`attempts INT NOT NULL DEFAULT 0`、`next_attempt_at DATETIME(6)` 可空、`created_at DATETIME(6) NOT NULL`；索引 `(status,next_attempt_at)`；仅发撤销/清理 ID，消费者幂等 |
| `identity_closure` | `request_id VARCHAR(64) PK`、`user_id VARCHAR(64) NOT NULL UNIQUE`、`status VARCHAR(32) NOT NULL`、`created_at/updated_at DATETIME(6) NOT NULL`；模块清理完成情况由 M7 任务管理，错误只存分类 |
未显式允许空值的字段均必填，未声明默认值的字段由应用显式赋值；时间统一 UTC。`version` 在每次账号字段/角色更新递增，`auth_version` 仅在安全变更递增；status 与角色值实施为 CHECK 约束。注册涉及 learner 创建时必须同 MySQL 本地事务，禁止先发 HTTP 创建 learner 再假装原子提交；投产启用前注册仍由旧写入方完成。关闭账号在清理完成后擦除显示名/密码和用户名，保留不可登录的最小 ID 墓碑；关联、审计和备份清理由 R18 策略处理，不能级联删除原始学习证据而跳过删除流程。
Redis key 使用独立 `identity:v1:` 命名空间：`session:{sid}` 保存 user_id、auth_version、refresh_hash、CSRF 摘要、generation、created_at、expires_at；这些是 Redis 内部存储键名，不是 HTTP JSON 属性；TTL 为绝对期限剩余秒数。`user_sessions:{user_id}` 为会话集合，删除/过期残留由清理任务整理；不能仅靠集合证明权限。refresh 原子脚本只操作当前 session hash，不依赖多 key 跨槽事务；本地先使用单 Redis，集群部署需重新验证脚本/集合边界。限流键不与会话键混用。Redis 丢失意味着重新登录，不能通过旧 JWT 自动重建会话。
### M1.8 验证映射与待交付项

| 验收 | 实施时验证方法（目前均未执行） |
| --- | --- |
| AC-R1-01/02 | 真实 MySQL 并发注册、无领域夹具、规范化/UTF-8 密码边界、不同账号状态及 Redis 限流 TTL |
| AC-R1-03/04 | 真实 Redis 原子刷新竞争、旧 token 重放、响应丢失、双设备退出及改密，检查 Cookie 路径和绝对期限 |
| AC-R1-05 | 普通用户 A/B 与管理员组合访问各类私人对象；伪造 ID/角色头及无诊断阅读 |
| AC-R1-06 | 浏览器跨站登录/refresh、CSRF 缺失/替换、Redis/数据库及 introspect 断连；扫描普通日志无凭据/正文 |
| AC-R1-07 | 停用/角色变更/重置与刷新并发，Redis 清理失败及 outbox 重放；两管理员相互停用的事务竞争 |
| AC-R1-08 | Java 生产启用/回退测试、唯一身份写入方、会话撤销及第二台设备端到端验证 |
实现时还需交付 Spring Security/Redis 依赖锁定与构建验证、Flyway SQL、内部/外部 OpenAPI、前端类型与刷新协调、脱敏审计、迁移/回退工具和原始测试证据。R18 的跨模块清理、导出和恢复演练仍由相应切片交付；本节仅规定身份阻断与交接，不能据此宣称注销整体完成。
<a id="m2-detail-design"></a>
## M2 领域与学习内容模块详细设计

### M2.1 设计目标、范围与现状

M2提供有权限、可定位、来源可追溯的学习内容。输入包括个人文件、公开网页、平台示例、题目导入和M6生成候选；输出包括不可变资料快照、可用解析块、内容目录、正式题目及学习资源版本。M3使用这些对象组织路线与个人学习状态，M4使用正式题目组织作答，M6通过授权内容入口取得依据。对应R2、R9、R12、R13、R16、R17、R18、R19，范围等级沿用需求。
本节完成模块级对象、数据字典、接口、状态、事务、协作与验证设计。资料上传的执行细节继续由[接入子设计](#text-source-import)维护，生成资源由[资源生命周期](#resource-lifecycle)维护，二者共同组成M2设计。所有新增接口、表和任务均为待实施方案。当前Java已有集合创建/查询入口和V2迁移，已按源码静态核对；现场验收以实际证据为准。当前文本教程仍在编写，代码片段需要按本设计校正后集成。
| 功能域 | 本设计确定的内容 | 需求范围与实施边界 |
| --- | --- | --- |
| 集合与来源 | 私有集合、不可变来源快照、关联、归属及删除 | R2核心；修改文件通过按R18彻底删除旧来源并重新导入，不提供同一来源的原件版本管理 |
| 文件与解析 | 私有OSS、额度、去重、异步任务、页级校对、解析发布 | R9核心，当前编码从TXT/Markdown开始，PDF/图片通过同协议扩展 |
| 外部网页 | 地址校验、单页/选页接入、快照、手动同步及差异确认 | R12核心，定时同步属增强 |
| 目录与知识关系 | 领域、学习单元、知识点、内容绑定、发布与失效 | R2核心，个人学习顺序由M3管理 |
| 检索发布 | 解析版本对应索引、授权过滤、切换与清理 | M2负责业务发布，M6负责物理索引 |
| 正式题库 | 导入预览、确认、题目版本、发布、停用及答案隔离 | R13增强，独立验证资格由M4裁决 |
| 共享与平台示例 | 版本化发布、显式授权、撤销及衍生依赖 | R16增强，核心闭环提供授权示例 |
| 个性化资源 | 候选应用、正式版本、引用依赖、可用性 | R19核心，复用既有资源协议 |
| 删除与导出 | 影响确认、同步拒绝访问、异步清理、恢复撤销重放 | R18核心，账户注销由M1/M7协调 |
| 教材编辑扩展 | 编辑草案、基线版本、并发冲突及发布入口 | R17候选，接口以现有版本化内容能力承载，富交互块另行版本化扩展 |
### M2.2 边界、调用关系与类职责

Java内容模块沿用`com.example.learnweave.content`下的controller、dto、entity、mapper、service/impl、storage、processing、task、filter、config。业务Service提供模块能力，Mapper表达SQL，storage封装OSS，processing表达格式算法，task负责领取、执行与恢复。各功能在现有包内增加对应类。
| 组件或能力接口 | 公开方法及责任 | 事务与依赖 |
| --- | --- | --- |
| CollectionService | create/listMine/get/update/remove、linkSource/unlinkSource | 集合和关联短事务，读取Principal归属；来源快照无可选版本 |
| SourceImportService | prepareUpload、completeUpload、getUploadStatus | JSON登记与签名→浏览器直传→事务外核验→TransactionTemplate发布 |
| SourceQueryService | getSource/getOriginal/getText/listBlocks/getJob | 每次检查归属或发布授权，按本次导入的不可变快照读取 |
| SourceProcessingService | request/retry/cancel、reviewPage/publishParsing | 固定原件快照与配置，校对基于预期解析修订 |
| SourceProcessingResultService | acceptPage/complete/fail | 校验任务、租约、摘要及Schema，写正式解析事务 |
| SourceProcessingDispatcher | claim/heartbeat/execute/recover | 短事务领取，事务外处理，结果交给Service |
| SourceFileStorage | signPut/inspect/openVerified/deleteCandidate | 私有对象操作，授权和正式引用判断由业务层完成 |
| WebSourceService | previewImport/requestSync/confirmSync | 服务端地址校验，持久任务调用M6抓取适配器 |
| ContentCatalogService | saveDomain/saveUnit/saveKnowledge/saveRelation/publish | Java保存正式目录版本，发布校验依赖及环 |
| ContentPublicationService | submitReview/publish/grant/revoke/withdraw | 发布和授权锁定同一根对象，校验全部依赖权限 |
| QuestionImportService | preview/confirm/getResult | 预览无正式题目，确认按行幂等保存草案版本 |
| SourceLifecycleService | previewDeletion/requestDeletion/getCleanup/exportManifest | 同步撤销权限，写墓碑和清理事件，协调跨模块依赖 |
| ContentEvidenceService | resolveManifest/resolveBlocks/assertUsable | M3/M4应用内调用，M6经服务认证HTTP调用 |
Service接口放`service`，实现放`service.impl`。SourceAcceptancePolicy是接收校验辅助类。接入Service用TransactionTemplate表达OSS与数据库边界，后台结果提交由独立结果Service负责。资源的Service、请求与应用事务沿用资源生命周期章节，M3仍独占路线、节点关联与阅读进度，M4独占作答及独立验证资格，M7独占计费和平台运行策略。
### M2.3 对象关系、快照和权限

一个用户拥有多个集合，集合关联其有权使用的来源。每个来源对应一个不可变原件快照；现有字段和API中的`sourceVersionId`保留为该快照的内部标识，用于把原始字节、处理任务、解析结果和引用精确绑定，不表示用户可管理多个原件版本。一个来源不支持原位替换、原件版本列表、候选原件激活或回滚。文件内容改变时，用户按R18彻底删除旧来源，再上传新文件并得到独立来源；仅解除集合关联不代表原件及其派生数据已删除。原件字节相同的重复上传仍按R9-08去重并可复用同一来源。集合关联保留兼容字段`selectedVersionId`时，它始终指向该来源唯一快照，不提供选择行为。

同一不可变原件快照可以有多份解析修订：重新处理或人工校对创建新的`parsingRevisionId`，不修改原文件。索引固定解析修订；学习资源引用固定`sourceId/sourceVersionId/parsingRevisionId/blockId`，来源被删除后不静默改绑到新来源。`currentVersionId`（若数据库保留）只指向唯一快照且不再切换；`activeParsingRevisionId`仍可在同一原件快照内按校对/重处理规则更新。领域包含单元和知识点，单元通过绑定表引用来源片段或资源修订。正式题目通过知识点关联表达适用范围。发布对象只包含明确选定且仍有权访问的不可变内容。
私人对象查询包含owner条件，陌生ID和无权限统一404。共享访问必须同时满足发布仍有效、当前主体有grant、依赖许可仍有效。管理员可管理平台内容及脱敏任务，个人私有正文访问仍按对象授权判断。共享对象的笔记、作答、画像、会话和生成输入快照分别属于个人状态。
根对象包含`accessEpoch`。删除或撤销在锁定根对象后递增epoch，写入不可用状态和撤销事件。新读取、检索、生成输入解析与结果应用重新校验当前epoch及依赖，历史manifest只作为快照。派生资源的权限检查沿依赖返回原根对象，授权查询故障时拒绝访问。事务提交前已发出的响应或外部调用按既有传输记录审计，后续访问即时使用新授权状态。
### M2.4 数据字典与关系约束

以下定义目标逻辑及物理字段，Flyway脚本由编码阶段据此生成。Java业务表使用同一配置数据源，当前开发库为`learnweave_dev`，M1/M2/M3需要共同事务的表置于该库；Python执行表使用独立AI数据源。生产库名通过部署配置确定。
约定所有新`content_*`表有内部`id BIGINT UNSIGNED AUTO_INCREMENT PK`及`created_at/updated_at DATETIME(6) NOT NULL`，由服务写UTC。`P`表示公开UUID，物理类型`CHAR(36) CHARACTER SET ascii COLLATE ascii_bin`，每表主公开ID唯一；`U`表示`VARCHAR(64) ASCII binary`账号公开ID；`H`表示`BINARY(32)`的SHA-256；`V`表示`BIGINT UNSIGNED`业务版本，初始1；`J`表示经版本Schema校验的JSON。表格中`?`表示可空，其余字段必填，未列默认值由应用显式赋值。公开外键采用P，内部JOIN可使用id，外部DTO隐藏内部id、存储key、owner、租约和摘要。唯一引用目标同时建立对应复合唯一键，外键默认RESTRICT。
#### M2.4.1 集合、原文与接入

| 表 | 完整业务字段 | 唯一约束、索引与检查 |
| --- | --- | --- |
| `learning_collection`（现有表扩展） | 保留现有字段，增加`row_version V DEFAULT 1`、`state VARCHAR(16) DEFAULT 'active'`、`deleted_at DATETIME(6)?` | UNIQUE(owner_user_public_id,collection_public_id)，state=active/deleted，现有visibility仅private；原创建/列表响应兼容 |
| `content_sources` | source_id P、owner U、title VARCHAR(200)、kind VARCHAR(16)、current_version_id P?、row_version V、access_epoch V、state VARCHAR(16) DEFAULT active、deleted_at DATETIME(6)? | UNIQUE(owner,source_id)，INDEX(owner,state,created_at,id)，kind=file/web/platform，state=active/deleting/deleted |
| `content_source_objects` | object_id P、owner U、upload_id P、storage_key VARCHAR(255) ASCII binary、raw_sha256 H、byte_size BIGINT UNSIGNED、health VARCHAR(16)、storage_checked_at DATETIME(6)、state VARCHAR(16) DEFAULT available | UNIQUE(owner,object_id)、UNIQUE(owner,raw_sha256)、UNIQUE(storage_key)、UNIQUE(upload_id)，health=available/missing/corrupt，state=available/deleting/deleted，byte_size>0 |
| `content_source_versions` | version_id P、owner U、source_id P、object_id P、version_number INT UNSIGNED DEFAULT 1、media_type VARCHAR(80)、format VARCHAR(24)、origin_metadata J、active_parsing_revision_id P?、row_version V、state VARCHAR(16) DEFAULT received | UNIQUE(source_id)、UNIQUE(source_id,version_id)、UNIQUE(owner,version_id)，复合FK同owner的source/object；每个source仅一行，version_number固定1；state=received/usable/withdrawn |
| `content_source_admissions` | admission_id P、owner U、object_id P、media_type VARCHAR(80)、source_id P、version_id P | UNIQUE(owner,object_id,media_type)，复合FK同owner来源/版本/对象；只记录初次接入的canonical映射 |
| `content_collection_sources` | link_id P、owner U、collection_id P、source_id P、selected_version_id P、row_version V | UNIQUE(collection_id,source_id)，INDEX(collection_id,created_at DESC,link_id DESC)，复合FK关联本人collection和唯一来源快照；selected_version_id为兼容/完整性字段，固定指向该快照 |
| `content_collection_publications` | link_id P、owner U、collection_id P、publication_id P、grant_id P、row_version V | UNIQUE(collection_id,publication_id)，INDEX(collection_id,created_at DESC,link_id DESC)，FK关联本人集合、发布及grant；读取时重新验证授权 |
| `content_storage_usage` | owner U、used_bytes BIGINT UNSIGNED DEFAULT 0、reserved_bytes BIGINT UNSIGNED DEFAULT 0、row_version V | UNIQUE(owner)，空间新分配与释放锁同一行；used+reserved受需求额度检查 |
| `content_file_uploads` | upload_id P、owner U、collection_id P、original_name VARCHAR(200)、declared_size BIGINT UNSIGNED、expires_at DATETIME(6)、confirm_by DATETIME(6)、published_http_status SMALLINT UNSIGNED?、published_response J?、storage_key VARCHAR(255) ASCII binary、state VARCHAR(16)、lease_token P?、lease_until DATETIME(6)?、io_deadline DATETIME(6)?、reserved_bytes BIGINT UNSIGNED DEFAULT 0、byte_size BIGINT UNSIGNED?、raw_sha256 H?、next_cleanup_at DATETIME(6)?、cleanup_attempt INT UNSIGNED DEFAULT 0、failure_code VARCHAR(64)?、last_checked_at DATETIME(6)? | UNIQUE(storage_key)、UNIQUE(owner,upload_id)，INDEX(state,next_cleanup_at,id)，state=receiving/sealed/committed/cleaning/cleaned；每次登记属于新导入，不指向现有source |
`sources(owner,source_id,current_version_id)`复合引用该source唯一快照，`versions(version_id,active_parsing_revision_id)`复合引用本快照解析。建表时先允许空指针，再ALTER补循环外键。`version_number`固定为1，不对外提供版本历史或切换。原字节对象在同owner内按hash去重，复用还须长度一致；发现摘要/长度冲突停止发布并分类告警。内容不同的上传创建新source，不覆盖旧对象。删除确认时立即递增来源epoch并撤销活动索引头；旧worker每批请求输入时重新通过Java校验当前epoch，且每个build/attempt使用独立Chroma集合，迟到写入不能进入新来源的活动头。若同字节的规范source仍处于deleting，重传使用本次上传的独立objectId和新sourceId，不复活旧ID；V11将(owner,digest)唯一约束改为非唯一索引，活动对象查询优先选最新非deleting对象。旧objectId及索引继续由异步删除任务回收，因此物理清理不再阻塞同内容重传。对象回收仍须按旧objectId/uploadId定位，不能按digest批量删除。
`origin_metadata`按kind校验。file包含清洗后的originalName；web包含canonicalUrl、fetchedAt、httpStatus、contentType、etag可空、lastModified可空、finalUrl；platform包含授权声明ID及导入批次。网页快照使用原对象存储，原始HTML和提取正文分开，字节计费以已保存快照为准。
#### M2.4.2 处理、校对和索引

| 表 | 完整业务字段 | 唯一约束、索引与检查 |
| --- | --- | --- |
| `content_processing_jobs` | job_id P、owner U、version_id P、processor_id VARCHAR(64)、processor_version VARCHAR(64)、config_hash H、config_json J、result_schema_version VARCHAR(32)、input_hash H、state VARCHAR(16)、stage VARCHAR(24)、attempt INT UNSIGNED DEFAULT 0、lease_token P?、lease_until DATETIME(6)?、heartbeat_at DATETIME(6)?、queue_deadline DATETIME(6)、execution_deadline DATETIME(6)?、review_deadline DATETIME(6)?、retry_of_job_id P?、result_id P?、result_hash H?、failure_code VARCHAR(64)?、retryable BOOLEAN DEFAULT false、finished_at DATETIME(6)? | UNIQUE(owner,job_id)，INDEX(state,queue_deadline,id)，INDEX(state,lease_until,id)，同version/config仅一个queued/running：生成列active_slot在活跃时为1其余NULL，UNIQUE(version_id,processor_id,processor_version,config_hash,active_slot) |
| `content_processing_pages` | page_id P、owner U、job_id P、page_number INT UNSIGNED、input_hash H、engine_version VARCHAR(64)、config_hash H、state VARCHAR(24)、method VARCHAR(24)?、candidate_json J?、candidate_hash H?、quality_json J?、failure_code VARCHAR(64)?、attempt INT UNSIGNED DEFAULT 0 | UNIQUE(job_id,page_number)，INDEX(job_id,state,page_number)，page_number>=1；候选页可检查/恢复，正式版本从解析表读取 |
| `content_parsing_revisions` | revision_id P、owner U、version_id P、revision_number INT UNSIGNED、job_id P?、base_revision_id P?、schema_version VARCHAR(32)、processor_id VARCHAR(64)、processor_version VARCHAR(64)、config_hash H、result_hash H、quality_summary J、coverage_json J、created_by U、origin VARCHAR(16) | UNIQUE(version_id,revision_number)、UNIQUE(version_id,revision_id)、UNIQUE(job_id)，origin=processor/manual；处理job仅产一个正式版本 |
| `content_parsing_blocks` | owner U、revision_id P、block_id VARCHAR(64) ASCII binary、ordinal INT UNSIGNED、text MEDIUMTEXT、locator J、quality J、text_hash H | UNIQUE(revision_id,block_id)、UNIQUE(revision_id,ordinal)，INDEX(revision_id,ordinal)，复合FK同owner解析版本 |
| `content_page_reviews` | review_id P、owner U、version_id P、job_id P、page_number INT UNSIGNED、base_candidate_hash H、decision VARCHAR(16)、corrected_blocks J?、row_version V、reviewer U | UNIQUE(job_id,page_number)，decision=accept/correct/skip，纠正文本须合法且有原页映射 |
| `content_index_builds` | build_id P、owner U、version_id P、revision_id P、embedding_config_hash H、chunk_config_hash H、manifest_hash H、state VARCHAR(16)、physical_index_ref VARCHAR(255)?、chunk_count INT UNSIGNED DEFAULT 0、attempt INT UNSIGNED DEFAULT 0、lease_token P?、lease_until DATETIME(6)?、failure_code VARCHAR(64)?、ready_at DATETIME(6)? | S3以UNIQUE(version_id,generation)替代同配置唯一约束，执行尝试移入独立表；INDEX(state,updated_at,id)，state=queued/building/ready/failed/revoked；详见M2.10 |
| `content_index_heads` | owner U、version_id P、revision_id P、build_id P、row_version V | UNIQUE(version_id)，复合FK保证build属于同version/revision；只有ready构建可被Service设为head |
| `content_artifacts` | artifact_id P、owner U、source_id P、version_id P、job_id P、page_number INT UNSIGNED?、kind VARCHAR(24)、storage_key VARCHAR(255) ASCII binary、byte_size BIGINT UNSIGNED、sha256 H、state VARCHAR(16)、expires_at DATETIME(6)? | UNIQUE(storage_key)，INDEX(source_id,state,id)，kind=rendered_page/preprocessed_page/ocr_payload/export_fragment；PDF扩展embedded_image/region_crop/table_preview及字段、引用表见[图表设计](#pdf-images-tables)，state=receiving/available/deleting/deleted；同owner复合FK绑定来源/版本/任务 |
页候选、校对记录、正式解析分别保存。人工校正产生完整新解析版本，未修改块仍按新revision引用，保留base_revision_id及差异；已发布版本不原地改块。页面状态可为queued/running/ready/needs_review/failed/skipped，method为extract/ocr/manual。索引head在新构建完成后CAS切换，旧构建用于历史可追溯，查询同时验证当前解析及授权。
#### M2.4.3 目录、题库、发布与公共业务设施

| 表 | 完整业务字段 | 唯一约束、索引与检查 |
| --- | --- | --- |
| `content_domains` | domain_id P、owner U、code VARCHAR(64) ASCII binary、name VARCHAR(100)、description VARCHAR(1000)、state VARCHAR(16)、row_version V | UNIQUE(owner,code)，state=draft/published/withdrawn，INDEX(state,code) |
| `content_units` | unit_id P、owner U、domain_id P、current_revision_id P?、row_version V、state VARCHAR(16) | UNIQUE(owner,unit_id)，INDEX(domain_id,state,id)，FK同owner领域 |
| `content_unit_revisions` | revision_id P、owner U、unit_id P、revision_number INT UNSIGNED、title VARCHAR(200)、objectives J、body_schema VARCHAR(32)、body_json J、content_hash H、state VARCHAR(16)、base_revision_id P? | UNIQUE(unit_id,revision_number)、UNIQUE(unit_id,revision_id)，state=draft/published/superseded/withdrawn |
| `content_knowledge_points` | knowledge_id P、owner U、domain_id P、code VARCHAR(64)、name VARCHAR(200)、description VARCHAR(2000)、row_version V、state VARCHAR(16) | UNIQUE(domain_id,code)，INDEX(domain_id,state,id)，state=draft/published/withdrawn |
| `content_knowledge_relations` | owner U、domain_id P、from_id P、to_id P、kind VARCHAR(16) | UNIQUE(from_id,to_id,kind)，kind=prerequisite/related，禁止自环，前置关系发布时验证无环，related按ID排序保存 |
| `content_catalog_revisions` | snapshot_id P、owner U、target_kind VARCHAR(16)、target_id P、row_version V、snapshot_json J、snapshot_hash H | UNIQUE(target_kind,target_id,row_version)，target_kind=domain/knowledge；每次发布或修改同事务保存完整元数据/关系快照 |
| `content_unit_bindings` | owner U、unit_revision_id P、ordinal INT UNSIGNED、target_kind VARCHAR(16)、target_id P、target_revision_id P、block_ids J | UNIQUE(unit_revision_id,ordinal)，target_kind=source/resource/knowledge；Service校验目标类型、版本及权限，类型化引用按目标实现外键映射 |
| `content_questions` | question_id P、owner U、domain_id P、current_revision_id P?、row_version V、state VARCHAR(16) | UNIQUE(owner,question_id)，INDEX(domain_id,state,id)，state=draft/published/retired |
| `content_question_revisions` | revision_id P、owner U、question_id P、revision_number INT UNSIGNED、kind VARCHAR(24)、stem_json J、options_json J?、grading_kind VARCHAR(24)、source_refs J、content_hash H、review_state VARCHAR(16)、reviewer U?、reviewed_at DATETIME(6)? | UNIQUE(question_id,revision_number)、UNIQUE(question_id,revision_id)，kind=single_choice/multiple_choice/free_text/sql，grading_kind=deterministic/rubric/sql_evaluator |
| `content_question_answers` | owner U、question_revision_id P、answer_schema VARCHAR(32)、private_answer_json J、rubric_json J、dataset_manifest J? | UNIQUE(question_revision_id)，仅M4受控评测入口读取，学习者题干DTO无答案字段 |
| `content_question_knowledge` | owner U、question_revision_id P、knowledge_id P | UNIQUE(question_revision_id,knowledge_id)，INDEX(knowledge_id,question_revision_id) |
| `content_import_batches` | batch_id P、owner U、kind VARCHAR(24)、input_object_id P?、input_hash H、schema_version VARCHAR(32)、state VARCHAR(16)、row_version V、expires_at DATETIME(6)、summary_json J | UNIQUE(owner,batch_id)，state=validating/preview/confirmed/partial/failed/expired，kind=source_files/questions/web_pages |
| `content_import_items` | item_id P、owner U、batch_id P、client_item_id VARCHAR(64)、ordinal INT UNSIGNED、command_hash H、state VARCHAR(16)、preview_json J?、error_json J?、result_kind VARCHAR(24)?、result_id P? | UNIQUE(batch_id,client_item_id)、UNIQUE(batch_id,ordinal)，INDEX(batch_id,state,id)，每项独立提交 |
| `content_web_syncs` | sync_id P、owner U、source_id P、base_snapshot_id P、expected_source_row_version V、candidate_source_id P?、candidate_snapshot_id P?、state VARCHAR(24)、input_hash H、diff_json J?、failure_code VARCHAR(64)?、expires_at DATETIME(6) | INDEX(source_id,created_at,id)，state=queued/fetching/processing/awaiting_confirmation/unchanged/applied/failed/expired，生成active_slot限制同source一个活跃同步；确认变化后建立独立source |
| `content_publications` | publication_id P、owner U、target_kind VARCHAR(24)、target_id P、target_revision_id P、license_json J、state VARCHAR(24)、row_version V、reviewer U?、reviewed_at DATETIME(6)?、reviewed_hash H?、review_reason VARCHAR(1000)?、withdrawn_at DATETIME(6)? | INDEX(target_kind,target_id,state)，每个目标版本最多一个有效publication，state=draft/in_review/approved/published/rejected/outdated/withdrawn |
| `content_grants` | grant_id P、publication_id P、subject_kind VARCHAR(16)、subject_id VARCHAR(64)、permission VARCHAR(16)、state VARCHAR(16)、access_epoch V | UNIQUE(publication_id,subject_kind,subject_id,permission)，subject_kind=user/platform，permission=read/use_in_generation，state=active/revoked |
| `content_dependencies` | owner U、dependent_kind VARCHAR(24)、dependent_id P、dependent_revision_id P、source_id P、source_version_id P、parsing_revision_id P?、block_id VARCHAR(64)?、publication_id P? | UNIQUE(dependent_kind,dependent_revision_id,source_version_id,parsing_revision_id,block_id)按非空规范键实现；INDEX(source_id,dependent_kind,dependent_id)，保存可授权遍历的依赖 |
| `content_commands` | command_id P、owner U、operation VARCHAR(64)、idempotency_hash H、command_hash H、result_json J、expires_at DATETIME(6) | UNIQUE(owner,operation,idempotency_hash)，只存最小响应与标识 |
| `content_outbox` | event_id P、aggregate_kind VARCHAR(24)、aggregate_id P、aggregate_version V、event_type VARCHAR(64)、payload_json J、state VARCHAR(16)、attempt INT UNSIGNED DEFAULT 0、next_attempt_at DATETIME(6)、lease_token P?、lease_until DATETIME(6)?、last_error_code VARCHAR(64)? | UNIQUE(aggregate_kind,aggregate_id,aggregate_version,event_type)，INDEX(state,next_attempt_at,id)，state=queued/running/done/failed |
| `content_deletion_jobs` | deletion_id P、owner U、target_kind VARCHAR(24)、target_id P、state VARCHAR(16)、access_epoch V、steps_json J、failure_code VARCHAR(64)?、next_attempt_at DATETIME(6) | 每对象一个活跃删除，INDEX(state,next_attempt_at,id)，state=queued/running/blocked/succeeded |
| `content_revocations` | revocation_id P、owner U、target_kind VARCHAR(24)、target_id P、access_epoch V、reason VARCHAR(32)、revoked_at DATETIME(6)、replay_until DATETIME(6) | UNIQUE(target_kind,target_id,access_epoch)，INDEX(revoked_at,id)，墓碑清单在备份之外保留可恢复副本 |
多态绑定采用三个类型映射表`content_unit_source_bindings`、`content_unit_resource_bindings`、`content_unit_knowledge_bindings`，各含`binding_id P PK`及表中目标字段，分别外键引用source version、resource revision及knowledge。knowledge映射用`knowledge_row_version V`替代target_revision_id。公共`content_unit_bindings`保存binding_id、unit_revision_id、owner、target_kind和ordinal；每个binding恰有一个对应类型映射，Service同事务写入，发布时验证完整性。publication采用source/unit/resource/question四个类型映射表，映射字段publication_id/target_id/target_revision_id建立所属目标复合外键。
`content_dependencies`增加非空`dependency_key H`，按规范来源定位元组计算，UNIQUE(dependent_kind,dependent_revision_id,dependency_key)替代表中含可空列的唯一键，避免MySQL NULL允许重复。dependent_kind为unit/publication/question，类型映射引用对应版本；source/parsing/block组合外键校验所属关系。生成资源已有`study_resource_dependencies`继续作为该类型的物理依赖表，ContentEvidenceService统一查询各类型依赖。`license_json`结构为`{licenseId,licenseName,allowedUses,redistributionAllowed,attribution,expiresAt?}`，allowedUses来自read/generation/export白名单。
资源正文、生成请求、正式版本及反馈沿用[资源表结构](#resource-storage)。M3所拥有的节点绑定、进度和命令虽然参与同库事务，写入仍通过M3应用内能力完成。现有`learning_collection`迁移V1/V2保持原文件，新增字段及上述新表使用下一空闲Flyway版本。
### M2.5 状态机与可用性判定

| 对象 | 允许转换 | 原子条件与用户可见结果 |
| --- | --- | --- |
| 上传登记 | receiving→sealed→committed；receiving/sealed→cleaning→cleaned；cleaned按计划复查 | HEAD及有界GET核验通过且确认租约有效才能sealed；正式引用和committed同事务；清理前隔离租约 |
| 处理任务 | queued→running→succeeded/failed；queued/running→cancelled；running租约过期→failed | 领取增attempt和token，终态提交检查token；终态保持稳定；重试另建job |
| 页处理 | queued→running→ready/needs_review/failed；needs_review→ready/skipped；failed按显式重试生成新尝试 | 是否复用中间结果由处理器策略决定；S2 MinerU PDF 不缓存/复用失败 attempt 的页结果，人工纠正保存新解析修订 |
| 不可变原件快照 | received→usable→withdrawn | 每个来源仅对应一次成功导入的原件；usable须有通过发布校验的解析修订；withdrawn阻止新引用，快照标识仅作内部追溯 |
| 解析修订 | 创建即不可变正式版本 | 活动指针由版本CAS切换；疑难页仍在候选页表，完整覆盖信息标明成功/跳过/缺口 |
| 索引构建 | queued→building→ready/failed/revoked；ready→revoked | 构建完成核对manifest和chunk数量后才ready；删除/撤销优先阻断授权 |
| 内容发布 | draft→in_review→approved/rejected；approved→published/outdated；rejected→draft；published→outdated/withdrawn | 审核固定目标版本、摘要、依赖许可；发布复验reviewedHash；更新后重新提交 |
| 来源删除 | active→deleting→deleted | deleting在撤销事务提交时即拒绝访问，deleted在全部活跃副本清理确认后设置 |
`readable`要求主体有权访问且该来源快照有可用解析修订。`searchable`要求同一解析revision的index head ready。`planningEligible`要求有授权的可用范围、可靠定位、结构与覆盖质量达到任务规则，并由服务端按用途判定；文本首片只提供读取，返回false。以上计算结果带原文健康最后检查时间，资源自动检查与维护者复核分别展示。
每个来源只有一个原件快照；新文件导入失败只影响该次导入任务，不会覆盖或替换其他来源。用户替换内容须按R18删除旧来源并重新导入。重新处理或人工校对只产生同一快照的新解析修订；旧索引不能代表新解析，详情显示`searchable=false`直到对应新索引就绪。历史解析检索须锁定其revision并重新鉴权。
### M2.6 HTTP公共规则、字段与分页

新接口统一`/api/v1`、camelCase和现有`ApiResponse={requestId,data,error}`。成功时error=null，失败时data=null、error含code/message/details。owner、learner、role、processor、Bucket及key均由可信服务端上下文确定。Cookie认证、no-store和写操作Origin/CSRF沿用M1。未知JSON属性和查询参数拒绝。ID按区分大小写的公开ID比较，所有时间为UTC ISO-8601。
新增JSON修改接口上限64 KiB，正文/校对/题库批次走有界专用端点，正文总量按需求第10节。名称strip后按码点计长，集合1～100、来源/单元/知识点标题1～200；拒绝控制字符。Markdown原始内容按文本返回，渲染时过滤HTML、危险协议和脚本；富文本Schema逐版本校验。
现有`GET /collections`保留数组及当前排序。新增列表使用`{items,nextCursor}`，limit默认20、范围1～50，按createdAt/id倒序；来源列表采用关联创建时间。cursor为base64url(payload).base64url(HMAC-SHA256(payload))，payload含v=1、kid、owner、resource/filterHash、limit、lastCreatedAt、lastId、issuedAt、expiresAt。初始有效期30分钟，使用独立服务密钥，验签后校验所有绑定；过期/篡改统一400 INVALID_CURSOR，轮换保留旧kid至最长有效期。游标字段不承载正文或凭据，列表并发新增后刷新首页获取新项，删除项自然跳过。
新增会创建任务、确认导入、发布和删除的JSON POST使用16～128 ASCII可见字符`Idempotency-Key`，按owner+operation+key摘要去重，相同命令返回原响应，不同命令409 IDEMPOTENCY_CONFLICT。命令规范JSON采用键排序、UTF-8、禁止NaN、数组保持顺序，hash含路径目标和业务字段。初始命令结果窗口24小时，过期后业务唯一约束和删除墓碑继续防重复效果。首次单文件上传保留既定原字节去重语义，重传返回同一来源快照/现有任务。修改操作携带`expectedVersion`，CAS失败返回409 VERSION_CONFLICT，details只包含可访问对象的当前版本。
#### M2.6.1 集合和来源接口

下表路径均省略`/api/v1`，均需登录，写操作另需CSRF。新增契约为待实施方案。
| 方法与路径 | 请求和成功data | 主要业务行为与错误 |
| --- | --- | --- |
| POST `/collections` | `{name}`→201 `{collectionId,name,visibility,createdAt}` | 兼容现有契约，同名允许；422名称，503依赖 |
| GET `/collections` | 无参数→200现有DTO数组 | 本人且active，稳定排序，空数组 |
| GET `/collections/{id}` | →`{collectionId,name,state,version,sourceCount,createdAt,updatedAt}` | 404归属，统计只含有效关联 |
| PATCH `/collections/{id}` | `{name,expectedVersion}`→更新后详情 | 409版本，422字段 |
| DELETE `/collections/{id}?expectedVersion=...` | →204 | 锁集合软删并解除关联，来源保留；重复本人墓碑返回204；存在receiving/sealed未取消登记时409 UPLOADS_ACTIVE，先取消或等待回收 |
| POST `/collections/{id}/source-uploads` | `{fileName,byteSize}`→201上传授权 | 认证、集合归属和额度预留；上传授权只可写一个对象 |
| GET `/collections/{id}/source-uploads/{uploadId}` | →上传登记状态和已提交结果 | 本人可查询，响应不回显签名 URL |
| POST `/collections/{id}/source-uploads/{uploadId}/complete` | `{}`→201新建/200复用，响应见接入子设计 | 核验OSS后登记来源与任务；409待上传或确认中，410过期 |
| POST `/collections/{id}/source-links` | `{sourceId}`→201关联/200已有 | 校验所有权；关联固定使用该来源唯一快照 |
| POST `/collections/{id}/publication-links`、DELETE `/collections/{id}/publication-links/{publicationId}` | `{publicationId,grantId}`→201/200关联；解除204 | 本人集合选择已授权示例/共享版本，使用独立publication关联 |
| DELETE `/collections/{id}/sources/{sourceId}` | →204 | 仅解除关联，重复解除幂等 |
| GET `/collections/{id}/sources` | cursor/limit→`{items:[{source,linkedAt,selectedVersionId,linkVersion}],nextCursor}` | 列表不读取全文 |
| GET `/sources/{id}` | →`{source,sourceVersionId,activeParsingRevisionId,processing,indexing}` | 唯一来源快照详情，404权限；无候选原件版本 |
| PATCH `/sources/{id}` | `{title,expectedVersion}`→200详情 | 仅元数据修改，原文不改写 |
| GET `/sources/{id}/versions/{versionId}/text` | →`{sourceId,sourceVersionId,parsingRevisionId,text}` | 409 SOURCE_NOT_READABLE，错配404 |
| GET `/sources/{id}/versions/{versionId}/blocks` | parsingRevisionId?/cursor/limit→`{parsingRevisionId,items,nextCursor,coverage}` | 游标绑定revision，单块text及locator/quality |
| GET `/sources/{id}/versions/{versionId}/original` | →原文件二进制流 | 固定附件Content-Disposition、安全编码文件名、nosniff/no-store；403不会伪装404存储缺失，服务端鉴权后代理流 |
| GET `/source-capabilities` | →启用格式、需求额度、批量开关、可用处理能力 | 页面按部署能力展示，服务器仍独立校验 |
SourceSummary固定字段为sourceId/title/kind/mediaType/format/byteSize/createdAt、originalAvailable/storageCheckedAt、readable/searchable/planningEligible、isCurrentVersion。由于个人来源仅有一个原件快照，`isCurrentVersion`在有效来源上恒为true，作为兼容字段不表示存在可切换历史。原件下载由Java受控代理，代理出口再次检查授权epoch。
集合来源列表采用联合条目。本人来源为`{kind:"source",source,linkedAt,selectedVersionId,linkVersion}`，其中selectedVersionId固定标识该来源唯一快照，不提供选择操作；授权示例/共享条目为`{kind:"publication",publicationId,grantId,targetKind,targetId,targetRevisionId,title,capabilities,linkedAt,linkVersion}`。两类关联的linkId均为UUID，列表按linkedAt/linkId全局倒序，cursor绑定该联合查询。先前单来源接口返回的source字段在source分支保留，接收首片只返回source分支。platform grant仅表示当前已认证用户可访问该发布的约定范围，permission与license仍逐次检查。
#### M2.6.2 任务、批次、页校对与索引

以下用`B=/sources/{sourceId}/versions/{versionId}`表示兼容路径；`versionId`是该source唯一原件快照的内部ID，不是用户选择历史版本的入口。服务端逐级校验ID归属。
| 方法与路径 | 输入/成功data | 冲突与失败 |
| --- | --- | --- |
| GET `B/processing-jobs/{jobId}` | `{jobId,state,attempt,progress,failureCode,retryable,resultId,updatedAt}` | progress含totalPages?/completedPages/needsReviewPages/failedPages；未知总数为null |
| POST `B/processing-jobs` | `{processingProfile}`→202 job | profile从服务端白名单解析，已有相同成功结果200复用，活跃任务200返回已有 |
| POST `B/processing-jobs/{jobId}/retry` | `{}`→202新job及retryOfJobId | 原任务failed且retryable，已有活跃任务返回同任务；不可重试409 |
| POST `B/processing-jobs/{jobId}/cancel` | `{}`→200终态 | queued/running原子cancelled，已成功409 JOB_ALREADY_COMPLETED；重复取消200 |
| GET `B/processing-jobs/{jobId}/pages` | 分页→页状态/方法/质量/失败，不返回整批全文 | 查询候选前校验当前权限 |
| PUT `B/processing-jobs/{jobId}/pages/{pageNumber}/review` | `{decision,baseCandidateHash,expectedVersion,correctedBlocks?}`→校对记录 | hash或版本不符409，非法定位422；hash只用于本次校对比较 |
| POST `B/parsing-revisions` | `{jobId?,baseParsingRevisionId?,expectedVersion,corrections?}`→201完整解析revision | 首次页校对发布绑定jobId；成功版本人工修订使用baseParsingRevisionId及corrections，jobId为空；未解决页409 REVIEW_REQUIRED |
| POST `B/index-builds` | 管理员维护重建：`{parsingRevisionId,indexProfile,rebuild:true}`→202 build/200已有 | 仅本人来源或显式维护授权对象，管理员角色不授予私人正文权限；普通用户403；日常首次构建由解析发布事件自动受理；409/429/503按S3规则 |
| GET `B/index-builds/{buildId}` | →构建状态、revision、chunkCount、failureCode | 构建与version错配404 |
| POST `/collections/{id}/import-batches` | JSON items，每项包含clientItemId/fileName/byteSize→201 batch及逐项直传授权 | 文件数及批次总量按需求，重复clientItemId400；每项单独发布 |
| GET `/import-batches/{batchId}` | →state/summary/items/nextCursor | 单项含resultId或error，不把部分失败当整批回滚 |
| POST `/import-batches/{batchId}/retry` | `{itemIds}`→202批次状态 | 仅失败项，新item执行关联旧项，不重新导入已成功项 |
单文件授权对应一个对象。批量端点逐项申请、直传和确认，批次配额与状态独立于单文件协议。源处理取消停止新工作并阻止结果应用；是否跨任务复用中间结果按处理器策略明确配置，S2 MinerU PDF 失败后整文件重试且不复用部分页。文本失败时保留原文，正文尚无正式解析版本则返回409。首次解析自动发布需所有结果通过规则，PDF需学习者确认/跳过页面后生成可用修订。
校对接口expectedVersion针对page review行，首次记录用0，成功插入返回1；解析发布expectedVersion针对唯一source snapshot的rowVersion。删除确认针对source.rowVersion，导入确认针对batch.rowVersion。不存在来源activate或原文appendVersion操作。corrections每项含pageNumber、baseBlockId和完整替换blocks，事务内校验基线及总额度。批次预览及同步确认窗口初值24小时，到期expired且保留最小结果标识，私人预览正文按删除保留策略清理。
#### M2.6.3 网页、目录、题库与发布

| 方法与路径 | 输入/成功data | 权限与主要规则 |
| --- | --- | --- |
| POST `/collections/{id}/web-imports` | `{urls:[...],followSelectedLinks:[]}`→202 batch | 允许站点、选定URL、深度与数量校验，拒绝内网及越站 |
| POST `/sources/{id}/web-syncs` | `{expectedVersion}`→202 syncId | 同一来源最多一个活跃同步；不修改既有来源快照 |
| GET `/sources/{id}/web-syncs/{syncId}` | →state/unchanged/diff/candidateSourceId | diff为增加/删除块数和受限文本预览，完整候选鉴权读取 |
| POST `/sources/{id}/web-syncs/{syncId}/confirm` | `{expectedVersion}`→200新sourceId | candidate可用且基线未变，409过期；内容变化时形成独立来源，不覆盖旧来源，用户可再按R18彻底删除旧来源 |
| GET `/content/domains`、GET `/content/domains/{id}` | 可访问领域分页、详情 | 仅授权已发布或本人草案 |
| POST `/content/domains`、PATCH `/content/domains/{id}` | `{code,name,description,expectedVersion?}`→详情 | 平台目录管理员操作，领域私有草案由所有者编辑 |
| POST `/content/domains/{id}/publish`、POST `.../withdraw` | `{expectedVersion}`→目录状态与版本 | 管理员发布/撤回平台目录，知识点状态与目录快照同事务更新；私有目录可由owner继续编辑 |
| POST `/content/domains/{id}/units`、POST `/content/units/{id}/revisions` | `{title,objectives,body,bindings,baseRevisionId?,expectedVersion?}`→草案版本 | Schema、版本、目标归属校验 |
| GET `/content/units/{id}`、GET `/content/units/{id}/revisions/{revisionId}` | →版本化单元与内容引用 | published或本人草案，无个人进度 |
| POST `/content/domains/{id}/knowledge-points`、PATCH `/content/knowledge-points/{id}` | `{code,name,description,expectedVersion?}`→知识点 | 同领域code唯一；409重复 |
| PUT `/content/domains/{id}/knowledge-relations` | `{expectedVersion,relations:[{fromId,toId,kind}]}`→新领域版本 | 整批替换前置关系，无环、同领域、权限校验 |
| POST `/content/question-imports` | `{schemaVersion,items}`或受限JSON文件→202 preview batch | 预览含逐行错误、重复和候选，答案字段仅导入所有者可见 |
| POST `/content/question-imports/{id}/confirm` | `{itemIds,expectedVersion}`→200逐项导入结果 | 有效行逐项事务入草案，失败行可修正，幂等重试 |
| GET `/content/questions`、GET `/content/questions/{id}/revisions/{revisionId}` | →题干、选项、知识点、来源及reviewState | 学习者响应无答案，正式使用经M4创建题目会话 |
| POST `/content/questions/{id}/revisions` | `{baseRevisionId,expectedVersion,question,privateAnswer}`→201草案 | 修改产生新版本，旧作答固定旧版 |
| POST `/content/publications` | `{targetKind,targetId,targetRevisionId,license}`→201草案 | 校验可再分发权限及全部依赖 |
| POST `/content/publications/{id}/submit`、POST `.../review` | 提交`{expectedVersion}`；审核`{expectedVersion,decision,reason}` | 平台正式推荐内容管理员审核，固定审核摘要，失败不发布 |
| POST `/content/publications/{id}/publish`、POST `.../withdraw` | `{expectedVersion}`→200发布状态 | 同事务更新授权门禁并写事件，409版本/审核未通过 |
| POST `/content/publications/{id}/grants` | `{subjectKind,subjectId,permission}`→201/200 grant | owner或平台发布管理员，授权范围由license限制 |
| DELETE `/content/publications/{id}/grants/{grantId}` | →204 | 即时撤销后异步清理该接受者私人衍生副本 |
| GET `/sources/{id}/deletion-impact` | →`{impactVersion,counts,items,nextCursor}` | 本人依赖详情，其他主体只返回脱敏数量 |
| POST `/sources/{id}/deletions` | `{impactVersion,expectedVersion}`→202 deletionId | 依赖变更409重新确认，提交即停止访问 |
| GET `/content/deletions/{deletionId}` | →state/steps/failureCode | 删除任务保持本人可查，正文读取已被拒绝 |
单元和题目发布复用publication操作，目录知识点状态由同一发布事务更新。R17的普通文本/块草案沿用unit revisions及预期版本，后续富交互内容引入新bodySchema并定义兼容读取。基础导出由M7的数据导出任务入口调用M2的exportManifest，M2返回当前授权内容与版本，打包前再次校验撤销清单。
#### M2.6.4 错误与响应示例

| 状态 | 错误码 | 调用方动作 |
| --- | --- | --- |
| 400 | INVALID_REQUEST / INVALID_CURSOR | 修正字段、查询参数或重新拉首页 |
| 401 / 403 | AUTH_REQUIRED / CSRF_INVALID / OPERATION_FORBIDDEN | 恢复登录或CSRF，管理操作检查角色 |
| 404 | CONTENT_NOT_FOUND | 显示不可访问或已移除，不暴露其他主体对象 |
| 409 | VERSION_CONFLICT / IDEMPOTENCY_CONFLICT / REVIEW_REQUIRED / SOURCE_NOT_READABLE / STORAGE_QUOTA_EXCEEDED / UPLOADS_ACTIVE | 根据details恢复版本、校对、取消登记或清理空间 |
| 413 / 415 / 422 | SOURCE_TOO_LARGE / UNSUPPORTED_SOURCE_FORMAT / VALIDATION_ERROR | 修正大小、格式或字段，保留用户已填信息 |
| 429 | UPLOAD_CAPACITY_EXCEEDED / PROCESSING_QUEUE_FULL / QUOTA_EXCEEDED | 展示Retry-After及可操作原因，主动重试 |
| 503 | CONTENT_UNAVAILABLE / SOURCE_STORAGE_UNAVAILABLE / PROCESSOR_UNAVAILABLE | 展示依赖不可用，保留已保存数据及任务ID |
上传接收成功示例采用如下data。状态字段取提交后实际查询值，处理足够快时可以已终结。
```json
{
  "requestId": "9d4a95cd-0e2a-46ac-8374-e7b6cfb3c8de",
  "data": {
    "source": {
      "sourceId": "a23c3c38-38a4-4fce-998d-e0a2b59950b0",
      "title": "MySQL基础", "kind": "file", "mediaType": "text/plain",
      "format": "txt", "byteSize": 1200, "createdAt": "2026-11-25T08:00:00Z",
      "originalAvailable": true, "storageCheckedAt": "2026-11-25T08:00:00Z",
      "readable": false, "searchable": false, "planningEligible": false,
      "isCurrentVersion": true
    },
    "sourceVersionId": "b30be92f-c314-4c37-b785-d1edc84e7146",
    "reused": false, "linked": true, "selectedVersionId": "b30be92f-c314-4c37-b785-d1edc84e7146",
    "processing": {
      "jobId": "a2b90d82-67fe-4428-a64d-df936e1cacd9", "state": "queued",
      "statusUrl": "/api/v1/sources/a23c3c38-38a4-4fce-998d-e0a2b59950b0/versions/b30be92f-c314-4c37-b785-d1edc84e7146/processing-jobs/a2b90d82-67fe-4428-a64d-df936e1cacd9"
    }
  },
  "error": null
}
```
### M2.7 文件接入与额度事务

1. 浏览器向 Java 申请授权，仅发送文件名与声明字节数。服务端校验会话、Origin/CSRF、集合归属和启用格式，按账号→usage→集合加锁，预留声明大小，登记唯一上传 ID、对象键及过期时间。每次登记都是一次新导入，不接受目标source或预期原文版本。申请重放在同一绝对截止时间内返回同一登记的授权，到期必须重新申请。
2. Java 在事务外签发 V4 预签名 PUT，绑定专用私有 OSS Bucket、唯一键、Content-Type、Content-Length 和 `x-oss-forbid-overwrite:true`。浏览器将 File 原字节直接 PUT 到 OSS。Java 上传链路无需本地目录。Bucket 禁用版本控制且禁止公开访问。浏览器使用固定来源的 CORS 规则，OSS 签名负责对象和操作授权。
3. 确认时 Java 短事务领取验证租约，检查登记和归属。事务外 HEAD 核验实际长度，再用 OSS GET 按预留大小有界读流，检查文件头、计算可信 SHA-256 并核对实际读取长度。忽略浏览器提供的摘要、ETag 或 OSS 元数据摘要。只有验证完成才 CAS 为 sealed。对象只允许首次写入，签名仍有效时也不得覆盖。
4. 发布事务按账号→必要来源授权根→usage→集合→上传登记锁定，重验归属、租约及额度。新对象把预留转为正式用量，复用对象释放预留。新的来源及其唯一原件快照、集合关联、admission、初始任务及确认响应一并提交；相同原字节命中去重时复用已有来源快照。重复确认返回持久化结果，冗余候选转 cleaning，不能因响应丢失再次扣额。
5. 上传超时由客户端尝试确认原 uploadId。对象未到时返回409 UPLOAD_NOT_READY，可在原授权窗口内重试同一 PUT；确认竞争返回409 UPLOAD_VERIFYING。过期403系OSS签名失败，Java未提交的过期登记返回410 UPLOAD_EXPIRED。已提交登记可重放确认结果，授权到期不改变发布状态。
6. 上传去重依据确认时的实际内容；内容变化建立独立sourceId，不覆盖任何已接收原件。若要替换旧资料，先通过来源删除流程检查并确认影响，再独立上传新文件。集合删除或权限撤销先提交时，确认不得发布，保留可追踪的清理记录。
签名有效期初值5分钟，确认必须在其后5分钟内开始，有效验证租约可跨确认截止时间完成。失败候选只能在确认不再可领取、验证租约已隔离，且签名到期加迟到写入宽限后删除。对象删除之前保留禁止覆盖的现有对象，可防止仍有效的授权借删除重新写入。预留失败或重放按实际对象去重仅发生在确认时，空间满时可通过已有来源关联入口复用，不签发超额新授权。
数据库隔离级别采用READ COMMITTED的显式行锁与唯一约束，时间和租约以数据库UTC为准。死锁/锁等待失败仅对纯数据库事务最多重试2次，初始退避50/150毫秒并加随机抖动；OSS及远程执行保持原登记ID。事务结果不确定先查命令/上传登记，禁止直接删除候选。
<a id="upload-queue-cancellation"></a>

#### M2.7.1 上传队列、进度与主动取消（前端已实现，后端取消待实施）

**2026-11-28 前端实施记录：** `frontend/src/stores/uploadQueue.ts`统一调度传输，`UploadQueuePanel.vue`在App层显示队列；集合导入支持多选/拖放。字节进度、中止传输、429暂停、当前页重试及刷新后的登记查询已接入；按账号保存公开任务引用，不保存文件内容、文件名或授权URL。后端取消接口尚未实现，调用失败显示“取消待确认”，不能据此前端代码宣称名额已释放。前端build、lint及3项队列替身测试通过；真实浏览器视觉、OSS与端到端取消联调未执行。以下方案中的后端状态迁移、空间结算、清理与回退仍待实施。

**原问题与后端现状：** 当前浏览器直传失败不通知Java取消登记；`pendingCount`仍统计receiving/sealed，账号达到2个登记后返回429。当前候选清理在confirmBy再加2分钟后领取，每分钟扫描；按现有5分钟授权及额外5分钟确认，通常登记创建约12～13分钟后才能释放名额。原前端仅在弹窗展示阶段文案，无持续队列、传输百分比和取消接口调用。本节替代“明确失败只能等超时释放名额”的目标行为，不宣称后端取消和清理代码已修改。对应AC-R9-11～14。

**队列与界面：** 选择文件即创建浏览器内队列项，浏览器负责本地File传输调度，Java负责上传登记、来源发布及持久处理任务。队列由资料库页面上层持有，关闭弹窗、切换站内页面不销毁正在传输的任务；提供逐文件重试、取消和收起入口。等待、上传中、确认中、处理中、成功、失败、取消中和已取消分别展示。传输进度记录已发送字节/总字节，不能计算时显示阶段和不定进度；传输100%仅表示浏览器发送完毕，不能表示OSS核验、解析或检索成功。后端阶段以状态查询结果更新，取消中直至服务端确认才显示已取消。

前端初值最多同时执行2个“申请授权→传输→确认”流水项；等待项不申请授权、不预留空间，确认完成后释放前端流水位置，解析不占浏览器传输位置。服务端每账号2个活跃登记的限制仍是权威约束，其他标签页/设备可能占用名额；429暂停领取新项、显示等待或取消提示，不自动密集重试。前端队列不引入消息中间件，后端解析继续使用既有持久任务。该并发值为沿用当前约束的实施初值，不是测量结果。

**取消与失败：** 等待项可本地取消；已获得uploadId的项先停止浏览器传输，再发送受保护的取消请求。申请或确认响应丢失时，先用同一幂等键重放申请或查询登记，不新建登记猜测结果。明确直传失败的项自动尝试取消，网络超时等未知结果先查询/确认原登记；用户明确取消时不再主动推动发布。取消失败保留uploadId和原幂等键，显示“取消尚未确认”并允许重试；浏览器离线或退出时由后台超时回收兜底。取消生效后重试才建立新登记/新幂等键；未确认终态时复用原命令。取消上传不等于删除已发布来源，也不等于取消已启动的解析任务。

取消与complete遵循同一账号→usage→集合→登记锁序及发布门禁。取消先提交则逻辑终态为cancelled，隔离核验租约，任何在途核验/迟到确认不得发布；发布先提交则取消返回409及业务提示，保留正式来源和处理任务。未发布的登记在receiving/sealed时可取消；若过期清理已推进至cleaning/cleaned，取消仍幂等地置cancelled并返回slotReleased=true，不重置cleanup_state/next_cleanup_at，后台按原计划完成回收。重复取消返回同一状态，状态查询不重新签发URL。清理工作状态独立记录pending/running/blocked/succeeded，不把“已取消”显示为“文件已擦除”。V8的独立cancelled标识负责表达用户取消，物理状态继续由state/cleanup_state表示。

**名额、空间与原件分别结算：** 取消事务立即释放活跃上传名额，取消登记不再计入pendingCount；仍可能写入的对象保留空间预留和可追踪清理责任。预签名地址不因数据库取消自动失效，不直接相信浏览器报告“403/失败/已中止”就退还空间。只有服务端核实不再可能写入且对象已清除，才幂等退还预留；正式对象仍按去重引用结算。未完成清理的取消登记不占活跃名额，但计入待清理字节及滞留登记上限；该上限、429退避与签名窗口须在实现前配置并验收，避免循环取消绕过额度或无限创建候选。

取消立即禁止确认，不必继续等确认截止才允许进入清理准备；实际删除需签名写入窗口结束、在途租约隔离及迟到写入宽限满足。原件存在时先保留禁止覆盖保护，再按精确对象键异步删除和复查；迟到PUT不能产生正式来源或漏计空间。历史无取消标识的receiving登记沿用原超时扫描，不能迁移时直接删文件。签名5分钟、确认额外5分钟和清理宽限2分钟暂保留为当前初值，后续凭真实上传/网络证据调整，不作为用户取消后继续占活跃名额的理由。

**接口增量（均为拟议，未实现；JSON沿用camelCase、ApiResponse及no-store）：**

| 方法与路径 | 用途/鉴权 | 请求与响应 | 状态和幂等语义 |
| --- | --- | --- | --- |
| POST `/api/v1/collections/{collectionId}/source-uploads/{uploadId}/cancel` | 本人集合及登记；Cookie会话、Origin/CSRF校验；浏览器失败或用户取消调用 | 必须为空JSON对象`{}`，不接受owner、对象键或可信失败断言；返回uploadId、state、slotReleased布尔值、cleanupState、updatedAt；不返回签名URL | 200表示取消已持久化、活跃名额已释放，不表示物理删除完成；重复取消200；发布先提交409 UPLOAD_ALREADY_COMMITTED；无身份401、无权/不存在404、格式400、依赖503；业务状态本身幂等 |
| GET `/api/v1/collections/{collectionId}/source-uploads/{uploadId}` | 既有查询增量，仅本人 | 保留既有state/expiresAt/confirmBy/result，新增slotReleased、cleanupState、updatedAt；取消状态及清理状态单独表达 | 200状态快照；401/404/503；现有消费者与历史登记字段默认值随Schema迁移明确 |

进度采用浏览器支持上传字节事件且可中止的传输机制，实现前核对所选浏览器API，不依赖普通fetch提供上传百分比；不新增服务端转传文件。重新打开页面仅恢复服务端任务和安全的公开ID，本地File不持久存储，不能承诺刷新或关浏览器后继续传输。服务端返回已提交结果后按jobId恢复解析状态；需要重选文件时明确提示，不能伪造断点续传。持久化任务引用须按账号隔离并在退出清除，不存凭据、预签名URL或文件正文。


### M2.8 处理协议、页级恢复与结果发布


本地和远程处理共用`source-processing-1`逻辑协议。执行输入包含jobId、sourceVersionId、attempt、leaseToken、processorId、processorVersion、configHash、inputHash、resultSchemaVersion、mediaType、original={objectId,rawSha256,byteSize}、limits和授权读取句柄。SHA在HTTP JSON编码为64位小写hex，入库转H。句柄由Java按任务签发，绑定job/attempt/object/epoch及5分钟有效期；Java流式读取入口逐次核验任务仍running，凭据通过Authorization传递。Python获取指定对象的字节，Bucket权限由Java持有。
远程服务使用TLS和独立服务凭据，Java的原文授权同时验证服务身份与短期句柄。服务凭据通过运行环境注入并支持双key短期轮换，权限只含source-processing，禁止用户Cookie替代服务认证。内部接口POST `/internal/v1/source-processing-tasks`按(jobId,attempt,inputHash)幂等，GET `.../by-job/{jobId}?attempt=...`用于未知受理结果查询，GET `.../{taskId}`返回状态，GET `.../{taskId}/result`取候选，POST `.../{taskId}/cancel`幂等取消。Java轮询并调用自身结果Service应用，Python持久任务和候选采用独立表`source_processing_tasks`、`source_processing_page_results`，各自UNIQUE(jobId,attempt)及(taskId,pageNumber,inputHash,engineConfigHash)。
结果必含schemaVersion、jobId、sourceVersionId、attempt、leaseToken、inputHash、processorId、processorVersion、configHash、blocks、qualitySummary、coverage、resultHash。租约只参与身份核对，resultHash覆盖除leaseToken/resultHash外的规范结果字段。configHash覆盖完整格式配置、规范化与分块参数及引擎版本，使用同M2.6规范JSON规则。双方测试向量覆盖空数组、中文、emoji、数值及键序。
source-processing-1的block包含blockId、ordinal、text、locator、quality；PDF图片/表格采用[图表协议v2](#pdf-images-tables)，下述文本范围规则按对应版本执行。ordinal从0连续，blockId在revision内唯一。textRange={kind,startCodePoint,endCodePoint}，码点左闭右开，块长度必须等于end-start；pageRegion={kind,pageNumber,regions,readingOrder}，页码从1起，regions为可空数组，有坐标时x/y/width/height在0～1内且边界不越页。SQL、表格区域保留结构不可靠标记。TXT块最大2000码点、最多500块，单结果正文不超过需求文本总额度；PDF页内可多块，协议最多10000块，单块最大20000码点，结果JSON传输上限32 MiB。原始限制由服务端任务配置发出，结果超限明确失败。
quality={state:usable/needs_review/excluded,method,signals,reviewedBy?}，信号含引擎原始置信信息及其量纲、乱码/结构检查和不确定项。coverage={totalPages?,usablePages,skippedPages,unresolvedPages}，TXT使用totalPages=null及空页数组。人工确认只能标注已核对的具体页/块，平台文案区分文本提取、OCR、人工校正和自动检查。
以下为本地处理器的通用资源与候选约束；PDF现按下方S2公共API方案执行，不能将这些约束解读为仍需部署本地MinerU。公共API的远程取消、页级重跑和保留能力以下方边界为准。

PDF执行器按页读取文本层和版面质量，可靠文本页直接提取，扫描或质量差页渲染并OCR，同区域提取/OCR择优去重。渲染和OCR在受限独立进程内执行，应用配置初始单worker、每文档2 GiB内存、临时目录2 GiB、单页渲染不超过需求像素上限，任务总页数/窗口/单页时间引用需求10.2；超限停止对应页并记录RESOURCE_LIMIT。无密码解密流程的加密文件明确失败。引擎由M6配置适配器选择，依赖版本、语言包及模型摘要固定进任务config；实现时以标注样本确定具体引擎组合，现阶段协议不依赖厂商字段。
处理器可按其恢复策略持久保存页级进度；S2 MinerU PDF 仅将页数作为进度，不把进度记录当候选正文。完整 ZIP 未取得时整 attempt 失败，显式重试建立新 attempt 并重新提交完整原件。任务中断后60秒内失联识别，2分钟内进入failed并可显式重试；已取消任务的迟到结果不得发布。
结果应用事务锁账号→来源→原件快照→任务，重验epoch、running、attempt/token、输入和结果摘要。相同job已成功且摘要相同返回原revision，摘要不同409 RESULT_CONFLICT。首次自动发布无疑难页时，同事务插revision/blocks/依赖、切active指针、写任务succeeded及index-requested事件；索引功能未启用时保持not_requested。存在疑难页时任务返回阶段`awaiting_review`进度但state保持running且释放执行资源，业务审核等待期限初始24小时，使用独立reviewDeadline，执行租约清空，恢复扫描按stage处理。用户校对完成后发布事务把同job置succeeded；到期failed/REVIEW_TIMEOUT，原候选按保留策略清理。stage枚举queued/executing/awaiting_review/finalizing/finished，约束awaiting_review仅允许无执行租约的running状态。
`awaiting_review`由持有效执行租约的结果事务进入，进入后attempt固定，校对和发布改为账号/版本/job锁及expectedVersion检查，不接受旧worker后续输出。该阶段占用同配置活跃job唯一槽，释放工作器执行槽，队列容量按queued及真正执行中任务统计。校对输入corrections按pageNumber、baseBlockId和替换blocks明确表达，空页仅允许skip；修订已成功解析时使用基线revision，在新事务分配revisionNumber、job_id为空并保留base_revision_id，旧job终态保持稳定。
渲染图和OCR中间文件登记到content_artifacts，服务器生成key为`learnweave/sources/{uploadId}/artifacts/{jobId}/{artifactId}`，原件继续使用`.../{uploadId}/original`。artifact授权读取绑定来源、页码、job、epoch，禁止客户端提交任意key。适配器采用原件/派生件两种受限key构造器，原件大小按启用格式的需求额度，派生件按任务磁盘与像素上限。artifact先登记receiving，事务外写OSS并核验后available，未知写入按登记清理；临时派生件在任务完成及恢复窗口后清理，用户原页核对所需渲染图可重建并受同一删除流程管理。
规范JSON遵循RFC 8785的字符串、键排序及数值编码，所有摘要以UTF-8无BOM字节计算，服务端先校验字段/数值范围。Java/Python配置及结果各保留至少一组固定输入→规范字节→SHA-256测试向量，结果摘要不含租约身份字段；原文inputHash绑定objectId/rawSha256/byteSize、sourceVersionId、processor与configHash，续租不会改变输入摘要。

<a id="s2-unified-pdf"></a>

#### S2 统一 PDF 处理

本节是S2详细设计及实现状态。普通、纯扫描、页间混合和同页混合 PDF 共用上传入口、异步任务、原页预览和搜索引用。首版仅支持 PDF 上传，不含独立 JPEG/PNG 上传。2026-12-06代码已接入管理员配置、Java→Python持久任务、MinerU batch检查点、候选/派生图回传、私有OSS写入、逐页校对和不可变修订发布/索引请求；候选转交后Python执行库清除正文/图片/密钥密文，仅保留摘要。真实MySQL迁移、OSS/浏览器端到端、真实PDF业务请求及解析质量仍待验收；状态和命令见[教程第9.2节](M2/M2_统一PDF接入.md#92-当前代码与验证记录)。

**接入与分流。** PDF接入默认关闭，关闭时申请返回415。开启后复用私有OSS直传，确认实际字节、PDF签名及摘要，来源和处理任务同事务登记。Python按任务授权核验原件，做有界结构/加密/页数预检，额度使用M7有效配置快照，不硬编码。四类PDF统一提交公共API，由平台检查返回的逐页覆盖、文本/OCR及图表出处；不把本地文本层探测当作供应商内部逐页路由，也不直接拼接本地文本与远程OCR。疑似空白、遗漏或无法判定页进入校对。失败保留原件供授权下载。本地预检、下载、解包和必要原页渲染受时间、内存、磁盘/像素限制；供应商排队/执行期限单独配置，不把本地单页时限当远端SLA。

**MinerU 公共 API 与结构化输出。** 按用户确认，S2 调用 MinerU 官方公共 API，不部署本地 MinerU 引擎、模型或 GPU。2026-12-04调研确认官方公共API SDK为mineru-open-sdk 0.2.5；2026-12-05已由本机探针对一份23页可搜索文字PDF完成真实v4任务并取回ZIP，真实PDF第14页返回同页文字、表格和图片块；随后以合成纯扫描两页及文字/扫描/文字三页混合样本成功取回结果并找回预设印刷词。结果摘要及同页字段关系见[PDF教程样本记录](M2/M2_统一PDF接入.md#pdf-live-sample)和[同页混排字段核验](M2/M2_统一PDF接入.md#58-同页文字图片与表格字段关系)。这些结果确认结构字段和资源引用可用，但不证明真实扫描质量或bbox坐标换算可用于原页高亮。现成langchain-mineru 0.1.3要求langchain-core>=1.2.18，本项目现使用core 1.9.0，已满足其版本下限，但该Loader只输出Markdown与有限metadata，当前不直接采用。SDK高层提交在上传后才返回batch_id，查询完成时自动下载/解析ZIP，缺少本项目所需的阶段持久化与有界下载。首片采用已有httpx的显式分阶段客户端，参考已核验SDK协议，再映射项目已有LangChain Document，不自建通用PDFLoader。SDK未来补齐公开钩子后可替换薄客户端。SDK/集成的包名、版本、实际服务地址和字段能力在实施时核对，不以本地 do_parse 示例代替公共 API。Java 只调用 Python 任务协议，供应商 Token 仅由 Python 服务端读取，不交给浏览器。

官方资料入口为 https://mineru.net/apiManage/docs 。2026-12-04 查证的批量本地文件流程为：POST /api/v4/file-urls/batch 取得 batch_id/file_urls；Python 将已核验的原件上传到返回的受限地址，供应商自动开始解析；GET /api/v4/extract-results/batch/{batch_id} 查询状态，完成后取得 full_zip_url。供应商响应须同时验证 HTTP 状态与业务 code，不能以 HTTP 200 直接认定成功。供应商限制、Token有效性、模型选项和保留条款在启用前复核；平台有效限额不得超过供应商能力。优先使用上传流程，避免把平台原件 OSS 读取直链交给供应商。

适配器有界下载并安全解包结果，提取真实页号、块、区域、图片与表格结构；禁止 ZIP 路径穿越、符号链接、超量文件和解压超限，下载/重定向目标仅限经验证的供应商域名及公共地址，Token 不发送给上传/CDN地址。结构字段缺失转待校对或明确不支持，不只消费 Markdown。供应商输出版本与可获得的模型标识记录入配置/候选，未公开的底层模型版本标记未知，不宣称能锁定供应商内部实现。以四类合成样本的真实API执行验证混合页、OCR 来源与页映射，不假设公共 API 支持指定页重跑或输出与开源版本完全相同。

**外部处理、任务与恢复。** 启用前向学习者说明原件将发送给 MinerU、处理用途和适用保留规则，并取得相应授权；未授权保留原件但不外发。该技术选型不构成购买服务或启动付费请求的授权。Java 保持来源/任务事实源；Python 持久记录 jobId/attempt/inputHash/configHash、供应商 batch/task/data_id、提交阶段、轮询状态和本地结果摘要。取得供应商身份后先落库，再上传/轮询；进程重启优先查询原身份，不盲目重新提交。data_id 仅作关联，未查证前不视为供应商幂等保证；申请响应丢失且无法对账时进入提交状态未知，显式恢复，不承诺供应商恰好执行一次。

文档外发后不能靠终止本地进程撤回供应商已接收副本。取消停止平台后续操作并拒绝迟到结果发布；供应商取消/删除接口及保留承诺未核实前标为外部清理未知，不宣称 R18 全链删除已完成。首版不采用 `file.page_ranges`，也不重用跨 attempt 的页结果。一次解析仅在完整结果 ZIP 取回、资源路径与文件清单校验通过、页覆盖和结构校验完成后才形成可复用候选；此前中断/超时/不完整均使本次 attempt 失败。用户确认后创建新 attempt，完整重传同一原件及冻结的配置快照，并提示可能再次产生费用。调用申请响应丢失、供应商状态未知时不自动重复提交，先对账/查询原 batch；无法恢复时转人工可见的“状态未知/需确认重试”，避免后台无限重试和意外重复调用。已完成候选可在页面刷新、阅读和校对时本地复用。下载、解包、图片核验等本地操作继续受时间、内存和磁盘限额约束；供应商内部资源不由平台控制。

**技术调研与启用门槛。** 公开页面、发行包源码和8项离线合成核验依据见[教程调研记录](M2/M2_统一PDF接入.md#52-技术调研实证哪些能力已经确认)及[evidence manifest](M2/evidence/pdf-research-2026-12-04/manifest.json)，不等于真实解析验收。采用带Token的v4精准解析；轻量agent API只有Markdown，不满足图表结构，禁止静默回退。官方单文件200 MB/200页、上传接口每批50项/上传链接24小时是调研时能力；概览写200项与具体接口不一致，按具体较严值并在启用前复核。每天1000页是最高优先级额度，非免费额度或平台硬上限；MB定义未确认，不能等同MiB。Token凭据、供应商能力和保留/删除约定仍需实际账户核验。当前错误码-60014明确运行中任务暂不支持删除，不能推导有可调用的取消/删除接口，远端副本清理期限未知时不得承诺R18全链删除完成。

公共API的 `extracted_pages` 进度不等于可下载的页候选。由于首版失败后完整重试，不依赖部分页结果与页级缓存；完整 ZIP 之前仅保存供应商任务状态和可观测进度，不把已计数页伪装为可用解析正文。`model_version` 也不等于不可变引擎构建号；未公开时记未知，并绑定每个整文件 attempt 的配置与可获得的供应商版本信息。

**原页校对组件。** 浏览器采用[前端开发规范](frontend-design-direction.md)登记的 PDF.js，通过Java现有授权原件流取字节交给渲染器；学习者可按物理页查看原 PDF 与对应解析文本/表格，并编辑、确认或跳过。首版仅按物理页关联，不要求 bbox 区域高亮；只修改解析修订。首片完整200流读取并受有效大小/内存限制，不宣称已有Range；性能证据触发后再加受控206代理。当前npm候选6.5.438要求Node>=22.13.0或>=24，现有22.22.0满足声明；PDF预览组件已用该版本通过Vue/Vite/TypeScript构建并生成worker资源，实际浏览器渲染及校对流程仍待验证。前端具体呈现规则见[前端开发规范](frontend-design-direction.md)。原件attachment下载语义保留，程序读取字节不依赖iframe导航。

**坐标、合并与校对。** 按页旋转和裁剪框统一到左上原点、0～1 的坐标。整页 OCR 使用 OCR 候选，纯文本返回可保留页级引用。同页混合自动合并需要可比区域及可靠阅读顺序。重叠且文本一致的区域保留可靠文本层，非重叠 OCR 区域按阅读顺序补入。区域缺失、重叠文本冲突、SQL 或表格结构可疑时转人工核对。复用 awaiting_review 和 M2.8 的校对发布规则，预览展示物理页、候选及失败原因，用户可对照原页修改或跳过。Java 检查所有物理页均有明确状态且至少一页可用，再事务发布不可变修订和索引请求。发布复核 epoch、租约或校对版本、输入与结果摘要。相同结果重复应用返回原修订，撤销及过期结果拒绝应用。

**分块前的页眉页脚过滤。** 在索引侧对有可靠坐标的块统计跨页重复。候选只来自页顶或页底各 10% 区域，按区域分别聚合。仅对空白及大小写做规范化，独立页码行按明确的页码样式归一后比较。初始门槛为至少 3 个不同有效页且覆盖至少一半有效页，同时比对位置和规范化文本。缺坐标、重复不足或含正文结构的块继续参与索引。过滤仅影响分块及向量输入，原页、正式正文和原始码点范围保留。每个索引片段由同页连续正文块组成，跳过噪声时断开片段及上下文窗口，保证引用范围与正式正文一致。过滤规则版本计入索引配置摘要。阈值为待实测初值，用重复页眉、动态页码、短文档及位于页边的真实标题检查漏滤和误删。

**元数据与引用。** 原件复用来源 ID、版本、文件名、媒体类型、大小和摘要。Java 正式修订保存总页数、覆盖情况、引擎及版本、配置与结果摘要和发布时间。页记录以修订 ID 和物理页号唯一，保存 text、ocr、mixed 或 manual 方法、质量、正文范围和页摘要。Python 候选另存分流信号、失败码和执行器版本和任务关联。块保存阅读顺序、区域及全文码点范围，章节路径优先取可映射的 PDF 书签或可信标题，无法确定时为空。向量片段清单保留来源 ID、版本、修订、块定位、文件类型、起止物理页码、章节路径及是否包含 OCR 派生文本。片段限定单页，起止页号相同。向量库只存检索所需的标识和定位字段。文件名、章节文字和原文由 Java 授权后回查，OCR 标识按片段覆盖的块推导，人工修订保留其出处。引用展示物理页码，并在有坐标时定位区域。

**兼容与验收。** Java Flyway V13/V14与Python Alembic 0005已增加配置、校对、候选及执行记录结构；真实MySQL迁移尚未验收。管理员关闭 PDF 开关可停止新受理，已发布资料仍按权限读取。验收用 PDF 样本覆盖中英文、SQL、旋转、空白、低质量、重复页边文字和真实标题。检查外部处理授权与公共API边界、无重复合并、逐页校对门禁及页码引用。另测加密损坏超限、资源超限、供应商超时及任务中断、整文件重试与可能再次计费提示、取消删除后的迟到结果、账号隔离和 TXT/Markdown 回归。替身/构建已分层执行，真实数据库、OSS、浏览器和PDF业务MinerU调用仍待执行。

<a id="pdf-images-tables"></a>

##### 图片与表格：结构、存储和读取（代码已接入，真实集成验收待完成）

**处理边界。** 原始 PDF 始终作为不可变依据保存。MinerU SDK/Loader 输出经适配器归一化为文字、图片和表格块；不以 Markdown 中的图片路径或 HTML 直接作为正式结果。普通段落继续使用正文码点定位，图片和表格补充物理页/区域及结构化引用。解析成功不等于图片语义已理解或表格数据已核实。

**图片分类与提取。** 扫描整页是 OCR 输入，整页渲染图用于校对，不再作为正文插图重复插入。文中的照片、示意图、流程图及截图保留为图片块。优先使用 MinerU 可验证的内嵌图片；内嵌资源与可见区域不一致、缺失或无法安全解码时，按渲染后的页面区域裁剪，记录 extractionMethod=embedded/crop 及原页映射。裁剪图反映实际显示内容，不能将被遮挡、裁剪外或隐藏的原始图片当作正文展示。图注与附近正文用关联块ID表达，不复制成第二份原文。

图片区域内的OCR文字单独保存为派生文字块并关联图片块；与PDF文本层重叠且一致时去重，冲突时进入校对。装饰性图片保留原页可见性，可标记不参与索引；不能自动删除承载教学含义的图。非文字图片默认仅展示图片和原始图注，不虚构内容描述。视觉模型解读是独立可选任务，须有配置及外部处理授权；保存模型/Prompt/输入图片摘要及用量，标记 ai_description，与原文/OCR字段分离，不自动作为已核实依据。

**表格结构。** 保存 tableId、captionBlockIds、rowCount、columnCount、cells；每个单元格包含 row/column（从0起）、rowSpan/columnSpan、text、headerRole（row/column/none/unknown）、所在物理页及可用区域、提取方法和质量信号。校验跨度为正、占位不冲突、坐标不越界；缺失单元格标记未知，不能默认填0或空字符串。保留原始提取候选及区域截图供对照；无法可靠恢复结构时标记 needs_review，仍允许看原图，默认不进入正式索引。表格内图片引用独立artifact，不塞入单元格二进制。

跨页表格默认保存各页 tablePart，只有列结构、重复表头及连续关系可靠时建立同一逻辑tableId关联；不仅凭相邻页自动拼接。每个单元格保留本页定位。索引继续按单页分片，超长表格按行组切分并携带表头、单位和caption上下文；附加表头明确为上下文，引用指向真实单元格，不伪造连续正文范围。合并单元格不能在切分时丢失所属关系。数字、正负号、比较符、单位、空值和列错位列为校对重点，不用“转成SQL可执行”替代正确性核验。

**内部结果协议。** 新增版本 source-processing-2，block增加 kind=text/image/table；保留 text、locator、quality，新增 image={artifactId,ocrBlockIds,captionBlockIds} 或 table={tableId,partId,captionBlockIds,rowCount,columnCount,cells,previewArtifactId?}，各类型字段互斥。text为经版本规则确定的规范文本投影，图片无文字时可为空并使用空码点区间；二进制和base64不进入结果JSON。原图、OCR和AI解读的出处分别记录。结构对象和artifact清单纳入规范结果摘要，临时URL、租约和存储路径不参与内容摘要；规范JSON规则沿用M2.8。协议级字段、码点投影、空值、枚举及摘要测试向量在实施时同步JSON Schema、OpenAPI、Java/Python模型和前端类型。

**私有OSS与元数据。** 沿用 content_artifacts 及服务器构造路径 learnweave/sources/{uploadId}/artifacts/{jobId}/{artifactId}，不使用原文件名/MinerU路径构造对象键。kind扩展 embedded_image/region_crop/table_preview；补充media_type、width、height、region_json、extraction_method、engine_version、retention_class、row_version。像素图仅接受经解码核验并安全编码的PNG/JPEG，限制字节、宽高和像素总量，去除非展示所需元数据；不直接展示引擎输出的SVG/HTML或可执行内容。sha256按最终保存字节计算，原始资源摘要另存候选元数据，不能混淆。

新增 content_revision_artifacts（owner、sourceId、versionId、revisionId、blockId、artifactId、purpose），同owner/来源复合外键约束，UNIQUE(revisionId,blockId,artifactId,purpose)。发布事务写入引用，历史修订共享同一artifact时不移动对象键；人工修改建立新修订及引用，不覆盖旧图。表格结构由正式块的版本化payload保存，Python候选保存在独立执行库，Python不能写Java业务表。不默认跨用户去重；公开发布必须另建经授权的发布副本，不能暴露私人对象地址。

**写入、核验与恢复。** Python仅持有本任务工作目录及短期受限原件读取能力。拟议内部POST /internal/v1/source-processing-tasks/{taskId}/artifacts由Java登记，输入attempt、leaseToken、inputHash、kind、pageNumber、region及预期媒体类型/大小/摘要；Java核验服务身份、任务/epoch和派生容量后返回artifactId及绑定精确对象键、短有效期的写入授权。Python上传后调用 .../artifacts/{artifactId}/complete，Java核验对象元数据并在发布前完成有界解码与摘要检查，核验未完成不置available。响应丢失以稳定clientArtifactId幂等查询/重放；同键不同内容409，不新建对象猜测结果。客户端不可提交任意key、文件路径或外部下载URL；SDK输出路径必须解析后位于任务目录内，拒绝符号链接和路径穿越。

登记为receiving，核验后available，发布只接受同任务/来源且available的artifact。表格/图片必需对象缺失时对应块转待校对或失败，不发布破图。DB与OSS不做分布式事务，未知写入、取消、超时及无引用候选进入可恢复清理；写入授权过期并满足迟到写入宽限后删除和复查，不能仅因任务取消就认定对象已擦除。内部接口沿用服务认证及幂等语义，任务/epoch冲突409，容量超限413，依赖503，无权或不存在404；详情不泄露存储路径。

**授权读取与页面展示。** 拟议GET /api/v1/sources/{sourceId}/revisions/{revisionId}/artifacts/{artifactId}/access返回artifactId、mediaType、width、height、expiresAt和短期只读URL；Java验证会话、来源授权/epoch、修订可访问、正式引用或当前用户可校对候选引用、artifact为available，再签发精确对象GET。候选引用须额外携带jobId并复核校对阶段。401/404/409/503及no-store沿用现有契约，签名URL不入日志、localStorage或持久正文。页面按阅读顺序显示图片、图注和结构表格，支持放大、原页定位、失败重试和过期后重新授权；没有图片描述时使用来源页/图号说明，不编造替代文本。表格按单元格文本及受控结构渲染，不注入引擎HTML。前端不在持久状态保存私人正文或授权URL。

短期直链在撤权后可能到期前仍可用，界面及验收必须承认这一窗口。默认访问TTL作为M7可配置值并受部署上限限制；需要即时撤销的读取使用Java受控流式代理，每次请求重新鉴权，不宣称OSS签名能即时撤销。浏览器已获得的内容无法远程收回。删除后禁止签发新URL，并禁止私人图片被公开缓存。

**索引与引用。** 纯图片无文字时不生成虚构文本向量；首版只索引质量合格的原图注及OCR，保留对应image block/artifact引用。视觉描述另设来源类型和质量规则，未核实默认排除。表格使用受控文本投影做Embedding，引用携带tableId/partId及行列范围并回查正式修订；向量库不存私有对象键、签名URL和图片二进制。LangChain Document metadata保留来源、修订、块类型、物理页、区域和artifact/table标识，Loader字段丢失必须失败或转待校对，不能静默降成普通文本后声称可精确引用。

**容量、保留与删除。** M7增加每派生图片字节/像素、每任务图片数/派生总字节、每用户派生存储、表格行列/单元格数及文本长度、访问TTL、临时保留和孤儿回收窗口；均为待验证配置，不把既有原件空间额度宣称覆盖派生件。派生对象登记先预留容量，核验后结算，清理确认后释放，重试不得重复扣除。达到上限明确 RESOURCE_LIMIT/待处理范围，不静默漏图或截表。

retention_class区分temporary/review/published：临时预处理和OCR载荷按恢复窗口清理；待校对图在校对/失败恢复期限内保留；被可访问正式修订引用的正文图/表格预览按修订生命周期保留。重建失败不能以可重建为由提前删除必要展示图。来源删除即时撤权，按M2删除任务清理所有修订引用、派生图、Python临时/候选、缓存及导出副本；多修订共享对象在最后有效引用移除后清理，跨来源复用若后续引入必须另建显式引用计数与授权规则。清理失败记录blocked及重试，不提前报告物理删除完成；备份恢复重放删除墓碑。

**迁移与验收。** Java新增artifact字段/引用表及块payload Schema，Python升级候选Schema；TXT/Markdown保持 source-processing-1，缺kind的历史块在读取适配为text，不重写旧摘要。新PDF任务显式协商v2，消费者不支持v2时禁止启用，不按v1忽略结构字段。configHash记录协议、规范文本投影、裁剪/OCR/表格规则和引擎版本；重试不得混用。停用v2停止新任务，旧修订仍需兼容读取；代码回退须保留v2读取能力，否则先关闭相关入口，不丢弃历史图表数据。

验收关联 AC-R9-01～05、AC-R10-01～04及R18，至少覆盖：扫描整页不重复插图、内嵌图/区域裁剪、旋转及裁剪框、文字重叠去重、无坐标转校对、纯图片不伪造描述；合并单元格/多级表头/跨页表/数字单位错误及超长分片；路径穿越、伪造图片和解码超限；上传响应丢失、OSS成功DB失败、重试容量幂等、取消/删除迟到写入；跨账号/跨修订读取、链接过期、直链撤权窗口及代理即时鉴权；历史修订共享与最后引用清理、临时保留及删除恢复。分别记录SDK真实样本、替身、数据库、OSS和浏览器证据，目前均未执行。

### M2.9 调度、并发、重试和清理参数

下列为建议实施初值，均需真实环境验证。需求额度、OCR时间及试用预算以需求第10节为主。
| 项目 | 初始设计 | 超时/超额行为 |
| --- | --- | --- |
| 直传与确认 | 每账号最多2个未终结上传，全局初值20个；确认GET流全局2、每账号1 | 429及Retry-After；数据库锁控制登记数，确认流使用运行槽 |
| 上传授权与确认 | PUT签名5分钟，确认截止为签名到期后5分钟；验证租约45秒、10秒心跳，取流硬上限30秒 | 租约失效停止读流和发布；确认过期转cleaning |
| 文本工作器 | 全局1，轮询1秒，每次领1项，队列最多10项、等待5分钟 | 超额429，排队到期failed/QUEUE_TIMEOUT，原文保留 |
| 执行租约 | 30秒、每10秒续租、每10秒扫描，文本执行窗口60秒 | 过期failed/WORKER_INTERRUPTED；只扫描stage=executing/finalizing |
| 内部HTTP | 连接2秒、普通查询10秒，传输独立30秒，状态轮询2秒退避至10秒 | 受理未知按原job/attempt查询，重投最多2次且不超过业务deadline |
| 候选对象清理 | 每分钟扫描，等待签名失效、确认截止及活跃租约退场，再加2分钟宽限，删除失败10秒起指数退避至10分钟 | 清理墓碑7天每小时复查迟到PUT；超过需求清理期限告警及blocked状态 |
| 原文健康 | 读取时核验，后台每小时最多100个对象HEAD | missing/corrupt独立更新，正文有效且仍授权可读 |
| 事件交付 | outbox短租约30秒，失败退避至10分钟 | 持续保留失败事件供重放，禁止静默丢弃撤销/删除事件 |
多实例确认槽按全局→用户顺序取得，失败释放已得槽。租约与登记绑定，发布前再次验证。单实例可用Semaphore限制确认流，数据库登记与业务锁仍负责状态一致性。配置变更记录版本，能力端点返回生效限制。
`content_runtime_slots`是运行设施表，字段slot_key VARCHAR(160) ASCII binary PK、holder_token P?、lease_until/heartbeat_at DATETIME(6)?，无通用自增id。上传和执行槽使用不同前缀，领取通过数据库时间CAS，token失效即失去发布权。`content_consumed_events`为消费者去重表，字段consumer VARCHAR(64)、event_id P、consumed_at DATETIME(6)，PK(consumer,event_id)，业务效果和去重记录同事务。登记reserved_bytes释放后写0，避免清理重试重复扣减；旧committed登记保留原对象引用事实。
INVALID_TEXT、EMPTY_TEXT、TEXT_TOO_LARGE、UNSUPPORTED_FORMAT、INPUT_CORRUPT为不可原样重试失败；WORKER_INTERRUPTED、STORAGE_UNAVAILABLE、TEMPORARY_ENGINE_ERROR在依赖恢复后可重试；超时需用户明确重试且受预算限制。显式重试请求新Idempotency-Key创建新job，原失败job保留，重复重试依据命令及active唯一键返回同新任务。源版本撤回、删除和账号关闭优先阻止执行。
### M2.10 索引发布、检索与引用定位

<a id="s3-text-retrieval"></a>

#### LangChain 迁移目标

Python AI 链路采用 LangChain 统一文档对象、通用切分、向量模型、模型调用和检索组合接口。先迁移现有 TXT/Markdown 的原件加载、解析和索引。Java 登记 OSS 原件并分派持久解析任务，Python 通过 M2.8 限时授权读取原件，依据核验后的媒体类型选择 LangChain Loader 并产出候选。TXT/Markdown 走保留源标记的严格 UTF-8 文本加载器。PDF 集成调用 S2 的 MinerU 公共 API，将页、块和区域映射到同一候选协议。其他格式可接入各自的加载器。Java 校验并发布正式修订，阅读与索引共同消费该修订。历史修订可以直接用于索引。浏览器业务接口沿用现有契约，内部新增的远程解析交互按 M2.8 实施。项目保留结构约束、码点校验、任务持久化、授权和引用发布。向量化沿用批次检查点及用量账本，Chroma 沿用预计算向量和距离契约。项目处于开发阶段，LangChain 链路接通后直接移除被替代的加载、解析和索引执行代码，统一使用新路径。索引语义改变时使用新 profile 重建开发测试索引。S6 使用 LangChain 模型与结构化输出接口，复杂流程由 LangGraph 编排。TXT/Markdown 加载、解析发布及索引检索已接入，PDF/MinerU 和真实服务验收待执行。文本任务由 Java 后台调度，Python 持久化限时解析候选以便恢复丢失响应。Alembic 0004 创建候选表，Flyway V12 自动重新登记活动修订的索引请求。[迁移教程](M2/M2_LangChain文档与检索迁移.md)

#### S3 首片范围与当前状态

本节是 S3 文本索引的权威设计，覆盖 TXT/Markdown→自动建索引→集合内向量检索→精确引用→撤销与清理。文本首片代码已落地，实际数据模型收敛、运行方式与证据见教程第0节；目标协议仍按下文设计演进，不能把未实施增强当作现有能力。实施步骤见[索引检索与引用教程](M2/M2_索引检索与引用.md)。本轮Java已新增任务/活动头/检索/引用及撤销门禁，searchable由有效活动索引决定；Python 索引执行器提供处理能力。PDF/OCR 不作为本片前置，未来复用 locator 的 pageRegion 分支，低质量页须先经过 S2 的质量门禁。

正式解析发布事务同时写入 outbox `content.parsing.published`，后台消费者在配置、外部处理授权及预算有效时自动创建或复用 `text-default-v1` 索引任务。普通用户不需要点击“构建索引”；上传前说明外部处理用途，必要授权在首次启用或供应商/用途变化时取得，不逐文件重复确认。授权未取得时保留可阅读正文，显示“需要授权后才能搜索”。读取、刷新、打开引用不触发 Embedding。B 的定义沿用 M2.6.2，公开路径统一带 `/api/v1`。普通搜索会调用查询 Embedding，页面提交前说明外部处理，空白查询和空授权范围在本地拒绝，不发送供应商。

#### 分块与模型配置

首版采用“结构优先切分＋父子片段检索＋按需相邻窗口扩展”，取消固定字符长度与固定重叠窗口作为默认策略。先按 ordinal 和连续码点范围还原正式解析正文，验证各块范围/摘要；已有最多2000码点的存储块只承担持久化，不作为语义边界。还原不改换行、空白或字符，保留全文绝对位置到多个原始block的映射。不重新解码原件、不生成或改写原文。

Markdown按标题层级构建章节树，段落、列表项、围栏代码、表格作为结构单元；TXT先识别空行段落及可靠章节标记，无可靠标记则退到段落和句子。不得用单纯正则把代码内部标点当句子边界。相邻的代码/结果表与同节紧邻解释构成优先保留的示例组；这是结构启发式，不声称能自动识别所有语义关系。标题路径作为独立元数据或带来源标识的向量输入前缀，前缀不混入可引用原文范围。

父级代表一个有界小节或教学示例，子片段用于匹配问题；章节过长时按结构单元组合成多个有界父级，不默认将整章送给检索消费者。默认一个完整段落/列表项/代码块/表格或示例组为一个子片段，不为了填满长度而合并无关段落，不预先生成大量重叠向量。子/父长度按模型token限额控制，建议子片段上限768 tokens、父级扩展上限2048 tokens，并受真实模型限制收紧；这些是待测安全上限，不是固定切分目标。超长单元递归沿段落→句子边界拆分；SQL/代码先沿解析器可确认的完整语句/顶层结构拆分，表格按行组保留标题映射。仍不可拆的超长原子单元仅最后沿token安全的码点边界兜底，标记 boundaryTruncated=true 与缺少的前后上下文，不能宣称语义完整。没有可靠token计数或供应商限制配置时不启动该profile。

chunkId=SHA256(UTF8(JSON([revisionId,kind,startCodePoint,endCodePoint,chunkConfigHash])))，JSON无额外空白、数组顺序固定，全文范围均为码点左闭右开，不再把单个blockId作为chunk身份；跨存储块的chunk用blockSpans数组保存每个blockId与块内交集。parentId、sectionPath、unitKind、boundaryTruncated和textSha256随不可变清单保存，按全文起点/终点排序；父级与子级均带可验证范围，向量只写子级，父级只存定位不另存正文。TXT/Markdown引用对应正式规范正文而非原字节位置；未来PDF/OCR以页/区域和跨度数组扩展，低质量单元仍需质量门禁。首版最多5000子片段，超限明确失败，不截断文档。

查询先按子片段召回并按来源/修订/父级与重叠范围去重。Java核验候选及授权后，优先返回包含命中点且在2048-token预算内的父级；父级过大时以命中单元为中心，前后各最多扩展一个完整结构单元，同节、同修订、同授权范围且总token不超限。窗口不跨章节边界，也不跨越被排除的低质量范围，不为了扩展再次做Embedding。多命中窗口合并后再受响应总量约束（默认最多8192 tokens、仍受响应字节限制），超出部分返回contextTruncated与可继续读取定位。exactMatchLocator和contextLocator分别表达命中与补充范围；补充上下文不冒充直接命中证据，点击引用保留原子片段身份。

分块配置指纹包含结构解析器/版本、标题识别规则、示例分组、token计数器/版本、子父上限、超长递归规则与兜底策略。相邻扩展是查询策略，单独记录contextPolicyVersion，调整该策略不要求重建子片段向量。暂不使用大模型或额外Embedding判定边界；如后续独立检索样例证明确有收益，再比较引入成本。

沿用公开配置键 `OPENAI_API_BASE`、`OPENAI_API_KEY`、`EMBEDDING_MODEL` 的含义；仅配置键存在，供应商现已确定为阿里云百炼兼容接口，模型/API Key按用户要求留空；实际维度和模型限额仍须随选型确认；按用户要求不再配置Embedding单价。实施时从受保护运行配置读取，不为查证展示密钥。必须以供应商官方 Embedding 文档确认认证、批量/token 限制、返回顺序与用量，再固定适配器；不假设所有 OpenAI 兼容地址都支持 Embedding。部署配置显式启用向外部发送资料片段及查询的能力；启用前 UI 说明数据用途和供应商。

`embeddingConfigHash` 覆盖供应商配置标识、模型及版本标识、维度、距离度量、输入类型/前缀和归一化策略，不覆盖密钥。模型/维度改变创建新 profile 并重建，不自动 fallback。文档默认 cosine；索引和查询使用相同 profile。适配器验证数量、index 重排、有限数值、维度和非零向量；按供应商 token 限制拆批，结构切分及超长兜底后的单 chunk 仍超限则失败，不由Embedding适配器静默截断。首版最多 32 条/批且受实际 token 上限二次约束。

按用户2026-11-29要求，S3构建和查询均不再要求Embedding单价，不执行人民币预占、估算结算或金额额度拦截。调用ID、模型配置及实际usage仍可追溯；缺用量为unknown，价格/预占/费用未知保留NULL而不是0。模型/Key缺失或外部处理未允许仍暂停；队列、输入、并发、执行期限和重试限制继续生效。历史调用金额不改写，完整AI费用治理留M7。

#### 表与持久任务补充

以下细化替代 M2.4 中索引表同名字段的简写约束；不改已执行迁移。现有数据库使用 BIGINT 内部主键及 UUID public_id，新表沿用这一事实，对外只传公开 ID。首次实施时按当时 Flyway 最大编号追加迁移，不预占 V10。

| 对象 | 必要字段/约束 | 写入边界 |
| --- | --- | --- |
| `content_index_builds` | id/public_id、owner、version_id、revision_id、两类 config_hash、state、manifest_hash?、chunk_count、retry_of?、generation、row_version、failure_code?、created_at/updated_at；UNIQUE(version_id,generation)；来源/修订复合关联及 owner 一致性检查 | Java 唯一写入；state=queued/building/ready/failed/revoked；同配置允许新 generation 重建，取消映射 revoked 并记录原因 |
| `content_index_heads` | version_id 唯一、revision_id、build_id、row_version；复合 FK 验证 build 同属快照/修订 | Java 在来源根锁下切换；撤销同事务移除头 |
| `content_index_attempts` | build_id、attempt、lease_token、lease_until、input_hash、physical_index_ref、state、failure_code?、deadline；UNIQUE(build_id,attempt) | Java 发放执行租约，物理名包含 buildId/attempt，失效工作器只能写隔离候选 |
| `content_index_commands` | owner、operation、idempotency_key、request_hash、build_id；UNIQUE(owner,operation,idempotency_key) | 命令及 build 同事务；同 key 异体409；来源锁下避免重复活跃构建 |
| Python `index_tasks` / `index_chunks` | task 身份 UNIQUE(buildId,attempt)、输入/结果 hash、状态/租约；chunk 以(taskId,chunkId)唯一，含父子关系、结构类型、多block跨度、定位及摘要；父级不向量化，不存学习者姓名 | Python 复用现有 MySQL 8 实例中的独立数据库 learnweave_ai，专用账号仅访问该库；Chroma 只存向量及必要 ID，不存正文；Java/Python 禁止互读写对方业务表 |
| Java 调用账本与清理步骤 | 调用 ID、任务/检索关联、供应商请求 ID?、usage?/unknown、调用状态；历史金额可保留，新调用金额NULL；清理记录 build/attempt 引用及重试时间 | 普通日志无输入正文；删除清理覆盖 Python 清单、候选和向量，保留无正文的必要结算记录 |

Java 是任务与授权事实源；Python 的独立执行库状态只用于执行恢复。Python API 与 worker 连接同一 learnweave_ai 库，Java 仍通过内部 HTTP 交互，不做跨库 JOIN、外键或共同事务。同实例复用数据库运维能力，不代表故障隔离，也不需要另部署 MySQL 实例。Python 使用独立 Alembic 迁移历史，运行账号仅授予本库必要 DML，迁移账号单独授予本库 DDL，均无 Java 业务库权限；凭据通过受保护配置注入。本轮不创建数据库、账号或迁移文件。任务以短事务条件领取，执行租约/CAS 防止重复领取，事务中不调用 Embedding/Chroma；先单构建 worker，后续增 worker 不需要因更换数据库重新迁移执行数据。备份覆盖该库的任务、清单及调用关联；恢复后先与 Java 当前任务/撤销状态对账，失效尝试不可继续或重新发布。租约建议 60 秒、20 秒续租，全局先 1 个构建 worker，等待队列 10 项、排队期限 5 分钟、构建总期限 10 分钟。连接超时2秒、Embedding单次30秒，瞬态网络/429/5xx最多额外2次指数退避且尊重 Retry-After 和总期限；4xx、非法向量不原样重试。所有参数是待实测初值。构建进入失败终态后，用户可点“重试”创建新 build 并保留 retryOf；重复命令返回同一 build。相同配置已有 ready 返回200；已有活跃返回200；仅管理员维护命令的 `rebuild=true` 允许同配置新 generation，仍只容许快照一个活跃构建。

Java 领取任务时持久登记 attempt 与授权 manifest，再在事务外受理 Python 任务。manifest 固定 sourceId/sourceVersionId/parsingRevisionId/epoch、buildId/attempt、inputHash、两类配置及正文摘要；短期读取凭据只经 Authorization 传递，有效期5分钟，绑定任务和服务身份。Python只允许访问部署配置的 Java 地址，不跟随任意回调 URL。服务密钥支持轮换，生产 TLS；本地仅 loopback。超时先按 buildId/attempt 查询，重投相同输入幂等，异体409。

结果只返回 taskId、manifestHash、chunkCount、配置指纹、维度和物理引用，不由 Python 更新业务头。Java 在事务外拉取有大小上限的完整 chunk 清单并验证逐块范围、正文摘要、覆盖及计数；规范 JSON 使用现有摘要规则，hash 不含凭据。发布事务按现有删除锁序取得来源根、快照、build/attempt、head，重验 owner/epoch、活动解析、当前有效租约/attempt、配置和代次。仅当前获准 generation 可 CAS 切头；旧结果不能覆盖。重复同摘要返回既有成功，异摘要409。清单校验依据内容摘要冻结，事务内不调用 Python/Chroma。

#### 检索、引用与清理

每个 attempt 建独立 Chroma collection，显式 `embedding_function=None`，由 Python 传 embeddings 并以 cosine 查询；不把 Java 集合误当 Chroma collection。元数据只保存 chunkId、build/attempt、来源及修订等公开 ID。单个索引查询后跨同 profile 的构建按 distance 升序合并、重叠区间去重，再取 topK；混合 profile 返回409要求完成迁移，不混排不可比分数。

Java 从当前集合关联生成短期检索 manifest，固定主体、集合版本/成员摘要、来源 epoch 与活动 head；首版最多100个就绪来源，超限422且不静默截取。topK默认5、最大20，query最多1000码点，不做全文或联网兜底。没有可用索引返回200空结果及 notIndexed 数量，且不调用 Embedding；部分就绪允许检索，响应含未就绪来源计数。Chroma/Embedding不可用返回503，不伪装成无结果。

Python只回候选 chunkId、buildId/attempt、distance，不回正文。Java通过受服务身份保护的 chunk 解析接口取定位，在事务外读取不可变解析片段并校验 chunk 摘要；最终在来源根锁/集合锁下短事务重验成员、epoch、head及权限后组装响应。集合已删404；成员/索引变化使本次检索409 `SEARCH_SCOPE_CHANGED`，由用户重试，不偷偷再次计费。撤销提交早于最终门禁必拒绝；门禁之后已发送的字节无法追回。首版无查询/正文结果缓存。

补充公开接口：POST `/collections/{id}/search`、GET `B/parsing-revisions/{revisionId}/chunks/{chunkId}?buildId=...`、POST `B/index-builds/{buildId}/retry`，详情沿用 `indexing` 字符串并新增可空 `indexBuild`，不把旧字段改成对象。引用返回exactMatchLocator、contextLocator、blockSpans、parentId、contextTruncated、原始块及上下文；前端按 Unicode 码点映射显示，禁止按 UTF-16 下标直接截 emoji。历史 build 在来源仍授权、旧修订/清单仍保留时可定位，标记 isCurrent=false；已清理410且不回正文，来源无权/撤销统一404。原件暂不可用不妨碍有效解析引用，但必须显示未知/不可用状态。

来源撤销事务移除head、撤销活跃任务并登记所有历史 attempt 清理步骤，之后异步删除 collection、Python chunk 清单和候选；Chroma权限与Java业务身份分离，仅Python可访问。失效 worker 可能晚写，清理须等待执行硬期限与凭据失效后再次删除，并保留墓碑拒绝重建；未完成此复查不能结清。索引构建失败、切头后旧索引和重启遗留 collection 也进入可恢复清理，不依赖一次临时请求。当前 head 保留；非活动 build 默认24小时后清理（设计值，保留前先检查正式资源依赖，S6接入时必须补依赖登记），历史引用被清理应显示失效，不自动改绑。来源删除优先于保留策略，24小时清理目标按需求记录实测。无法核实供应商是否保留 Embedding 输入时须列为外部数据保留未知，不宣称全量擦除。

解析事件消费以 sourceVersionId/parsingRevisionId/profile 指纹作为自动命令幂等身份，重复投递只返回已有任务；来源根锁与命令/build同事务，不能重复预占。发布事务不访问外部服务，也不因索引不可用回滚解析。配置缺失或授权缺失时持久记录 blockedReason/nextCheckAt，来源显示“暂时无法搜索”及原因；配置/授权变更后由后台限速恢复，队列满时延迟再调度，不丢事件、不无限快速重试。执行失败则保留终态供用户重试，后台不得无限创建新收费任务。blocked属于调度记录状态，不混入build执行状态。

迁移只建表；启用时先按授权及预算约束为旧的有效文本解析登记限速补齐任务，不因查看旧资料才构建，也不无预算全量回填。启用顺序为隔离迁移→服务认证/替身测试→真实 Chroma→受预算约束的小样本付费验收→启用自动消费者及前端状态；付费验收须符合外部发送配置及任务边界。回退先关构建/搜索入口、撤销在途租约并清理候选，保留文本读取；不 drop 新表、不改旧 Flyway、不将清理失败伪装完成。Chroma与Python状态仅属派生数据，丢失后先令head不可用，再由管理员按预算受控恢复，不因用户打开页面触发重复付费重建。
### M2.11 网页接入与手动同步流程

WebSourceService规范化https URL，清理fragment、保留有语义查询参数，允许域名由部署配置白名单控制。抓取执行器在每次DNS解析、连接及重定向前验证目标IP为公网，拒绝loopback、私网、链路本地、组播、云元数据及IPv4映射绕过；实际连接固定到已校验IP并保持正确TLS域名验证。最多3次重定向，仍限制同允许站点，跳站需另行选定并通过允许规则。受控出口代理也执行相同网络边界。
请求不携带学习者Cookie、Authorization或源站登录态，遵循站点访问许可，使用独立User-Agent，单页/批次限制和抓取时限引用需求10.3。响应读取按实际解压后字节数限额，拒绝解压炸弹及非允许媒体类型，正文去脚本、样式、导航等噪声后生成候选块，原始响应保存私有快照。URL中的用户信息拒绝，日志只记录请求ID和允许站点分类。
首次抓取成功按文件接入相同对象/额度/任务事务登记，kind=web。手动同步固定当前source行版本和内容摘要作为基线，使用ETag/Last-Modified条件请求但仍按实际内容hash确认变更。304或相同内容返回unchanged；内容变化生成候选快照及解析，展示差异后用户确认才建立独立source，不覆盖旧来源或替换集合关联。基线已变返回409，抓取失败继续保留旧来源和旧索引。自动定时同步未来沿用相同命令及确认策略，授权未开启时仅提供手动入口。
### M2.12 目录、知识关系、题库和共享发布

平台目录由管理员维护，用户来源可标领域/知识点并建立私有单元草案。单元保存学习目标及引用内容，学习顺序和进度由M3另存。发布前锁领域/单元根对象，验证所有知识点属于同一领域、prerequisite无环、引用版本可用、正文Schema有效、依赖许可允许对应受众。并发图修改用domain.rowVersion串行化，发布后新编辑建立新revision，原路线保持旧revision。
公开目录只投影已发布的领域/知识点元数据，内容正文、来源、单元、题目和资源仍逐项检查publication/grant。domain/knowledge每次变更保存catalog snapshot，发布后的code稳定，名称/描述/关系修改通过新rowVersion快照留痕，历史上下文固定snapshotId。目录撤回停止作为新推荐入口，历史材料阅读按其自身许可判断，来源撤销另按权限门禁处理。
题库导入格式`question-import-1`包括clientItemId、kind、stem、options、privateAnswer、rubric、knowledgeIds、sourceRefs和gradingKind。JSON只接受定义字段，单次导入最多100题、文件5 MiB为增强功能建议初值。预览逐项返回路径化错误、规范化题干和重复摘要，答案仅导入所有者可见且按敏感内容处理。确认选定有效行后逐行短事务写question/revision/answer/knowledge及item结果。UNIQUE(batchId,clientItemId)与题目内容摘要匹配防重，重复内容提示复用/显式新版本，禁止偷偷覆盖旧题。
题目reviewState为unreviewed/reviewed/rejected，发布需结构、答案完整、来源/许可及评分方式校验，SQL题的参考答案和数据集由隔离评测器验证，失配则拒绝发布。M2提供正式版本及隐藏负载的受控接口，M4另存题目是否暴露、是否辅助、题集用途和独立验证资格。导入或普通发布不会自动赋予独立验证资格。
共享以publication固定来源/单元/资源/题目版本。作者声明用途及再分发许可；平台正式推荐需管理员审核，明确指定用户的私有分享也校验依赖权限和共享范围。许可不允许转授权的来源只能在原受众内引用。读者通过grant获取内容使用权，个人路线/进度保持独立，复制模板时M3建立新对象并保存模板版本。
撤回publication或grant时锁publication根行并递增epoch，写撤销记录和outbox。通过受影响的grant生成的私人衍生正文也进入依赖清理；相同内容存在其他有效独立许可时先重新验证并重建授权链，避免凭失效grant继续读取。内容更新只创建新发布，旧发布可标outdated并提示差异，撤回后任何版本入口仍执行当前授权。
### M2.13 删除、导出、备份与跨模块事件

<a id="source-deletion-slice"></a>
**2026-11-27 Java文本切片实施边界：** `SourceController`、`CollectionSourceController` / `SourceDeletionServiceImpl`、`SourceDeletionMapper` 与 V6 已落地成员移除、删除预览、确认撤销、持久清理及重试。该切片只清理当前Java持有的集合关联、处理任务、解析修订/块与原件；索引、路线、笔记、生成资源、导出和备份重放尚未接入，预览以 `unavailableScopes` 明示，不能把当前任务 succeeded 当作全平台R18验收。以下跨模块事件、撤销清单及备份方案仍为目标设计，未因本切片生成虚构消费者或空成功回执。接口与逐文件实现见[删除与重新导入教程](M2/M2_来源删除与重新导入.md)。

当前接口均取登录身份，使用既有Origin/CSRF门禁和no-store：`DELETE /api/v1/collections/{collectionId}/source-links/{linkId}`只移除一个关联；`GET /api/v1/sources/{sourceId}/deletion-preview`返回影响摘要与impactVersion；`POST /api/v1/sources/{sourceId}/deletions`携带impactVersion确认，202表示已撤销且清理未完成；`GET /api/v1/sources/{sourceId}/deletions/{deletionId}`查询；相同路径追加`/retry`以POST空对象恢复blocked任务。外人和失效来源正文404；影响变化409；确认丢失响应后重发返回同一deletionId。前端调用方已接入`CollectionSourcesPage.vue`；浏览器及真实OSS端到端联调仍待执行。

当前来源为active→deleting→deleted；删除任务为queued/running/blocked/succeeded，stage为database/original/done。数据库清理先断活动解析指针，再删块、修订、任务重试关联、任务、规范接入映射与唯一快照。仍有其他来源引用同一原件时保留原件及额度；最后一个引用移除时将原件标记deleting，阻止去重接入的新引用，持久化OSS清理计划。签名上传的确认窗口加2分钟宽限后再执行幂等删除，事务外OSS调用成功后才移除hash映射并退额度；原登记交回已有候选清理器复查迟到PUT。删除墓碑保留不含正文的来源ID、epoch和任务分类。不能回滚已物理清理的数据。

当前调度每5秒领取一项、租约90秒，失败一分钟后重试，累计attempt达到5后失败转blocked，用户重试重置attempt但保留同一任务；进程中断由过期租约重新领取。时间显式以UTC写入，避免数据库会话时区使队列推迟。该参数是本切片实施初值；未验证24小时清理告警、生产多实例与备份恢复。源码级测试和真实MySQL/OSS替身证据见教程，真实OSS与浏览器待执行。

删除影响预览聚合集合关联、唯一原件快照、单元/资源、路线、笔记、活跃任务及索引，生成impactVersion，摘要覆盖依赖ID及根对象版本。用户确认后事务按账号→usage→source→快照→任务→删除记录锁定，重算影响摘要，匹配才置deleting、增epoch、撤销授权、取消活跃任务、记录revocation及outbox、创建deletionJob。此刻后续读取返回404，删除任务仍可由原owner查询。
清理步骤记录原对象、解析与页候选、渲染图、OCR中间件、索引、缓存、生成输入/候选/回答/资源及导出副本的逐项结果。M3/M4/M5保留无私人正文的必要证据ID和失效说明，复制片段及选段需擦除。原对象只在全部正式版本引用已撤销后转deleting，阻止新引用，OSS删除幂等确认后置deleted并清理key/hash映射。删除失败返回清理中或blocked，按需求24小时活跃副本期限告警，成功状态需所有负责方确认。
| 事件 | 必要负载 | 消费方及幂等效果 |
| --- | --- | --- |
| content.source.received | eventId/sourceId/versionId/owner/epoch | M7观测接收，后台处理直接查询持久任务 |
| content.parsing.published | versionId/revisionId/resultHash/coverage/epoch | M6建立指定索引，M3展示可用版本提醒 |
| content.publication.revoked | publicationId/grantId?/epoch/revocationId | M3/M6停止新使用并清理受影响派生副本 |
| content.source.deletion.requested | deletionId/sourceId/epoch/revocationId | M3～M7按依赖清理并回报步骤，重复eventId只应用一次 |
| content.index.ready | buildId/versionId/revisionId/epoch | M6切检索入口，业务详情可查询新能力 |
同Java库消费者可在应用内同事务完成即时门禁，异步事件采用outbox；跨服务采用至少一次投递和消费者`content_consumed_events(consumer,event_id)`复合唯一键去重。事件payload只含必要标识、版本和错误分类。发送成功但确认丢失可重发，consumer持久幂等记录和业务更新同事务提交。
导出任务冻结对象版本列表，每次分批读取和交付前再核验权限及撤销epoch。包内Markdown/JSON格式和备份、审计保留沿用需求10.8。原文件按用户选择及许可单独受控导出，临时ZIP属于敏感副本，限时读取、一次授权并跟随删除清理。恢复时在隔离环境加载MySQL和OSS一致备份，先重放备份之后的revocation清单，再清理旧正文/索引，验证越权负例后开放服务。数据恢复目标按需求10.7测量。
### M2.14 关键并发、失败与事务边界

同一操作只锁涉及对象。当前Java文件路径按账号→usage→集合（涉及集合时）→来源授权根→快照→任务→修订/关联顺序；结果发布不涉及账号/usage，按来源根→任务。清理不依赖账号active状态，按usage→来源根→删除任务。此顺序与接入去重共用usage串行化，禁止删除先持来源根再反向等待usage。目标多对象路径的账号、同层来源/发布授权根分别排序，并在其依赖落地前验证全链锁序。source即授权根只锁一次；新文件接入按usage锁和canonical内容映射完成去重。发布授权、grant撤销及依赖应用共同锁其publication根，依赖所涉所有根在事务开始前解析并按统一顺序加锁，事务内重验根集合和epoch。跨M2/M3资源应用沿用授权根先行规则，数据库事务内执行所需模块方法。
| 竞争或故障 | 明确裁决 |
| --- | --- |
| 同账号同文件并发上传 | usage行串行化额度，hash/admission/link/job唯一键兜底，失败候选进入清理 |
| 重试与原worker迟到结果 | 新job/attempt及token检查隔离旧结果，原任务终态稳定 |
| 取消与成功同时提交 | 锁任务CAS，先提交终态生效；成功先提交返回409取消失败，取消先提交拒绝结果 |
| 两次人工校正同一页 | review.rowVersion和baseCandidateHash检测冲突，保留胜出内容，返回当前版本 |
| 新解析与索引完成交错 | build固定revision，只有仍适用的解析CAS切head；历史索引不冒充最新 |
| 删除与发布/生成应用交错 | 共同来源授权根锁与epoch复核决定先后，删除先提交则禁止新发布/应用 |
| OSS成功但SQL回滚/响应丢失 | 回滚候选由登记回收；提交未知先查询登记/命令，已committed返回原结果 |
| 网页抓取/OCR/AI服务失联 | 原文和已有正式结果保留，任务有分类失败及显式恢复入口 |
| outbox投递失败 | 业务授权门禁已生效，异步清理继续退避和告警，记录每步未确认状态 |
| 新版本过期或许可被撤销 | 应用前重验依赖与预期版本，409或superseded，原始候选按保留策略清理 |
### M2.15 安全、运行观测与页面行为

全部文件、网页文本、题目和模型候选作为不可信输入，经过大小、Schema、归属、版本和用途验证。内容读取与模型调用分开授权，私有原文按任务所需片段最小化传输。下载头防脚本执行，HTML/Markdown显示时按安全渲染规则处理，抓取与解析进程限制网络、内存、磁盘和执行时间。业务数据库及隔离SQL评测实例分别配置账号与网络。
普通日志只包含requestId、公开任务/事件ID、阶段、耗时、分类错误及结果码，禁止原始文件名、URL查询串、正文、答案、凭据、签名URL和哈希。指标包括上传接收/拒绝数量、临时空间、reserved/used、队列年龄、租约失联、页失败/待校对、清理积压、索引延迟、重复应用拦截和实际费用。超过清理期限、恢复目标或依赖故障产生告警，指标目标以需求Q1～Q8和第10节为准。
资料页面显示接收、处理、校对、索引分别状态，保留jobId后刷新可恢复。原件接收成功后处理失败显示失败原因与可重试性；索引失败仍可打开有效正文。文件内容修改按删除旧来源并重新上传处理，不做原件版本差异或切换；删除前展示依赖影响，提交后展示清理进度。表单失败保留输入，列表与创建错误独立呈现，字段错误及失败恢复按AC-R2-04～06验收。普通读取不触发新付费任务。
### M2.16 迁移、兼容和回退

现有集合表id为有符号BIGINT，追加关系表引用时保持其目标列类型，新的无符号id约定只用于全新表。账号公开ID长度和排序规则沿用V1，新增复合FK在迁移时逐项验证类型兼容。现有名称允许同名，name按Unicode码点校验，SQL使用utf8mb4。现有创建/列表的`IDENTITY_UNAVAILABLE`错误码保持兼容，新增内容端点采用本节CONTENT_UNAVAILABLE分类。
现行文本导入只创建来源的首个原件快照；本次产品决定不提供同一来源的原件更新、历史列表、激活或回滚。现有V4表结构允许同一source有多个version_number；V6已追加`UNIQUE(source_id)`与`CHECK(version_number=1)`明确一对一不变量。迁移通过约束检查实际数据，对每个source至多一行且version_number=1的记录才建立约束。若发现多行或非1编号，迁移阻止继续并保留原记录，先补独立数据处理方案，不合并或删除历史。保留现有`sourceVersionId`、兼容的current/selected字段及处理接口路径，它们继续指向该来源唯一快照。单快照约束迁移失败时保留原数据，必要时由维护操作移除新增约束。V6还包含删除门禁；一旦存在删除墓碑，不得切回不识别lifecycle的旧应用。回退必须停止新写与清理、保留墓碑并使用兼容门禁的版本，不能删除来源、原件、解析结果或历史引用来处理迁移问题。
新表和连接会话采用UTC，JDBC明确connectionTimeZone=UTC及forceConnectionTimeZoneToSession=true，Java时间转换使用Instant/UTC。现有DATETIME记录先核对实际写入实现和环境时间语义，确认有时区偏移的数据按有记录的迁移转换，时间语义不明的历史数据保留原值及来源标记，禁止仅更改连接时区后宣称已完成历史时间迁移。
教程0.6的存储读取和DTO覆盖文本本地执行。接入实现时按本节统一storage的有界读取及摘要核验、阶段及reviewDeadline字段、完整结果quality/coverage/hash和租约身份，保留UTF-8算法作为首个处理器。PDF等格式的单文件额度由能力配置按mediaType解析，原件读取可流式传输，文本profile也读取版本化有效配置，不保留20 MiB业务常量。
每个功能上线前生成并核对OpenAPI、Schema、迁移和适用测试，数据库修改采用可并存的追加字段/新表；发布开关按files/text/pdf/web/index/questions/sharing分别控制，能力端点反映实际已注册处理器。当前启动Java直接连接MySQL/Redis/私有OSS，M2使用受控OSS原文存储。依赖版本在构建文件锁定，PDF执行器语言包和引擎模型随配置记录摘要。
### M2.17 设计覆盖与验证矩阵

以下是编码阶段的验证设计，实际结果均为未执行。每项记录实现提交、环境、配置/样本版本、命令、预期/实际结果及原始证据路径。
| 需求与验收 | 设计覆盖 | 验证数据及可观察断言 |
| --- | --- | --- |
| AC-R2-01～06 | M2.4、M2.6、M2.15 | A/B/admin、空集合、非法名称、未知owner、列表失败、键盘焦点，DTO无内部id |
| AC-R9-06/07 | M2.7/8、接入子设计 | TXT/MD、BOM、CRLF、emoji、非法UTF-8、NUL、空白、伪装PDF及错配version/job；原文保留且失败可解释 |
| AC-R9-08/09 | M2.7/9/14 | 同文件并发去重、空间临界、跨集合、不同字节形成独立source、PUT未知、SQL回滚、响应丢失、重启、旧token、迟到PUT；used/reserved准确且正式文件不误删 |
| AC-R9-10；R18 | M2.13/14/16 | 删除影响变化、确认后立即拒绝旧source读取、异步清理OSS/解析/索引/派生依赖，再导入不同字节形成新source；新旧引用不互相改绑 |
| AC-R9-01～05 | M2.8、PDF处理边界 | 文本/扫描/混合PDF、旋转中英文、图片、空白模糊页、SQL/表格，人工标注页/区域及质量；页恢复不混配置，待校对内容不入正式依据 |
| R12 | M2.11 | 允许HTTPS、重定向、DNS重绑定、内网IPv6、超量/压缩、304/变化/失败/过期确认；同步失败保留现有来源，确认变化后新增source |
| R2目录与知识关系 | M2.12 | 自环、前置环、跨领域引用、并发图修改、无许可依赖、版本切换，正式目录可追溯且个人进度独立 |
| R13增强 | M2.6/12 | 100题/大小边界、逐行字段错误、答案不完整、重复确认、SQL参考答案失败、隐藏答案越权；M4独立资格不被导入自动赋予 |
| R16增强及核心示例 | M2.3/12 | 授权示例、指定用户、无再分发许可、共享撤回、衍生资源及模板复制，个人笔记/答案/会话隔离 |
| AC-R19-01～08 | 资源生命周期、M2.10/13/14 | 固定来源/解析/索引快照，生成后保存、补救、版本冲突、权限撤销及重复应用；原始质量分与失败分母保留 |
| R18 | M2.13 | 删除影响变化、删除与上传/应用并发、临时ZIP、原对象/渲染/OCR/索引/问答清理、失败重试，恢复后墓碑重放无私人正文复活 |
| R17候选 | M2.12、资源正文协议 | 草案基线、块定位、并发修订、发布依赖；富交互类型启用时另增Schema兼容与客户端测试 |
| Q1～Q8 | M2.9/14/15/16 | 普通接口混合压测、解析资源峰值、授权负例、任务恢复、真实费用/质量抽检、备份恢复和第二设备使用，目标与实测分别报告 |
本设计的功能边界和处理规则作为编码依据。待交付物为可执行OpenAPI/JSON Schema、Flyway/Alembic迁移、实现及测试、标注文档样本、OCR引擎实测选择、部署配置和恢复演练证据；这些交付物随实现验证，任何目标值均不得写成已达到的结果。
<a id="text-source-import"></a>
## M2 通用资料接入与处理子设计（待实现、待验证）

本节属于[M2模块详细设计](#m2-detail-design)，集中解释文件接入主链。字段、扩展接口、全局事务锁序及处理协议以M2.4～M2.14的完整定义为准。
### 1. 当前范围与长期边界

本设计支撑 R2/R9，当前交付 UTF-8 TXT/Markdown；PDF、图片、OCR 和 Python 处理服务暂不实现、不开放上传。保留 `text-source-import` 锚点兼容已有链接，但接入模型不再以文本为中心。PDF 文本提取本身不一定需要模型；当前推迟是交付范围选择，不是把所有 PDF 处理等同于 AI。
已确认原文件保存在阿里云 OSS 私有 Bucket，Java 从 IDE/Maven 启动。MySQL 保存权限、来源/版本、接入登记、处理任务、解析结果和额度；Java M2 是这些正式业务数据唯一写入方。Python 后续执行解析/OCR，不能直接更新来源权限、业务状态或正式版本。
当前需要实现稳定的接入、任务及解析结果边界，但不预建消息队列、复杂插件平台或未使用的 PDF 执行器。新增格式通常增加校验策略、处理器、配置和测试，既有上传路径、OSS 生命周期和消费者协议应继续可用；真正不兼容变更必须版本化迁移，不承诺永远不改代码。
### 2. 调用链与组件职责

通用接入链：`浏览器 → SourceUploadController申请授权 → SourceImportService → SourceFileStorage签名`，随后 `浏览器 → 私有OSS PUT`，最后 `浏览器 → SourceUploadController确认 → SourceImportService → SourceFileStorage有界读取 / SourceAcceptancePolicy → 接入事务 → SourceMapper`。
- Controller 处理登记、查询和确认的 JSON 请求；登记和确认各自限制容量，文件字节由 OSS 接收。
- SourceImportService 编排接收、私有对象核验和来源登记，不调用文本解码器、OCR 或模型。
 - SourceAcceptancePolicy 依据启用能力检查文件名、实际字节数、媒体类型/签名及支持情况。TXT/Markdown 格式规则是策略分支；PDF 未启用时返回415，不能仅因扩展名在未来支持列表就接收。
- SourceFileStorage/OssSourceFileStorage 只管理私有对象，不知道正文、解析页数或知识点。
- SourceImportServiceImpl 在OSS操作完成后用TransactionTemplate执行短接入事务，提交来源唯一快照、集合关联、额度和处理任务；不新增SourceAdmissionService，不要求正文同时存在。
统一处理链：`SourceProcessingDispatcher → SourceProcessorRegistry → SourceProcessor → SourceProcessingResultService`。
当前注册 `Utf8TextProcessor`，运行在 Java 后台执行器；后续注册 `PythonDocumentProcessor` 适配器，调用 Python 文档服务。Registry 根据格式及处理配置唯一选择处理器，禁止巨大 Controller switch 或多个处理器随机命中。两条链通过不可变 sourceVersionId 和持久 processingJobId 衔接，接入不依赖处理完成。
#### 包组织与依赖约束

沿用现有 `business-backend/src/main/java/com/example/learnweave/content/` 的技术分层，不另建 upload、acceptance、persistence 包。目标目录为：
```text
content/
  controller/       SourceUploadController、SourceController、CollectionSourceController
  dto/              接收请求/响应、任务状态、解析结果协议对象
  entity/           来源、唯一原件快照、任务、解析修订与块的持久化模型
  mapper/           SourceMapper、SourceDeletionMapper
  service/          SourceImportService、SourceProcessingResultService、SourceDeletionService
    impl/           对应实现；SourceAcceptancePolicy专责校验类
  storage/          SourceFileStorage、OssSourceFileStorage
  processing/       SourceProcessor、SourceProcessorRegistry、Utf8TextProcessor
  task/             SourceProcessingDispatcher、上传清理/租约恢复任务
  config/           OSS/导入配置、属性绑定、执行器与任务装配
```
上述Controller与Mapper布局对应当前实现，其余未接入格式/实体仍为目标范围；已有Collection组件保留，不要求重组其他模块。Controller按资源归属聚合，来源读、处理与删除不再按动作拆类；上传登记在产生sourceId前独立管理。业务Service按事务和工作流划分，删除Service/Mapper保留独立职责，不要求各层一一对应。Service接口放service、实现放service.impl；校验辅助类 `service.impl.SourceAcceptancePolicy` 不作为独立业务Service，也不为一个类建立独立包。storage隔离OSS依赖，processing隔离格式算法，task管理调度/领取/续租/恢复；接口和实现放一起的存储/处理器扩展点不等于业务Service实现混放。
SourceImportServiceImpl直接使用TransactionTemplate划定短事务，持久化来源快照/额度/任务；OSS调用位于事务外，不为事务单独新增SourceAdmissionService。任务调用SourceProcessingResultService接口提交结果，不直接在调度器里编排跨表事务。SourceAcceptancePolicy不产正文；处理器不更新正式业务表，也不依赖Controller。Mapper只做SQL映射，不执行OSS网络操作。扩展PDF主要增加processing适配器及配置、测试，不要求新增一套Controller、接入Service或包层级。
普通业务事务不放 LangGraph。Python 是否使用 LangGraph 由具体文档处理需要决定，不能把读取文本包装成 Agent 工作流。
### 3. 对象、状态和不变量

`source` 是账号拥有的逻辑资料，`sourceVersion` 是不可变原始字节及媒体类型快照的兼容实体，每个source唯一一条；`collectionSource` 是同账号集合与来源关联。`sourceObject` 保存同账号原始内容对象及哈希，原始对象去重与处理配置去重分开。
`processingJob` 绑定唯一来源快照、processorId、processorVersion、configHash、resultSchemaVersion，记录 state、attempt、leaseToken、leaseUntil、failureCode、resultId。`parsingRevision` 是不可变解析修订，含按序 blocks、质量信号和定位；`sourceVersion.activeParsingRevisionId` 是该原件当前可用解析指针，接收原文件时为空。重试或校对可产生新的解析修订，不会生成原件版本。
接入登记状态仍为 receiving/sealed/committed/cleaning/cleaned，仅管理文件和补偿。处理状态独立为 queued/running/succeeded/failed/cancelled；索引状态独立为 not_requested/queued/building/ready/failed。原文件 available/missing/corrupt 与正文、索引可用性独立。
必须满足：只有 OSS 核验后才登记正式来源；来源登记可无正文；succeeded 必须关联完整且 Schema 合法的解析版本；没有可用解析版本不能 readable=true；searchable 只在当前解析版本对应索引 ready 时为 true。解析失败不撤销原文件、不删除集合关联、不回滚已接收额度。reading 不代表掌握，解析成功不表示内容事实已核实。
### 4. 对外接口

所有 JSON camelCase，沿用 ApiResponse，登录 Cookie、no-store；写接口另需 Origin/CSRF。owner 只取服务端身份，未知 JSON 字段和查询参数拒绝，不存在与无权限统一404。账号和管理员均不能旁路读取他人资料。
| 接口 | 输入与作用 | 成功结果 | 主要失败 |
| --- | --- | --- | --- |
| POST `/api/v1/collections/{collectionId}/source-uploads` | JSON `{fileName:string,byteSize:integer}`，带 Idempotency-Key | 201 `{uploadId,expiresAt,confirmBy,upload:{method,url,headers}}`，重放200 | 404归属，413大小，415未启用格式，409额度，429容量 |
| PUT 授权返回的 OSS URL | File 作为请求体，按授权发送 headers | OSS 2xx | OSS 4xx/超时，平台尚未登记正式来源 |
| GET `/api/v1/collections/{collectionId}/source-uploads/{uploadId}` | 查询本人登记 | 200 `{state,expiresAt,confirmBy,result}` | 404归属 |
| POST `/api/v1/collections/{collectionId}/source-uploads/{uploadId}/complete` | JSON `{}` | 201新建/200复用，返回来源及处理任务 | 409待上传/确认中，410过期，415文件头指向未启用格式，422大小不符，503依赖 |
| GET `/api/v1/collections/{collectionId}/sources` | limit默认20/最多50，cursor | `{items:[{source,linkedAt}],nextCursor}` | 400参数/游标；404集合 |
| GET `/api/v1/sources/{sourceId}` | 来源与唯一原件快照/解析信息 | `{source,sourceVersionId,activeParsingRevisionId,processing,indexing}` | 404来源；503依赖 |
| GET `/api/v1/sources/{sourceId}/versions/{versionId}/text` | 读取当前可用解析文本的兼容投影 | `{sourceId,sourceVersionId,parsingRevisionId,text}` | 404来源/错配版本；409 SOURCE_NOT_READABLE |
| GET `/api/v1/sources/{sourceId}/versions/{versionId}/processing-jobs/{jobId}` | 查询处理状态，ID必须逐级匹配 | `{jobId,state,attempt,failureCode,retryable,resultId,updatedAt}` | 404归属/关联；503依赖 |
| POST `/api/v1/sources/{sourceId}/versions/{versionId}/processing-jobs/{jobId}/retry` | 原任务失败后显式重试 | 202，返回新jobId、retryOfJobId | 409非失败状态/已有活跃任务/配置停用；404归属 |
确认201表示来源及任务已持久化，不保证处理完成；响应返回 `processing={jobId,state,statusUrl}`。同步文本也通过后台任务执行，不能返回值随文件类型改变成功含义。TXT非法编码等处理错误通过任务 failed/INVALID_TEXT 展示，已经接收的原文件保留；未支持PDF在接收阶段415且不形成正式来源。
SourceSummary字段及联合列表以M2.6定义为准，规划资格由解析范围/质量及授权判断，文本首片返回false。列表按关联(created_at,link_id)倒序，游标签名绑定owner/集合/limit；列表只读取摘要元数据。唯一原件快照与解析修订分别稳定标识，引用必须绑定二者；接口路径中的`versionId`只是快照ID。

2026-11-26 文本首片实施：Java 已提供 source 分支的集合来源分页列表，V5 增量加入来源/关联时间、公开 linkId、linkVersion 及联合索引；历史关联时间若原来未记录，新增值是迁移时刻，不冒充原始时间。列表未实时访问 OSS，`originalAvailable`/`storageCheckedAt` 返回 null 表示未知，`readable` 由唯一原件快照的活动解析指针决定，`searchable`/`planningEligible` 为 false；当前导入实现仅创建原件快照编号1，`isCurrentVersion`为兼容字段且为true。complete/retry明确要求application/json空对象并拒绝额外字段，当前资料接口拒绝未知及重复查询参数。分页/归属和迁移已有独立MySQL验证，真实OSS/浏览器和本节其他拟议接口仍待实现或验收，证据见[文本导入教程](M2/M2_文本资料导入.md)。
### 5. 存储结构与去重

新表 `content_sources`、`content_source_objects`、`content_source_versions`、`content_collection_sources`、`content_file_uploads`、`content_storage_usage`、`content_processing_jobs`、`content_parsing_revisions`、`content_parsing_blocks` 由后续Flyway创建。此表是待生成DDL的约束，不是已存在运行表；不改V1/V2。
- sources：公开ID、owner、title、created_at；UNIQUE(owner,sourceId)。每个source仅有一个原件快照；文件内容变化后按删除旧来源、导入新来源处理，不提供同一source的原件版本更新。
- source_objects：objectId、owner、storageKey、rawSha256、byteSize、health、checkedAt；UNIQUE(owner,rawSha256)、UNIQUE(storageKey)、FK到同owner上传登记。同一用户相同原字节只计一次空间，跨用户不复用。SHA碰撞或长度不符不静默复用。
- source_versions：versionId、sourceId、owner、objectId、versionNumber、mediaType、format、activeParsingRevisionId可空；UNIQUE(sourceId)，versionNumber固定1，复合owner外键防串用户。初次上传去重采用(owner,objectId,mediaType)，通过唯一接入映射复用canonical source/快照；内容不同的文件创建独立source。
- collection_sources：同owner复合关联集合与source，UNIQUE(collectionId,sourceId)，INDEX(collectionId,created_at DESC,link_id DESC)，selectedVersionId固定指向source唯一快照，不提供选择操作。同文件跨集合关联不重复计费。
- processing_jobs：jobId、owner、versionId、processorId/version、configHash、resultSchemaVersion、state、attempt、leaseToken/Until、retryOfJobId可空、resultId可空、failureCode可空、created/updatedAt。版本行加锁限制同版本同配置一个活跃任务；初次任务唯一键/受理命令表防重复受理，不能仅靠Java先查后插。
- parsing_revisions：revisionId、versionId、revisionNumber、jobId唯一、schemaVersion、processor版本、configHash、qualitySummary、createdAt；UNIQUE(versionId,revisionNumber)。blocks：revisionId、blockId、ordinal、text、locator、quality，UNIQUE(revisionId,blockId/ordinal)。block大小和数量有处理协议上限，正文总字符额度来自需求，禁止静默截断。
- uploads：uploadId、owner、storageKey唯一、state、leaseToken/Until、ioDeadline、nextCleanupAt、size/hash可空、created/updatedAt。usage：owner唯一、usedBytes；用usage行锁串行化原文计费。
内部主键BIGINT自增，公开ID CHAR(36) ASCII二进制比较，owner与identity_user.public_id相容，时间UTC DATETIME(6)，文本utf8mb4。外键RESTRICT；解析指针用(versionId,revisionId)复合外键限制指向本版本。原文更新与解析更新分开：新解析不多扣原文空间，不覆盖历史blocks，旧引用继续可追溯。
### 6. OSS 接收、事务与补偿

Bucket采用专用私有、未启用版本控制的配置，阻止公共访问并固定公网HTTPS endpoint。CORS只允许部署页面 Origin、PUT 和签名所需请求头。服务端RAM权限限制到专用对象前缀，签名只授权固定对象PUT，禁止客户端设置ACL，RAM不授予PutObjectAcl。key由服务器生成，签名URL作为短期写入凭据不入库、不进日志。
上传授权的Content-Length由浏览器对File自动生成，应用脚本只设置Content-Type与禁止覆盖头。上线前在真实Bucket验证：篡改长度、移除禁止覆盖头、再次上传同键及访问匿名读均被拒绝。若环境无法可靠验证签名的长度或禁止覆盖约束，保持直传开关关闭。服务器确认仍需HEAD和有界流核验，不以签名成功代替实际校验。
确认与发布按M2.7执行。候选清理器只处理无正式引用的精确key，过期后按M2.9延迟清理并复查迟到写入。暂不开放的PDF在申请阶段即拒绝。已启用文本的非法UTF-8由后台任务判定，确认保留原字节。
### 7. 处理器协议、任务执行与恢复

统一协议`source-processing-1`，处理器输入仅含jobId、sourceVersionId、mediaType、processor/config版本、原文读取句柄及限制；不得含用户可控任意URL/Bucket。当前本地处理器由授权服务打开OSS流，严格UTF-8解码，去首BOM、统一换行，保留正文空格；空白、NUL/非法控制、乱码和超字符上限产生可解释失败。
处理结果：`{schemaVersion,jobId,sourceVersionId,processorId,processorVersion,configHash,blocks,qualitySummary}`。每block含`blockId,ordinal,text,locator,quality`。TXT locator为文本块及规范化字符范围，Markdown可增加章节路径；PDF将用物理页码和可选区域，图片用页/区域，不能伪造同一种定位。代码/SQL符号不确定时质量标记，不能靠模型补写当原文。
Java工作器在短事务领取queued，生成attempt/leaseToken并续租；处理在事务外，写结果前检查任务仍running且token/attempt有效。结果校验Schema、版本、总字符/块数、定位与归属；同事务写parsingRevision/blocks、CAS更新activeParsingRevisionId、任务succeeded/resultId。崩溃前未提交则无半份结果，提交后重复结果由jobId唯一键和结果摘要幂等返回；冲突结果拒绝。任务失败只记录脱敏failureCode/retryable，原对象和来源保留。
执行阶段running租约过期转failed/WORKER_INTERRUPTED；awaiting_review阶段按reviewDeadline处理，阶段门禁见M2.8。用户显式重试创建新job并关联retryOfJobId，在版本锁下结合active唯一键防重复活跃任务。接收请求重复复用来源及现有任务。重新处理时保留旧active解析版本，成功后原子切换，失败继续显示旧正文和最近失败状态。
未来Python适配器使用服务认证和`/internal/v1/source-processing-tasks`，以jobId/attempt/inputHash受理幂等任务，查询状态及结果；Java提供短期授权原文读取，不给全Bucket凭据。Python只产候选，Java执行正式结果提交。内部超时先按业务任务ID查询，避免新建重复任务；过期attempt、被取消任务和已删除来源的迟到结果不得应用。没有Python执行器时不注册PDF处理器，任务不会虚构成功。具体服务认证/传输Schema和超时参数须在该执行器上线前生成并做协议测试，不表示当前已有远程接口。
### 8. 当前实施、兼容与验收

当前必须实现：通用接入/OSS补偿、来源与任务分离、持久任务领取及恢复、Utf8TextProcessor、统一解析版本/blocks、只读接口和任务查询/重试。当前不实现：PDF/OCR执行器、联网接入、索引构建、批量和复杂编辑。未来开启PDF前必须补格式策略、处理配置、Python适配器及样本质量/整文件恢复验收，不能只加扩展名。
AC-R9-06～10覆盖接收/任务状态/文本结果、归属、同字节跨配置空间复用、并发额度、OSS补偿、任务恢复、迟到结果及按R18删除后重新导入；PDF/OCR仍归AC-R9-01～05。接收成功后解析失败是有效来源+失败任务，不能用“无可见半份资料”要求回滚来源。
Java/真实MySQL/OSS分别验证：未启用PDF无正式记录；任务创建与来源同事务；接收后重启能处理；解析失败仍保留文件；结果多表写入原子；重复/过期结果不覆盖；读取不要求诊断或AI。备份同时涵盖OSS对象、来源、任务与解析版本，暂停发布/结果应用/清理取得一致恢复点；回退关闭新入口和工作器保留数据，不DROP表。私人资料删除与备份恢复仍需R18交付后才能生产开放。

## LangGraph 使用范围

用于需要多步推理、条件路由、补检索、重试和恢复的 AI 任务，如诊断解释、补救内容、复杂导学和知识导入辅助。课程查询、账号操作、客观题提交和进度持久化由普通业务服务完成；纯规则计算无需包装为模型 Agent。

按个性化资源生成、资料问答、路线草案、错因补救和导入辅助划分场景能力，复用检索、读取来源和证据查询工具；所有场景共享任务状态、费用及错误协议。资源生成支持初次生成、局部补救和后续调整，输入绑定目标、基础证据、路线节点、来源与已有资源版本。简单问答无需强制进入整包资源生成链路。阅读和基础笔记不依赖 AI 服务成功，诊断是否需要由业务场景决定。

当前尚无已部署的 LangGraph 学习资源生成链路；新工作流的接口、检查点和历史任务策略需在实施前单独设计。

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


### 2. 对象、标识与数据归属

| 逻辑对象 | 关键标识与数据 | 唯一写入方 |
| --- | --- | --- |
| Resource（资源） | `resourceId`、owner/授权范围、领域、类型、用途、`currentRevisionId`、父资源/补救关系 | Java M2 |
| ResourceRevision（资源版本） | `revisionId`、资源 ID、版本号、基础版本、结构化正文、正文 Schema 版本/摘要、适用目标与基础、来源快照引用、生成依据、质量报告、可用状态 | Java M2 |
| ResourceRequest（业务请求） | `resourceRequestId`、幂等键/请求摘要、用户与学习者、触发原因、输入快照、基础版本、预期节点关联版本、AI 任务 ID、结果应用状态 | Java M2，通过 M3 应用节点关联 |
| AiTask（执行任务） | `aiTaskId`、业务请求 ID、工作流版本、输入摘要、租约/执行轮次、检查点、候选、检查报告、用量和终态 | Python M6 |
| NodeResourceBinding（节点资源关联） | 路线/节点 ID、资源版本 ID、主资源/补救用途、关联版本号 | Java M3 |
| ResourceProgress（个人使用记录） | 学习者、资源版本、阅读位置、完成标记、并发版本与更新时间 | Java M3 |
| LearningEvidence（学习证据） | 原始提交、题目/任务版本、资源版本、知识范围、提示/答案暴露与独立性、结果和时间 | Java M4；M5 基于证据形成分析投影 |
| AdjustmentProposal（调整建议） | 触发反馈/证据 ID、目标资源版本、建议动作、受影响范围、理由、接受/拒绝状态 | Java 业务模块保存；Python 提供建议 |

这些是逻辑对象。首批持久化至少独立管理资源、不可变版本、业务请求、节点关联和个人进度；证据与调整建议优先演进现有模型。不得仅以文件名、任务 ID 或 JSON 数组位置代替稳定业务标识。
- `resourceId` 表示同一份资源的身份，`revisionId` 精确标识正文与出处；正文、来源引用和生成依据发布后不原地覆盖。重新生成形成新版本，状态及后续复核以审计记录关联，不改写旧检查结果。
- 版本正文使用带 `schemaVersion` 的结构，包含目标、基础假设、分节讲解、例子、练习/实践入口和引用映射；普通文字可用 Markdown。基础结构不要求富文本块编辑器。

- 引用至少包含来源 ID、来源版本、解析/OCR 版本、片段 ID、适用页码/区域及内容摘要；网页引用保存快照与抓取时间，不能只保存可变 URL。
- 个性化依据保存实际使用的证据 ID/版本及最小必要摘要；自述基础与测评结果分开标记。未诊断可以生成，但不能编造能力分。
- 练习答案与解析在服务端受控保存，作答接口只返回当前允许展示的部分；资源列表或正文接口不得直接泄露独立验证题、答案和测试数据。
- `UNIQUE(resourceId, revisionNumber)`、按用户/操作范围唯一的幂等键、每请求唯一的结果应用记录作为数据库约束；进度、节点绑定和当前版本引用使用乐观锁。具体 DDL 在对应迁移切片生成。

### 3. 分离状态与转换规则

| 对象 | 状态/阶段 | 生效规则 |
| --- | --- | --- |
| Python 执行任务 | `queued → running → succeeded / failed / cancelled / timed_out` | `succeeded` 仅表示候选和最终检查结果已持久化；检查未通过可作为 `failed`，仍保留诊断候选 |
| Java 业务请求 | `pending_dispatch → processing → applied`，或 `failed / cancelled / superseded` | 只有 Java 事务提交资源版本及必要关联后才是 `applied`；`superseded` 表示相关输入/基础版本已改变，结果不能自动应用 |
| 资源版本 | `candidate → available`；后续可转 `reviewNeeded / withdrawn` | 必要检查通过且业务验证成功才可用；候选不作为正式学习内容展示，复核后保留依据再恢复可用 |
| 个人学习过程 | `not_started / in_progress / readCompleted` | 阅读完成只反映个人操作；练习完成与掌握证据另外统计 |
| 掌握验证 | 未测、证据不足、验证通过或未通过 | 从 M4 原始证据和规则得出，不能因资源可用或已读直接通过 |
`reviewNeeded` 用于来源变化、质量争议等情况；界面能说明原因，不能仍以“最新已核实”展示。可保留仍允许访问的历史版本供追溯，已知事实错误、失去权限或来源被删除时停止相关正文和新练习使用。删除同时触发派生清理，保留不含私人正文的必要关联。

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

- 资源详情解析到明确 `revisionId`，同时返回当前可用版本和历史状态提示；来源引用仍需服务端鉴权。重开同一版本不生成新任务。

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

学习资源 API 尚未发布；新切片拟使用 `/api/v1/study/...` 路由。详细字段见 [资源接口协议](#resource-http-contract)。

| 业务操作 | 拟议接口/职责 | 主要约束 |
| --- | --- | --- |
| 请求生成、补充或修订 | `POST /api/v1/study/resource-requests` | `Idempotency-Key`，明确操作、目标范围、基础版本和预期关联版本；受理返回 202 和业务请求 ID，复用返回 200 和资源版本 |
| 查询/取消请求 | `GET /api/v1/study/resource-requests/{requestId}`；`POST /api/v1/study/resource-requests/{requestId}/cancel` | 展示执行与应用状态，取消命令幂等；任务已应用返回冲突，不伪装为已撤销资源 |
| 列表、详情与历史 | `GET /api/v1/study/resources`；`GET /api/v1/study/resources/{resourceId}`；`GET /api/v1/study/resources/{resourceId}/revisions/{revisionId}` | 沿用鉴权，详情显式带版本；不能跨资源查询版本或泄露候选与隐藏答案 |
| 保存阅读进度 | `PUT /api/v1/study/resource-revisions/{revisionId}/progress` | 当前身份推导学习者，携带 `expectedVersion`；冲突返回 409 及可恢复信息 |
| 资源反馈 | `POST /api/v1/study/resource-revisions/{revisionId}/feedback` | 关联稳定版本、选段与可选作答证据；反馈保存不隐式扣额 |
| 服务内部 AI 执行 | 提交、按业务请求查询、查询任务、取消、拉取候选与有序事件 | 受限网络与服务认证，协议携带身份范围、输入摘要、版本和事件序号；不能接收浏览器凭据冒充服务身份 |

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


先在明确隔离的命名空间/迁移范围内实现新的业务请求、资源版本与接口。Java 新表由 Java 迁移工具维护，Python 只写其候选和执行表；旧表继续由现有后端维护。迁移方案需要逐项给出旧资源与新版本的 ID 映射、题目/作答引用、来源快照、唯一写入方及可回退路由，不把旧审核自动提升为新检查已通过。


<a id="resource-design-readiness"></a>

### 13. 细化范围与交付缺口

当前按用户确认先完成[M2模块详细设计](#m2-detail-design)，再按功能编码。M2相关的资源生成、保存和应用由本节继续细化，其他模块按跨模块依赖展开。第14～20节提供资源链路方案，功能范围沿用需求等级。

| 处理方式 | 当前边界 |
| --- | --- |
| 当前流程必须明确 | 目标/资料选择、简明路线确认、生成保存与读取、练习与原始证据、反馈补救、独立验证和下一步确认；以及相关权限、来源、版本、幂等、费用上限与失败恢复 |
| 最小实现即可 | 路线先用受控模板/规则形成并由学习者确认；报告先展示证据与理由；费用先实现受限调用、实际用量和并发安全控制，不先建设通用计费产品 |
| 条件触发时实施 | 存在多 Worker 时落实租约接管；确需导入外部记录时实施显式映射/回填。条件尚未出现时记录边界，不先建设通用框架 |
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


新建资源、版本、请求、反馈、分节和活动的 ID 使用服务端生成的 UUID 字符串；已有用户、学习者、知识点和来源标识接受 1–64 字符的引用 ID，节点引用最多 128 字符。所有 ID 区分大小写。版本号使用非负整数，时间使用 UTC ISO 8601；新旧标识通过显式映射衔接，不尝试把旧 public_id 当 UUID 解析。

**学习者正文投影：** 除明确可选字段外均必填，不接受未知字段；数组内 ID 不重复。下列长度为拟议协议防护上限，实施时随 Schema 固定，不作为已测容量声明。

| 字段 | 类型与约束 | 业务含义 |
| --- | --- | --- |
| `schemaVersion` | 常量字符串 `resource-body-1` | 正文格式版本 |
| `title`、`objectives` | 标题 1–200 字符；1–8 条目标，每条 1–300 字符 | 明确本份资源的学习任务 |
| `knowledgeIds` | 非空引用 ID 数组 | 属于请求知识范围，不能由模型发明正式知识点 |
| `basis` | `{kind, evidenceIds, assumptions, adaptationReason}` | kind 为 `unknown/selfReport/assessment/mixed`；依据只能来自输入快照，未知起点保留假设，无证据不出现测评能力分 |
| `sections` | 1–32 个分节；每节 `{sectionId, kind, title, markdown, citationIds, activityIds}` | kind 为 `concept/example/checkpoint/summary`；分节 ID 稳定，用于进度、反馈与差异定位 |
| `activities` | 活动数组，可为空；每项 `{activityId, kind, promptMd, options, publicDatasetRef}` | kind 为 `objective/sql_query`；客观题提供选项，SQL 提供公开表结构/示例数据引用，其他条件不适用时字段省略 |
| `citations` | 非空引用数组；每项 `{citationId, sourceId, sourceVersion, parsingVersion, chunkId, locator}` | 所有正文引用必须在本数组存在，服务端再与实际召回证据核对 |
| `limitations` | 字符串数组，可为空 | 来源缺口、适用范围或需要核验的限制，不用笼统免责声明替代失败处理 |

`locator` 以 `kind=page` 保存从 1 开始的物理页码和可选归一化区域 `[x0,y0,x1,y1]`；区域坐标在 `[0,1]` 内且起点不大于终点。文本/网页使用 `kind=section`、章节路径与块标识，不伪造页码；扫描图片按一页处理。网页可变 URL 由内容服务解析为快照，模型只引用受控来源 ID。

资源正文的规范 JSON 上限建议为 256 KiB；服务端执行结构、UTF-8 大小与引用完整性校验。Markdown 渲染禁用原始 HTML，链接限制协议并经安全过滤；正文中的 SQL 只显示，执行须经过 M4 独立受控入口。来源文档和用户反馈均作为不可信数据，不能授予工具权限。
答案、解析解锁规则、SQL 参考答案、隐藏测试集和评分配置保存在 `privatePayload` 中，仅检查器与 M4 可读取。详情、导出和 SSE 均从显式白名单投影生成，不能序列化完整持久化对象再靠前端隐藏字段。查看提示/答案通过测评接口写入暴露记录；普通资源内已讲解的示例不能充作独立验证题。

补充内容获得新资源与分节 ID，并关联父版本；修订对语义未变的分节保留 ID，新加或替换分节使用新 ID。反馈选段保存版本、分节、选段摘要及可选偏移；版本不匹配时不把同一偏移套到新正文。差异摘要由基础版本和新版本确定性比较生成，记录新增/改写/移除分节与来源变化，模型给出的修改理由单独保存。
局部修订显式携带 targetSectionIds。生成器仅返回受影响分节及其活动/引用变更，服务端以基础版本组装完整候选；未授权修改的分节、活动和出处必须保持一致。需要扩大范围时先返回原因，不能把“局部修订”实现成整份无差别重生成；用户明确选中全部分节时才允许整份修订。检查仍覆盖组合后的完整候选及变更依赖，避免局部正确却破坏其他引用。
**质量结果：** `ruleVersion`、`checks[]`、`decision` 必填。每项检查包含 `name`、`status=passed/failed/unknown/notApplicable`、`required`、受影响分节/活动/引用 ID、理由和工具/模型版本。只有当前场景全部必要检查为 passed 才可应用；必要检查为 unknown 也不能放行。检查原始结果不可为了发布阈值改分。结构/权限/来源存在性由规则完成，事实支持和适配由独立检查完成，SQL 结果由隔离执行完成；规则及轮数引用需求第 10.6 节。
必要检查集合及适用条件由业务侧锁定的 ruleVersion 推导，不能信任候选自行把 required 改为 false 或省略检查。Java 校验报告项目齐全、检查版本/摘要一致、所有必要项实际通过；缺项、未知规则版本或候选摘要不匹配均拒绝应用，不能仅判断 producer 返回的 decision=passed。

<a id="resource-http-contract"></a>

### 15. 外部接口字段、错误与交互

本节均为拟议接口。前缀固定为 `/api/v1/study`；写操作沿用登录 Cookie、CSRF 和服务端归属校验，客户端不提交 `learnerId`、角色、费用、质量通过标记或候选正文。跨用户不可见 ID 统一返回 404，已认证但无此类操作权限返回 403；可见对象的版本冲突返回 409。
响应沿用现有信封：`schemaVersion="1.0"`、`requestId`、UTC `timestamp`，以及互斥的 `data`/`error`。错误含 `code/message/details`；details 只放允许客户端看到的字段名、冲突版本与后续动作，不返回私人正文或模型凭据。以下示例中的业务 ID 为占位符，实施夹具使用真实 UUID。

#### 15.1 创建与复用

`POST /resource-requests` 必须带 16–128 个 ASCII 字符的 `Idempotency-Key`。请求体防护上限建议 16 KiB，未知字段或显式 null 均拒绝；可选字段用省略表示。

| 字段 | 类型/默认值 | 条件与校验 |
| --- | --- | --- |
| `operation` | `generate/supplement/revise`，必填 | 改路线走 M3 建议确认，不把 `adjust_plan` 当生成操作 |
| `scope` | 对象，必填 | `{domainCode, knowledgeIds, sourceVersionIds, goalId?, goalVersion?, learningGoal?, path?}`；goalId 与其版本成对，否则提供 1–1000 字符 learningGoal；知识范围与来源数组非空且去重 |
| `scope.path` | 可选对象 | `{pathId, nodeId, pathVersion, expectedBindingVersion}` 全部必填；路径/节点必须属于当前学习者，绑定尚不存在时版本为 0 |
| `resourceKind`、`purpose` | 第 14 节枚举，必填 | 由业务规则核对操作、目标及是否适用 SQL 验证 |
| `selfReport` | 可选字符串，最多 1000 字符 | 只形成自述依据，不允许提交任意能力分；测评证据由服务端取得 |
| `baseRevisionId` | 可选 ID | supplement/revise 必填且属于可访问资源，generate 时禁止；修订必须基于当前可修订版本 |
| `targetSectionIds` | 分节 ID 数组，可选 | revise 必填且非空；supplement 可选；generate 禁止。均须属于基础版本，限定修订/补救范围 |
| `feedbackId`、`evidenceId` | 可选引用 ID | 校验归属、范围及与基础版本的关联；反馈自身不直接触发扣费 |
| `expectedResourceVersion` | 正整数，可选 | revise 必填，其他操作禁止；用于当前版本引用 CAS |
| `allowReuse` | 布尔，默认 true | 仅 generate 可复用；false 明确请求重新生成并参与摘要，不用于绕过限额 |
| `allowExternalSearch` | 布尔，默认 false | 须有可用配置和明确选择，不因来源不足自动开启 |
| `retryOfRequestId` | 可选 ID | 仅引用本人的失败/超时/已取消终态请求，使用新幂等键；输入可变但重新快照，不自动复制过期依据 |

所有枚举、数组与长度在生成的 Schema 中固定；知识/来源数组各最多 64 个引用作为初始协议上限。服务端检查来源确实覆盖当前范围，不能只依据数组非空受理。`scope.path` 的版本改变或关键依据失效可使请求过期；单纯阅读位置变化不在输入摘要中。
revise 继承原资源 kind/purpose，传入值不一致拒绝；其路径槽必须当前绑定该资源，不能借修订请求替换别的主资源。supplement 可选择讲解/练习等新类型，但基础版本与目标节点范围必须相容，新的补救槽 expectedBindingVersion=0。自述、评分或单次错误反馈只作为依据；事实问题经检查确认后才按业务规则将受影响版本标为 reviewNeeded/withdrawn，不由任意反馈直接改写正文或掌握。

无路线的初次学习请求示例（知识/来源引用仅为示意，尚未导入）：

```json
{
  "operation": "generate",
  "scope": {
    "domainCode": "mysql_basics",
    "learningGoal": "理解多表关联，并保留没有订单的客户",
    "knowledgeIds": ["mysql_join"],
    "sourceVersionIds": ["mysql-guide-v1"]
  },
  "resourceKind": "lesson",
  "purpose": "initial",
  "selfReport": "会写单表 SELECT，还没有学过 JOIN",
  "allowReuse": true,
  "allowExternalSearch": false
}
```
幂等的 `commandHash` 只包含补齐默认值、规范排序后的客户端命令，不包含受理时变化的画像/来源状态。第一次受理另存服务端 `inputHash` 与完整快照；同键重放先检查当前访问权限，再返回原请求，不重新取最新证据计算命令是否相同。相同键不同命令返回 409。复用也创建已应用的请求记录，但不创建 AI 任务或预算预占；复用前重新检查权限、范围、依据适配和来源状态，首版只做明确匹配规则，不建立向量相似度自动跨人复用。

首次受理返回 202；同步复用或已应用请求重放返回 200。响应 `data` 为：

```json
{
  "resourceRequestId": "<request-id>",
  "state": "pending_dispatch",
  "stateVersion": 0,
  "executionState": null,
  "stage": "accepted",
  "result": null,
  "reused": false,
  "statusUrl": "/api/v1/study/resource-requests/<requestId>"
}
```
应用后的 `result` 为 `{resourceId, revisionId, resourceVersion, bindingVersion}`；无路线时 bindingVersion 为 null。查询可增加 `failure={code,message,retryable}` 和 `updatedAt`，不返回内部任务输入、检查点或隐藏答案。stateVersion 对应业务请求内部 lock_version，每次业务状态/可见阶段改变递增，终态不回退。原请求进入失败/取消等终态后用原键重放只查询该结果，不隐式重新收费。
首版复用指纹包含 learnerId、领域/知识范围、目标内容与版本、实际基础证据/自述、来源/解析/索引版本、kind/purpose 及质量规则版本；不包含请求 ID、阅读位置和 allowReuse。仅完全匹配且当前仍可用的版本可复用，保存 `reuseFingerprint` 便于确定性查询。复用指纹是缩小候选范围的索引，最终仍检查归属、授权、内容有效性与目标节点兼容，不以哈希命中直接放行。

#### 15.2 读取、进度、反馈与取消

| 接口 | 输入/输出 | 规则 |
| --- | --- | --- |
| `GET /resources` | domainCode、可选 goalId、limit 默认 20/最多 50、cursor；返回 `{items,nextCursor}` | 按 `(createdAt,id)` 倒序游标分页，游标绑定身份与过滤条件，不混入旧资源数组或候选 |
| `GET /resources/{id}` | 返回资源身份、当前版本和 resourceVersion，已保存正文、引用、质量摘要及个人进度 | 当前不可用时返回原因与允许的动作，不能自动回退到被撤回版本或触发生成；无权限不暴露元数据 |
| `GET /resources/{resourceId}/revisions` | 同样游标分页，返回版本摘要/状态/差异，不含全部正文 | 版本归属必须匹配资源；历史版本仍受当前授权约束 |
| `GET /resources/{resourceId}/revisions/{revisionId}` | 返回该版本的学习者投影，`isCurrent` 明示 | 已知错误/撤回不供新学习，允许的追溯与正文可读性分开 |
| `GET /resource-revisions/{revisionId}/progress` | 返回 `{progressVersion, sectionId, offset, readCompleted}` | 未开始时版本为 0、位置为空，不创建能力证据 |
| `PUT /resource-revisions/{revisionId}/progress` | `{expectedVersion, sectionId, offset, readCompleted, clientEventId}` | offset 为非负整数且在该分节规范文本范围内；事件 ID 为 UUID。相同事件重放成功，不同正文同事件冲突；版本过期返回最新进度供选择 |
| `POST /resource-revisions/{revisionId}/feedback` | 幂等键；`{kind, sectionId?, selectedText?, comment?, evidenceId?}` | kind 为 `confusing/too_easy/too_hard/factual_issue/other`；选段/评论分别最多 1000/2000 字符。校验选段对应当前版本；返回 feedbackId 与建议动作，保存反馈不创建付费任务 |
| `POST /resource-requests/{requestId}/cancel` | 无正文；返回请求状态 | 同一取消可重复；应用先提交返回 409，取消先提交则迟到结果不得应用；已经失败/取消的终态直接返回原状态 |
| `GET /resource-requests/{requestId}/events` | SSE，支持 Last-Event-ID | 仅状态/阶段、版本和结果 ID；事件过期发送 resync 提示再查询状态，不发送正文/候选/答案，断线不影响执行 |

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

费用沿用 M7 的预算账户/预占和用量账本能力，未实现时必须作为首片依赖建设，不在请求表里用一个“已扣费”布尔值代替。预占记录按 request_id 唯一；实际调用记录含不可复用的 invocation_id、任务/步骤/轮次、模型价格版本、输入输出 token、金额和确认状态。Java 结算流水以 invocation_id 唯一，Python 同一调用重报不重复结算；未知费用保留对账状态，计量字段不使用浮点数。

撤销或删除先使来源授权/资源读取不可用，再按依赖表清理正文、private_payload、输入快照、候选、选段、检索副本与受影响缓存，保留不含私人正文的必要 ID/状态/成本。备份恢复先重放撤销/删除墓碑，再开放服务；保留窗口引用需求第 10.8 节。正文哈希不能成为绕过删除取得历史正文的入口。

<a id="resource-ai-protocol"></a>

### 17. Java/Python 执行协议与图状态


| 内部接口 | 请求与结果 |
| --- | --- |
| `POST /internal/v1/resource-tasks` | `{protocolVersion,workflowVersion,businessRequestId,inputHash,context,budgetGrant}`；context 含归属、目标/基础/路线版本、来源 manifest、必要学习证据、操作与基础版本；同 businessRequestId/hash 返回同 aiTaskId，hash 不同 409 |
| `GET /internal/v1/resource-tasks/by-request/{id}` | Java 投递超时后查询；404 仅表示当前未查到，可按同 ID 重投，不据此新建业务请求 |
| `GET /internal/v1/resource-tasks/{id}` | 返回业务请求关联、inputHash、workflowVersion、状态/轮次、candidateHash、检查结果、用量对账状态；无业务归属的服务请求拒绝 |
| `GET /internal/v1/resource-tasks/{id}/result` | 仅 succeeded 可取 `{candidate,privatePayload,qualityReport,candidateHash}`；候选与检查报告绑定同一摘要，未就绪 409；通过服务授权获取，不产生公开下载 URL |
| `POST /internal/v1/resource-tasks/{id}/cancel` | 幂等取消；已终态返回原状态；取消与获取任务 ID 交错时先查询业务请求映射，Java 应用门禁独立生效 |
| `POST /internal/v1/content/evidence:resolve`（Java 内容入口） | Python 提交 businessRequestId、来源/片段引用与预期版本；Java 根据当前主体授权和来源 manifest 返回允许内容或拒绝；不是让 Python 查业务表 |

`context` 必须由服务端快照构建，保存目标/知识范围、basis、来源与解析/索引版本、操作/基础版本、正文/质量规则版本和联网选择；原始命令和执行上下文分别摘要。摘要采用约定的规范 JSON（对象键排序、禁止 NaN、UTF-8），双方以测试向量验证；客户端摘要不能作为可信依据。候选摘要覆盖正文、隐藏负载与检查所依赖的输入标识，不能只比较标题。
Java 发放有限额/有效期的预算授权，Python 每次模型/embedding 调用前向 M7 领取 invocationId 并确认剩余额度与当前业务请求可执行；调用最大输出、模型价格和重试/修订范围都受授权约束。无法确认权限或预算时停止新调用。外部调用已经发出后不能保证撤回或免费，记录不确定用量并进入对账，不将取消等同于费用归零。

检索先使用授权范围与版本筛选索引，片段正文通过受控内容入口取得；每次重新读取、补检索及新模型调用都重新校验请求和来源授权。撤销事务提交后阻止后续授权读取/应用；已经发送给供应商的数据无法靠任务取消收回，界面不承诺撤回既有传输。索引、授权或内容服务不可用时失败关闭，不静默扩大资料范围。
图 State 至少包括：不可变 inputHash/contextRef、evidenceRefs、candidateRef/hash、qualityReportRef、revisionCount、issueIds、下一动作和错误分类。普通进度与费用存任务/调用记录，不由模型改写。prepare/retrieve/generate/check/finalize 各有结构化输入输出及独立运行记录；生成和事实检查使用分开的提示与调用，SQL 工具独立执行。图仅产生候选，不写 Java 正式资源和画像。
Worker 用数据库时间获取租约并增加 attempt，所有检查点关联和终态提交都校验 leaseToken/attempt。建议初始心跳间隔 10 秒、租约 30 秒，失联扫描每 10 秒执行；这些是为满足需求恢复目标的待测实现参数，扫描器故障也要监控。接管时先验证快照/预算/检查点兼容，再恢复已完成节点；调用状态未知时先对账，不立即重复请求。旧轮次失去写终态权限，但已发生的调用费用仍以独立流水入账。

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
| 身份边界 | Java 经服务端身份校验取得最小 user/learner/roles/session_version，写请求验证 CSRF。浏览器 Cookie 只发送给受控身份入口，不转发给 AI；具体行为以当前 Java API 为准 | 关闭新入口时撤销会话并保留审计 |
| 新 schema 与适配 | Flyway 创建 Java 表/约束，Alembic 创建 AI 执行表；示例授权明确配置 | 数据库变更保留供核查，不以 DROP 表作为默认回退 |
| 单节点内部验证 | 从固定 MySQL manifest 运行生成、质量检查、应用、重开、补救、修订和取消；完成 AC、协议、越权、恢复及费用测试 | 关闭新提交开关，保留可授权读取的新资源与进度；在途任务收敛后释放未用预占 |
| 定向开放新页面 | `/api/v1/study/...` 由 Java 提供，前端使用独立 API 类型和页面入口 | 关闭新页面入口；保留新产生数据的只读与导出路径 |
| 外部记录导入（后续） | 按外部稳定 ID 显式映射资源/版本；缺来源快照或检查证据的记录标为待复核，不升格为新质量通过 | 保留原始记录与映射关系，导入验证前不启用新写入 |

上线前锁定构建、持久层及 LangGraph 检查点适配器版本，生成 OpenAPI/正文 Schema、迁移脚本和前端类型，再用目标环境完整验证。回退要保留新产生的资源、位置、反馈、作答和费用流水的可读/导出路径；关闭服务前先完成可验证的数据导出/恢复安排。

<a id="document-processing"></a>

## PDF 与扫描件处理边界（目标，尚未实现）

对应[R9资料导入与验收](requirements.md#requirement-r9)。物理存储、页级协议、校对/取消状态、资源限制和索引发布已在[M2详细设计](#m2-detail-design)定义。本节保留M6文档执行与样本质量要求，具体引擎组合和依赖版本需通过实现时的标注样本实测确定。

首版支持文本 PDF、扫描 PDF 和混合 PDF，不支持独立 JPEG/PNG 扫描图片上传。Java 内容模块持有权限、来源版本、解析任务状态、校对与正式解析版本；Python 文档处理 worker 调用 MinerU 公共 API，输出页、文本、图像及表格块。S2按统一PDF设计调用公共API，不部署本地引擎/模型；外部授权、供应商任务恢复与输出能力须实测。图片与表格作为 PDF 派生内容的结构、存储和引用见[图表详细设计](#pdf-images-tables)。

文档转换/OCR 是可恢复的处理任务，不必包装成多模型 Agent。首版输入仅为 PDF；任务保存供应商批次、完整结果下载与校验状态，Java/Python 使用受控任务协议。首版不建立按页可复用的 OCR 结果缓存，也不将不同整文件尝试的页面拼成一个解析修订：MinerU 结果只有整份 ZIP 完整取回、资源路径验证及结构校验通过后，才形成候选解析结果。任务在此之前失败或结果不完整时，状态为可重试失败；学习者/管理员明确发起新 attempt，完整重传同一不可变原件，并沿用已冻结的配置版本。界面重试确认须说明再次调用公共 API 可能产生费用；平台不得承诺供应商只对成功结果计费。已完成候选在普通刷新、读取和校对时复用，不重新调用 OCR。OCR 与语言模型生成使用独立的资源并发和超时设置，具体限额以需求第 10.2 节为准。

检索片段保留来源版本、物理页码和解析方法。学习者校对时通过 PDF.js 查看授权原 PDF，并核对页级对应的解析文本/表格；学习者自行判断后可编辑解析文本、确认该页或明确跳过。首版只要求页级对应，不要求 bbox 区域精确高亮。确认/跳过动作记录操作者、时间及基线版本；人工修正生成新的不可变解析修订并使受影响索引失效，未确认结果不能进入正式检索。引用可定位回原页，模型补全与 OCR 原文分开，不能由生成模型自行“修正”后当作原始事实发布。文件读取、临时图像和中间输出遵循同一授权及删除策略，外部 OCR 需明确启用。页面呈现细则见[前端开发规范](frontend-design-direction.md)。

`knowledge_parser_service.py` 的本地文本提取不是PDF业务入口。现有业务路径为Java `SourceProcessingDispatcher`派发PDF任务，Python `app/pdf_execution.py`调用 `mineru_client.py`并持久恢复batch，规范化后向Java提交v2候选及图片，Java存储派生资源并提供逐页校对，校对完成后发布不可变修订并登记索引请求。替身测试覆盖worker候选回传；既有文字/合成扫描/页间混合结果只证明协议样本可被解析，不证明复杂真实扫描质量、浏览器校对体验、真实OSS与MySQL迁移、供应商业务调用或费用边界。

| 验收编号 | 对应设计与拟用验证方法 |
| --- | --- |
| AC-R9-01 | 已有一份文字样本及合成扫描/页间混合探针；仍需用真实扫描/混合、中英文及旋转/拍照样本核对逐页解析方式、文本/阅读顺序、去重与原页映射；SQL/数据关键符号单独对照 |
| AC-R9-02 | 用人工标注的疑难、空白与缺失迹象样本验证待校对/跳过流程及正式检索隔离；不把引擎分数直接当作统一准确率 |
| AC-R9-03 | 整文件任务在ZIP可用前中断/失败、ZIP损坏/不完整、取消后迟到完成：核对不发布部分结果；明确重试后创建新attempt并完整处理原件；重试提示可能产生供应商费用；成功的已校验候选在刷新/校对时不重复调用 |
| AC-R9-04 | 校正 SQL 符号或数字后建立新解析/索引版本，验证新旧引用映射和未就绪状态；不以可执行 SQL 代替原文核对 |
| AC-R9-05 | 按需求额度边界导入超限/损坏文件及部分失败批次，重复提交与重试，核对拒绝、去重和各阶段状态 |
上述新验收均未执行。编码阶段据M2设计生成迁移、结果Schema、存储/授权适配和整文件执行器，落实M6引擎配置与路由规则；内容及技术维护者固定标注样本及判据。记录页数、识别差异、失败率、耗时、资源峰值和引擎版本，需求额度以第10.2节为准。恢复及删除验证原文、图像和中间结果。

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

上述要求属于跨语言边界，也不表示新 API 已发布。

## 迁移兼容与回退要求

- 保留当前接口、运行参考、学习流程冒烟基线与原始数据报告。
- Java 与 Python 服务使用同源入口、明确路由归属、统一身份及健康检查。
- 每个迁移范围同时明确页面、API、表/字段、迁移工具、唯一写入方和兼容窗口。
- AI 任务协议必须验证提交、等待、结果生效、失败恢复和幂等行为。
- 完成验收后才停止旧写入入口；切换和回退均有可执行的数据处理方案。

切换后新增数据需有可读兼容方案或回退迁移，不能仅切回旧路由。迁移与大型业务规则重写分开验证。

## 对外运行

生产前端构建、HTTPS、同源 API、受控数据库端口、独立密钥、容量限制、费用额度、数据与索引恢复、日志脱敏和多设备验收需逐项落地。本地启动方式见 [部署说明](deployment.md)。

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

<a id="platform-configuration"></a>

## M7 管理员可视化配置（首批PDF与检索配置已落地，完整治理待实施）

对应 R10。Java 是平台业务配置的唯一写入方，管理员“管理 → 平台配置”页面已实现首批文件额度、MinerU模型、密钥状态/轮换、PDF处理资源限制及检索TopK编辑；配置修订表、单例活动指针、密文与脱敏审计、上传configVersion快照和TopK消费已实现。PDF开关可在凭据/加密配置满足时启用；运行时PDF任务链已接入。下文未在首批页面/接口中的校验预览、历史还原、消费者应用状态和未实现能力仍属目标设计。

**配置范围。** 页面按以下分组呈现已注册配置，字段具备类型、单位、说明、默认值、允许范围、当前值、来源、版本、生效方式及状态：

- 资料上传：按媒体类型的单文件字节上限、格式开关、单批数量/总字节、用户空间、账号活跃上传数、待清理上限、签名/确认/清理窗口。前端传输并发受服务端名额约束。
- 文档处理：PDF 页数、图片像素、正文码点和结果大小、MinerU 公共API模型选项、供应商能力及凭据状态、语言、并发、超时、整文件重试策略、校对期限、工作进程内存/临时空间限额。管理员可在页面录入/轮换 MinerU API 密钥；页面仅提交新密钥，不读取或回显已保存密钥。密钥由服务端使用部署环境中的加密主密钥加密保存，配置修订仅含秘密引用/版本，审计仅记录“已设置/已轮换/已清除”，绝不记录密钥值。
- 模型与检索：供应商、模型、Embedding 维度、批大小、分块与检索 profile、召回 TopK、超时/重试/并发、功能开关及用量限额；TopK 是检索配置，不是 MinerU OCR 配置。S3 不新增单价和人民币预算门禁。维度及分块等变更建立新 profile，不混写旧索引。
- 运行治理：其他 AI 能力预算、网页允许域名及抓取限制、数据与中间产物保留窗口、清理任务策略。未接入的能力标记“待实现”且不可提交，不能显示模拟生效。

数据库/Redis/OSS 连接、服务身份密钥、加密主密钥、网络出口及进程部署参数保留在部署环境；页面只显示安全的配置状态和“需部署修改/重启”说明。管理员页面允许录入/轮换 MinerU 供应商密钥；后端使用部署环境的加密主密钥将其加密存储，活动配置只引用秘密版本，读取接口只返回已配置状态/脱敏标记，不返回原值。清除/轮换操作需显式确认并审计。其他供应商密钥可沿用同一机制。不得把明文密钥放入 platform_config_revisions、普通日志、审计差异或浏览器持久存储；不允许任意路径、SDK模块或命令输入。界面表单覆盖已注册的业务配置，而非任意修改环境变量。

**上传权威值与快照。** 第10.2节数值是初始化默认值，不是前后端常量。配置注册表定义字段和可支持范围，版本化配置保存有效值。已有上传能力端点返回实际启用格式、maxFileBytes 等非敏感有效限额及 configVersion，浏览器获取后展示并预检；申请上传、OSS 签名约束、确认核验、原文读取及 Python 执行使用同一服务端配置快照。MiB 仅为显示单位，协议及持久化使用整数字节（1 MiB=1,048,576 字节），禁止靠前端校验放行。

新上传登记保存 configVersion 和有效限额，确认与后续处理沿用该快照；降低上限不追溯拒绝已受理上传、不删除历史资料，新申请采用新版本。任务另存 processor/profile/engine 版本及 configHash，恢复使用原快照。停用格式阻止新受理；紧急停机通过独立取消/撤销流程终止旧任务。客户端版本过期时申请返回409 CONFIG_VERSION_CONFLICT及可公开的新能力，刷新后重新校验。配置不可用返回503，不以本地硬编码值或模拟成功兜底。代理、OSS及执行器硬上限作为部署能力约束，超出能力的配置发布失败并说明原因。

**当前存储与目标差距。** V13 已新增 `platform_config_revisions`（非秘密JSON与操作者/时间）、单例 `platform_config_head`、按修订保存的 AES-GCM 密文及脱敏审计；`content_file_uploads.config_version` 保存申请上传时的配置版本。首版尚未实现完整注册表的 `schemaVersion/baseVersion/configHash`、部署能力对比和消费者应用状态。密钥使用 `PLATFORM_CONFIG_ENCRYPTION_KEY` 提供的 Base64 32 字节 AES-256 主密钥；不能丢失或随意轮换此主密钥，否则历史密文将无法解密。初始值是代码中的显式默认配置，不表示从旧环境自动导入。真实 MySQL V13 迁移验收仍待执行。

配置保存以 `expectedVersion` 做并发冲突检测，短事务写版本、切活动指针并记审计；并发失败409，不覆盖他人修改。当前表单直接保存，尚无独立校验预览/差异确认。受理PDF任务时，Java内部受限接口按有效任务读取冻结配置与密钥；Python受理后把worker所需凭据密文存入本地执行库，避免浏览器持有密钥。配置页状态表示已保存，不表示真实MinerU连通；页面连接验证不触发隐式付费请求。供应商等待期限当前随快照配置，但worker执行超时闭环仍需验收/补齐。

**拟议接口。** 沿用 /api/v1、ApiResponse、no-store、现有身份/Origin/CSRF和严格JSON校验。

- GET /api/v1/admin/platform-config：返回注册字段、安全值、schemaVersion、activeVersion、部署约束及消费者应用状态；仅admin。
- POST /api/v1/admin/platform-config/validate：接收 expectedVersion、changes，返回字段错误、脱敏差异和生效影响，无写入副作用。
- PUT /api/v1/admin/platform-config：接收 expectedVersion、changes、reason，重新校验后原子发布，返回新版本及应用状态。
- GET /api/v1/admin/platform-config/revisions：分页读取脱敏历史；POST /api/v1/admin/platform-config/revisions/{revisionId}/restore 接收 expectedVersion、reason，按当前Schema和部署能力重验后发布新版本，不移动或改写旧历史。

无会话401、非管理员403、字段/跨字段错误400、并发或Schema不兼容409、依赖不可用503；失败不改变活动版本。页面处理加载、未初始化、字段错误、权限失败、冲突重载、依赖故障及重试；离开未保存表单需提示。保存失败保留草稿，刷新以服务器版本为准。

**迁移与回退。** 新增Flyway表与配置Schema，先导入并比较现有有效值，再切换全部消费者及能力端点；切换前核对旧上传登记与任务的限额来源并补齐可追溯快照，未知值需显式处理，不猜测历史配置。运行时回退发布兼容历史值为新版本；代码回退需兼容已受理快照和新表，不删除配置历史。验收覆盖管理员权限/CSRF、上下限与跨字段校验、并发保存、超限及新旧上传、重启恢复、消费者应用失败、秘密脱敏及历史恢复，对应 AC-R10-01～04。实施顺序只在项目路线图维护。

## 变更记录

- 2026-12-06，1.34：同步PDF持久worker、Java候选/OSS派生件、逐页校对和不可变发布代码已接入；真实MySQL、OSS、浏览器及业务API验收待执行。

- 2026-12-04，1.28：依据官方公共API页面及精确发行包调研修正选型；确认页范围，记录Loader依赖/结构限制及SDK恢复缺口，明确PDF.js候选与8项离线证据，真实解析未执行。

- 2026-12-04，1.27：按用户确认改用MinerU公共API，补充外部授权、供应商任务恢复、安全取回与远端删除未知边界；不部署本地模型。

- 2026-12-04，1.26：补齐PDF图片/表格块协议v2、私有OSS派生件、受限写入与授权读取、结构检索、容量保留和删除恢复设计；未实施。

- 2026-12-04，1.25：新增M7可视化配置、上传配置快照及迁移设计；MinerU优先SDK并封装LangChain Loader，均待实施。

- 2026-12-03，1.23：LangChain 迁移覆盖原件加载与解析，明确 Python 产候选、Java 正式发布。

- 2026-12-03，1.22：明确 LangChain 迁移目标、兼容边界和实施教程入口。

- 2026-12-03，1.21：S2 改用自托管 MinerU，补充结构化输出映射与执行恢复边界。

- 2026-12-03，1.20：M2.8 补充统一 PDF、ComPDF 云 OCR 授权、页边噪声过滤及片段追溯设计，实施和验收待执行。

- 2026-11-29，1.18：按用户指令取消S3单价配置与金额预算门禁，新增Alembic0003保留未知金额为NULL，不更改历史费用；调用用量追踪继续。

- 2026-11-29，1.17：S3文本首片实施，实际采用build固定单attempt、新build重试、Java无正文清单及Python执行账本；与目标表拆分/统一预算的差异见教程第0节。模型与API Key留空，真实质量验收未执行。

- 2026-11-29，1.16：S3取消固定长度默认分块，改为结构优先、父子片段和按需相邻窗口；补存储块还原、多块定位、token上限兜底及上下文预算，代码未实施。

- 2026-11-29，1.15：S3 Python执行数据改为复用现有MySQL实例的独立数据库和专用账号，明确迁移权限、任务领取及恢复对账；撤回SQLite方案，仅更新文档。

- 2026-11-29，1.14：按用户确认改为解析成功后自动建立索引；取消普通用户首次构建入口，保留失败重试与管理员受权重建，补齐阻塞调度、旧资料补齐及事件幂等。仅文档变更，代码未实施。

- 2026-11-29，1.13：完善S3文本分块、外部Embedding、索引任务/尝试、授权检索、精确引用和删除清理设计；改为显式构建并允许同配置新代重建。设计/教程已完成，代码未实施，供应商配置与业务验收待确认。

- 2026-11-28，1.12：增加全项目开发路线图；按用户确认更新M1实现状态，保留设计参数与验收证据的区别。
- 2026-11-28，1.11：细化集合删除与活动上传登记竞态；有未取消登记时返回UPLOADS_ACTIVE，完成取消或超时回收后方可删除。
- 2026-11-28，1.10：补充待实施的上传队列、字节进度、失败取消、名额与空间分离结算、取消竞态及接口增量；保留当前超时清理事实。

- 2026-11-27，1.9：交付Java来源删除文本切片、V6、统一锁序和教程；当前清理范围与跨模块/备份目标分别标注，验收以教程证据为准。
- 2026-11-27，1.8：按确认将个人来源定义为不可变快照；修改文件通过移除旧来源并重新导入，不提供来源原件历史、激活或回滚。保留`sourceVersionId`作为处理/引用快照ID及解析修订；补充单快照约束的兼容迁移、网页刷新创建独立来源和R18删除后重导入验收设计。
- 2026-11-30，1.19：删除确认递增Epoch并立即撤销旧head；同内容在旧索引物理回收期间通过新objectId/sourceId重新导入，V11允许同owner存在多个相同摘要的原件代次；真实MySQL迁移与现场验收待执行。
- 2026-11-25，1.7：按确认改为浏览器直传私有OSS，Java负责签名、核验和正式登记，统一上传授权、确认幂等和候选清理。
- 2026-11-25，1.6：完成M2模块级详细设计，统一集合、来源、处理/校对、索引、网页同步、目录、题库、共享、资源及删除导出，补充数据字典、接口、协议、事务、恢复和验证矩阵；移出M1中夹入的集合设计，统一Java共事务数据源和ApiResponse。新增参数为待测实施初值，代码、Schema、迁移及业务验收待交付。
- 2026-11-25，1.5：统一content分包为现有技术分层及storage/processing/task等专责包；接入和结果事务归独立业务Service，移除upload/acceptance/persistence独立包方案。
- 2026-11-25，1.4：以通用资料接入替换文本专用主链；分离原文受理与处理结果，明确持久任务、处理器、统一解析版本和未来Python边界，当前仅实现文本。
- 2026-11-25，1.3：按用户确认使用阿里云 OSS 私有 Bucket；替换本地卷/原子移动设计，补齐对象核验、发布、迟到 PUT 清理、权限及备份边界，待实施。
- 2026-11-25，1.2：按用户确认改用受控文件存储保存原文件，补齐上传登记、租约、封存、事务发布、清理和双存储恢复；仍待实现验证。
- 2026-11-25，1.1：新增 M2 文本资料导入详细设计，明确受限文本数据库原子存储、来源版本、接口、输入安全、去重额度、事务恢复和验收；待代码及运行验证。

- 2026-11-16，0.2：细化资源正文/隐藏答案边界、独立 study 路由、条件字段与错误、双 schema 表约束、执行租约和预算协议、事务竞态、JOIN 双数据集及首片迁移/回退；与旧接口保持隔离，协议/迁移/业务测试尚未实现。
- 2026-11-16，0.3：按用户确认收敛设计深度，区分当前流程必要设计、最小实现、条件方案与后续扩展；保留必要权限/质量/费用/恢复约束，不将全模块详细设计或资源方案全量落地作为开发前置条件。
- 2026-11-16，0.4：收敛目标技术栈，明确 MyBatis/Flyway/Maven、FastAPI/LangGraph/worker、内部 HTTP 与 SDK 边界、Nginx 的目标状态；保留现有运行栈，依赖版本和检查点适配器在首次实现时锁定验证。
- 2026-11-16，0.5：按用户决定继续沿用 ChromaDB，不开展向量库迁移；明确 Java 模块化单体、独立 Python AI API/worker 的架构方向，以及整体架构、切片详设与实际运行验证的区别。
- 2026-11-16，0.6：补充 M1 账号访问详细设计、权限与会话、接口与表结构、迁移回退及验证映射；业务验收未执行。
- 2026-11-17，0.7：按用户决定将账号角色收敛为普通用户 user 和管理员 admin；使用单值 role，移除角色关联表，同步接口、身份协议与验证场景。
- 2026-11-23，0.8：补充 M2 个人私有资料集合首片的接口、所有权、存储与验收细化；仍待实现和业务验收。
- 2026-11-23，0.9：补充 M2 页面状态、字段级无障碍反馈、Jackson 未知字段拒绝和公开响应字段验收；仍待代码验证。
### Java M1 CSRF 实现修订（2026-11-25）

CsrfFilter 保留双重提交校验；Cookie 仓库改为只读，SessionManager 统一编排 CSRF Cookie。新会话按服务端密钥、域前缀与随机 sid 稳定派生 token，Redis 仍只保存摘要。有效 access 会话可经 GET csrf 恢复，不修改摘要或延长会话；旧随机会话保留原 Cookie 时兼容，丢失后重新登录。完整实现、回退和验证边界见 [登录教程](M1/M1_账号登录.md)。

- 2026-12-05，1.30：记录LangChain 1.x升级验证及首份MinerU v4公共API小样本结果；只证明单个可搜索文字PDF完成解析和字段探查，扫描/混合OCR、坐标换算及业务验收仍待执行。

- 2026-12-05，1.31：记录合成纯扫描与页间混合PDF的MinerU公共API探针结果；识别到合成印刷体文本及表格，但不扩大为真实扫描准确率或同页混排验收结论。
- 2026-12-05，1.32：按用户决策将 S2 首版限定为 PDF，定义左右原页/解析结果人工校对、不要求区域高亮、整文件失败后完整重试及配置页设置密钥与召回 TopK；移除页级OCR缓存/拼接假设，未实施。


## 管理员模型配置实施补充（2026-12-10）

本切片属于 M2 平台配置与索引运行参数管理，不改变路线图阶段顺序。管理入口统一在「平台配置」；存储边界维持 Java 业务配置与 Python 执行配置分离。PDF 开关不再因缺密钥而无法点击，提交时显示缺失原因并聚焦密钥输入框；服务端继续验证密钥与加密能力。

MinerU 正式密钥仍由 Java 按配置修订以 AES-GCM 加密保存，任务继续冻结原修订。Python YAML 的 mineru.apiToken 仍仅用于本地探针，不隐式替代业务密钥。本机已有探针密钥本次通过真实管理员 PUT 接口导入，未在代码或接口响应中回显。

向量配置新增 Java 管理员代理与 Python 内部读写接口；允许管理 model、dimensions、batchSize、maxInputTokens、externalProcessingAllowed 和 apiKey。provider 与 baseUrl 继续使用当前部署文件的阿里云值，本切片不开放任意供应商地址。浏览器读取不返回 API Key，留空保存表示沿用。Python 原子替换既有受保护的 application-local.yaml，不新增业务库或执行库表；凭据沿用本机受保护 YAML 存储，不声称已经迁移为数据库加密存储。

并发保存使用配置文件摘要作为 expectedVersion；过期返回409。文件写入/校验失败返回明确错误；暂存文件失败时清理。配置变更只影响下次启动，当前 Settings 与任务引用不变，页面以 restartRequired、activeModel、activeDimensions 区分已保存和已生效。重启前应等待运行任务完成；重启后沿用已有 profile 指纹和输入/检索校验，旧索引不会自动重建或转换。模型/维度/空间指纹改变时须重新建立对应索引；旧任务不能混用新空间。回退方式是在管理员页面恢复原模型参数并重启，或停止 AI 服务后恢复受保护配置备份；不删除已有索引、任务或测量证据。

本轮浏览器保存相同参数、密钥不回显、匿名401、缺CSRF403、版本冲突409、配置持久化/重启状态测试通过；没有为验证配置而调用真实付费 Embedding 或 MinerU。实施步骤和边界见 [模型配置管理](M2/M2_模型配置管理.md)。

- 2026-12-11：按用户要求移除前端技术与设计规范，保留真实数据、安全、接口契约和业务状态要求。
