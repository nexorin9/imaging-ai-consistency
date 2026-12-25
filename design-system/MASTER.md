# 设计系统主文件 · 影像 AI 模型一致性评估系统

> **LOGIC**：写任何界面之前先看本文件的规则；`design-system/tokens.css` 是可执行真源，
> 本文件解释「为什么这么定」，两者冲突时以 `uis/UI_BASELINE.md` 为准。
>
> **生成与改写**：初稿由 `python3 cf_ui_ref.py --design-system -p "影像AI一致性评估" \
> --query "clinical decision support audit table discrepancy review" --stack web --out .`
> 生成，原始草稿保留在 `design-system/upstream-draft/`（仅作溯源，**不要引用**）；
> 本文件与 `tokens.css` / `tokens.json` 是按 `uis/UI_BASELINE.md` 改写后的版本。

**项目**：影像 AI 模型一致性评估系统
**渲染栈**：消息流卡片（IM 卡片 JSON payload）+ 开发期卡片预览校验页（`ui/card-preview/`）+ 导出评估表（XLSX / CSV）+ CLI 运维通道
**令牌文件**：`design-system/tokens.css`（可执行）、`design-system/tokens.json`（跨渲染面复用）、`docs/DESIGN.md`（清单与用法约定）
**体检**：`python3 cf_ui_ref.py --audit .`

---

## 一、三条不可谈判

1. **令牌先行**：颜色、字号、间距、圆角、阴影、动效时长一律走令牌。代码里出现裸色值、裸字号即不合格（例外只有 `0` / `1px` / `100%`）。
2. **一屏一个主角**：每张卡片只有一个主任务 —— 看结论并逐条确认。五个计数格是卡片的「头」，不是第二个主角；主按钮每屏只留一个（「确认」），「改判」降级为次按钮，「下载评估表」是文字链接。
3. **七态齐备**：默认 / 悬停 / 按下 / 焦点可见 / 禁用 / 加载 / 空与错，一个不少。核查类产品现场就是「数据脏、网络抖、用户点错」，只做默认态等于只做了演示。

---

## 二、配色

### 中性层（先建这层）

| 角色 | 令牌 | 值 | 用途 |
|------|------|----|------|
| 页面底 | `--color-bg` | `#f7f8f8` | 预览页底、卡片外底 |
| 表面 | `--color-surface` | `#ffffff` | 卡片、面板 |
| 凹陷面 | `--color-surface-sunken` | `#f1f4f4` | 表头底、拒判行底 |
| 分隔线 | `--color-border` | `#e3e7ea` | 1px hairline |
| 描边 | `--color-border-strong` | `#cbd5d9` | 输入框、表格列分隔 |
| 主文字 | `--color-text` | `#1a1f24` | 不用纯黑 |
| 次要文字 | `--color-text-muted` | `#5b6670` | 说明、时间、来源、原因码 |
| 占位文字 | `--color-text-placeholder` | `#98a2ac` | 仅 placeholder 与禁用态 |

### 主色：一个

`--color-primary: #0891b2`（医疗青）。生成器初稿给的是琥珀 `#F59E0B`、背景 `#FFFBEB`、标题字体 Outfit —— 全部按基线改写：主色换成机构识别色方向的中性青（饱和度低于 60%，不做大面积背景），字体落中文系统栈，不引入联网字体。

主色只用于主按钮、选中态、焦点环与关键数据（五个计数格的主数字）。

### 语义四色（状态专用，不得挪用为装饰）

| 语义 | 令牌 | 值 | 本产品里的场景 |
|------|------|----|----------------|
| danger | `--color-danger` | `#b42318` | 不一致、写回失败、必须处理 |
| warning | `--color-warning` | `#b54708` | 部分一致、待确认、需人工判定 |
| success | `--color-success` | `#067647` | 一致、已确认、已写回 |
| info | `--color-info` | `#175cd3` | 单列、降级、说明提示 |

每个语义色配一个 `-wash` 浅底（`#fef3f2` / `#fffaeb` / `#ecfdf3` / `#eff8ff`），只作行底与徽标底。

**颜色不单独承载含义**：四种结论状态一律「图标 + 文字 + 颜色」三重编码（色盲用户看不出红绿差别，WCAG 1.4.1）。

### 判定结论 → 语义色映射

| 结论 | 令牌 | 语义 |
|------|------|------|
| 一致 | `--verdict-consistent` | success |
| 部分一致 | `--verdict-partial` | warning |
| 不一致 | `--verdict-inconsistent` | danger |
| 需人工判定 | `--verdict-manual` | warning |
| 单列（报告有 AI 无 / AI 有报告无） | `--verdict-unlisted` | info |
| 拒判（算不了且说明为什么） | `--verdict-rejected` | 中性 |
| 模型降级后的确定性结论 | `--verdict-degraded` | info |

---

## 三、字体与排版

```css
--font-sans: -apple-system, BlinkMacSystemFont, "PingFang SC",
             "HarmonyOS Sans SC", "Source Han Sans SC", "Microsoft YaHei", system-ui, sans-serif;
--font-mono: ui-monospace, "SF Mono", Menlo, Consolas, "Courier New", monospace;
```

字号阶梯（基数 14，界面密度高于内容站），全部用 `rem`：

| 令牌 | 值 | 用途 |
|------|----|------|
| `--text-2xs` | 11px | 辅助标记、单位 |
| `--text-xs` | 12px | 表头、原因码徽标、锚点路径 |
| `--text-sm` | 13px | 表格正文、紧凑列表 |
| `--text-base` | 14px | 正文、表单、按钮 |
| `--text-lg` | 16px | 区块标题、强调正文 |
| `--text-xl` | 20px | 小节标题 |
| `--text-2xl` | 26px | 页面主标题 |
| `--text-3xl` | 32px | 概览数字（五个计数格） |

