# Web 端采用 Fintrack / Unslop 语义令牌设计体系

我们将 LearnLoop Web 端（教师与管理员面板）的视觉底座从原有的墨青灰绿主题（`#f7f8f6` 底色 + `#1f5e5b` 主色）统一迁移至 Fintrack / `unslop-dashboard` 语义令牌体系，以纯白表面、1px 细线边框、柔和暖冷渐变侧边栏、`#194afb` 唯一主强调色、本地打包的 `Geist` + `Inter` 字体阶（大数字 `38px/600` + `tabular-nums`）和 AA 对比度语义状态胶囊组织全站 29 个页面；同时保留深浅主题切换，在 `.dark` 下提供同构的高对比度极简深色令牌。

## Considered Options

- **保留墨青色 `#1f5e5b` 仅做局部留白优化**：视觉辨识度仍偏旧版灰绿后台，与 `unslop-dashboard` 规范中“纯白表面 + 暖灰侧栏 + 唯一蓝色主动作”的系统级层次不完全匹配。
- **锁定单浅色模式并移除主题切换**：会删除已有 `useThemeStore` 切换功能并破坏现有用户预期，因此保留深浅双主题并通过语义 CSS 变量统一驱动，杜绝视图层硬编码色值。
- **外链 CDN 加载字体**：毕业设计离线/内网演示环境存在不可达风险，改为通过 `@fontsource-variable/geist` 与 `@fontsource-variable/inter` 本地打包并回退中文字体栈。
