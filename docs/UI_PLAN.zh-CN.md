# Agent Lite UI 规划（2026-12-11）

> 项目：`agent-lite`（镜像 `agent-unified/client` 需同步）· 归属会话：2026-12-11 · 文档归 `repo`
> 基线 commit：`b363436`「手机端适老化前端改版」（2026-10-30 17:41）
> 证据来源：`agent-lite/res/layout/*.xml`、`res/values/{elder,styles}.xml`、`res/drawable/{bg,btn}_elder_*.xml`、
> `src/com/dsh/agentlite/{MainActivity,OverlayController,ElderUi}.java`、`tests/elder_ui_guard.py`、
> 真机截图 `.device-verify/home.png`(10-30 18:01) / `.device-verify/result.png`(10-30 19:41)
> 本文只做规划，**未改任何代码**。既有规范不重复定义：适老化规则见
> [`ELDER_UI_REDESIGN.zh-CN.md`](<ELDER_UI_REDESIGN.zh-CN.md>)，零门槛条款见
> [`SPEC_UX_001.zh-CN.md`](<SPEC_UX_001.zh-CN.md>)。

## 0. 范围

| 做 | 不做 |
|---|---|
| 手机形态 5 个页面（主页 / 设置 / 登录 / 充值 / 语音召唤）的视觉与结构规划 | 不推翻 `elder.xml` 令牌体系，只追加 |
| 门禁（`tests/elder_ui_guard.py`）的盲区补齐 | 不改悬浮层窗口类型、触摸标志、出现/撤下时机（避免重新引入「吃点击」缺陷） |
| 真机验收清单（补 `ELDER_UI_REDESIGN.zh-CN.md` §4 三项未做） | 不引入 Compose / Material 3 组件库（会牵动 `build-mac.sh` 与全部门禁） |
| 跨端（iOS / agentd WebUI / agent-client）的定位与取舍 | 不跟随莫奈动态取色（动态色无法保证对比度，`elder.xml` 头注释已定） |
| — | 手表形态不动（`Elder.*` 与 `elder_*` 仍零泄漏进门禁 E-6） |

零 root 底线不受影响：本规划不新增也不改动任何 root 路径。

## 1. 现状基线（已验证事实）

- **令牌体系完整且已门禁化**：`res/values/elder.xml` 63 行，24 个颜色 + 6 档字号（18–30sp）+ 9 个尺寸
  （触控 64/80/96dp、输入框 72dp、边距 20dp、间距 16/10dp），16 组前景/背景对比度由
  `tests/elder_ui_guard.py` E-4 实算，v31 莫奈文件不覆盖 `elder_*`（E-4 断言）。
- **门禁现状 22 项全绿**（E-1 id 不丢 / E-2 ≥18sp / E-3 ≥60dp 且不写死高度 / E-4 对比度 /
  E-5 手机页不引深色令牌 / E-6 手表零改动 / E-7 弹窗放大 + 4 项危险操作二次确认）。
  **本轮 A/B 批落地后为 36 项全绿**（E-3 扩到所有可点控件、E-4 由 16 组固定配对扩成四层实抽、
  新增 E-8 形状令牌），详见 §7。
- **形态隔离**：8 个布局 = 手机 5 + 手表 3，由 `UiForm.isWatch()` 在 `setContentView` 处二选一；
  悬浮层 `OverlayController` 用 `roomy = ElderUi.enabled()` 做 ×1.4 字号与 ≥60dp 触控放大。
- **镜像一致**：`agent-unified/scripts/sync-sources.sh --check` 逐字节一致（`res/` 与 `src/` 差异 0 行）。
- **工作区有未提交改动**：`agent-lite/` 7 项（`AndroidManifest.xml`、`ActionSchema.java`、`AgentEngine.java`、
  `EcoPolicy.java`、`UiText.java` + 新增 `AgentPolicy.java`、`IntentParams.java`），**均与 UI 无关**，
  但 UI 改动落地前需先确认这批改动的归属，避免混提交。

## 2. 问题分级

### P0 —— 有截图或代码证据的可用性缺陷

