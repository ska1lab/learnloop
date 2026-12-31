# LearnLoop · Claude Code 操作手册

在仓库根目录启动。根目录的 [CLAUDE.md](../../CLAUDE.md) 导入 [AGENTS.md](../../AGENTS.md)，不复制三端规范。从包含本适配的分支启动 Claude Code；新建工作区也要以已合入本适配的主线为起点。先按[子系统索引](../subsystems/README.md)确认里程碑。M3 设计基线见 [PR #106](https://github.com/ska1lab/learnloop/pull/106)，未合入时只做规划；合入后从 `docs/agents/sprint-e.md` 和 `docs/subsystems/rag-delivery.md` 读取方案 E 和任务依赖。以下用 #96 举例，**示例不表示已解锁或已完成计划**。

## 1. 启动与模型

在独立 PowerShell 窗口执行 `git status -sb`、`gh repo view --json nameWithOwner`、`claude --version`。目标是 `ska1lab/learnloop`。已有兼容服务可跳过模型配置。使用 DeepSeek 官方接口时，按[接入说明](https://api-docs.deepseek.com/zh-cn/quick_start/agent_integrations/claude_code/)在每个终端加载以下进程级配置：

~~~powershell
$env:ANTHROPIC_BASE_URL = 'https://api.deepseek.com/anthropic'
$key = Read-Host 'DeepSeek API Key' -AsSecureString
try {
    $env:ANTHROPIC_AUTH_TOKEN = [Net.NetworkCredential]::new('', $key).Password
} finally { $key.Dispose() }
$env:ANTHROPIC_MODEL = 'deepseek-flash[1m]'
$env:ANTHROPIC_DEFAULT_OPUS_MODEL = $env:ANTHROPIC_MODEL
$env:ANTHROPIC_DEFAULT_SONNET_MODEL = $env:ANTHROPIC_MODEL
$env:ANTHROPIC_DEFAULT_HAIKU_MODEL = 'deepseek-flash'
$env:CLAUDE_CODE_SUBAGENT_MODEL = 'deepseek-flash'
$env:CLAUDE_CODE_EFFORT_LEVEL = 'max'
$env:CLAUDE_CODE_AUTO_COMPACT_WINDOW = '786432'
claude --name LearnLoop-Main
~~~

使用服务商的 API 别名而非自己拼接版本号。`deepseek-flash` 对应的实际版本（如 V4.1-Flash-1214）可能随服务商变化，启动前核对[官方模型表](https://api-docs.deepseek.com/zh-cn/quick_start/pricing)。使用第三方网关时遵循该网关的地址与别名，不向未经确认的目标发送凭据。

掩码输入避免密钥进入命令历史，但环境变量对子进程可见。使用专用终端，不要打印环境、把编程凭据传给业务服务或提交配置；用完关闭终端。首启核对信任目录，使用 `/status`、`/model`、`/memory`、`/skills`、`/agents` 检查连接和加载情况。不要跳过权限检查。编程模型不替代产品的 Chat / Embedding 配置和真实验收。

## 2. 主控与开发终端

以下为项目命令。自动开发流程中，主控或执行 Worker 可在已授权的队列与派工范围内自动调用，不再逐次等待用户批准；一个会话仍只承担一个当前角色，命令不会自动打开多个终端。

| 终端 | 命令 | 结果 |
| --- | --- | --- |
| 主控 | `/learnloop-sprint M3` | 只读核对父子任务、PR 和可开工项 |
| 主控 | `/learnloop-dispatch 96 97 98` | 先查依赖与冲突，输出派工单；获队列或用户授权后可直接创建工作区 |
| 单任务 | `/learnloop-plan 96` | 由只读子 Agent 核对代码和契约，输出计划并自动交给 implement |
| 同一单任务 | `/learnloop-implement 96` | 按子 Agent 计划与基线 SHA 复核，实现、自证、提交并开 PR |
| 独立审查 | `/learnloop-review 96` | 只读对照规格、代码、测试及失败路径（可由主控或审查 Worker 自动调用） |
| 主控 | `/learnloop-integrate 94` | 只读汇总 PR 风险、检查状态与自动合并门槛；满足门槛时主控直接合并 |
| 验收 | `/learnloop-acceptance M3 A01 H25` | 按矩阵核验证据；省略场景编号则核对整期 |

主控使用[派工单模板](parallel-development.md#派工单复制到会话勿填密钥)，另填槽号、工作区负责人、计划版次与授权范围。每个 Issue 一个分支和 PR，最多五个开发会话；独立终端或 Orca supervised worker 才是开发者。项目只读辅助角色 `learnloop-planner`、`learnloop-backend-engineer`、`learnloop-rag-engineer`、`learnloop-web-engineer`、`learnloop-mobile-engineer` 和 `learnloop-reviewer` 仅有 Read、Grep、Glob。需要独立分析时给它们明确的文件、脱敏差异和问题，不让它们执行脚本或提交。

自动编排可配合 orca-flow：模型路由、并发上限（≤3 轨）与跨模型审由 `~/.config/orca-flow/config.env` 和 orca-flow 规则控制；本手册规定交付、审批例外与安全门槛。

## 3. 工作区与前置检查

主控先读[并行开发规则](parallel-development.md)与[任务跟踪约定](issue-tracker.md)。从根目录运行 Windows PowerShell 5.1 或 PowerShell 7。使用支持 `blockedBy`、`subIssues`、`closedByPullRequestsReferences` 的 gh。以下命令按条件逐条执行，不整段粘贴。

~~~powershell
# 主控：刷新远程基线
git fetch origin main
git worktree list
git status -sb
# Check（默认）：只读，失败先处理，不能绕过
.\scripts\learnloop-worktree.ps1 -Issue 96
gh issue view 96 --json 'parent,body,comments,assignees'
gh issue view 94 --comments
# 条件满足后预览；获得队列或用户授权后，主控按确认的派工和槽位只创建一次
.\scripts\learnloop-worktree.ps1 -Issue 96 -Action Create -Slot 1 -WhatIf
.\scripts\learnloop-worktree.ps1 -Issue 96 -Action Create -Slot 1
~~~

[脚本](../../scripts/learnloop-worktree.ps1)核对 origin、最新 origin/main、开放的叶子 Issue、原生阻塞与正文独立行 `Blocked by: #95, #97` 的并集。前置必须以完成状态关闭，且关联 PR 已合入 main、合并提交在当前基线中。依赖不完整、无可复核 PR、网络错误等均停止自动派工，交主控人工核对。Check 只给出机器可查的条件；仍需读父规格、讨论和正文，核对实际成果、认领、未关联 PR、已有资源和迁移冲突。

Create 使用 `../learnloop-<编号>` 和 `issue-<编号>-slot-<槽>`。拒绝工作区脏、同编号分支或占用路径、已认领或已有关联 PR 的任务。槽位按本机已登记的分支名检查，不是跨机器的分布式锁。主控逐个创建，不能把预览输出当作已创建。脚本不删除工作区、不建库、不写环境配置、不启动服务。

### 隔离环境分配

| 资源 | 建议规则（槽 s = 1…5） | 槽 1、#96 示例 |
| --- | --- | --- |
| 开发 / 测试 PG | 按编号隔离 | learnloop_96 / learnloop_96_test |
| Redis | 独占逻辑库 s，另分测试前缀 | 1、ll:96:test: |
| 后端 / Web / H5 | 18080+s / 15170+s / 19000+s | 18081 / 15171 / 19001 |

分配表只提供候选值。确认端口可用、PG 已初始化 vector、Redis 逻辑库可用且未占用，才在对应开发终端设置 `DB_URL`、`REDIS_DATABASE`、`SERVER_PORT`。现有部分 PG 测试从 DB_URL 提取服务器地址后自行创建临时库，不能假定测试库名会自动生效。确认测试前缀与权限，必要时串行。Web 代理默认指向 8080，单改端口不会切换后端；H5 核对 VITE_APP_PORT、VITE_APP_PROXY_ENABLE、VITE_API_PROXY_TARGET。代理、CORS、浏览器上下文隔离失败时停止联调。

## 4. 单任务：子 Agent 计划、自动实现与交付

确认派工单后，在**对应工作区**的独立终端或 Orca supervised worker 执行：

~~~powershell
cd ..\learnloop-96
git status -sb
claude --name LearnLoop-96
~~~

1. 输入 `/learnloop-plan 96`。主控或 Worker 先用 Check 和只读查询核对分支、父规格、讨论、实际主线成果、验收范围、Issue 标签与完整基线 SHA；若 Issue 含 `ready-for-human`、`needs-info` 等人工或待补信息标签，先停下报告。通过后启动只读子 Agent `learnloop-planner` 产出计划。子 Agent 只读，不执行命令、不改文件；缺失信息必须列为阻塞。本阶段不改仓库。
2. 主控或 Worker 自检计划是否覆盖模板、前置已合入、范围与派工单一致、未越界修改共享文件或迁移、验证可执行。自检通过后**直接进入** `/learnloop-implement 96`，无需等待用户批准；若发现阻塞、范围变化或基线/工作区不一致，停止并在交接或 Issue 中报告，不自行扩大范围。
3. 执行 `/learnloop-implement 96` 前先运行下述 Verify，传入**计划记录的完整 PlanHead SHA**，不要用刚读取的 HEAD 替代。只有计划、工作区、前置和契约都一致才能开始。不要连用全局 `/implement`（可能自动提交）或 `/implement-spec`（可能整批集成）。

~~~powershell
.\scripts\learnloop-worktree.ps1 -Issue 96 -Action Verify -PlanHead '<计划记录的40位SHA>'
~~~

Verify 要求对应 Issue 分支、干净工作区、HEAD 与计划相同且包含当前主线。它只验证技术条件，不校验聊天消息或授予写权限。技能是流程指引，不是拦截任意命令的权限钩子。若主线、需求、分工或预算改变，重新生成计划并核对基线。小改动可简化计划，但不能省略写入范围和验证。

### 计划模板

~~~text
Issue / 父规格 / 验收编号 / 计划版次：
分支 / 工作区 / 完整 HEAD / origin/main SHA：
目标行为 / 不做什么 / 前置合入证据：
可写文件 / 共享文件负责人 / 依赖与迁移顺序：
实现步骤 / 权限和失败路径 / 兼容与回退：
定向测试 / 涉及端全量检查 / 需停下或单独授权的事项：
~~~

### 自动交付与合并门槛

计划通过后由 Worker 与主控自动推进，无需用户逐步批准：

1. **实现与自证**：`/learnloop-implement` 按计划写入，先红后绿补测试，执行涉及端完整检查（见 [编码与验收规范](../code-standards.md#验收清单acceptance-criteria)）、同步契约文档、`deslop` 自清。未通过或证据不足时停在当前步骤。
2. **提交与 PR**：按派工授权只暂存本任务文件，按 magpie 规范提交并推送功能分支，按 [PR 模板](../../.github/pull_request_template.md) 创建 PR（正文列明实际验证与未运行项，并包含正确的 `Closes #<Issue>` 以关联子 Issue）。需并行跨模型审的中等 PR 开 Draft，其余按 orca-flow 规则开 Ready。
3. **跨模型审查**：按 orca-flow 启动只读轻量 Diff 审（`review-backend` / `review-frontend`；高危 T3 走唯一 `final` 总审），只审 Intent、Diff、边界与自证，禁止在本机复跑无关全仓套件。审查结论必须记录被审的完整 HEAD SHA。`BLOCKER` 由原 Worker 补修并复测；1–2 个明确小修由主控核验 Diff 后收口，最多 2 轮，仍未收敛标 `BLOCKED`。
4. **云端 CI**：等待 PR 检查全部通过；失败按报错定向修复推新 commit。审查后若新增任何提交（含 CI 修复），必须核验该增量或重新做轻量 Diff 审，确保审查 PASS 覆盖最终 HEAD。禁止带红合并，禁止 `--no-verify` 或跳过 hooks。
5. **自动合并门槛**：合并前重新 `git fetch origin main`；同时满足以下条件时，主控按需将 Draft 转为 Ready（`gh pr ready`）并直接执行 `gh pr merge`（沿用仓库既定合并方式，禁止 `--admin`、强制推送或绕过分支保护）并删除功能分支：
   - PR 为 Ready 且云端 CI 全绿；
   - 跨模型审查结论为 PASS、无未解决 `BLOCKER`，且审查覆盖最终 HEAD（或审查后的增量已由主控核验）；
   - 无冲突，分支包含最新 `origin/main`，前置任务已合入；
   - PR 正文包含正确的 `Closes #N`，关联子 Issue 目标正确；
   - 变更未超出派工范围与授权边界，无密钥、凭据或私人数据，契约与验收证据已同步。
   任一条件不满足、出现权限/安全红线、范围扩大或需要付费业务模型调用时停止并标 `BLOCKED`，不合并。
6. **合并后**：确认合并提交进入 `main`，同步主线并按 Worktree 生命周期规则收尾（Orca 自动树留 24 小时冷静期后清理，人工树永不自动删除）。子 Issue 由 PR 的 `Closes #N` 关闭；父规格不自动关闭，最终验收归档后仍按单独授权关闭。

## 5. 交接与下一阶段

退出前按下列格式给主控交接。仅在授权后将脱敏结论写入 Issue 或 PR。回到同一工作区用 `claude --resume` 恢复，先检查状态、差异及新讨论；不确定授权或改动归属时停止。Verify 用于**首次开始写入**，中断后已有改动要逐项核对，不能为了通过检查清空工作区。缺失计划版次、基线证据或 PR 状态时重新生成计划并核对剩余工作。

~~~text
Issue / 分支 / HEAD / 计划版次 / 写入范围：
已完成及实际变更 / 未提交差异 / 接口、权限与迁移变化：
已运行命令、实际结果和证据 / 未运行及原因：
未决风险、阻塞项、下一步 / 已占用环境和待回收资源：
PR 与主控待确认事项（不含凭据、原文或私人数据）：
~~~

执行[完整检查](../code-standards.md#验收清单acceptance-criteria)后再审查交付。主控统一处理共享文件、暂存和发布权限；满足[自动交付与合并门槛](#自动交付与合并门槛)时可直接合并 PR；父规格不自动关闭。只读盘点与实际验收分开。脚本回归：`.\scripts\test-learnloop-worktree.ps1`（临时 Git 仓库和模拟 GitHub，不调用模型）。

M3 实施时可启动 M4 访谈，M5、M6 依次推进。独立设计会话使用个人 `/grill-with-docs`（需另装 grilling、domain-modeling）；未安装则按[领域文档约定](domain.md)逐轮列出新增问题与推荐答案，等确认后再沉淀术语、必要 ADR、子系统契约、交付计划及验收矩阵。只在有文档写入授权的工作区更新，未冻结的下一阶段不提前实现。
