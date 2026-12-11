# 当前 Java API 契约

> 状态：实现契约；更新：2026-12-06。适用：business-backend。Python 索引接口以 ai-service/openapi.json 为准。

公共前缀 `/api/v1`，JSON 为 camelCase。成功响应 `{requestId,data,error:null}`；失败 `{requestId,data:null,error:{code,message,details}}`。204 与原件下载不使用 JSON 信封。
身份来自服务端 Cookie 会话。所有写请求携带可信 Origin、CSRF Cookie 与 X-CSRF-Token；业务读取/更新继续校验归属。私人响应禁止缓存。

## 身份接口

- GET `/auth/csrf`：获取 csrfToken；匿名可调用。
- POST `/auth/register`：username/password/displayName，201 Identity；仅注册，随后登录。规范化用户名须匹配 `[a-z0-9_]{3,32}`；密码不 trim，至少8字符、最多72个UTF-8字节。
- POST `/auth/login`：username/password，200 Identity，写入会话 Cookie。
- GET `/auth/me`：200 Identity。
- POST `/auth/refresh`：轮换 refresh Cookie，200 `{refreshed:true}`；不延长会话绝对期限。
- POST `/auth/logout`：撤销当前会话，200 `{loggedOut:true}`。
- PUT `/auth/password`：currentPassword/newPassword；200 `{changed:true,reloginRequired:true}`。事务递增 auth_version，旧设备 access/refresh 均不能恢复；清除当前 Cookie。

Identity 为 userId/username/displayName/role/status/learnerId。learnerId 可空；不返回数据库主键、密码或凭据。

## 管理账号接口

安全链要求 admin，Service 再核验数据库当前角色和状态。修改接口再次验证 adminPassword。

- GET `/admin/users?status=active&limit=20&after=...`：items/nextCursor；limit 1～100。cursor 是上一页末尾公开 userId，按公开ID稳定升序。
- PATCH `/admin/users/{userId}/status`：status/expectedVersion/adminPassword；status 为 active/disabled。
- PUT `/admin/users/{userId}/role`：role/expectedVersion/adminPassword；role 为 user/admin。
- POST `/admin/users/{userId}/reset-password`：password/adminPassword；返回 `{reset:true}`。
- POST `/admin/users/{userId}/revoke-sessions`：adminPassword；返回 `{revoked:true}`。

status/role 修改返回 AdminUserSummary（Identity 字段与 version）。同值修改在版本匹配时无操作；版本不匹配409。管理员不能停用或降级自己；全部管理修改经固定管理锁串行保护。安全变化递增 auth_version；每次请求核验数据库版本，因此无需等待Redis物理清理即可拒绝旧会话。旧Redis记录由原绝对TTL淘汰；主动批量物理清理/outbox仍待实施，不据此声称已完成该设计。

错误包括401 AUTH_REQUIRED/INVALID_CREDENTIALS/ADMIN_REAUTH_REQUIRED，403 FORBIDDEN/CSRF_INVALID，404 NOT_FOUND，409 VERSION_CONFLICT/LAST_ADMIN/ACCOUNT_STATE_CONFLICT/PASSWORD_UNCHANGED/USERNAME_TAKEN，422 VALIDATION_ERROR，503 IDENTITY_UNAVAILABLE。失败不返回密码输入。

## 内容接口

当前集合与来源接口见 [集合管理](M2/M2_集合管理与来源读取.md)、[文本导入](M2/M2_文本资料导入.md)及 [来源删除](M2/M2_来源删除与重新导入.md)。源码 Controller 和 HTTP 测试是实际字段核对入口；尚未提供可执行 OpenAPI，不把手写说明称为生成Schema。

## 迁移、回退和边界

新增 V9 仅创建管理锁及无正文安全事件表，不修改已部署V1–V8。回退应用时保留V9及安全版本，不能回填旧 auth_version 或删除审计。账户注销与跨模块清理尚未完成。


## S3文本索引、搜索与引用（已落地首片）

B=`/sources/{sourceId}/versions/{versionId}`，均在/api/v1下；普通浏览器继续使用Cookie/Origin/CSRF。来源/集合归属由可信Principal确定，管理员仅可重建本人来源。