| # | 问题 | 证据 | 影响 |
|---|---|---|---|
| P0-1 | **滚动时内容压在系统状态栏下**：截图里系统时间「18:01」与页面文字「等…」重叠 | `home.png`；`activity_main.xml:23` `clipToPadding="false"` + `MainActivity.java:133` 把 `top + dp(4)` 设在**同一个 ScrollView** 上 | 状态栏区透明，滚动到中间时文字与系统图标叠在一起，老人读不出顶部内容 |
| P0-2 | **Tile 标题与说明同级**：同一个 `Button` 里用 `\n` 硬换行，两行同为 `elder_text_body` 20sp、同字重 | `activity_main.xml:268,275,282,289`；`styles.xml:121-133`（`textStyle=normal` 已被 Material 主题的 medium 字重盖过）；`home.png` | 四个入口块没有视觉层级，只能靠换行位置猜哪行是标题 |
| P0-3 | **Tile 高度随说明折行涨到 3–4 行**，四块高度与图标垂直位置各不相同，`minHeight 88dp` 形同虚设 | `home.png`；`styles.xml:128` | 入口区显得参差，图标位置漂移；说明文字一长就撑高 |
| P0-4 | **账号卡语义色错配**：`elder_warn_text`（为 `elder_warn_bg` 设计）直接用在白底 `btn_elder_tile` 上，且该前景/背景组合**不在 E-4 的 16 组实算内** | `MainActivity.java:275-290`；`activity_main.xml:300`；`elder_ui_guard.py:216-233` | 未登录态是棕黄字白底——对比度够，但语义上「警告色」失去了配套容器，也没人算过这一对 |
| P0-5 | **首次说明弹窗正文与实现矛盾**：「点顶部胶囊可接管…」「点胶囊里的停止立即结束」——胶囊实际在底部（`Gravity.BOTTOM`），且自 2026-09-21 起已改 `FLAGS_DISPLAY` 不可点 | `MainActivity.java:154-170`；`OverlayController.java:130` 注释 | 新用户第一屏就被教了两条走不通的路 |

### P1 —— 一致性缺口与门禁盲区

| # | 问题 | 证据 |
|---|---|---|
| P1-1 | 圆角两档并存且**无令牌**：卡片/主次按钮/提醒卡 18dp，输入框/中性块/状态色块/卡片内嵌 14dp | `bg_elder_card` / `btn_elder_*` / `bg_elder_warn` = 18dp；`bg_elder_input` / `bg_elder_neutral` / `bg_elder_ok` / `bg_elder_err` / `bg_elder_card_inner` = 14dp |
| P1-2 | `Elder.Button.Tile` 的 `minHeight=88dp` 是**字面量**，逃逸令牌体系 | `styles.xml:128` |
| P1-3 | **可点 TextView 不受 E-3 约束**：`tvA11y` `minHeight=48dp` 且绑了 `setOnClickListener`，门禁 `TOUCH_TAGS` 不含 TextView | `activity_main.xml:88`；`MainActivity.java:304,323`；`elder_ui_guard.py:184` |
| P1-4 | `contentDescription` 全项目仅 3 处（都在 `activity_main.xml`），`labelFor` / `stateDescription` / `importantForAccessibility` 全 0 处 | 8 个布局 |
| P1-5 | `strings.xml` 仅 3 条，布局 `@string/` 引用 **0 处**，布局硬编码中文 181 处（设置页 55 最重） | `res/values/strings.xml`；8 个布局 |
| ~~P1-6~~ | **误判，已撤销**（2026-12-12 核查）：原记「手机布局 14 处 `singleLine="true"` 无 `ellipsize`；手表布局反而 10 处都有 `ellipsize="end"`」。逐控件核实后三点全错：① 14 处 `singleLine` **全是 `EditText`**（`etRedeem`/`etBase`/`etKey`/`etModel`/`etAsr`/`etAsrBase`/`etAsrKey`/`etPlanner`/`etMaxSteps`/`etSyncServer`/`etName`/`etKey`/`etAkId`/`etCode`），不是 TextView/Button；② `android:ellipsize` 对 `EditText` **无效**（可编辑文本不截断，超长时水平滚动、光标跟随），补了也不起作用；③ 手表那 10 处 `ellipsize="end"` **全挂在 `Button` 上**（配 `maxLines="1"`），手表侧不存在可参照的 EditText 范式。反向扫描手机 5 个布局，**除 EditText 外**的 TextView/Button/CheckBox/Switch 上 `maxLines`/`singleLine`/`ellipsize` 命中数 = **0** —— 真实代码里不存在「截断无省略号」的文本控件。这 14 处内容是 URL / API Key / 模型名 / 步数 / 账号名 / 兑换码，单行是正确形态，改多行是退步 | 见 A7（已关闭） |
| P1-7 | **双重水平内边距**：ScrollView 被 insets 回调设 16dp + 内层 LinearLayout 20dp = 实际 36dp | `MainActivity.java:133`；`activity_main.xml:29-30` |
| P1-8 | 5 个 Activity 中**只有 MainActivity 声明 `adjustResize`** | `AndroidManifest.xml:43`；Purchase / Settings / Login / WatchSettings / Assist 未声明 |
| P1-9 | 冷启动未登录**必落登录页**，老人要多点一次「返回」（日志 2026-10-30 19:44 已记，未改） | `MainActivity.java:175-187` |
| P1-10 | 例句按钮显式降档到 20sp（常规按钮 24sp），与「开始」之间的主次梯度不清晰 | `activity_main.xml:196,205,218,227` |

