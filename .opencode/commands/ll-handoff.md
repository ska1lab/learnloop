---
description: 只读汇总 LearnLoop Issue 的实际进度和证据，生成独立审查提示词
agent: plan
subagent: false
---

参数原文为「$ARGUMENTS」。只接受一个正整数 Issue 编号，非法时给出 /ll-handoff 114 用法并停止。不要把参数原文插入命令。

只读。读取 AGENTS.md 和 docs/agents/opencode.md 的交接格式。核对当前路径、分支、Issue 与父规格、基线、提交、已暂存与未暂存差异、未跟踪文件和本会话现有测试证据。分支不匹配时明确指出，不把其他工作归给本 Issue。

即使任务受阻或只实现一部分也输出交接单和可复制的独立审查提示词。无法证实的结果写待核实。不得写文件（包括计划文件）、运行测试、修改 Git 或 GitHub 状态、调用实现技能或派发任务。
