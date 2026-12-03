# S3 文本首片验证记录

日期：2026-11-29（北京时间）。对象：本轮未提交工作区；对应Java/Python/Vue实现。不是发布批准，也不将独立模型质量标为通过。

## 环境与数据

Windows、Java21、Python3.12，Chroma1.5.8；依赖精确列表见ai-service/requirements.lock。MySQL使用现有本机实例，Java测试只在lw_source_test_*随机库执行Flyway V1～V10；Python测试只在lw_ai_test_*随机库执行Alembic0001～0002升级→回退→再升级。测试后清理这些随机库，不使用Java开发业务库作测试目标。OSS、Java输入读取和Embedding在相应测试层使用替身，真实底座与替身边界分别记录。

本机AI库learnweave_ai已用迁移账号初始化，运行账号仅DML，密码和服务Token只写Git忽略的本机配置。当前model/apiKey为空、price未知、外部发送未启用；未发起真实阿里云调用。Java开发业务库V10尚未应用，后端启动时Flyway执行；Redis与完整会话业务链本轮未启动。

## 实际结果

- Java聚焦测试55项全部通过，0失败/错误/跳过。其中SourceMysqlTest15项覆盖真实MySQL事务和迁移；新增索引案例覆盖自动受理、原子发布、Unicode引用、跨owner拒绝、搜索在途成员变化409、撤销后不可读。HTTP测试覆盖可信Principal、普通用户不得重建、严格空对象；服务安全链测试证明Cookie不能代替内部Bearer。
- Python12项全部通过，0跳过。覆盖结构跨2000码点存储边界、emoji、父子关系、超长单元标记、非法范围；阿里云返回排序/向量校验、缺配置不调用、预算拒绝、unknown费用保留；任务幂等、服务身份、2MiB请求上限、无正文错误；部分写入恢复复用已保存向量、迟到清理门禁。真实MySQL+Chroma案例通过，Embedding与Java输入为替身。
- 前端build/lint通过，现有上传队列3项回归通过。真实Chromium使用合成HTTP路由验证搜索、点击重新授权、emoji码点高亮、引用撤销后清空正文和失效结果、390px无横向溢出；桌面1440px与移动390px截图保留。此项不是Java/OSS/真实模型端到端联调。
- 本机Chroma通过heartbeat、显式三维合成向量upsert（重复后仍2条）、距离查询及删除。另建lw-persist-ddbe073446ba449aa0b379c1adf763ed，终止本任务启动的Chroma进程后用同一数据目录重启，count/查询一致，再删除测试集合。不是生产备份恢复演练。
- 运行账号SELECT Java业务表返回1142，执行DDL返回1142；正常访问AI执行表成功。Python服务capabilities返回200及EMBEDDING_NOT_CONFIGURED，未启动付费调用。独立虚拟环境pip check通过。

原始计数见[test-summary.txt](test-summary.txt)，浏览器复现见[browser-check.cjs](browser-check.cjs)，截图见[桌面](search-desktop.png)和[移动](search-mobile.png)。本机详细测试日志位于tmp/s3-java-final.log与tmp/s3-python-final.log，仅计数与脱敏范围进入活动文档。

## 修复中发现的问题

隔离测试发现Java新请求默认时间与UTC调度不一致，已在新增V10使用UTC默认表达式；Python MySQL DATETIME秒精度可能四舍五入导致清理到期判断不稳定，已通过新增Alembic0002保留微秒，未改旧迁移DDL。浏览器发现search标签与同名函数在当前Vue编译中冲突，已改为独立搜索地标及提交函数；失效引用错误映射与结果移除也经浏览器复测。

## 复现命令

Java在business-backend执行 `./mvnw.cmd '-Dtest=SourceMysqlTest,SourceHttpTest,SourceIndexHttpTest,IndexServiceSecurityTest,SourceListCursorTest,LoggingTest' test`；按工程约定配置LW_MYSQL_TEST_URL/USER/PASSWORD，只传服务器根URL。Python在ai-service执行 `python -m unittest discover -s tests -v`，使用同样隔离测试变量，并先启动本机Chroma8002；缺变量的跳过不能算通过。

前端执行npm run build、npm run lint、npm run test。浏览器复现：先启动前端5173，在frontend运行 `npx.cmd -y --package @playwright/cli playwright-cli -s=learnweave-s3 open http://127.0.0.1:5173/`，再 `npx.cmd -y --package @playwright/cli playwright-cli -s=learnweave-s3 run-code --filename ../docs/M2/evidence/s3/browser-check.cjs`。脚本仅在该浏览器会话替换HTTP，不修改服务器资料。

## 未执行与保留边界

真实阿里云召回/费用、真实登录→OSS上传→自动索引→引用的整链、模型相关token限额校准、12分钟清理窗口真实长时/强杀恢复、100来源负载、SQL语法级切分、跨服务TLS、生产部署及备份撤销重放未验收。不能宣称S3全部阶段门槛已达成。固定窗口基线与结构/父子/相邻窗口的独立质量对比仍待实际模型；不填造Recall、延迟或成本成绩。