### P2 —— 结构性 / 跨端

| # | 问题 | 证据 |
|---|---|---|
| P2-1 | 图标 36dp + `drawablePadding` 16dp 偏大，且在多行文字块里随行数垂直漂移 | `ic_elder_*.xml` 全部 36dp；`styles.xml:131`；`home.png` |
| P2-2 | 「开始」与其下 `tvLastMsg` 之间无间距；`tvLastMsg`（`bg_elder_neutral`）与悬浮结果卡片视觉重复 | `activity_main.xml:244-253`；`result.png` |
| P2-3 | 输入框 hint（`elder_hint` #636363）与已填内容（`elder_text` #1A1A1A）无「已填/未填」状态提示 | `styles.xml:135-146`；`result.png` |
| P2-4 | **门禁只覆盖静态 XML**，真机三项从未跑过：字体档位扫描 / 像素对比度 / 布局越界 | `ELDER_UI_REDESIGN.zh-CN.md:89-91`；`tests/font_scale_sweep.sh`、`ui_layout_check.py`、`ui_render_readability.py` |
| P2-5 | 跨端无共享设计语言：iOS 零令牌 + Accessibility 零显式支持 + pbxproj 缺 3 个键；agentd WebUI 单文件深色单断点；agent-client 冻结零令牌 | `ios/App/AgentLiteIOS/`；`agentd-go/web/index.html`；`agent-client/res/` |

## 3. 设计原则（在现有体系上增补）

1. **只追加令牌，不推翻**：`elder.xml` 现有 24 色 / 6 字号 / 9 尺寸全部保留；新增「形状」一类
   （圆角、描边宽度），把 drawable 里的裸 dp 收进令牌。
2. **令牌四分类**：颜色 / 字号 / 尺寸 / 形状。任何 drawable、style、布局里不再出现裸 dp 圆角或描边宽度。
3. **语义色必须配对使用**：`elder_{ok,warn,err}_text` 只能出现在对应的 `elder_{ok,warn,err}_bg` 上；
   白底上只用 `elder_text` / `elder_text_2` / `elder_primary`。E-4 的实算组合从固定清单改成「从 XML 实抽」。
4. **一个入口块 = 一个容器 + 标题 + 说明**：不再用 `\n` 在单个 Button 里伪造两行层级。
5. **形态隔离不动**：手表布局继续零 `elder_*` 引用（E-6）；悬浮层只调字号与触控尺寸，不碰窗口类型与触摸标志。
6. **每次改动同步镜像**：改完 `agent-lite` 必跑 `agent-unified/scripts/sync-sources.sh`（现为逐字节一致）。

## 4. 分批路线

### A 批 —— 修缺陷（不改信息架构）

