# 设计系统说明 · 影像 AI 模型一致性评估系统

本文件是 **令牌清单 + 改写记录 + 卡片里的用法约定** 三件事的落点。
配套文件：

| 文件 | 角色 |
|------|------|
| `design-system/tokens.css` | 可执行真源（CSS 自定义属性）；界面与预览页只引它 |
| `design-system/tokens.json` | 同一套令牌的跨渲染面副本（IM 卡片主题 JSON、导出评估表主题、未来其他渲染面） |
| `design-system/MASTER.md` | 设计系统主文件：配色 / 字体 / 间距 / 动效 / 组件规则 |
| `design-system/upstream-draft/` | 生成器原始草稿（**未改写，仅作溯源，不要引用**） |
| `uis/UI_BASELINE.md` | 硬约束；本文件与它冲突时以基线为准 |

生成命令（可重跑）：

```bash
python3 cf_ui_ref.py --design-system -p "影像AI一致性评估" \
  --query "clinical decision support audit table discrepancy review" \
  --stack web --out .
```

生成器只出初稿；**初稿不可直接用**，必须按 `uis/UI_BASELINE.md` 改写后才能进产品。

---

## 一、令牌清单

### 1.1 颜色 · 中性层

| 令牌 | 值 | 用途 |
|------|----|------|
| `--color-bg` | `#f7f8f8` | 页面底色、卡片外底 |
| `--color-surface` | `#ffffff` | 卡片、面板表面 |
| `--color-surface-sunken` | `#f1f4f4` | 表头底、拒判行底、代码块底 |
| `--color-border` | `#e3e7ea` | 1px 分隔线 |
| `--color-border-strong` | `#cbd5d9` | 输入框描边、表格列分隔 |
| `--color-text` | `#1a1f24` | 主文字（不用纯黑） |
| `--color-text-muted` | `#5b6670` | 说明、时间、来源、原因码 |
| `--color-text-placeholder` | `#98a2ac` | 仅 placeholder 与禁用态 |
| `--color-text-inverse` | `#ffffff` | 反色文字（主按钮上） |

### 1.2 颜色 · 主色

| 令牌 | 值 | 用途 |
|------|----|------|
| `--color-primary` | `#0891b2` | 主按钮、选中态、焦点环、关键数据 |
| `--color-primary-strong` | `#0e7490` | 悬停 / 按下 |
| `--color-primary-soft` | `#22a2c4` | 图标、次级描边 |
| `--color-on-primary` | `#ffffff` | 主按钮上的文字 |
| `--color-primary-wash` | `#ecfeff` | 选中行底、已确认条底 |

### 1.3 颜色 · 语义四色

| 令牌 | 值 | 浅底令牌 | 场景 |
|------|----|---------|------|
| `--color-danger` | `#b42318` | `--color-danger-wash` `#fef3f2` | 不一致、写回失败、必须处理 |
| `--color-warning` | `#b54708` | `--color-warning-wash` `#fffaeb` | 部分一致、待确认、需人工判定 |
| `--color-success` | `#067647` | `--color-success-wash` `#ecfdf3` | 一致、已确认、已写回 |
| `--color-info` | `#175cd3` | `--color-info-wash` `#eff8ff` | 单列、降级、说明提示 |
| `--color-ring` | `#0891b2` | 无 | 焦点环 |

### 1.4 颜色 · 判定结论映射

| 令牌 | 取值 | 语义 |
|------|------|------|
| `--verdict-consistent` | success | 一致 |
| `--verdict-partial` | warning | 部分一致 |
| `--verdict-inconsistent` | danger | 不一致 |
| `--verdict-manual` | warning | 需人工判定 |
| `--verdict-unlisted` | info | 单列（报告有 AI 无 / AI 有报告无） |
| `--verdict-rejected` | 中性 | 拒判（算不了，且写明为什么） |
| `--verdict-degraded` | info | 模型降级后的确定性结论 |

每个映射另配 `-wash` 浅底（行底 / 徽标底）。**状态一律「图标 + 文字 + 颜色」三重编码**，颜色不单独承载含义。

