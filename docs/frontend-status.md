# LearnWeave 前端实施状态、依赖台账与验收记录

> 状态：独立台账（承接原规范 6.1、10.1、12.2、12.4 的代码事实与验证边界）；更新：2026-12-13。
> 配套规范：[前端产品设计与开发规范](frontend-design-direction.md)。

本文件仅记录**已落地的代码入口、锁文件版本与已执行的验证边界**。代码存在不代表真实接口联调或视觉/业务验收全部通过；未执行的场景须如实保留“未执行”。

---

## 1. 现有工作区代码映射（2026-12-12 原仓库核对）

文件路径相对于原仓库 `frontend/`：

| 页面 / 能力 | 当前路由与文件入口 | 真实性边界与未完成项 |
| --- | --- | --- |
| 公开介绍页 | `/` → `src/pages/HomePage.vue` | 公开访问，不等待身份请求；已观察桌面/390px 首页与登录布局、深色主题与概念切换；未测动画帧时间与真实登录提交 |
| 开始/继续学习、持续对话 | `/learn`、`/conversations/:conversationId` → `src/pages/LearnPage.vue` | 集中 mock（`src/mocks/learning.ts`、`src/stores/learning.ts`）；未调用 AI、未持久化业务会话 |
| 资料库、集合、来源详情 | `/library`、`/collections/:collectionId`、`/sources/:sourceId` → `LibraryPage.vue`、`CollectionPage.vue`、`SourcePage.vue` | 已有真实 API 接入；完整真实服务、双主题与新视觉验收待执行 |
| PDF 校对 | `/sources/:sourceId/review` → `PdfReviewPage.vue`（复用 `PdfReviewPanel.vue`、`PdfOriginalPreview.vue`） | 沿用真实 API，保留旧 `?review=1` 兼容；真实浏览器、保存冲突与业务联调待验收 |
| 检索与引用 | `/search/:collectionId` → `src/pages/SearchPage.vue` | 已有真实搜索与引用入口；完整服务、位置恢复与视觉验收待执行 |
| 目标路线、资源、SQL、学情 | `GoalsPage.vue`、`ResourcesPage.vue`、`PracticePage.vue`、`EvidencePage.vue` | 正式路径上的 mock 交互（仅内存状态）；SQL 不执行、不评分，能力保持未知 |
| 任务与治理空态 | `/tasks`、`/mistakes`、`/admin/tasks`、`/admin/quality`、`/admin/content` → `TaskWorkspacePage.vue` | 集中登记筛选与空态样例（`src/mocks/workspaces.ts`）；无真实聚合数据 |
| 登录、注册、账号设置 | `/login`、`/register`、`/account` → `LoginPage.vue`、`RegisterPage.vue`、`AccountPage.vue` | 保留真实身份请求与错误反馈；导出、注销尚未接入；全面可访问性待验收 |
| 管理配置页面 | `/admin/users`、`/admin/platform`、`/admin/embedding` → `AdminUsersPage.vue`、`AdminPlatformPage.vue`、`AdminEmbeddingPage.vue` | 已有管理 API 与表单入口；完整真实服务及新版视觉验收待执行 |

外壳与基础设施：`src/layouts/WorkspaceLayout.vue`、`src/router.ts`、`src/lib/navigation.ts`、`src/styles/tokens.css`、`src/styles/forms.css`。

---

## 2. 已登记依赖与组件收敛台账

### 2.1 首次基础组件与 PDF.js 接入记录（原 1.1 登记）