| 项 | 动作 | 主要文件 |
|---|---|---|
| A1 | **状态栏遮挡**：把 top padding 从 ScrollView 移到内层 `LinearLayout` 的 `paddingTop`（LinearLayout 的 padding 属于内容高度，滚动时内容整体下移，状态栏下不再有子视图绘制）；**IME bottom padding 必须留在 ScrollView 上**，否则键盘避让失效 | `MainActivity.java:116-137`、`activity_main.xml:17-31` |
| A2 | **Tile 拆结构**：`Button` → 可点 `LinearLayout`，内含标题 `TextView`（24sp bold `elder_text`）+ 说明 `TextView`（20sp `elder_text_2`）；图标居中于整块；说明统一压到 2 行内，四块等高。四个 id 原样保留——`MainActivity.java:328-331` 走泛型 `private <T extends View> T find(int id)`（`:232`），只调 `setOnClickListener`，改控件类型不会编译失败 | `activity_main.xml:262-289`、`styles.xml:121-133` |
| A3 | **账号卡语义配对**：未登录 → `bg_elder_warn` + `elder_warn_text`；失效 → `bg_elder_err` + `elder_err_text`；正常 → `bg_elder_card` + `elder_text` | `MainActivity.java:275-290`、`activity_main.xml:292-307` |
| A4 | **首次说明文案对齐实现**：把「顶部胶囊」改成实际位置描述，把「点胶囊里的停止」改成实际可用路径（结果卡片上的「停止」/ 主页「开始」变「停止」） | `MainActivity.java:154-170` |
| A5 | **圆角令牌化**：新增 `elder_radius_card=18dp` / `elder_radius_field=14dp`，11 个 `{bg,btn}_elder_*.xml` 全部改引令牌 | `res/values/elder.xml`、`res/drawable/` |
| A6 | `Elder.Button.Tile` 的 `88dp` 提取为 `elder_touch_tile` | `styles.xml:128`、`elder.xml` |
| ~~A7~~ | **关闭，无代码改动**（2026-12-12）。原动作「手机布局 14 处 `singleLine` 补 `ellipsize="end"` 或改多行」前提不成立：14 处全是 `EditText`，`ellipsize` 对 `EditText` 无效，且内容（URL / API Key / 模型名 / 步数 / 账号名 / 兑换码）单行是正确形态；手表那 10 处 `ellipsize="end"` 全在 `Button` 上，不可作范式。**保留教训**：规划阶段用 `grep -c singleLine` 得到计数就下结论，没核控件类型 —— 计数相同不代表语义相同 | 无（仅改本规划与日志） |

> **A2 的门禁影响（必须与 B1 同批落地）**：
> - **E-1 安全**：`ids_of()` 只用正则抽 `@\+id/(\w+)`（`tests/elder_ui_guard.py:125-126`），不看控件标签；
>   `btnHistory / btnAuth / btnEco / btnMemory` 四个 id 留在新容器上即可，门禁照过。
> - **E-2 / E-5 安全**：新容器内部两个 TextView 各自带 `textSize` / `textColor`，按 20sp / 24sp 写都 ≥18sp。
> - **E-3 会漏**：`TOUCH_TAGS = {Button, EditText, Switch, CheckBox}`（`:184`）不含 `LinearLayout`，
>   Tile 将完全脱离「≥60dp 且不写死高度」的检查 → **B1 必须同批提交，否则新结构在门禁上裸奔。**
> - 现有 `tvA11y`（`minHeight=48dp` 且可点）本身就是这条盲区的现成受害者，见 P1-3。

### B 批 —— 补门禁与无障碍（不改视觉）

| 项 | 动作 | 落点 |
|---|---|---|
| B1 | E-3 扩展为「**任何 `clickable=true` / 绑了 `OnClickListener` 的控件**」都要 ≥60dp 且不写死高度（含 TextView / LinearLayout）。会**立刻让现有 `tvA11y`（48dp）变成 fail**——先把它提到 `elder_touch` 64dp 再上断言 | `tests/elder_ui_guard.py:184` |
| B2 ✅ | E-4 从「固定 16 组 PAIRS」改成「**从 XML 实抽所有前景/背景组合**」，未登记的组合直接 fail。**实际做成四层**（比规划多两层）：① 色板契约 20 组；② 布局树实抽（沿祖先链找最近宿主底，覆盖样式链继承 / 主题回退 / 状态分支，手机 385 组 + 手表 111 组）；③ 边框 stroke×solid 19 组 + 禁用态边框单独一条；④ 运行时切换 39 组（Java 的 `setTextColor`/`setBackgroundResource` 成对切换，布局 XML 里根本不存在的组合）。已完成，见下方「已完成记录」 | `tests/elder_ui_guard.py:406-829` |
| B3 | 新增 **E-8 形状令牌**：手机布局与 drawable 不得出现裸 dp 圆角 / 描边宽度 | 新断言 |
| B4 | 新增 **E-9 无障碍下限**：可点控件必须有文字或 `contentDescription`；输入框必须有 `labelFor` 或 `hint` | 新断言 |
| B5 | 新增 **E-10 文案外部化**：新增文案不得硬编码进布局（只卡增量，不强制历史迁移） | 新断言 |
| B6 | 5 个未声明 `adjustResize` 的 Activity 补齐，或明确记为「不需要」并写进手册 | `AndroidManifest.xml` |
| B7 | 双重水平内边距收敛为单一来源（ScrollView 与 LinearLayout 只留一处设水平 padding） | `MainActivity.java:133`、`activity_main.xml:29-30` |

