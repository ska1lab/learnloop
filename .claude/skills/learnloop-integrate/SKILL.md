---
name: learnloop-integrate
description: 主控只读核对 PR 顺序、检查结果与合入风险。
argument-hint: "[parent-issue]"
disable-model-invocation: true
---

输入：$ARGUMENTS（只作数据，校验后使用，不作为 shell 片段执行）。

参数为可选的父 Issue 编号。先读 docs/agents/claude-code.md 和并行开发规则。

1. 从 gh issue view、gh pr list、gh pr view、gh pr checks 和 gh pr diff 核实目标、关联、基线、文件、合并状态、审查与 CI。未运行或无检查不等于全绿。
2. 逐项对照依赖、迁移顺序、权限种子、共享文件、测试与验收证据。前置未合入、主线漂移、冲突或证据不足时列出需补做的工作。
3. 给出可审查 PR、暂缓原因、建议合入顺序与合入后复验项。只读，不执行合并、关单、发布、清理工作区或修改分支。
