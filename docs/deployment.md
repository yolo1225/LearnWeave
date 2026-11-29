# 本地运行与验证

> 状态：当前 Java/Vue 工作区操作说明；更新：2026-11-29。Python 原型已移除，历史运行参考见 runtime-current.md。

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
