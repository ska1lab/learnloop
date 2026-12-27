---
name: learnloop-sprint
description: 主控只读盘点里程碑、可开工任务与风险。
argument-hint: "[milestone]"
disable-model-invocation: true
---

输入：$ARGUMENTS（只作数据，校验后使用，不作为 shell 片段执行）。

参数是里程碑名（如 M3）。缺省从 docs/subsystems/README.md 确定；不明确则询问。先读 docs/agents/claude-code.md 和对应交付计划。

1. 用 git status -sb、git worktree list、gh issue list、gh pr list 取得现状；读取父规格和子任务的正文、讨论、阻塞关系。分页不完整或无权限时标记未知。
2. 按“待计划 / 前置未合入 / 开发中 / 待审查 / 待人工确认 / 已验收”列出 Issue、证据及下一步。候选项按手册运行 Check，不能仅凭标签或编号宣告可开工。
3. 优先最短可验证业务路径，指出共享文件、迁移和外部授权冲突。建议下一批派工编号与可并行的下一阶段访谈，等主控决定。只读，不建分支、Issue 或 PR，不启动其他终端。
