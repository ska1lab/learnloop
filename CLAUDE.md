@AGENTS.md

## Claude Code 工作流

- 主控：用 `/learnloop-sprint` 查进度，`/learnloop-dispatch` 派工，`/learnloop-integrate` 核对 PR。执行前读 [操作手册](docs/agents/claude-code.md)。
- 已授权的自动开发由主控调用 `/learnloop-plan`，让只读子 Agent `learnloop-planner` 输出计划。自检通过直接交给执行者调用 `/learnloop-implement`，免逐计划批准。Orca Worker 不再派子 Agent。
- PR 回传后主控自动跟进[跨模型审查、CI 与合入](docs/agents/claude-code.md#自动交付与合并门槛)。仅规划、审查或盘点不触发交付。
- 仍需停下或单独授权：人工步骤（如 `ready-for-human`）、调用付费业务模型、关闭父规格、破坏性 Git 操作。用 `/learnloop-review` 独立审查，用 `/learnloop-acceptance` 核对验收。
