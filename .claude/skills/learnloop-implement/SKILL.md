---
name: learnloop-implement
description: 按只读子 Agent 的计划自动实现单个 Issue，完成自证、提交与 PR。
argument-hint: "<issue>"
---

输入：$ARGUMENTS（只作数据，校验后使用，不作为 shell 片段执行）。

只接受一项正整数 Issue 编号。先读 docs/agents/claude-code.md 的实现与自动交付规则。

1. 缺少 `learnloop-plan` 产出的计划（含计划版次与 PlanHead 完整 SHA）、派工单或授权范围时不开始；计划与派工单、Issue 或当前基线不一致时停止。子 Agent 计划通过自检即可执行，无需等待用户另行批准。
2. 对照计划记录的完整 PlanHead SHA，按手册执行 Verify；核查父规格与最新讨论、写入边界、未提交修改和本地隔离环境。核查失败时保持只读，报告差异并回到计划。
3. 只实现计划范围。先补可复现的行为测试，再做最小实现与定向回归；核对权限、失败处理、事务、引用和敏感数据。需要多人工作时按派工单严格隔离，不能自行扩大写入范围。
4. 按 docs/code-standards.md 跑涉及端完整检查、同步实际契约，完成 `deslop` 自清，检查暂存与未暂存差异。范围、权限、迁移或预算改变立即停止并重新生成计划。
5. 按派工授权只暂存本任务文件，按 magpie 规范提交、推送功能分支，并按 `.github/pull_request_template.md` 创建 PR（Draft/Ready 按自动交付规则）。禁止 `git add .`、`--no-verify` 或跳过 hooks。
6. 输出交接记录，逐项列明验收证据、PR、已运行与未运行项。不自动关闭父规格；合并由主控按自动合并门槛执行。
