# Cognivia Next · AI 辅助领域学习平台

Cognivia 是支持不同领域目标的 AI 辅助学习平台，首要价值是帮助学习者知道该学什么，并按清晰顺序持续学习。学习者可从目标或资料进入，通过学习、练习与验证查漏补缺。首个重构案例为“MySQL 基础与 SQL 实践”（`mysql_basics`），目标是完成基础查询、聚合与多表关联；现有 `ai_app_dev` 数据仍作为旧运行夹具保留。

核心业务是围绕学习目标、当前基础和选定来源生成、保存及复用个性化学习资源，并根据反馈进行补救和后续调整；复杂交互式教材编辑器属于候选能力。

项目现按可对外运行、持续维护的产品重构，不再以比赛交付为目标。工程能力通过权限隔离、事务与并发、AI 异步恢复、检索质量、性能成本和交付运维的实际实现与可复现结果证明。

```text
目标或资料 -> 确认路线（按需诊断）-> 生成或复用个性化资源
-> 学习与练习 -> 反馈及补救资源 -> 独立验证 -> 调整后续路线与资源
```

## 项目状态

当前代码已包含诊断、画像、路径、资源、导学、错题、知识导入与审核链路；需求基线已补充灵活入口、个人资料、路线确认、阅读工作区，以及首轮额度和验收默认值，建议参数仍待验证。现有代码仍有诊断/画像前置与资源生成链路，尚未实现上述新流程、MySQL 教学案例与隔离评测、Java 运行栈或生产部署。

- **现有运行**：Vue 3/TypeScript + FastAPI/Python + LangGraph + MySQL + ChromaDB + Redis。
- **重构目标，尚未实现**：Java 21/Spring Boot 负责业务模块，Python/FastAPI/LangGraph 负责 AI；允许重新设计业务与数据模型，按纵向切片验证。
- **LangGraph 范围**：需要路由、推理、补检索和恢复的 AI 任务；普通业务操作使用常规服务。

## 文档入口

完整状态与引用规则见 [文档治理](docs/README.md)。日常按职责读取：

1. [产品需求](docs/requirements.md)：用户、学习闭环与验收证据。
2. [模块划分](docs/modules.md)：七个业务模块、现状和缺口。
3. [系统设计](docs/design.md)：Java/Python 边界与迁移方案。
4. [工程规范](docs/project-conventions.md)：兼容、证据、验证与协作。

现有实现见 [Python 运行参考](docs/runtime-current.md)、[API v1](docs/api-v1.md) 与 [Agent V10](docs/contracts/v10/agent-contract-v10.md)。已删除被替代的比赛需求、背景、复核清单与迭代计划；[历史验收记录](docs/archive/README.md) 仅保留原始证据。

## 运行现有原型

安装并启动 Docker Desktop，按 [本地运行与环境配置](docs/deployment.md) 配置后运行：

```powershell
.\start.bat
```

本地前端：[localhost:5173](http://localhost:5173/)；后端：[API 文档](http://localhost:8000/docs)；[依赖健康](http://localhost:8000/api/v1/health/dependencies)。

该入口初始化完整提交夹具；已有其他基线时会拒绝混合加载。处理已有数据应先备份并选择迁移方案。生成依赖真实模型与 Candidate 索引，配置和重建步骤见部署说明。当前 Compose 使用本机 API 地址与开发前端，远程试用需完成生产部署切片。

## 验证

代码检查沿用 [部署说明](docs/deployment.md) 的命令，模型评测见 [评测说明](test_script/README.md)。内部审核分数、独立质量评估和真实学习效果分开报告，历史成绩不代表当前代码已经重新验收。

产品范围与验收以需求为准，职责以模块为准，技术与数据边界以架构为准，不另设交付排期文档。
