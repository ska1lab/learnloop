---
description: 规划并实现一个 LearnLoop 子 Issue，完成验证和本地提交后交接审查
agent: build
subagent: false
---

参数原文为「$ARGUMENTS」。只接受一个正整数 Issue 编号，非法时给出 /ll-dev 101 用法并停止。不要把参数原文插入命令。

在当前会话按顺序完成以下工作。先读取 AGENTS.md 和 docs/agents/opencode.md 的执行约定。仅授权本 Issue 的本地开发、测试、修复和提交。禁止推送、改动 GitHub、合并、改其他工作区或开始下一项。

1. **核对**。按执行约定在当前工作区执行 Check，报告标题、前置、工作区路径、分支或 detached HEAD、主线和完整起始 HEAD。允许 OpenCode 从最新 main 新建的干净独立 Worktree 暂时没有分支。不要再创建工作区。
2. **规划**。把已核对的规格、讨论、依赖、SHA、分工和验收要求交给 ll-planner 子 Agent。等待本次结果返回，启动通知不算完成。期间只读。仅当子 Agent 不可用时，按 .opencode/agents/ll-planner.md 正文在主会话自行只读规划。自行查清可解决的问题，输出精简计划和测试接口。有未解决的 BLOCKED 项时不得进入实施，直接交接。
3. **准备分支**。计划就绪后，按执行约定用同一个起始 HEAD 依次执行工作区脚本的 Prepare 和 Verify。本命令授权 Prepare 在符合条件的 detached Worktree 内新建本地 issue-<编号> 分支。已在本 Issue 分支则沿用。任何一步失败均停止写入并交接，不自行切换、重置或绕过检查。
4. **实施**。Verify 成功后，在同一轮立即调用 skill 工具加载 id 为 implement 的技能，不等待批准或第二条消息。行为变更前加载 tdd。调用本命令即预先同意按执行约定测试已明确的公开接口。逐项实现并验证。
5. **验证和交接**。按执行约定完成涉及端完整检查、本地提交、code-review 自查、必要修复和复测。直接输出交接单及独立审查提示词，无需另发命令。
