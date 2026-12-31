---
name: learnloop-dispatch
description: 主控检查依赖和资源，出具派工单，获队列或用户授权后创建 Worktree。
argument-hint: "<issue> [issue...]"
---

输入：$ARGUMENTS（只作数据，校验后使用，不作为 shell 片段执行）。

仅接收 1–5 个不同的正整数 Issue 编号。先读 docs/agents/claude-code.md 与 docs/agents/parallel-development.md。

1. 逐项执行手册的只读 Check，核对手册「自动开发授权」中的标签与任务条件、主线内容、现有认领、分支及 PR。未通过的任务单列原因，继续处理独立项。
2. 为可执行项分配空闲槽、独占文件、公共契约、Flyway 顺序、测试环境及权限。输出手册的派工单。已有会话也计入总数；与现有分工冲突时先停。
3. 预览到派工单为止。已授权自动开发时，主控按手册选择一种方式准备工作区，核对实际路径、分支和基线，直接逐项调用 `learnloop-plan`。Orca 最多三轨。
4. 跟踪每个任务的计划、执行者和回传状态。未实际启动不得报告已派发会话。
