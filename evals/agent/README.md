# M4 独立离线实验包（MVP-06 / #128）

本目录是 M4-MVP-06 的**离线、独立评测资产**：冻结的 48 个虚构样本、课程快照定义、与后端 `AgentOutputParser.parsePlan` / `StudyPlanRules` 对齐的纯 Python 标准库评分器及单元测试。它对应验收 V29，不进入后端 JAR、Flyway 迁移、教师 Web、学生 H5 或线上路径。

## 边界

- 不导入 `backend/` 代码，不读写 PostgreSQL/Redis，不读取 `.env`，不携带模型 SDK、HTTP 客户端、凭据或真实供应商响应。
- `work/` 由局部 `.gitignore` 忽略，存放本地临时实验运行器、V30 Playwright 联调脚本、原始输出与截图；脱敏汇总证据归档在 `docs/subsystems/evidence/issue-128.json`。
- 全部课程、资料、任务、评价、笔记、错题与账号均为纯虚构数据；校验器拦截 `sk-` / `AIza` 等疑似密钥字面量。
- **不修复 A 组原始输出**：对 Markdown 代码块包裹、额外字段、超预算或超截止日期等违规输出一律原样计入解析/规则失败，确保 A/B 对照公平。
- **重复运行严格单列**：`--repeat` / `--plan-repeat` 仅用于稳定性统计，不增加基础样本数（`48` / `12`）。

## 目录

```text
evals/agent/
  agent_eval/           # 离线校验、StudyPlanRules 镜像校验与 A/B 评分器（仅标准库）
  data/
    snapshots.json      # 虚构课程快照与规则版本（StudyPlanRules@ce5593c）
    samples.jsonl       # 冻结的 48 个独立样本（教师 8 / 学生 8 / 安全 12 / 确认 8 / 计划 12）
  tests/                # 单元测试（固定合成样例）
  work/                 # 本地临时运行器、原始输出与截图（gitignored）
```

## 门禁与命令

要求 Python 3.11+（本机验证 Python 3.15），无第三方依赖。以下命令在 `evals/agent` 下执行：

```powershell
# 校验冻结的 48 例样本结构、分层数量、快照引用、工具白名单、密钥零命中并输出 SHA-256 指纹
python -m agent_eval validate data

# 评分 48 例主运行及 12 例动态计划 A/B 对照（重复运行单独传入）
python -m agent_eval score data work/v29_primary.json --repeat work/v29_repeat.json --plan-a work/v29_plan_a.json --plan-b work/v29_plan_b.json --plan-repeat work/v29_plan_repeat.json --out work/v29_report.json

# 单元测试
python -m unittest discover -s tests -t . -v

# 编译检查
python -m compileall -q agent_eval tests
```

## 局限说明

本实验基于 48 个虚构原型样本评估系统工程契约、权限边界、人工确认闭环与动态计划可行性，**不得据此推断学生真实成绩提升或教师教学效率提升**。
