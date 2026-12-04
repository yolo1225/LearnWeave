# business-backend 开发约定

本文件只约束 `business-backend/`。先遵守根目录 `AGENTS.md` 和 `docs/project-conventions.md`，再按任务读取 `docs/design.md`、`docs/api-java.md`、对应 M1/M2 教程及当前测试。这里的工程规则不能改写现有 `/api/v1` 或已部署数据契约。

## 目录与分层

- 根包为 `com.example.learnweave`；业务模块按 `identity`、`content`、`learning`、`assessment`、`ai`、`insight`、`platform` 组织。
- `controller` 只做 HTTP 参数绑定、鉴权入口、调用入口 Service 和响应包装。
- `dto` 放请求和响应对象；`entity` 放持久化对象；持久化对象不直接作为 API 返回值。
- `service` 放入口接口，`service.impl` 放实现和事务编排；Controller 依赖接口，不依赖实现类。
- `mapper` 只负责 MyBatis 持久化；跨模块不得直接访问别的模块 Mapper 或表。
- `config`、`security`、`storage`、`processing`、`task` 只放对应的技术适配和后台执行职责。
- `common` 仅放确实跨模块复用的响应、异常、请求 ID 和基础能力；业务规则留在业务模块。

不要新增无明确归属的 `util`、`manager`、`helper`、`service.internal` 或万能 DTO 容器。一个 Java 文件只放一个公开顶层类型。

## API、权限与异常

- 新 Java 接口使用 `/api/v1`、camelCase JSON、UTC ISO-8601 时间和不透明公开 ID；数据库列、SQL、Redis key 使用 snake_case。Python 内部 API 以 `ai-service/openapi.json` 为准。
- 复用 `ApiResponse`、`ApiError`、`RequestIdFilter` 和统一异常处理。错误码是客户端分支依据，message 是展示信息，不把异常文案当协议。
- owner、learner、角色和来源版本从服务端认证上下文取得，禁止信任请求体、查询参数或路径中的替代 owner。Service 层再次做归属和状态检查。
- 成功/失败响应、状态码、字段错误、未知字段、无权限、资源不存在、版本冲突和重复请求要有测试。
- 日志使用请求 ID、对象 ID、任务 ID 和状态等必要关联字段；不得记录密码、Cookie、Token、完整请求、资源正文、答案、模型密钥、OSS 授权 URL 或 SQL 凭据。

## MyBatis、事务与异步

- 简单单表查询、插入和条件更新使用注解；复杂联表、动态 SQL、递归/聚合、行锁、批量写入和复杂映射使用 `src/main/resources/mapper` 下 XML。
- XML namespace/id、Mapper 方法和参数名必须一致；复杂结果使用显式映射。不要为同一简单查询维护两套实现。
- Service 负责事务、版本 CAS、幂等、配额和跨表原子性；Mapper 不编排业务。事务中不调用远程模型、做长时间文件处理或无限循环。
- 文件、OSS、解析、索引和数据库的跨存储操作使用状态机、补偿和可恢复失败，不能假设一次调用同时提交所有资源。
- 长任务持久化受理、执行、成功、失败、取消和恢复状态；迟到结果不能覆盖已完成的新状态。重试有上限，重复通知必须幂等。
- 模型输出先做结构、权限、来源版本和业务有效性校验；普通业务状态不由模型直接写入。

## 数据库与配置

- Java 迁移文件按项目既定迁移目录顺序新增，不修改已部署迁移或历史数据。首次引入新表时同时提供约束、索引、回填/回滚说明和隔离测试。
- 业务数据库和 SQL 评测数据库分离；测试不能连接用户业务库。精度敏感值使用明确的十进制/整数语义，时间按 UTC 保存。
- 数据库、Redis、OSS 和模型凭据只从受保护运行时配置读取；不提交本机配置、真实密钥、`target/` 或临时导出。

## 测试与命令

在本目录运行：

```powershell
.\mvnw.cmd clean test
.\mvnw.cmd -DskipTests compile
```

新增业务至少覆盖单元或 Service 规则、HTTP 契约、权限隔离和失败路径；涉及 SQL/迁移时补真实 MySQL 隔离测试；涉及异步时补重复、取消、重试、进程中断和迟到结果。使用真实 MySQL 时只通过 `LW_MYSQL_TEST_URL`、`LW_MYSQL_TEST_USER`、`LW_MYSQL_TEST_PASSWORD`，测试自行创建随机库并清理。

编译或测试通过只能证明对应技术层级。交付时把 AC 编号、命令、环境、数据、实际结果和未覆盖边界写入对应证据文档。
