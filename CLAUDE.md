@AGENTS.md

## Claude Code 工作流

- 主控：用 `/learnloop-sprint` 查进度，`/learnloop-dispatch` 派工，`/learnloop-integrate` 核对 PR。执行前读 [操作手册](docs/agents/claude-code.md)。
- 单 Issue：在独立工作区用 Plan 模式运行 `/learnloop-plan`。只做只读核对；用户批准具体计划后，退出 Plan 模式再手动调用 `/learnloop-implement`。缺少批准、前置证据或工作区不匹配时停下，不用全局 `/implement` 或 `/implement-spec` 替代。
- 用 `/learnloop-review` 独立审查，`/learnloop-acceptance` 核对验收。未获单独授权不合并、不关闭父规格、不调用付费业务模型。