### C 批 —— 真机验收（补 `ELDER_UI_REDESIGN` §4 三项未做）

| 项 | 验收内容 | 工具 |
|---|---|---|
| C1 | 系统字体 1.0 / 1.15 / 1.3 / 1.5 / 1.8 / 2.0 六档下各页无裁字、无越界、无重叠 | `tests/font_scale_sweep.sh` + `tests/ui_layout_check.py` |
| C2 | 真实截图像素级对比度实测（不是色板推算） | `tests/ui_render_readability.py` |
| C3 | 悬浮卡片放大后不遮挡操作目标——**必跑 2026-09-18「微信朋友圈点不动」回归**（卡片窗口 frame 铺到屏幕最底会吃掉底部导航/点赞点击） | 真机 + `OverlayController` 日志 |
| C4 | 手表形态观感零变化（与改版前截图逐张对比） | 真机截图 |

### D 批 —— 跨端（独立排期，不阻塞 A–C）

| 项 | 动作 | 理由 |
|---|---|---|
| D1 ✅ | iOS 补齐 `Info.plist` 缺的键：`AgentLiteBaseURL`、`AgentLiteCertName`、`BGTaskSchedulerPermittedIdentifiers`、`UIBackgroundModes`（**实际 4 个，规划原写 3 个**） | `AppModel.swift:162` 与 `BackgroundRefresh.swift:33` 依赖它们，**这是运行正确性问题，优先于视觉**。已完成，见下方「已完成记录」 |
| D2 | iOS 抽最小令牌文件（颜色 / 字号 / 间距 / 圆角），语义色 + Dynamic Type 起步 | 现全仓只有 2 处 `cornerRadius: 10`，无任何统一常量 |
| D3 | iOS 补 `accessibilityLabel` / `accessibilityHint`；账号 tab 换掉 `placeholder` 空态 | Accessibility 全 0 命中 |
| D4 | agentd WebUI 加 `prefers-color-scheme` 浅色档 + 第二个断点（现只有 `@media (max-width:860px)`） | 不动「单文件、零依赖、无构建」约束 |
| D5 | agent-client 维持冻结，不投视觉改造 | `docs/INTERFACE_AUDIT_2026-10-09.zh-CN.md:384`（X14）已建议若无沙盒/floris-merge 独立价值则整体归档 |

## 5. 暂缓清单

- **多语言 / 翻译**：strings 外部化只做到「新增不硬编码」（B5），实际翻译另排期。
- **Compose 迁移**：现有纯 XML + 框架 API + `build-mac.sh` 构建链，引入会牵动全部门禁。
- **莫奈动态取色**：与适老化「对比度可保证」冲突，维持关闭。
- **悬浮层重排**：胶囊位置/可点性变更曾两次造成「吃点击」缺陷（2026-09-18 / 2026-09-21），本轮不动。

## 6. 落地顺序建议

```
A5 + A6（令牌化，零风险）→ B3（立刻把令牌化守住）
A2 + B1（同批，改类型必须同批补门禁）
A1 → A3 → A4（→ A7 已关闭：前提误判，见上）
B2 ✅ → B4 → B5 → B6
全部 A/B 落完 → C1 → C2 → C3 → C4（真机）
D1（可与 A/B 并行，独立会话）
```

## 7. 已完成记录

### A/B 批（2026-12-12）

