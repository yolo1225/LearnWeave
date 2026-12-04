# LearnWeave · AI 辅助学习平台

**从学习目标和手头资料出发，找到学习顺序，在讲解、练习与反馈中持续进步。**

LearnWeave 面向零基础和已有一定基础的学习者，围绕具体目标组织资料、学习路线和个性化资源。希望解决的核心问题是：资料很多，却不知道先学什么、如何练习，以及下一步该补哪里。

## 核心能力

- **资料管理**：整理自己的学习资料，为讲解和练习提供可追溯的来源。
- **学习路线**：围绕目标安排学习顺序，结合当前基础按需诊断。
- **个性化资源**：生成、保存和复用讲解、示例与练习，根据反馈补充薄弱内容。
- **练习与验证**：结合练习、错题和独立测验了解学习进展，调整后续学习内容。

以上是产品建设方向，完整学习流程仍在开发中。

## 当前进展

项目正在重构，当前工作区包含 Java 业务后端、Vue 前端和独立 Python 索引服务，已有账号注册、登录，以及资料集合、文本资料导入与删除等开发切片。前端已接入身份接口，学习页面仍在建设；部分后端能力仍需前端联调和完整验收。

首个计划落地的学习案例是 **MySQL 基础与 SQL 实践**，覆盖基础查询、聚合与多表关联，尚未实现完整教学与隔离评测流程。S3文本索引服务已拆分落地，真实阿里云模型调用、后续AI生成能力和生产部署仍待完成。当前仅有已列明的 Java 业务与 Python 索引切片；学习与评测能力以各自页面与接口状态为准。

## 技术栈

- **前端：Vue 3 + TypeScript + Vite**，构建学习界面，并在开发时代理业务 API。
- **业务后端：Java 21 + Spring Boot**，处理账号、资料与学习业务；采用模块化单体组织代码。
- **数据层：MySQL 8 + MyBatis + Flyway**，保存业务数据、执行查询并管理数据库迁移；Redis 支持登录会话。
- **文件存储：私有 OSS**，用于资料原件存储，相关能力仍需真实环境联调。
- **AI 方向：Python + FastAPI + LangGraph + ChromaDB**，独立FastAPI/Chroma文本索引首片已落地，LangGraph生成与多步AI任务仍属后续建设。

具体架构与实施边界见 [系统设计](docs/design.md)。

S3的YAML配置、Chroma安装与启动、AI库迁移及实际证据见[索引检索教程](docs/M2/M2_索引检索与引用.md)；日常可双击 `ai-service/tools/start-local.bat` 在同一可见终端运行Chroma和AI，按Ctrl+C或关闭该窗口即可停止本次启动的两个服务。阿里云模型名与API Key留空，不使用模拟向量冒充真实召回。

## 快速开始

以下命令适用于 Windows PowerShell，从仓库根目录开始。需要 JDK 21、Node.js 与 npm，以及可连接的 MySQL 8、Redis；资料导入还需要 OSS 配置。

### 1. 准备本地配置

创建 MySQL 开发数据库，并在 `business-backend/src/main/resources/application-local.yaml` 中填写本机数据库连接和密码、Redis 密码、JWT 签名密钥及 OSS 配置。该文件用于本地配置，不提交密钥。

配置项以 [后端应用配置](business-backend/src/main/resources/application.yaml) 为准；JWT 与会话配置步骤见 [账号登录教程](docs/M1/M1_账号登录.md)，OSS 环境变量与存储配置见 [资料导入教程](docs/M2/M2_文本资料导入.md)。Java 进程不会自动读取根目录 `.env`。

### 2. 启动后端

```powershell
Set-Location business-backend
./mvnw.cmd spring-boot:run
```

后端默认监听 `http://localhost:8080`，启动时由 Flyway 执行数据库迁移。

### 3. 启动前端

在另一个终端，从仓库根目录运行：

```powershell
Set-Location frontend
npm ci
npm run dev
```

打开 [LearnWeave](http://localhost:5173/)。前端将 `/api/v1` 请求代理到 Java 后端的 8080 端口。已有服务运行时直接复用，避免重复启动。

## 如何体验

当前可从注册和登录开始，进入学习工作台查看页面。资料管理后端的接口操作与验证步骤见 [个人资料集合教程](docs/M2/M2_个人资料集合.md) 和 [资料导入教程](docs/M2/M2_文本资料导入.md)；页面入口不代表对应学习功能已完成。

以未来的 MySQL 学习流程为例：提出“学会多表查询”的目标，选择资料并确认路线，阅读 JOIN 讲解、完成练习，再通过独立 SQL 任务验证掌握情况，依据结果补充资源。这是待实现的使用场景。

## 进一步了解与参与

- [文档入口](docs/README.md)：了解开发记录、实现状态和验证证据。
- [产品需求](docs/requirements.md)：了解面向谁、解决什么问题以及验收标准。
- [模块划分](docs/modules.md) 与 [系统设计](docs/design.md)：了解业务边界和技术方案。
- [贡献与工程约定](docs/project-conventions.md)：准备参与开发时查阅。

欢迎围绕实际学习体验反馈问题，或参与具体功能的开发与验证。提交问题时，请说明操作步骤、预期行为和实际结果，并去除账号凭据与个人资料。
