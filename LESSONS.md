# Lessons learned

记录开发过程中踩过的坑、返工原因与能预防同类问题的规则。修改代码前先浏览本文件。

## 记录格式

每条包含：**规则** → **原因** → **证据**（提交号 / 文件路径 / 报错片段）→ **出现次数（Seen）**。

同一条规则在 **3 个及以上不同日期** 出现时，迁入 [docs/code-standards.md](docs/code-standards.md)。

## 待晋升规则

> 暂无（项目尚处于文档初始化阶段）。

## 已确认的选型避坑（初始基线）

- **不要引入 `cn.iocoder.spring-ai`**：`yudao-boot-mini`（`master-jdk25`）使用私有 `cn.iocoder.spring-ai:2.1.0-jdk25-preview-*` 预览包，目标字节码为 JDK 25 且携带 `iocoder` 标识；本项目运行在 JDK 21，AI 层应直接接入官方 `org.springframework.ai`。（Seen: 1）
- **不要全量复制 `yudao` 后全局替换**：`yudao-framework` 含 15+ 企业级 starter（多租户、数据权限、多数据库驱动、MQ、Job 等），直接改包名易破坏自动装配并增加答辩负担，应按最小骨架从 0 搭建。（Seen: 1）

## 已迁入 `docs/code-standards.md`

- （暂无）