| 项 | 状态 | 验证 |
|---|---|---|
| A5 + A6 令牌化 | ✅ | 负向验证通过；APK 构建成功 |
| B3 门禁守住令牌化 | ✅ | `tests/elder_ui_guard.py` 基线 22 项通过，改后仍绿 |
| A2 Tile 拆结构 | ✅ | 与 B1 同批提交（改类型必须同批补门禁） |
| B1 E-3 扩到所有可点控件 | ✅ | 同上 |
| A1 + B7 insets 归位 | ✅ | top padding 移到内层 `LinearLayout`；IME bottom 留在 ScrollView |
| A3 账号卡三态语义配对 | ✅ | 门禁链 12 个全绿（`elder_ui_guard.py` 28/0，E-4 从 16 组扩到 20 组）；负向验证抓到既有缺陷 `elder_warn_border` 2.67/2.19 < 3.0；APK 19,629,313 bytes |
| A4 首次说明文案对齐实现 | ✅ | 同上门禁链全绿；APK 19,629,313 bytes |
| A7 | ⚪ 关闭（无代码改动） | 前提误判：14 处 `singleLine` 全是 `EditText`，`ellipsize` 对其无效；手表 10 处 `ellipsize` 全在 `Button` 上。详见 P1-6 行 |
| B2 E-4 四层实抽 | ✅ | 门禁 36/0；**11 项负向验证全部被抓住**；`make check` 全绿（同步 `agent-unified/client` 后）。详见下方「B2 落地明细」 |

基线 `make check` 全绿（全部免设备检查通过）后才开始改动。逐条细节见 `PROJECT_OVERVIEW.zh-CN.md` 工作日志。

### D1（2026-12-12）

**改动**（4 个文件）：

1. 新增 `ios/App/AgentLiteIOS/Info.plist` —— 最小 base plist，**只放 4 个过不了白名单的键**：`AgentLiteBaseURL = https://8.133.225.105:18443`（与 `AgentLiteClient.swift:30`、`AgentLiteCLI/main.swift:76,107`、`ios/README.md:72` 一致）、`AgentLiteCertName = server`、`BGTaskSchedulerPermittedIdentifiers = [com.dsh.agentlite.ios.refresh]`、`UIBackgroundModes = [fetch]`。
2. `ios/App/generate-project.py` —— 新增 `INFO_PLIST` 常量与文件引用（**只给引用，不进任何 build phase**：进 `PBXResourcesBuildPhase` 会被当普通资源复制进包），app target 的 Debug/Release 加 `INFOPLIST_FILE`；test target 不加。
3. `ios/App/AgentLiteIOS.xcodeproj/project.pbxproj` —— 由脚本重新生成，`--check` 逐字节一致。
4. `ios/App/AgentLiteIOS/AppModel.swift:161-170` —— 优先级由 `Info.plist ?? env ?? ""` 改为 **`env ?? Info.plist ?? ""`**。理由：包内一旦有了 `AgentLiteBaseURL`，`AGENTLITE_BASE` 就永远不生效，联调再也覆盖不了服务端地址（环回 / 局域网）。

**两个必须留存的结论**：

- **键数是 4 个不是 3 个**：规划原写 3 个，但 `AppModel.swift:168` 还读 `AgentLiteCertName`，漏了会让证书名回落到默认 `"server"` 而非报错，属于静默错误。
- **不能用 `INFOPLIST_KEY_*`**：该机制只对 Apple 白名单键生效（`CFBundleDisplayName`、`NSHumanReadableCopyright`、`LSApplicationCategoryType` 等），自定义键与数组型键会被**静默丢弃**。已做负向验证：改走 `INFOPLIST_KEY_` 后，`xcodebuild -showBuildSettings` 里 4 个键全部显示、构建 `exit=0`，但产物 `.app/Info.plist` 里 4 个键全部 `Does Not Exist` —— **构建成功是假象**。因此采用「最小 base plist + `GENERATE_INFOPLIST_FILE=YES` + `INFOPLIST_FILE` 指向它」的 generate-and-merge 方案。

**验证**（产物 plist 是唯一可信证据，build settings 会撒谎）：

- `xcodebuild -sdk iphonesimulator -configuration Debug build` → `exit=0`；产物 `Info.plist`（1286 bytes）经 PlistBuddy 校验：4 个目标键全部命中，且白名单键共存（`CFBundleDisplayName`、`NSLocalNetworkUsageDescription`、`UISupportedInterfaceOrientations`、`CFBundleIdentifier`、`CFBundleShortVersionString`）→ 证明 generate+merge 成功。
- `find "$APP" -name Info.plist` 只有一个 → 无冗余资源副本；`server.crt` 已进包（1099 bytes）；`plutil -lint` → `OK`。
- 顺带修了门禁 `ios/build-mac.sh:68` 的一个**预先存在**缺陷：交叉编译检查用 `grep -qE "Build of target: 'AgentLiteCore' complete"` 判成功，而 Xcode 27.2 的 SwiftPM 输出已改为 `Build complete!`，字符串匹配随工具链升级静默变红、把真实编译错误淹没成噪声。改用**退出码**判定。负向验证：注入 `#warning` → `exit=0`（不阻断）；注入真编译错误 → `[1/5] ✗ 构建失败`、`script_exit=1`。
- `bash ios/build-mac.sh` 终态：`✓ 全部通过`（`[1/5]` 构建、`[2/5]` iOS 目标交叉编译、`[3/5]` 离线测试 32 项、`[5/5]` 工程与脚本一致；`[4/5]` e2e 与模拟器按需跳过）。

