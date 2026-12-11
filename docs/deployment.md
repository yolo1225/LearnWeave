# 本地运行与验证

> 状态：当前 Java/Vue 工作区操作说明；更新：2026-11-29。当前 Java/Vue 与 Python 索引服务的入口见本文件后续章节和 ai-service/README.md。

## 环境与启动

需要 JDK21、Node/npm、MySQL8、Redis及私有OSS。依赖版本见业务后端 pom.xml 和前端 package-lock.json。Java不会自动读取根目录.env。

在受保护运行环境设置数据库密码、REDIS_PASSWORD、JWT_SECRET_BASE64、OSS_BUCKET、OSS_REGION、OSS_ENDPOINT、OSS_ACCESS_KEY_ID、OSS_ACCESS_KEY_SECRET。本机 application-local.yaml 被Git忽略，只用于本地。不要复制它或 target/classes 中的本机凭据到发布包。管理员配置页面保存 MinerU 密钥前，还须设置 `PLATFORM_CONFIG_ENCRYPTION_KEY` 为 Base64 编码的 32 字节随机主密钥；页面密钥会用它进行 AES-GCM 加密，主密钥轮换需先规划已存密文迁移。PDF 业务 worker 当前未接入，设置主密钥只让密钥配置具备加密存储条件，不会启用 PDF 上传或解析。当前基础配置默认local且Cookie Secure默认关闭的部署问题未包含本轮修复，不能直接据此发布生产。

```powershell
# 在 business-backend
.\mvnw.cmd spring-boot:run
# 在 frontend 的另一终端
npm ci
npm run dev
```

前端 localhost:5173；Java localhost:8080；健康检查 GET /actuator/health。前端代理 /api/v1 到8080。先检查已有进程，避免重复启动。Flyway自动执行db/migration，部署前备份并在隔离库验证；不修改已部署迁移。

## 自动验证