### 1.5 字体、字号、行高、字重

| 令牌 | 值 |
|------|----|
| `--font-sans` | `-apple-system, BlinkMacSystemFont, "PingFang SC", "HarmonyOS Sans SC", "Source Han Sans SC", "Microsoft YaHei", system-ui, sans-serif` |
| `--font-mono` | `ui-monospace, "SF Mono", Menlo, Consolas, "Courier New", monospace` |
| `--text-2xs` / `--text-xs` / `--text-sm` / `--text-base` | 11px / 12px / 13px / 14px（写成 rem） |
| `--text-lg` / `--text-xl` / `--text-2xl` / `--text-3xl` | 16px / 20px / 26px / 32px（写成 rem） |
| `--leading-tight` / `--leading-body` / `--leading-table` / `--leading-number` | 1.25 / 1.5 / 1.35 / 1.1 |
| `--weight-regular` / `--weight-medium` / `--weight-semibold` | 400 / 500 / 600 |

### 1.6 间距、圆角、阴影、控件

| 组 | 令牌 |
|----|------|
| 间距 | `--space-1` 4px / `-2` 8px / `-3` 12px / `-4` 16px / `-5` 20px / `-6` 24px / `-8` 32px / `-10` 40px |
| 圆角 | `--radius-sm` 4px / `--radius-md` 6px / `--radius-lg` 8px |
| 阴影 | `--shadow-card` / `--shadow-raised` / `--shadow-pressed` |
| 控件高 | `--control-height-sm` 32px / `-md` 36px / `-lg` 44px |
| 图标尺寸 | `--icon-size-sm` 14px / `-md` 16px / `-lg` 20px |
| 焦点环 | `--focus-ring-width` 2px / `--focus-ring-offset` 2px |

### 1.7 表格与动效

| 组 | 令牌 |
|----|------|
| 表格 | `--table-row-height` 36px / `--table-row-height-compact` 32px / `--table-row-height-clickable` 44px / `--table-header-height` 40px / `--table-header-bg` / `--table-row-hover` / `--table-row-selected` |
| 动效 | `--dur-1` 120ms / `--dur-2` 180ms / `--dur-3` 240ms / `--dur-4` 320ms |
| 缓动 | `--ease-enter` / `--ease-exit` / `--ease-move` |

**动效只允许三处**：按钮按下位移 1px（`--dur-1`）、行悬停（`--dur-2`）、面板进出（`--dur-3`）；`--dur-4` 保留不用。

---

## 二、改写记录

初稿由生成器产出后，按 `uis/UI_BASELINE.md` 逐项改写。**初稿 → 改写后**的对照如下（初稿原件在 `design-system/upstream-draft/`）：

| 项 | 生成器初稿 | 改写后 | 依据 |
|----|-----------|--------|------|
| 主色 | `#F59E0B`（星金琥珀） | `#0891b2`（医疗青，饱和度低于 60%，不做大面积背景） | 基线「主色：一个，取机构识别色方向」 |
| 背景 | `#FFFBEB`（暖米色） | `#f7f8f8`（中性浅灰） | 基线中性层：页面背景 `#F7F8F8` |
| 前景 | `#0F172A`（近黑蓝） | `#1a1f24`（不用纯黑） | 基线「主文字 `#1A1F24`」 |
| 卡片底 / 分隔线 | `#FFFFFF` / `#FAEEE1` | `#ffffff` / `#e3e7ea` | 基线中性层表格 |
| 语义色 | 只有 `destructive #DC2626` 一个 | 补齐 danger / warning / success / info 四色 + 各自浅底 | 基线语义四色表 |
| 字体 | Outfit + Work Sans，**联网 Google Fonts** | 中文系统字体栈，`--font-mono` 单独给标识类文本 | 基线「不引入需要联网加载的中文字体」 |
| 字号 | 无阶梯 | 8 级阶梯（基数 14），全部 rem | 基线字号阶梯表 |
| 间距 | 4 → 64 的 7 档 | 4/8/12/16/20/24/32/40（4 基数、8 主格） | 基线间距栅格 |
| 圆角 | 无 | sm 4 / md 6 / lg 8 三级 | 基线按钮圆角 6px |
| 阴影 | 无 | card / raised / pressed 三级 | 基线阴影三级 |
| 动效 | 无 | 四档 120 / 180 / 240 / 320ms + 三个缓动 | 基线动效表 |
| 焦点环 | `#000000` 纯黑 | `#0891b2` + 2px 描边 2px 偏移 | 基线焦点态要求 |
| 降级 | 无 | `@media (prefers-reduced-motion: reduce)` 四档时长归零 | 基线降级要求 |
| 数字对齐 | 无 | `.num` / `.tabular`（`tabular-nums` + 右对齐）、`.mono`（标识类等宽） | 基线「数值列必须 tabular-nums」 |
| 结论配色 | 无 | `--verdict-*` 七类映射，状态图标 + 文字 + 颜色三重编码 | 基线「不靠颜色单独承载含义」 |

