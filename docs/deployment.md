# 本地运行与验证

> 状态：当前 Java/Vue 工作区操作说明；更新：2026-11-29。当前 Java/Vue 与 Python 索引服务的入口见本文件后续章节和 ai-service/README.md。

## 环境与启动

需要 JDK21、Node/npm、MySQL8、Redis及私有OSS。依赖版本见业务后端 pom.xml 和前端 package-lock.json。Java不会自动读取根目录.env。

在受保护运行环境设置数据库密码、REDIS_PASSWORD、JWT_SECRET_BASE64、OSS_BUCKET、OSS_REGION、OSS_ENDPOINT、OSS_ACCESS_KEY_ID、OSS_ACCESS_KEY_SECRET。本机 application-local.yaml 被Git忽略，只用于本地。不要复制它或 target/classes 中的本机凭据到发布包。当前基础配置默认local且Cookie Secure默认关闭的部署问题未包含本轮修复，不能直接据此发布生产。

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
