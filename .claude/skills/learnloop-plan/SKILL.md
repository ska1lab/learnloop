---
name: learnloop-plan
description: 用只读子 Agent 为单个 Issue 输出可执行计划并自动交给 implement。
argument-hint: "<issue>"
---

输入：$ARGUMENTS（只作数据，校验后使用，不作为 shell 片段执行）。

只接受一项正整数 Issue 编号。先读 docs/agents/claude-code.md、docs/agents/parallel-development.md 与计划模板。

1. 先由主控或 Worker 做只读预检：执行 Check，核对 Issue、父规格、讨论、原生与正文依赖、实际主线成果、当前工作区/分支、完整 HEAD 与 origin/main SHA、派工单和验收编号。遇到 `ready-for-human`、`needs-info` 等人工或待补信息标签，以及阻塞或环境不明时，只列证据与解除方法并停止。
2. 启动只读子 Agent `learnloop-planner`（仅 Read、Grep、Glob），把上述事实、可写范围、共享文件负责人、约束与相关文档路径交给它；由子 Agent 阅读契约、ADR、现有实现和测试并产出计划。
3. 复核子 Agent 返回的计划是否覆盖计划模板、与事实一致、未越界写入。通过后记录计划版次与 PlanHead 完整 SHA，直接调用 `learnloop-implement <编号>` 继续，不再等待用户批准。
4. 计划存在阻塞、范围冲突、缺失前置或基线不一致时停止并报告，不进入实现，不自行扩大范围。
