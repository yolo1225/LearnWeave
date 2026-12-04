# LearnWeave 代码审查

已采用 OCR 委托模式：OCR 准备文件范围和规则，Codex 使用当前会话模型完成审查。无需配置 OCR 模型 API。规则位于同目录的 `rule.json`，保留内置语言规则并补充项目约束。

## 在 Codex 中使用

本机已安装 `open-code-review-delegate` Skill，下一轮聊天可用；如当前聊天未加载，请新建聊天。调用示例：

```text
使用 $open-code-review-delegate 审查当前改动，先报告问题，不修改代码。
```

安装了 Skill 不代表每次编辑都会自动触发审查，需要明确调用。审查结论不替代测试或独立质量评估。

## 命令行检查

在仓库根目录执行：

```powershell
ocr --version
ocr delegate preview --format json
ocr delegate rule --format json ai-service/app/main.py business-backend/src/main/java/com/example/learnweave/BusinessBackendApplication.java frontend/src/main.ts
```

`preview` 和 `rule` 只准备材料，不调用模型，也不代表已完成审查。工作区模式包括暂存、未暂存和未跟踪文件；分支比较使用 `--from <实际基准分支>`，并给两个子命令传相同范围参数。

规则按顺序选择第一个匹配项，添加专用规则时应放在末尾通配规则之前。可用 `ocr rules check <文件路径>` 检查生效结果。

## 其他机器复现

需要 Git >= 2.41，安装 CLI：

```powershell
npm install -g @alibaba-group/open-code-review
```

再安装官方 [Codex 插件或委托 Skill](https://github.com/alibaba/open-code-review/tree/main/plugins/open-code-review#codex)。Skill 属于本机用户配置，不随本仓库分发；CLI 可通过 `npm uninstall -g @alibaba-group/open-code-review` 卸载。

当前未配置独立模型凭据、GitHub Actions 或自动发布 PR 评论。
