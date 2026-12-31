---
name: learnloop-dispatch
description: 主控检查依赖和资源，出具派工单，获队列或用户授权后创建 Worktree。
argument-hint: "<issue> [issue...]"
---

输入：$ARGUMENTS（只作数据，校验后使用，不作为 shell 片段执行）。

仅接收 1–5 个不同的正整数 Issue 编号。先读 docs/agents/claude-code.md 与 docs/agents/parallel-development.md。

1. 逐项执行手册的只读 Check；核对父规格、讨论、原生与备用依赖、主线内容、现有认领、标签（`ready-for-human`、`needs-info` 等人工或待补信息任务直接停下并报告）、分支及 PR。未通过的任务单列原因，不能拆掉前置。
2. 为可执行项分配空闲槽、独占文件、公共契约、Flyway 顺序、测试环境及权限。输出手册的派工单。已有会话也计入总数；与现有分工冲突时先停。
3. 默认只预览。用户或编排队列已明确授权创建所列工作区时，主控可直接按手册刷新主线、重检并逐项 Create，不再逐次等待用户确认；未获授权时仍需用户明确批准。核对实际路径、分支和基线。不得复用冲突分支或自动清理。
4. 给出每个终端的启动命令和下一步计划指令。未实际启动不得报告已派发会话。