S3本机已安装并验证Chroma1.5.8，Python服务和向量服务分别使用8001/8002。当前实际启动及配置见[S3教程第0节](M2/M2_索引检索与引用.md)，完整教学步骤见[第3.1节](M2/M2_索引检索与引用.md#chroma-local-config)。模型/API Key仍为空，真实阿里云调用未执行。

```powershell
# business-backend；聚焦测试不启动完整应用
.\mvnw.cmd '-Dtest=AccountServiceImplTest,AuthHttpTest,SourceHttpTest,SourceListCursorTest,LoggingTest' test
# frontend
npm run lint
npm run test
npm run build
```

真实MySQL测试要求 LW_MYSQL_TEST_URL 为服务器根URL（jdbc:mysql://host:3306/），配套 LW_MYSQL_TEST_USER/PASSWORD；测试仅创建/删除 lw_source_test_* 或 lw_identity_test_* 随机库。勿使用生产服务器。命令：

```powershell
.\mvnw.cmd '-Dtest=SourceMysqlTest,IdentityMysqlTest' test
.\mvnw.cmd '-Dtest=RedisSessionStoreTest' '-Dauth.test.redis.port=6379' test
```

Redis专项要求隔离、无需密码的测试Redis；不要为测试关闭现有服务认证。CI使用专用MySQL/Redis服务，并设置上述变量。没有环境时显示跳过，不算集成通过。
普通全量test中的contextLoads仍会读local开发配置并启用定时任务，测试隔离问题另行修复前，不在业务环境运行全量test。

## 实际验收

见 [现场验收清单](testing/live-acceptance.md)。真实OSS、浏览器、第二设备、备份恢复结果必须单独记录；测试替身和构建成功不代表上述验收通过。AI、SQL评测及完整学习闭环仍在建设，不能用页面样例完成验收。

<a id="s3-chroma-local"></a>

## S3：ChromaDB与Python服务

完整安装、配置、启动、合成向量读写、重启持久化及排错步骤统一维护在[S3教程步骤3.1](M2/M2_索引检索与引用.md#chroma-local-config)，此处仅保留运行入口，不复制第二套操作说明。

Chroma客户端和本地启动工具统一读取本机 `ai-service/config/application-local.yaml`（已提供example模板及初始化工具）；host、port、ssl及dataDirectory均在文件中配置，不从环境变量覆盖。该文件是LearnWeave自定义格式，由教程中的加载器转换为Chroma官方CLI参数，不是Chroma原生config_path文件。默认本机127.0.0.1:8002；Java/Vue当前启动方式保持不变。

上述配置模板、Python加载器和启动工具现已创建，实际文件见ai-service。已在本机独立环境安装锁定依赖、创建AI库与最小权限账号并验证Chroma；JavaV10迁移已在隔离库验证，开发业务库在后端启动时应用。Redis及完整Java会话链本轮未启动验证，不能据此声称完整现场验收通过。


## 配置与测试清理（2026-12-04）

根目录旧 `.env.example` 已删除，Java 不读取 `.env`；Java 本机配置仍用受保护的 `application-local.yaml`，Python 用 `ai-service/config/application-local.yaml`，模板见该目录的 `application.example.yaml`。
Java 共享配置默认数据库用户为 `learnweave`，需在本机创建最小权限账号或明确覆盖用户名。可通过 `SPRING_DATASOURCE_URL/USERNAME/PASSWORD`、`SPRING_PROFILES_ACTIVE`、`ALLOWED_ORIGINS`、`INDEX_ENABLED`、`INDEX_BASE_URL`、`INDEX_SERVICE_TOKEN` 覆盖部署差异。数据库连接默认 UTC。生产环境必须显式配置安全 Cookie 与允许来源。
Vite 开发代理可用 `LW_API_PROXY_TARGET` 覆盖，默认仍为 Java 8080；它仅用于开发代理。
Python Chroma 的 `dataDirectory` 支持绝对路径；相对路径相对于配置文件父目录的上一级（服务根目录）解析，模板默认 `.local/chroma/data`，不依赖某个 Windows 用户名。

Java 默认测试不依赖启动整套应用；启用基础设施启动冒烟测试时设置 `LW_STARTUP_SMOKE=true` 并准备数据库、Redis、JWT、OSS 配置。CI 显式启用该测试。Python CI 使用真实隔离 MySQL 与本机临时 Chroma，供应商仍使用替身，不代表真实模型质量通过。
OSS 客户端超时（连接申请 2 秒、连接 3 秒、读取 10 秒、请求 30 秒）、下载 120 秒及上传并发 2 是有界资源策略初值，保留现有行为；调整需结合容量和取消恢复验证，不作为已测性能指标。

## 2026-12-10 本机启动故障验证

- 本机 root 连接成功；V14 在 content_revision_artifacts 外键创建失败。数据库默认 utf8mb4_unicode_ci，而 V4 显式 utf8mb4 建立的父表 block_id 为 utf8mb4_0900_ai_ci。
- V14 此前仅失败、未成功应用；为最后一张表补齐与 V4 一致的 DEFAULT CHARSET=utf8mb4。先将本机开发库完整备份至受忽略的 tmp/backend-v14-before-recovery.sql，再确认新增表为空、新增列均无非默认数据，撤销失败 V14 的部分 DDL 和失败记录，保留 V1–V13 后重启执行成功。备份含开发数据，不得提交或发布。
- SourceMysqlTest 隔离随机库显式使用 utf8mb4_unicode_ci，复现数据库默认值不同的条件；执行 SourceMysqlTest#migrationsAndImportProcessReadRoundTrip，1 项通过，14 个迁移通过。测试中另修复 SourceMapper.xml 的 result_token_hash 构造参数别名，使用 _byte[] 对应 Java byte[]。原始输出 tmp/backend-v14-regression.log。
- Java 实际启动成功、监听8080（tmp/backend-startup-fixed.log）；健康接口503，原因是 Redis 127.0.0.1:6379 拒绝连接。另观察到 Python 索引服务不可达和 OSS UserDisable；不能声明完整依赖或业务联调通过。验证后停止本次Java进程，释放端口供IDE启动。


## 管理员模型配置（2026-12-10）

管理员页面现可管理MinerU/PDF与阿里云文本向量参数。MinerU业务密钥通过Java加密配置修订保存；Python文件的mineru.apiToken仍仅供探针使用。向量管理接口读写当前AI启动参数--config指定的受保护YAML，保持原文件作为唯一执行配置；无路径或文件不可写时明确失败。页面不回显密钥，空密钥沿用。

向量保存后，运行进程仍用原参数；页面显示restartRequired及当前运行模型/维度。等待执行任务结束后重启AI，再刷新配置确认。更换模型/维度后需重新建立对应索引，不自动混用历史空间。页面保存不调用供应商验证接口；模型有效性、费用和生成质量要单独验收。生产配置文件写权限和密钥托管仍需专门交付，本机可写YAML不是生产配置中心。

详见[模型配置管理教程](M2/M2_模型配置管理.md)。本机已导入原有MinerU密钥并开启PDF，向量配置读取/保存与鉴权边界已验证；未据此声称真实PDF业务或付费模型调用通过。

## PDF图片暂存与错误分派修复（2026-12-11）

PDF worker出现DataError时，先查看安全诊断码，不能把SQL参数、图片或密钥输出日志。本机发现pdf_execution_artifacts.data为BLOB，隔离库100000字节写入复现1406。新增Alembic0007扩大为LONGBLOB；应用单图/总量限制继续生效。模型同步使用MySQL LONGBLOB变体，SQLite测试保持LargeBinary。旧0005/0006未改写。

迁移前完整备份AI开发库到受忽略的tmp/ai-before-0007.sql。运行账号learnweave_ai无ALTER权限，使用临时受保护管理员配置执行迁移，完成后删除临时配置，不提升运行账号权限。本机版本0007及longblob已核对。回退先停止worker；0007 downgrade在存在超过65535字节数据时明确拒绝，先完成传输/清理或保留备份，不能强制截断。迁移不重置batchId、不新建供应商提交；既有任务按检查点重试。

隔离库原始结果tmp/pdf-capacity-mysql.log：旧BLOB复现1406、升级后100000字节读写通过、危险回退拒绝、空表回退及再次升级通过。Python test_pdf_execution.py八项通过。该证据不代表真实PDF整链路完成。

另修复Java安全链的容器ERROR分派：仅DispatcherType.ERROR允许错误渲染，直接REQUEST /error及业务路径仍须认证。用户贴出的response already committed属于原始异常后的二次错误，不证明原始流式响应失败已解决；继续按前序日志定位真实首次失败。

2026-12-11补充实测：应用0007后本机暂存15个派生资源，最大487361字节，超过旧BLOB上限，容量阻塞已解除；任务仍处于供应商等待/处理状态，未声明候选发布成功。Java新增回归分别检查ERROR分派进入错误处理及普通REQUEST /error仍401，避免把错误分派放行扩大为公开业务路径。

### 2026-12-11 PDF 回调路由修复

Python 候选结果与失败通知调用 `/internal/v1/pdf-review-candidates/{job}/{attempt}` 及 `/failure`；Java 原 Controller 类级路径额外叠加了 `source-processing-inputs`，导致未匹配 Controller。现已按 `docs/api-java.md` 修正；原件、配置及图片上传路径保持现有契约，服务 Bearer 和任务 Token 校验保留。不涉及数据迁移，已有任务 ID、尝试及供应商批次不重置。Java 进程需重启加载修复。

验证：`business-backend` 下运行 `.\mvnw.cmd -q -Dtest=IndexServiceSecurityTest test`，4 项通过，0 失败；覆盖结果与失败回调 202、未认证 401、图片上传路由及原件/配置入口。原始日志：本机忽略目录 `tmp/pdf-callback-route-tests.log`。此结果不代表真实 PDF 全链路完成；失败回调中的原始处理错误仍需单独确认。

### 2026-12-11 PDF 页面保存 CSRF 修复

页面确认和跳过共用的 `updatePdfReviewPage` 曾直接发送 PUT，缺少 `X-CSRF-Token`；现与其他写操作一致，先通过现有 `/api/v1/auth/csrf` 获取令牌再提交。后端 CSRF 校验保持启用，无数据迁移。前端 `pdfReview.test.ts` 3 项通过，覆盖确认、跳过及认证失败后不提交；前端构建通过（仍有已有包体积提示），不代表真实页面持久化端到端验收已完成。

### 2026-12-11 PDF 页面确认持续 409 修复

真实隔离 MySQL 回归复现：`reviewedPdfPage` 为跨两表 UPDATE，成功更新页面状态及候选版本时返回影响行数 2；Service 原先严格判断等于 1，误报版本冲突并回滚。现改为更新行数大于 0，原有 pending 和 expectedVersion 条件及事务锁仍保留。同时锁版本查询改为可空 Long，版本不匹配无记录时返回明确 409，避免基本类型空值映射异常。

`SourceMysqlTest#pdfPageConfirmationCommitsBothRowsAndRejectsStaleVersion` 在随机隔离库测试，修复前失败、修复后通过；验证页面与版本提交，以及旧版本被拒绝。测试库自动清理，未修改用户资料。日志：本机忽略目录 `tmp/pdf-review-mysql-before.log`、`tmp/pdf-review-mysql-after.log`。需重启 Java 应用加载 Service 与 Mapper 修复；本轮未确认用户实际页面端到端保存结果。

### 2026-12-11 已发布 PDF 校对空态修复

来源详情过去在 processing.state=succeeded 后仍挂载待校对工作区，但候选读取仅允许 awaiting_review，因此已发布内容可检索时仍显示“候选尚未就绪”。现成功状态不再挂载校对工作区，沿用真实正文读取和已发布 PDF 内容组件；不会修改任务或索引数据。前端构建通过，实际浏览器展示待现场确认。

### 2026-12-11 已发布 PDF 表格重复与图片读取修复

结构化表格仅显示 cells，body 继续用于检索和非结构化回退，避免重复正文；补 rowspan 和可键盘滚动区域。发布图片查询原先将 content_source_objects.upload_id 数字外键与 content_file_uploads.upload_id UUID 比较，改为连接 u.id=o.upload_id。只读本机验证旧查询命中 0、新查询命中 15 条已发布图片引用；未修改数据或重提供应商任务。组件回归 1 项通过、前端构建通过；Java 需重启加载 Mapper XML，真实 HTTP 图片字节读取仍待现场验证。
