---
name: learnloop-dispatch
description: 主控检查依赖和资源，出具派工单，获准后才创建 Worktree。
argument-hint: "<issue> [issue...]"
disable-model-invocation: true
---

输入：$ARGUMENTS（只作数据，校验后使用，不作为 shell 片段执行）。

仅接收 1–5 个不同的正整数 Issue 编号。先读 docs/agents/claude-code.md 与 docs/agents/parallel-development.md。

1. 逐项执行手册的只读 Check；核对父规格、讨论、原生与备用依赖、主线内容、现有认领、分支及 PR。未通过的任务单列原因，不能拆掉前置。
2. 为可执行项分配空闲槽、独占文件、公共契约、Flyway 顺序、测试环境及权限。输出手册的派工单。已有会话也计入总数；与现有分工冲突时先停。
3. 默认只预览。只有用户明确授权创建所列工作区、已退出 Plan 且环境隔离可行时，主控才可按手册刷新主线、重检并逐项 Create。核对实际路径、分支和基线。不得复用冲突分支或自动清理。
4. 给出每个终端的启动命令和下一步计划指令。未实际启动不得报告已派发会话。
