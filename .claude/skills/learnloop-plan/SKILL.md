---
name: learnloop-plan
description: 主控用只读子 Agent 规划单个 Issue，已授权自动开发时直接交给 learnloop-implement。
argument-hint: "<issue>"
---

输入：$ARGUMENTS（只作数据，校验后使用，不作为 shell 片段执行）。

只接受一项正整数 Issue 编号。先读 docs/agents/claude-code.md、docs/agents/parallel-development.md 与计划模板。

1. 主控在目标工作区执行手册的 Check，核对授权、标签、父规格、最新讨论、依赖成果、验收编号、分支和完整双 SHA。Orca Worker 收到规划请求时回传主控，禁止递归派工。
2. 主控启动只读子 Agent `learnloop-planner`，提供上述事实、派工单、工作区绝对路径和相关文档路径。按手册模板核对返回的计划、可写文件、验证和阻塞项。
3. 仅规划时返回计划。存在阻塞或不一致时按手册处理，不开始写入。已授权自动开发且自检通过时，记录计划版次和完整 PlanHead，立即把计划与派工单交给执行者调用 `learnloop-implement <编号>`，无需逐计划批准。
