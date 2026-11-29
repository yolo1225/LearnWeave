# frontend 开发约定

本文件只约束 `frontend/`。先遵守根目录 `AGENTS.md` 和 `docs/project-conventions.md`，涉及页面流程、接口或状态时再读取 `docs/requirements.md`、`docs/design.md`、`docs/api-v1.md` 和对应模块教程。前端不能以本地显示规则替代后端契约、权限或状态机。

## 工程与目录

- 使用当前 `package.json`、锁文件、Vue 3、TypeScript、Vite、严格类型检查和 ESLint 配置；不把 React 或另一套状态框架移入工程。
- 新页面放 `src/views`；历史 `src/pages` 只有在对应切片明确要求时才维护。API 客户端放 `src/api`；跨页面状态放 `src/stores`；共享组件放 `src/components`；静态资源放 `public`。
- Vue 组件文件使用 PascalCase，组合式函数使用 `useFeature`；保持 UTF-8、LF 和现有格式化规则。公共组件修改前检查全部调用方。
- 文件和目录命名沿用相邻成熟实现；不因新功能顺手重命名旧页面或复制两套 API 客户端。
- Node.js 优先使用 PowerShell profile 已放到 PATH 首位的安装；NVM shim 失效时，仅在命令内前置 `D:\develop\nvm\v22.22.0`。

## API 与状态

- API 函数、HTTP 方法、路由和 camelCase 字段与后端契约对应；查询参数保留 `params`，响应 envelope 只在 API 边界解包/转换。
- 不从 URL、表单、本地存储或组件参数接受 owner、learner 或权限覆盖；会话失效统一交给客户端认证层处理。
- 页面和组件明确处理 loading、empty、success、字段错误、401/403、404、409、限流、超时、取消和重试；不要用一个“请求失败”覆盖所有结果。
- 文件上传区分准备、传输、服务端处理、成功、失败、取消中和取消待确认。后端确认前不能在界面上宣称名额已释放。
- 上传队列或本地状态只保存必要的任务 ID、进度和状态，不保存文件正文、密码、Token、Cookie 或授权 URL。
- 前端不直接拼接 SQL、调用内部存储、修改业务状态或复制后端权限逻辑；需要新状态时先更新需求、API 和设计。

## 组件与可用性

- 表单在提交前做轻量输入提示，但服务端校验是最终依据；字段错误按稳定错误码和字段路径展示。
- 异步操作提供可见的进行中状态和可恢复入口；避免重复提交，按钮状态和网络重试必须与后端幂等语义一致。
- 交互保持键盘可操作、焦点可见、语义化按钮和足够对比度，不依赖颜色单独表达错误或状态。
- 不在浏览器日志或错误上报中输出完整请求、私有资料、答案、Token、授权 URL 或模型内容。

## 验证与命令

在本目录运行：

```powershell
npm run build
npm run lint
npm run test
```

前端改动至少验证对应组件/Store 的可见行为；涉及接口时核对请求、响应、错误码和重试；涉及上传时验证进度、刷新恢复、失败和取消待确认。构建、Lint 或单测通过不等于浏览器端到端验收通过，现场验收结果要单独记录。
