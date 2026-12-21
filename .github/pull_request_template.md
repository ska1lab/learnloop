## 关联 Issue

Closes #

## 影响的模块 / 子系统

- [ ] `auth-permission`（认证与双重权限）
- [ ] `course-loop`（课程业务与知识点学习闭环）
- [ ] `rag-pipeline`（课程级 RAG 检索与引用）
- [ ] `agent-workflow`（师生 Agent 与人工确认）
- [ ] `api-contract`（统一 API 契约与错误码）
- [ ] `infra` / `scaffold` / `docs`

## 语义变更说明

- **触发条件**：
- **变更前**：
- **变更后**：
- （若是纯内部重构，写明“保持现有契约不变”。）

## 验证记录

写明已运行的命令与结果；**未运行的检查必须明确写出**。

- 已运行：
  - ` `
- 未运行：
  - ` `

## 提交前自查

- [ ] 未引入无关改动，也未擅自修改未要求的端（如 `web/`、`mobile/`）
- [ ] 若改动接口、权限、状态流转或表结构，已同步更新 `docs/subsystems/` 对应文档
- [ ] 权限校验满足 RBAC + 课程成员关系（fail-closed）；RAG 检索含 `course_id` 与权限过滤
- [ ] 无硬编码密钥 / Token / 密码，无 `yudao` 或 `iocoder` 残留
- [ ] 若踩了新坑并总结出可复用规则，已记录到 `LESSONS.md`
