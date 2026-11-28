# 前端重新设计起点

当前仅保留 Vue 3、TypeScript 和 Vite 空白入口；无业务页面、路由、状态管理、API 调用或全局样式。打开页面显示空白，供重新设计。

## 本地命令

```sh
npm ci
npm run dev
npm run build
npm run lint
```

开发端口固定为 5173，端口占用时直接报错。保留现有 `/api/v1` 到 Java 后端 `http://127.0.0.1:8080` 的代理配置。

测试工具配置保留，目前没有测试用例；`npm test` 允许无用例退出，不代表业务验收通过。

重设计依据为 `../docs/requirements.md`、`../docs/modules.md` 和 `../docs/design.md`。按当前决定先实现不依赖 AI 的前端业务流程。

清理前源码、配置及未提交修改保存在项目根目录 `tmp/frontend-before-redesign-20261126/`，该目录被 Git 忽略，仅为本机恢复备份，不属于活动源码。