- 行高：标题 1.25，正文 1.5，表格 1.35，数字 1.1；字重只用 400 / 500 / 600。
- **数字列一律 `tabular-nums` + 右对齐**（工具类 `.num`）；批次号、例数、尺寸差、容差、分子分母都在这一列。
- **标识类文本用等宽**（工具类 `.mono`）：内部检查号、幂等键、错误码、UID。
- 禁止：正文小于 12px；`px` 写 `font-size`；全大写强调；给含文字的元素设固定高度。

---

## 四、间距与栅格

以 4 为基数、8 为主格：`--space-1` 4px / `-2` 8px / `-3` 12px / `-4` 16px / `-5` 20px / `-6` 24px / `-8` 32px / `-10` 40px。

本产品的固定节奏：卡片内边距 16px；计数格之间 8px；分歧行行高 36px（可点行 44px）；表头高 40px；图标与文字间距 4px。

---

## 五、圆角、阴影、控件

- 圆角三级：`--radius-sm` 4px（徽标）/ `--radius-md` 6px（按钮、输入框）/ `--radius-lg` 8px（卡片、面板）。
- 阴影三级：`--shadow-card`（卡片）/ `--shadow-raised`（浮层、抽屉）/ `--shadow-pressed`（按下收紧）。
- 控件高度：`--control-height-sm` 32px / `-md` 36px / `-lg` 44px；图标 14 / 16 / 20px。

---

## 六、动效

四档时长 `--dur-1` 120ms / `--dur-2` 180ms / `--dur-3` 240ms / `--dur-4` 320ms，缓动 `--ease-enter` / `--ease-exit` / `--ease-move`。

**只允许三处动效**：

1. 按钮按下位移 1px + 阴影收紧（`--dur-1`）；
2. 表格行 / 分歧行悬停背景（`--dur-2`）；
3. 面板进出（预览页抽屉、卡片展开）（`--dur-3`）。

`--dur-4` 保留给路由级切换，本产品界面无路由，**不使用**。降级块 `@media (prefers-reduced-motion: reduce)` 把四档时长归零，只保留状态变化。

---

## 七、组件规范

- **按钮**：圆角 6px，主按钮每屏一个；按下 `translateY(1px)` + 阴影收紧；焦点可见 `outline: 2px solid var(--color-ring); outline-offset: 2px`。
- **表格**：表头粘性固定、行悬停高亮、数值列右对齐 + `tabular-nums`、长文本截断加 `title`、空态给下一步动作、超过 200 行分页。
- **表单**：label 常驻上方，错误提示就近显示并写清「错在哪、怎么改」。
- **提示**：同一时刻最多一个 toast，4 秒自动消失。
- **进度**：超过 400ms 给即时反馈，超过 2s 给进度条，超过 10s 给分步日志（批次跑批按分阶段计时）。
- **图标**：**Lucide**（SVG，MIT）。内联 SVG 或 `<img>`，`stroke-width: 1.75`，尺寸跟字号走，色值走 `currentColor`。**禁止 emoji 当图标**。
- **状态永远双编码**：图标 + 文字 + 颜色，不靠颜色单独承载含义。

---

## 八、卡片里的用法约定

产品的主界面是 IM 群里的卡片，不是独立网页。卡片由四段构成：

| 段落 | 内容 | 令牌用法 |
|------|------|----------|
| 卡头 | 批次号 + 模型版本 | `--font-mono` + `--text-sm`，次要文字色 |
| 计数格 | 一致 / 部分一致 / 不一致 / 需人工判定 / 单列 五个 | `--text-3xl` + `tabular-nums`，各按 `--verdict-*` 取色 |
| 分歧行 | AI 标注原句 ｜ 报告原句 ｜ 差在哪字段 | 表格行高 36px，两侧原句 `--text-sm`，差在字段用 `--verdict-*` 徽标 |
| 底栏 | 确认（主按钮） / 改判（次按钮） / 下载评估表（文字链接） | 主按钮用 `--color-primary`，一屏只此一个主操作 |

- 卡片正文**不含患者标识**：只出现内部检查号，不出现原始 UID、姓名、住院号。
- 分歧超过 5 条时，第 5 条后提示「另有 N 条，见评估表」，不在群里堆长内容。
- 空态文案：「本批未取到可对拍的检查」；错态文案：「PACS 检索失败，请按错误码找信息科」；加载态文案：「正在取回本批检查与标注…」。

---

## 九、导出评估表（XLSX / CSV）

表格主题与界面共用同一套令牌：表头底 `--table-header-bg`、表头高 `--table-header-height`、行高 `--table-row-height`；数值列右对齐并用 `tabular-nums`（等宽字体）；长文本截断加 `title`；超过 200 行分页；CSV 用 UTF-8 with BOM，院内 Excel 直接打开不乱码。

---

## 十、验收清单

- [x] 令牌文件存在（`design-system/tokens.css` / `design-system/tokens.json`）
- [x] 令牌文件之外无裸色值、裸字号
- [x] 语义四色齐全，主色为 `#0891b2`
- [x] 焦点可见样式在令牌层已定义
- [x] `prefers-reduced-motion` 降级块在令牌层已定义
- [x] 数字列 `tabular-nums` 工具类已提供
- [ ] 真实运行截图（四视口 + 空/错/加载态）—— 待「采集真实运行截图」任务落到 `docs/screenshots/`
- [ ] 预览页七态落地 —— 待「卡片预览页灰度骨架」任务