### B2 落地明细（2026-12-12）

**E-4 由「16 组手写配对」改成四层实抽**（`tests/elder_ui_guard.py:406-829`，门禁 22 → 36 项）：

| 层 | 抽什么 | 组数 | 门槛 |
|---|---|---|---|
| ① 色板契约 | 手写令牌配对（守住设计意图） | 20 | 正文 ≥7:1，其余 ≥4.5:1，边框 ≥3:1 |
| ② 布局树实抽 | 每个控件的**前景 × 沿祖先链最近的有 background 的宿主**；覆盖样式链继承 / 主题回退 / state list 状态分支 | 手机 385 + 手表 111 | 大字（≥18sp，或 ≥14sp 加粗）≥3:1，其余 ≥4.5:1 |
| ③ 边框 | 适老化 drawable 的 `stroke` × `solid`；禁用态边框单独一条 | 19 | ≥3:1 |
| ④ 运行时切换 | Java 里 `setTextColor` / `setBackgroundResource` 成对切换出的、**布局 XML 里根本不存在的组合** | 39 | 4.5:1 |

**第四层登记表的三类锚点**（写错任何一项门禁即失败，逼改动者回来核对「这个组合真的存在吗」）：

- 前景：`fg_src="java"` 要求该行 ±3 行窗口内出现 `R.color.<fg>`；`fg_src="style:<样式名>"` 核对
  `STYLES[<样式名>].textColor == "@color/<fg>"`（**必须是样式里真实写的 token**）。
- 背景：`bg_src="java"`（本行 Java 自己设）/ `"layout:<布局>#<id>"`（宿主来自布局树里的父容器，
  去第二层实抽结果里核对）/ `"method:<方法名>"`（宿主由同文件另一方法创建，核对该方法体内有
  `setBackgroundResource(R.drawable.<名>)`）/ `"platform-dialog"`。
- 反向：Java 里全部 30 条适老化着色语句的每个 token 都必须被登记表认领，新增着色不登记即 fail。

**必须留存的三条结论**：

1. **样式前景不能写推导色名**。`Elder.Button.Primary` 写的是 `android:textColor=@color/elder_on_primary_state`
   （state list，禁用分支走 `elder_disabled_text`），不是 `elder_on_primary`。早先登记成后者，
   门禁核对样式真实取值后 12 行全部报错 —— 这正是锚点检查该有的行为。
2. **禁用态必须取 state list 的禁用分支**。按默认分支算会把 `btnMic`「正在识别…」的 5.20:1
   误判成 1.70:1；反之漏取禁用分支则会把真实的 1.70:1 放过去。两条都已做负向验证。
3. **宿主底色有三种来源，不能一律要求「本行 Java 里有 `setBackgroundResource`」**。`tvStatus`
   自身无背景、落在布局里父 `Elder.Card` 的 `bg_elder_card` 上；`PurchaseActivity` 的
   `infoCard`/`buyCard` 文字落在 `card()` 返回的 `bg_elder_card_inner` 容器里（背景在
   `card()` 方法体的 237 行）。旧规则对这三类继承宿主必然误报。

**11 项负向验证全部被抓住**（每次改完门禁都还原，文件与源码逐字节恢复）：前景 token 写错、
样式前景写推导色名、宿主谎称由本行 Java 设、布局宿主写错控件、方法宿主写错方法、方法名不存在、
`bg_src` 未知类型、真实不达标组合（白字压禁用灰底 1.70:1）、漏取禁用分支、删登记触发反向未认领、
Java 新增着色未登记。

**踩坑**：`STYLES[name]` 是 `(parent, items)` 元组，取 items 必须 `STYLES[n][1]`，直接 `.get()` 会
`AttributeError: 'tuple' object has no attribute 'get'`。
