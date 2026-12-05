# LearnWeave Python索引服务

Python3.12；独立MySQL数据库、Chroma1.5.8；不访问Java业务表，不读取环境变量覆盖配置。完整安装、初始化和本机运行见[开发教程](../docs/M2/M2_索引检索与引用.md)。

当前LangChain依赖：Core 1.9.0、Text Splitters 1.2.0、LangSmith SDK 0.16.8；外部追踪保持关闭。升级和验证记录见[LangChain迁移教程](../docs/M2/M2_LangChain文档与检索迁移.md)。

1. 用独立虚拟环境安装 `python -m pip install -r requirements.lock`。
2. 从 `config/application.example.yaml` 准备受保护的 `application-local.yaml`；模型和API Key按要求留空。新本机可用tools/bootstrap_local.py创建运行/迁移账号并生成服务Token，已有配置拒绝覆盖。迁移账号配置与运行账号配置分开，均不提交Git。
3. 使用迁移账号执行 `python -m alembic -x config=config/application-migration.local.yaml upgrade head`。
4. 双击 `tools/start-local.bat`，在当前终端依次启动ChromaDB（8002）和AI API/worker（8001）；按Ctrl+C停止本次启动的两个服务，关闭终端也会停止。旧Chroma仍单独运行时，先在旧窗口按Ctrl+C。

health/独立验证：`python -m app.indexing.chroma_client heartbeat --config config/application-local.yaml` 与smoke、persist-create/persist-check；这些操作不调用Embedding。模型名/Key缺失或未允许外部处理时阻止调用；不需要填写单价，费用未知不会阻断。阿里云baseUrl可按地域/业务空间修改；配置模型后核对维度与模型限额。

Java使用配置中的同一serviceToken调用内部API；Python 从 Java 固定地址按解析租约读取原件，按索引租约读取正式正文。升级到 Alembic 0004 后再启动 AI 服务。新 TXT/Markdown 导入依赖 Java 的 `learnweave.index.enabled`、双方服务地址和共享 Token。模型凭据只影响向量化。API/worker在同一进程，任务、清单、批次和调用账本在MySQL持久化，执行重启可恢复；不依赖内存后台任务保存状态。禁止用运行账号执行迁移。

测试：`python -m unittest discover -s tests -v`。真实MySQL/Chroma测试要求LW_MYSQL_TEST_URL/USER/PASSWORD，URL只允许服务器根地址，测试自行创建并清理随机lw_ai_test_*库；该环境变量约定仅用于测试，不是应用配置方式。没有环境会跳过，不算集成通过。供应商使用替身，不冒充真实阿里云质量验证。

内部请求Schema见[openapi.json](openapi.json)，实际返回结构及Java调用边界见[当前Java API](../docs/api-java.md)。当前只记录Embedding调用与Token，金额未知保持NULL，不执行人民币预算拦截；完整M7统一治理仍待集成。开发环境仅loopback；生产TLS、部署、容量与备份恢复不以本轮测试代替。
