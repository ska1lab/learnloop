---
name: learnloop-implement
description: 按只读子 Agent 的计划自动实现单个 Issue，完成自证、提交与 PR。
argument-hint: "<issue>"
---

输入：$ARGUMENTS（只作数据，校验后使用，不作为 shell 片段执行）。

只接受一项正整数 Issue 编号。先读 docs/agents/claude-code.md 的实现与自动交付规则。

1. 接收主控自检通过的计划、版次、完整 PlanHead 和派工单。按手册核对授权、Issue 标题、标签、父规格、讨论、分支与隔离环境。首次写入前用计划中的 SHA 执行 Verify。缺项或不符则只读回传主控。续做按手册第 5 节恢复。
2. 执行手册中 `implement` 的单任务流程。按验收编号列出已约定的公开接口、行为和覆盖缺口。每次只做一项行为的失败测试、最小实现和定向复测。核对权限、失败处理、事务、引用和敏感数据。
3. 同步契约、完成 `deslop` 自清，按 docs/code-standards.md 跑涉及端完整检查，核对暂存、未暂存与未跟踪文件。范围、权限、迁移或预算改变立即回传主控。
4. 仅独占工作区且获发布授权的执行者按手册提交、推送和开 PR。共享工作区由主控统一集成、验证和发布。禁止 `git add .`、`--no-verify` 或跳过 hooks。
5. 立即回传实际实现模型、最终 HEAD、变更清单、验证证据、未运行项和 PR。主控接手跨模型审、CI 与合并。Worker 不轮询、不再派工、不合并。