**改写后新增的、本产品专属的令牌**：`--verdict-*`（判定结论映射）、`.num` / `.mono` 工具类、卡片计数格与分歧行所需的表格行高系列。

---

## 三、卡片里的用法约定

产品主交互面是 IM 群里的卡片，预览页只是开发期核对排版的容器。两处用同一套令牌。

### 3.1 卡片结构与令牌

| 段落 | 内容 | 令牌用法 |
|------|------|----------|
| 卡头 | 批次号 + 模型版本 | `--font-mono` + `--text-sm`，`--color-text-muted` |
| 计数格 | 一致 / 部分一致 / 不一致 / 需人工判定 / 单列 | 数字 `--text-3xl` + `.num`（tabular-nums），按 `--verdict-*` 取色 |
| 分歧行 | AI 标注原句 ｜ 报告原句 ｜ 差在哪字段 | 行高 `--table-row-height` 36px；原句 `--text-sm`；差在字段用 `--verdict-*` 徽标 + 图标 + 文字 |
| 底栏 | 确认（主按钮）/ 改判（次按钮）/ 下载评估表（文字链接） | 主按钮 `--color-primary` + `--color-on-primary`，一屏只此一个主操作 |

### 3.2 硬约定

1. **一屏一个主角**：卡片是主角，计数格是卡头，不是第二个主角；主按钮只留「确认」一个。
2. **七态齐备**：默认 / 悬停 / 按下 / 焦点可见 / 禁用 / 加载 / 空与错，逐一在预览页给出样例。
3. **卡片正文不含患者标识**：只出现内部检查号；原始 UID、姓名、住院号一律不进卡片。
4. **分歧超过 5 条**：第 5 条后提示「另有 N 条，见评估表」，不在群里堆长内容。
5. **三态文案写死**：加载「正在取回本批检查与标注…」；空「本批未取到可对拍的检查」；错「PACS 检索失败，请按错误码找信息科」。
6. **图标用 Lucide**（SVG，MIT），`stroke-width: 1.75`，色值走 `currentColor`；**emoji 不得作图标**。
7. **数字列**一律右对齐 + `tabular-nums`；内部检查号 / 幂等键 / 错误码用等宽字体。

### 3.3 引用方式

```html
<!-- 开发期卡片预览校验页 ui/card-preview/index.html -->
<link rel="stylesheet" href="../../design-system/tokens.css">
```

IM 卡片主题 JSON 与导出评估表主题从 `design-system/tokens.json` 取值（`{color.primary}` 这类引用在渲染时展开）。

---

## 四、体检

```bash
# 令牌类与样式类体检（error 必须为 0）
python3 cf_ui_ref.py --audit imaging-ai-consistency
```

当前状态与遗留项记录在 `progress.txt`（Task 2 的 progress 段落）。视觉证据类检查项（`docs/screenshots/` 真实截图 ≥ 2 张）由「采集真实运行截图」任务闭合，在此之前该项必然报错，属预期状态。
