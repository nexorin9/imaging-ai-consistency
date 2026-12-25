# 卡片预览校验页（开发期容器）

> 群消息流里的**评估卡**是产品真正的交付面；本页是核对它的排版容器 —— 用同一套令牌渲染同一份 payload 结构，用来检查信息层级、状态覆盖与四档视口下的表现。

本页**不接业务逻辑**：不发群消息、不调接口、不落库。按钮点了只会在页面下方提示一句「预览页不接业务逻辑」。

---

## 怎么打开

```bash
# 方式一：直接双击 index.html（无构建、无依赖、无网络请求）

# 方式二：本地静态服务（推荐，剪贴板 API 在 file:// 下可能被浏览器拦）
cd imaging-ai-consistency
python3 -m http.server 8765 --directory ui/card-preview
# 浏览器打开 http://127.0.0.1:8765/
```

页面无任何外部依赖：字体走系统中文字体栈，图标是内联 SVG。

## 文件

| 文件 | 职责 |
|------|------|
| `index.html` | 页面结构 + Lucide（MIT）图标 sprite + 样例 payload（`application/json`） |
| `preview.css` | 页面与卡片样式；**只引用** `../../design-system/tokens.css`，不新增色值与字号 |
| `preview.js` | 渲染逻辑：把 payload 渲染成卡片，切换七态；不连业务逻辑 |
| `screenshots/` | 四档视口与三态的核对截图（开发期证据） |
| `../../scripts/capture-preview-shots.mjs` | 截图与量宽脚本（见下节） |

## 令牌来源

所有颜色 / 字号 / 间距 / 圆角 / 阴影 / 动效时长来自 `design-system/tokens.css`（唯一真源，见 `docs/DESIGN.md`）。

本目录的 `preview.css` 只声明**页面布局尺寸**（栏宽、容器宽、骨架条宽）这一组局部变量，不碰设计令牌。

- 判定结论配色走 `--verdict-*` 七类映射，状态一律「图标 + 文字 + 颜色」三重编码，不靠颜色单独承载含义。
- 图标用 Lucide 内联 SVG（MIT，`stroke-width: 1.75`，色值走 `currentColor`），**emoji 不作图标**。
- 数字列 `tabular-nums` + 右对齐；内部检查号 / 原因码用等宽字体。

## 七态

页面左侧可切换八段样例（七态 + 空态与错态分开列）：

| 状态 | 静态化方式 | 核对点 |
|------|-----------|--------|
| 默认 | — | 首屏即评估卡；底栏只有一个主操作「确认」 |
| 悬停 | `[data-state="hover"]` 摊开 `:hover` 样式 | 分歧行底色转浅主色底，不换行不跳位 |
| 按下 | `[data-state="pressed"]` 摊开 `:active` 样式 | 主按钮下移 1px、阴影收紧，整卡不位移 |
| 焦点可见 | `[data-state="focus"]` 摊开 `:focus-visible` | 2px 主色焦点环，键盘 Tab 看得见 |
| 禁用 | `disabled` 属性 + 行降不透明度 | 没有回执号前不允许写回 |
| 加载 | 骨架条 + 文案「正在取回本批检查与标注…」 | 超过 400ms 有反馈 |
| 空态 | 图标 + 文案 + 下一步动作 | 不给一张空白页 |
| 错态 | 图标 + 错误码 + 处置建议 | 错误码与「该找谁」同时出现 |

三态文案写死在 `preview.js` 的 `STATE_NOTES` 与渲染函数里，与 `docs/DESIGN.md` §3.2 一致。

## 动效与降级

动效只用三处：**按钮按下位移 1px**（`--dur-1`）、**分歧行悬停**（`--dur-2`）、**面板进出**（`--dur-3`）。`--dur-4` 保留不用。

`@media (prefers-reduced-motion: reduce)` 下时长归零、按位移取消。

## 样例 payload

内嵌在 `index.html` 的 `<script type="application/json" id="sample-payload">` 里，字段结构与正式卡片 payload 一致：

```
msg_type / card.header{title,subtitle} / content{counts[5], discrepancies[], rejected, total_discrepancies}
```

样例数据取自竖切跑出的真实结论（批次 `demo`、内部检查号 `EXAM-*`、厂商标注批次用占位标识），**不含患者可识别明细**。

样例批次的待处理分歧只有 3 条，因此「另有 N 条，见评估表」的截断提示**不触发** —— 该分支由 `preview.js` 的 `MAX_ROWS` 常量控制，把 `content.total_discrepancies` 调大即可验证。

## 与后续任务的接口

| 任务 | 与本页的关系 |
|------|------------|
| 评估卡 payload（正式出站客户端） | 字段结构对齐；本页只渲染，不发送 |
| IM 按钮回调服务 | 本页按钮是假按钮；真实回调由该任务实现 |
| UI 状态与打磨（灌入真实 payload） | 该任务把真实 payload 替换进本页的样例块，并补齐七态文案与 Lucide 替换 |
| 采集真实运行截图 | 四档视口与必备状态截图落 `docs/screenshots/` |

## 截图与量宽

macOS 上的 Chrome 会把窗口宽度钳到 **500px 下限**，`chrome --headless --screenshot --window-size=390` 截出来的是按 500px 排版后被裁掉的图 —— 看着"没塌"其实是假象。本仓库的截图脚本改走 CDP 的 `Emulation.setDeviceMetricsOverride`，视口宽度是真正按像素给的，量出来的 `scrollWidth / clientWidth` 才作数。

```bash
# 脚本可重跑：四档视口 × 指定状态，逐档打印量宽结果并落 PNG
node scripts/capture-preview-shots.mjs \
  "file://$PWD/ui/card-preview/index.html" \
  ui/card-preview/screenshots \
  default,loading,empty,error
```

脚本输出形如：

```
ui/card-preview/screenshots/preview-default-390.png  viewport=390  client=390  scroll=390  OVERFLOW_PX=0  WIDE=0
```

`OVERFLOW_PX > 0` 或 `WIDE > 0` 时脚本以退出码 1 结束 —— 布局塌了就是失败，不靠肉眼判断。

深链：`index.html?state=error` 可直接落到某一态，便于评审复现与定点截图。

## 体检

```bash
python3 cf_ui_ref.py --audit imaging-ai-consistency
```

本页相关项：令牌文件存在、源码无裸色值、无 emoji 图标、有焦点态、有降级块、数字列 `tabular-nums`。
