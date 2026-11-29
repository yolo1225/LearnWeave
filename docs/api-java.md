# 当前 Java API 契约

> 状态：实现契约；更新：2026-11-29。适用：business-backend；历史 Python 协议见 api-v1.md。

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

新增 V9 仅创建管理锁及无正文安全事件表，不修改已部署V1–V8。回退应用时保留V9及安全版本，不能回填旧 auth_version 或删除审计。账户注销、跨模块清理和旧Python共存迁移不在本次完成范围。