- **已采用组件**：`shadcn-vue` 风格本地源码（`src/components/ui/` 下 `Button`、`ConfirmDialog`）、`Reka UI`（`AlertDialog` 键盘与焦点约束）、`PDF.js`（获授权原 PDF 页级渲染）。
- **锁文件记录版本**（以 `frontend/package-lock.json` 为准）：Vue `3.5.47`、TypeScript `5.9.3`、Vite `7.3.8`、Tailwind CSS `4.3.5`、Pinia `3.0.4`、Lucide Vue `0.468.0`、Reka UI `2.12.0` (MIT)、PDF.js Dist `6.5.438` (Apache-2.0)、class-variance-authority `0.7.1`、clsx `2.1.1`、tailwind-merge `3.7.3`。
- **原验证记录**：`npm run lint`、`npm run test`、`npm run build` 通过；PDF.js worker 与构建资源已生成；当时浏览器复核因 Origin 授权门未执行。

### 2.2 表单组件收敛记录（2026-12-12）

- 文本/数字、多行、密码、选择、复选与开关统一收敛至 `src/components/ui/`：`Input`、`Textarea`、`PasswordInput`、`Select`、`Checkbox`、`Switch`、`FileInput`、`FormField`、`InputGroup`。
- 基于 Reka UI `FieldRoot` / `FieldControl` 与对应原语封装，共享状态样式由 `src/styles/forms.css` 管理。
- 已有单元测试覆盖数字/trim、中文输入法组合输入、PDF 受控值更新、密码显隐、空过滤值与禁用开关；管理端真实提交、全站触屏与屏幕阅读器验收未执行。

### 2.3 工作区与学习样例接入记录（2026-12-12）

- **验证环境**：Windows 当前工作区，Node `22.22.0`；`npm run lint` 退出 `0`，`npm run test`（5 个文件 / 15 项测试）通过，`npm run build` 退出 `0`。
- **未执行项**：浏览器端登录后的核心工作区截图、双主题全页对比、触屏实机、帧时间性能轨迹及端到端真实联调均未执行。

### 2.4 双主题、导航与学习工作区（2026-12-13）

- 更新全站语义色、公开页与工作区导航。新增 `src/components/ui/ThemeToggle.vue`，账号设置保留三态偏好。学习区按 560px 主栏下限在 864px 以下改用会话抽屉。SQL 使用独立深色编辑表面。
- `LearnPage.vue` 支持独立滚动、回到底部和失败草稿恢复。对话与 SQL 仍为内存样例。
- Windows / Node 22.22.0，最终默认配置 `npm run lint`、`npm run test`（7 个文件 / 24 项）、`npm run build` 均通过。首次身份切换测试超时，限制并发复跑及最终默认配置复跑均通过。
- Chromium 无头浏览器加载生产构建，使用测试身份响应。首页、学习对话、SQL 样例在 1440、1024、768、390px 宽度下未观察到页面横向溢出。学习页由浅切深保留输入草稿。未覆盖真实登录、真实业务联调、全页双主题、触屏实机与辅助技术验收。

### 2.5 工作区布局与动效（2026-12-13）

- `src/styles/interactions.css` 负责主内容入场、侧栏、消息与控件反馈，无新增依赖。学习页合并标题，增加快捷提问与分组上下文。资料库支持本地筛选接口返回的集合。SQL 样例调整任务与编辑区布局。
- 最终默认配置下 lint、test（7 个文件 / 25 项）、build 均通过。Chromium 加载生产构建，使用测试身份和集合接口替身。资料库、学习页和 SQL 样例在 320、390、768、864、1024、1280、1440px 宽度下未观察到页面横向溢出。
- 检查了集合筛选、草稿追加与明暗切换、样例发送、窄屏右抽屉和 Esc 关闭、减弱动态效果时上下文栏禁用入场动画。未测真实服务、触屏实机、读屏和帧时间。其他页面仅共享样式，未逐页验收。

### 2.6 资料、学习、账号与管理分区（2026-12-13）

