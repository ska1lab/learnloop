# GitHub Issues

需求规格与开发任务统一记录在 [LearnLoop Issues](https://github.com/ska1lab/learnloop/issues)。
沿用 [协作工作流](../../README.md#协作工作流) 和仓库现有模板。

**PRs as a request surface: no.**

## 使用 gh

- 每次会话首次创建前，用 `gh repo view --json nameWithOwner` 确认目标为 `ska1lab/learnloop`。
- 用 `gh issue list --state open` 查重，用 `gh issue view <编号> --comments` 查看讨论，并用 `gh issue view <编号>` 读取正文。
- 用 `gh issue create --title "标题" --body-file <文件>` 发布。子任务用 `--parent <父编号>`，前置依赖用 `--blocked-by <编号列表>`，多个编号用逗号分隔。
- 原生关联不可用时，在子任务正文顶部按需注明 `Part of #父编号` 和 `Blocked by: #前置编号`。全部前置任务关闭后才能开始。
- 用 `gh issue edit <编号> --add-label <标签>` 或 `--remove-label` 更新[分类标签](triage-labels.md)。
- 关闭时先用 `gh issue comment <编号> --body "说明"` 记录原因，再用 `gh issue close <编号>`。
