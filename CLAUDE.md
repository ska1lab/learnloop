@AGENTS.md

## Claude Code 工作流

- 主控：用 `/learnloop-sprint` 查进度，`/learnloop-dispatch` 派工，`/learnloop-integrate` 核对 PR。执行前读 [操作手册](docs/agents/claude-code.md)。
- 单 Issue（自动开发）：在独立工作区先由主控或 Worker 运行 `/learnloop-plan`（含 Check 预检），再启动只读子 Agent `learnloop-planner` 输出具体计划并记录完整 PlanHead SHA；计划自检通过后直接调用 `/learnloop-implement` 实现、自证、提交并开 PR，无需等待用户批准。缺少前置证据、基线或工作区不匹配、含 `ready-for-human` 等人工标签、超出派工范围或无法解决阻塞时停下并报告，不用全局 `/implement` 或 `/implement-spec` 替代。
- 自动交付：按 [自动交付与合并门槛](docs/agents/claude-code.md#自动交付与合并门槛) 自动推进实现、自证、Draft/Ready PR、跨模型审查（轻量 Diff 审；高危 T3 走单层 `final` 总审）与云端 CI；满足该门槛全部条件时由主控直接合并 PR，并同步主线、按规则收尾工作区。
- 仍需停下或单独授权：人工步骤（如 `ready-for-human`）、调用付费业务模型、关闭父规格、破坏性 Git 操作。用 `/learnloop-review` 独立审查，用 `/learnloop-acceptance` 核对验收。