- `src/styles/sections.css` 与对应页面实现集合来源筛选、正文大号阅读、PDF 窄屏切换、引用核对、学习目录与阅读位置筛选、任务范围切换、账号与管理配置分组。样例功能仍为内存交互。
- 默认配置构建与 ESLint 通过，8 个测试文件共 26 项通过。`src/pages/SearchPage.test.ts` 覆盖相同片段 ID、不同构建的引用响应乱序。
- Chromium 生产构建使用测试身份和接口替身，在 320、390、768、1024、1440px 分别检查浅色与深色。覆盖集合、来源、校对、搜索、目标列表/新增/编辑、路线、资源列表/详情/阅读、练习首页、证据、记忆、任务、错题、账号及 6 个管理入口，共 23 条路径，未观察到页面级横向溢出。浅色检查后微调了标题、刷新入口和版本标记，最终深色复测另检查来源筛选、PDF 窄屏切换保留草稿、平台分组焦点。两轮均核对引用倒序返回。
- 未验证真实原件渲染、后端提交与权限隔离、真机输入、读屏或动画帧时间。测试响应只在浏览器验证脚本中使用。

### 2.7 工作区转场与 PDF 翻页（2026-12-13）

- 工作区主内容同步进出，进入 240ms、退出 160ms。导航悬停或获得焦点时预加载页面代码。学习入口与会话共享组件实例，避免首问发送中断。来源详情双向绑定 PDF 页码，切换版本时重置。原件画布挂载后显式首绘，容器仅高度改变不重绘。
- Chromium 生产构建、接口替身与三页测试 PDF。修复前详情页点击下一页仍为第 1 页。修复后详情与校对页均走过 1 → 2 → 3 → 2，画布取样依次为红、绿、蓝、绿，末页下一页禁用。未使用真实后端文件。
- 工作区学习、目标、资源、证据间切换时按帧采样新旧视图透明度，未观察到两层同时透明。快速切换后只剩一层，减弱动态效果下无持续动画。未测实机帧率或慢网。
- 构建和 ESLint 通过。首次测试身份布局超时，默认配置独立重跑 9 个文件 / 27 项通过，含来源页翻页、刷新和版本切换回归。

### 2.8 工作区转场改为横移（2026-12-13）

- 取代 2.7 的页面交叉淡化。工作区直接移除旧视图，新内容横移 8px，时长 240ms。对话页只有消息区移动。
- Chromium 生产构建、测试身份，学习证据切换至对话。修改前旧页顶部从 64px 跳至 0，修改后旧页移除前保持 64px。逐帧采样中对话工具栏与输入框纵坐标保持不变，消息区透明度为 1。另检查 390px 抽屉导航、连续切换、首次发送与减弱动态效果。未测真机帧率。
- 构建、ESLint、单元测试（2 个 worker，9 个文件 / 27 项）通过。

### 2.9 圆角层级（v3.3）

- 在 `src/styles/tokens.css` 补充直角、元信息、紧凑标记和独立内容圆角。同步对话、资源、SQL、表单、导航及抽屉样式。快捷提问根据实际文本行数切换圆角。
- 生产构建、ESLint 和 28 项单元测试通过。Chromium 使用测试身份，在浅深主题核对对话、SQL、账号页计算样式，包括窄屏抽屉、长标题与快捷提问换行。未做全站逐组件视觉验收。

### 2.10 全站圆角复查（v3.3）

- 统一集合卡、独立 PDF 预览、校对面板、阅读及引用面板的外轮廓。校对面板内的 PDF 预览沿用父框，保留直角接缝。清理重复圆角声明，头像、状态点与装饰标记复用语义变量。
- 新增 `src/styles/radius.test.ts`，检查 CSS 和 Vue 文件中的圆角声明是否使用已定义变量。构建、ESLint、10 个文件 / 29 项单测通过。
- Chromium 生产构建，测试身份与接口替身。32 条路径（含会话失效、403、404），1440px 与 390px 两种宽度，浅深双主题共 128 组。采集可见元素的计算圆角并检查页面横向溢出，包含集合删除确认、管理二次确认和学习上下文抽屉。未提交写操作，未覆盖所有业务状态或真机。
