# 审查问题2–6修复记录

> 更新：2026-11-29；基线：69ab1cb 加当前工作区差异；状态：代码及分层回归完成，外部现场验收未完成。

## 变更与复现

CI后端入口改为JDK21/Maven，专用MySQL8及Redis服务；LW_MYSQL_TEST_*启用真实迁移和事务测试。来源迁移断言覆盖V1–V9，后续追加迁移不再误报。GitHub托管CI尚未触发，本机通过不等于远端通过。

AccountService实现本人改密、管理查询/停用/启用/角色/重置/全会话撤销。固定管理锁先于账号锁；敏感变化和安全事件同事务写入，auth_version递增后当前身份和刷新检查拒绝所有旧版本会话。V9仅新增管理锁及安全事件表，回退时保留审计和认证版本，不能恢复旧会话。

注册服务实际执行规范化用户名3～32位ASCII规则、显示名控制字符和UTF-8密码72字节限制。DTO允许规范化前空白；最终规则由Service执行，避免超长用户名进入VARCHAR(32)。

Java接口事实入口为 api-java.md；deployment.md记录当前Java/前端启动、环境变量、隔离测试和部署边界。

## 验证

- SourceMysqlTest：14项真实MySQL通过；每例随机建库、Flyway V1–V9、OSS替身、清理随机库。首次广泛回归79项中仅新增身份XML构造映射错误失败，其他78项通过；该错误已修复，不删除首次失败记录。
- 最终聚焦回归：IdentityMysqlTest、AccountServiceImplTest、AuthHttpTest、RedisSessionStoreTest，共33项通过、0跳过；真实MySQL身份测试5项，专用Redis 127.0.0.1:16389两项，注册单测3项，安全链HTTP23项。
- 最终命令：mvnw.cmd -o -Dtest=IdentityMysqlTest,AccountServiceImplTest,AuthHttpTest,RedisSessionStoreTest -Dauth.test.redis.port=16389 test。LW_MYSQL_TEST_*由本机受保护配置注入，不输出值。
- [最终原始日志](evidence/account-management-2026-11-29.txt)。源码工作区包含既有未提交文档，未代替用户提交或推送。

## AC覆盖与未完成项

AC-R1-01有规范化边界单测；AC-R1-03有真实Redis原子竞争/重放；AC-R1-04/07有认证版本更新、审计回滚及管理员并发数据库测试。真实双设备旧凭据失效、全部管理HTTP错误分支、匿名注册限流、主动Redis物理清理/outbox、前端管理页面及AC-R1-08生产启用/回退验收仍未完成，不能称完整R1验收。

第6项现场闭环未完成：真实OSS/CORS、浏览器端到端、第二设备和生产备份恢复缺现场执行证据；完整路线/AI资源/SQL评测功能尚未落地。已交付[可复现现场清单](live-acceptance.md)，不以清单代替验收。

本轮按用户范围2–6执行，基础配置默认local/Secure与contextLoads开发库隔离（原第1项）未改，部署前仍需解决。没有在开发库执行新增V9；本轮迁移均在随机测试库运行。


## 2026-12-04 过期内容与硬编码清理

范围：修正根目录和目录级规则、文档现状及审查路径；删除旧根目录.env.example、3份旧架构绘图辅助文件及9份无活动引用的浏览器快照。旧运行文档、旧 API、旧 Agent 契约及历史验收档案已删除；保留必要迁移编号说明和仍有效的当前切片测试记录。
前端：实际账号姓名与当前日期；学习样例统一标识，回答和暂存提示不再声称真实AI处理或持久化。补充2项可见行为回归测试。移除测试为空时仍通过的选项。
配置：Java部署差异可覆盖，默认数据库用户不再为root；Chroma模板移除个人绝对路径，相对目录按配置文件所属服务根目录解析，并补充回归测试。OSS/下载超时与上传并发仍为有界策略初值，未宣称已调优。
验证命令及结果：frontend中npm run test（5通过）、npm run lint（通过）、npm run build（通过）；business-backend中mvnw.cmd -B test（92项，68通过，24跳过，0失败）；ai-service中python -m unittest discover -s tests -v（15项，14通过，1跳过）。Java跳过项包括启动冒烟、真实MySQL和Redis测试；Python跳过真实MySQL/Chroma集成。未提供这些隔离环境变量，不计集成通过。远端CI已补Python任务并启用Java启动冒烟，但未推送执行；真实模型、OSS和浏览器端到端未验收。
环境：Windows、JDK21、Node22.22.0、Python3.12；工作区变更未提交。此记录仅证明本轮静态清理和上述分层验证，不代表完整学习闭环完成。


### 2026-12-04 已实现功能禁止假数据

按用户补充要求，总览删除虚构PDF卡片，改从GET /api/v1/collections加载当前账号真实集合，分别显示加载、失败重试、真实空态与结果；不根据集合推断解析或检索可用。资料库集合计数在加载与失败时不再显示误导性的0。总览组件按账号重新挂载，避免复用上一账号数据。未实现学习页面的虚构来源明确标识，不充当真实来源。根目录及前端规则同步该边界。前端5项测试、构建和Lint通过；浏览器端到端未执行。
