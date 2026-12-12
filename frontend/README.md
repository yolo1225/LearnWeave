# LearnWeave 前端

Vue 3、TypeScript 和 Vite 构建的前端应用。产品界面、视觉、交互和组件规则唯一依据仓库中的 [`docs/frontend-design-direction.md`](../docs/frontend-design-direction.md)。基础交互由项目维护的 shadcn-vue 风格组件源码和 Reka UI 原语组成。后端接口字段遵循 Java Controller 和 [`docs/api-java.md`](../docs/api-java.md)。

## 已接入页面

- 登录、注册、会话刷新、退出登录和改密。
- 资料集合列表、新建、改名和删除；来源分页、移出集合和集合搜索。
- TXT、Markdown 和服务端开放时的 PDF 上传；上传前按真实能力检查格式/大小，PDF 外部处理单独征求授权，上传和处理状态按服务返回展示。
- 来源详情、原件读取、解析正文、处理重试、索引状态/重试、影响预览与来源删除恢复。
- PDF 原件浏览器渲染、逐页校对、文本/表格单元格编辑、跳过/确认和解析修订发布。
- 集合检索、授权后读取精确引用；账号设置；管理员账号、平台和向量配置。

## 本轮工作区改造

公开首页为 `/`，学习工作区入口为 `/learn`。首页提供产品介绍与明确标记的概念示意；登录/注册共用展示与表单布局，保留真实身份流程。学习对话、目标/路线、资源/专注阅读、SQL 练习及证据/记忆页面已提供交互样例；持续显示“样例 · 后端未接入”。任务与运行/质量/内容治理提供筛选和空态展示，不能视为真实聚合接口完成。账户注销/导出、测验结果、网页导入/同步及增强页仍未实现。

- `src/styles/tokens.css`：双主题语义、字号、间距和动效；`src/lib/theme.ts` 管理浅色/深色/系统偏好。页面不复制色值或主题状态。
- `src/components/ui/`：统一使用 Reka UI 表单控件，覆盖文本/数字、多行、密码显隐、文件选择、下拉选择、复选与开关；字段组合和图标输入组由 `FormField` / `InputGroup` 管理，按 shadcn-vue 风格统一表面、焦点环、错误和禁用状态，共享状态样式位于 `src/styles/forms.css`。
- `src/lib/navigation.ts`：主导航、管理导航、区域映射与能力标记。
- `src/domain/learning.ts`：界面展示模型，不冒充正式后端 Schema。
- `src/mocks/learning.ts`、`src/mocks/workspaces.ts`：集中样例适配层；`src/stores/learning.ts` 只维护内存状态，不使用真实请求失败降级。
- 消息、草稿、阅读章节、临时笔记与 SQL 输入在当前内存会话中保留；刷新或身份变更清除。SQL 不执行、不判分，不产生掌握结论，也不创建后台任务或费用。
- `/sources/:sourceId/review` 是独立 PDF 校对工作区，使用已有真实 API；旧来源页 query 入口保持兼容。

真实接口失败仍显示真实失败，不读取样例兜底。后端接入应替换对应适配器、注册正式类型并验证真实异常/恢复/权限，再移除对应样例标记。实施与验收记录见规范第 12.4 节。

## 本机运行

```powershell
npm ci
npm run dev
```

开发服务器使用 `http://localhost:5173/`，将 `/api/v1` 代理到 Java `http://localhost:8080/`。运行 Java 业务服务前，先按仓库部署说明确认 MySQL、Redis、OSS 及可选 AI 服务配置。

## 检查

```powershell
npm run lint
npm run test
npm run build
```

API 客户端统一使用 Cookie 会话、`no-store`、CSRF 请求头和稳定错误状态映射。敏感 API Key 只在编辑时输入，不回显、不写入浏览器持久存储。

本轮验证（2026-12-12）：lint、5 个测试文件 / 15 项单元与组件测试、生产构建通过。按用户要求未做端到端测试。浏览器只观察登录页；完整双主题、响应式、触屏和性能验收未执行，不把构建或样例交互当作业务验收。