- GET `B/index-builds`：当前修订的索引摘要，state可为queued/building/ready/failed/revoked及调度投影blocked；含buildId?/parsingRevisionId/chunkCount/failureCode?/retryable。
- GET `B/index-builds/{buildId}`：同属该来源快照的历史任务摘要；错配/无权404。
- POST `B/index-builds/{buildId}/retry`：Idempotency-Key、空JSON对象；失败任务创建新build，同键幂等；普通用户可操作本人来源。
- POST `B/index-builds`：仅admin且仍有对象归属，体为parsingRevisionId/indexProfile=text-default-v1/rebuild=true、幂等键；日常首次构建由解析事务事件自动触发，页面无此按钮。
- POST `/collections/{id}/search`：query必填；topK可选字段暂保留兼容（1～20），实际召回条数由管理员活动配置决定，前端不再提交固定值；返回results、notIndexedCount、scopeDigest。无就绪范围不调用向量服务；范围变化409，超100就绪来源422，预算429，依赖503。每项有sourceId/sourceVersionId/parsingRevisionId/buildId/chunkId/parentId/title/snippet/text/exactMatchLocator/contextLocator/contextTruncated/isCurrent/distance。
- GET `B/parsing-revisions/{revisionId}/chunks/{chunkId}?buildId=...`：点击结果再次授权并定位原文；chunkId为64位小写hex，范围按Unicode码点；已清理历史引用410，来源撤销或无权404。

以上成功返回200（包含幂等重试/重建受理），不返回leaseToken、物理集合名或完整索引清单。现有来源详情保留indexing字符串并新增indexBuild可空摘要，searchable按有效活动head计算。Python内部API请求Schema见[生成OpenAPI](../ai-service/openapi.json)，Java不是通过PythonCookie调用。

TXT/Markdown 解析使用内部服务身份。Java 调用 Python 的 `POST /internal/v1/source-processing-tasks` 生成候选。Python 通过 `GET /internal/v1/source-processing-inputs/{job}?attempt={attempt}` 读取原件，请求携带 `X-Task-Token`，租约失效或来源已删除返回 404。Java 在提交响应丢失时按任务与次数查询短期候选，正式发布仍校验任务租约。字段与错误状态见[迁移教程](M2/M2_LangChain文档与检索迁移.md)。

Java提供GET `/internal/v1/index-inputs/{buildId}?attempt=...`：独立服务Bearer身份加X-Task-Token，当前任务/epoch/租约均有效才返回正式blocks。用户Cookie不能替代服务凭据，该安全链不改变/api/v1的CSRF策略。

## 平台配置与 PDF 基础接口（已实现部分）

PDF业务调用链已实现，能力是否开放由管理员配置控制；真实MySQL/OSS/浏览器/供应商联调仍待执行。

| 方法与路径 | 认证与输入 | 输出和状态 |
| --- | --- | --- |
| GET `/api/v1/source-capabilities` | 已登录，无查询参数 | 200：configVersion、formats、pdfMaxFileBytes、textMaxFileBytes；no-store |
| GET `/api/v1/admin/platform-config` | admin，无查询参数 | 200：version、pdfEnabled、pdfMaxFileBytes、textMaxFileBytes、mineruModelVersion、topK、mineruKeyConfigured、pdfLimits；首次读取初始化配置；无密钥明文 |
| GET `/api/v1/admin/platform-config/revisions` | admin，无查询参数 | 200：最近50个上述配置修订，版本倒序；无密钥明文 |
| PUT `/api/v1/admin/platform-config` | admin、Origin/CSRF；expectedVersion、pdfEnabled、两类上传字节限额、mineruModelVersion、topK必填；mineruApiKey可空表示沿用；reason最多500字符；pdfLimits可选 | 200新版本；400 INVALID_PLATFORM_CONFIG/INVALID_REQUEST；409 PLATFORM_CONFIG_VERSION_CONFLICT或MINERU_NOT_CONFIGURED；503 PLATFORM_SECRET_KEY_UNAVAILABLE；密钥不回显 |
| GET `/internal/v1/source-processing-inputs/{jobId}/configuration?attempt=...` | 服务Bearer及X-Task-Token UUID；仅有效且已授权PDF任务租约、活动来源和configVersion | 200：configVersion、mineruModelVersion、limits、mineruApiKey；no-store；401/404/503；明文仅供Python受理时加密保存 |
| POST `/internal/v1/pdf-review-candidates/{job}/{attempt}`及`/failure` | 服务Bearer + `X-Task-Token`；回传必须绑定有效PDF任务、尝试、配置和原件摘要 | 202接收；400/404/409/422表示无效、撤权、冲突或结构超限 |
| POST `/internal/v1/source-processing-inputs/pdf-review-candidates/{job}/{attempt}/artifacts/{artifactId}` | 服务Bearer +任务token；PNG/JPEG内容及页/宽高/SHA-256元数据 | 202；校验后私有OSS保存并结算派生资源额度；无权404、冲突409、超限413 |

