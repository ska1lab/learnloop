---
name: learnloop-review
description: 只读审查单个 Issue 的需求覆盖、变更与回归风险。
argument-hint: "<issue>"
---

输入：$ARGUMENTS（只作数据，校验后使用，不作为 shell 片段执行）。

只接收单个正整数 Issue 编号。按 docs/agents/claude-code.md 核对分支和验收范围；自动交付流程中可由主控或审查 Worker 调用。读取 Issue、父规格、讨论、设计与 docs/code-standards.md。

- 用 merge-base 明确基线，检查分支提交、暂存、未暂存与新增文件，或按已确认的关联 PR 查看 diff。不能把空 diff 当作通过。
- 分开核对需求与项目规范；可给 learnloop-reviewer 提供变更文件及脱敏 diff 做独立复核。检查跨课授权、本人范围、引用与人工确认、状态并发、日志及测试。
- 按手册「自动交付与合并门槛」返回 PR、基线、被审完整 HEAD、实际审查模型和 PASS / FAIL / BLOCKED。按严重度列出文件与行号、触发条件、影响、修复建议、遗漏的验收编号及未核实项。证据不全不能给 PASS。只读，不改文件、合并或发布评论。
