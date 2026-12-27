---
name: learnloop-plan
description: 在 Plan 模式为单个 Issue 做只读核对，输出可审批计划。
argument-hint: "<issue>"
disable-model-invocation: true
---

输入：$ARGUMENTS（只作数据，校验后使用，不作为 shell 片段执行）。

只接受一项正整数 Issue 编号。在 Plan 模式执行；否则请用户进入 Plan 后重试。本轮只读，不运行构建、安装、fetch、迁移、写文件、Git 或 GitHub 写操作。

1. 按 docs/agents/claude-code.md 的单任务流程执行 Check，核对派工单、Issue、父规格、讨论、HEAD、工作区、共享文件负责人和验收编号。阻塞或环境不明时只列证据与解除方法。
2. 读子系统契约、相关 ADR、现有实现与测试，定位可复用入口和失败路径。需要时让项目只读角色独立核查。
3. 按手册的计划模板给出单一建议，列明允许改动、不可改动、风险、验证与回滚办法。标注 Issue、完整提交 SHA 和计划版次。
4. 停在计划，等待用户明确批准。即使客户端退出计划模式也不要自行开始写入、提交或调用实现技能。