学习者在 `B=/sources/{sourceId}/versions/{versionId}` 下使用 `GET /processing-jobs/{jobId}/pdf-review` 读取候选，`PUT /processing-jobs/{jobId}/pdf-review/pages/{page}` 提交 `expectedVersion`、`reviewStatus=confirmed|skipped` 与块编辑，`POST /processing-jobs/{jobId}/pdf-review/publish` 提交 `expectedVersion` 发布。校对图像经同一候选artifact授权路径读取；所有操作再次核验来源所有权。全部页面离开pending后才能发布；发布写入不可变修订并自动登记索引请求。

pdfLimits的整数属性和允许范围由 `platform/PdfProcessingLimits.java` 定义：输入字节、页数、ZIP压缩/解压/条目/JSON、解析块与正文码点、图片数/字节/像素、派生总量、表格行/列/单元格、供应商期限。上传pdfMaxFileBytes必须与maxInputBytes一致，平台部署边界不超过200,000,000 bytes；TopK为1～20；文本上限不超过20 MiB。新修订写入配置及审计；旧登记继续按其configVersion核验。Java PDF任务经内部 `/internal/v1/pdf-tasks` 以 `source-processing-2` 受理，候选/图片由独立内部路径回传。真实MySQL V13/V14迁移尚未验收。

新增Flyway V10仅创建索引请求、构建、头、命令及队列锁表；回退关闭learnweave.index.enabled并停止派发，保留表与墓碑。Python独立AI数据库用Alembic0001～0002，不和Java共表或共事务。实际验证及未执行项见[教程证据](M2/evidence/s3/verification-2026-11-29.md)。


## 管理员向量配置（2026-12-10）

| 方法与路径 | 调用与鉴权 | 入参 / 出参及状态 |
| --- | --- | --- |
| GET `/api/v1/admin/embedding-config` | admin；代理 AI 内部服务，no-store | 200：version文件摘要、provider、baseUrl、model、dimensions、batchSize、maxInputTokens、externalProcessingAllowed、apiKeyConfigured、activeModel、activeDimensions、activeProfile、blockedReason、restartRequired；不返回密钥。401未登录、403非管理员、503依赖不可用。 |
| PUT `/api/v1/admin/embedding-config` | admin、Origin/CSRF；固定内部地址 | expectedVersion为64位十六进制摘要；model为1–128位字母数字点下划线短横线；dimensions整数1–4096；batchSize整数1–10；maxInputTokens整数1–32768且不得小于当前childTokenLimit；externalProcessingAllowed布尔；apiKey可空/空白表示沿用、最长2048。200保存结果同GET；400校验失败；409 RUNTIME_CONFIG_VERSION_CONFLICT；503文件或服务不可用。 |

Python内部对应 GET/PUT `/internal/v1/runtime/embedding`，均要求内部服务Bearer，直接无权401；422表示输入不合法，409版本冲突，503文件读写不可用。Schema以 ai-service/openapi.json 的 EmbeddingChange 为准；不允许额外字段。Java将输入422映射为400。保存仅落盘、重启AI后生效，不能将200解释为供应商可用性或内容质量通过。当前基础配置只管理阿里云文本模型；模型/维度切换后的索引重建沿用已有受控接口。
