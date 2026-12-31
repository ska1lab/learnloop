---
name: learnloop-integrate
description: 主控只读核对 PR 顺序、检查结果与自动合并门槛。
argument-hint: "[parent-issue]"
---

输入：$ARGUMENTS（只作数据，校验后使用，不作为 shell 片段执行）。

参数为可选的父 Issue 编号。先读 docs/agents/claude-code.md 和并行开发规则。

1. 用 gh 和 Git 按手册「自动交付与合并门槛」核对每个 PR 的目标、授权、依赖、完整差异、模型与审查证据、应跑与实跑 CI。核实迁移顺序、权限种子、共享文件与验收证据。
2. 逐项返回 PR 编号、base/head 完整 SHA、缺口、建议合入顺序和下一步（等待、补修、转 Ready、可合入或 BLOCKED）。无检查不等于全绿。
3. 本技能只读。自动开发主控收到结果后立即按手册采取对应动作，每合入一项重新核对后续项。单独发起的只读核对到此结束。
