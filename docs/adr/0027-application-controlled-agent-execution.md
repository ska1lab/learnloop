# 由 LearnLoop 控制工具执行与运行恢复

> **已被 [ADR-0033](0033-scope-m4-to-confirmed-course-actions.md) 取代。** 以下仅记录历史方案，不作为开发或验收依据。

同一请求可能在等待学生补充信息时遇到退课，也可能在模型返回前遇到资料收权。若让客户端库自行完成整段工具调用，应用难以逐步复核权限、核算重试成本并确定重启后哪些步骤可以安全继续。M4 复用 Spring AI 的模型接入，由 LearnLoop 的[执行协调器](../subsystems/agent-execution.md)控制规划、逐步执行和有限重规划。原生工具请求和通过能力测试的结构化 JSON 请求共用服务端校验与执行入口。

这需要自行管理运行状态和检查点。模型请求已经发出而结果不明时，接受本次运行可能无法继续的代价，禁止自动重放造成重复计费。草案交付与[人工确认](../subsystems/agent-confirmation.md)分开，等待业务决定不占用运行资源。[M3 课程问答](0017-validate-citations-before-answer-delivery.md)继续禁止模型调用工具。
