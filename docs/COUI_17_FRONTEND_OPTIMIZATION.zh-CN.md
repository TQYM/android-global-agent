# Agent Lite ColorOS 17 (COUI 17) 前端优化说明

> 项目：`agent-lite`（镜像 `agent-unified/client` 已同步）· 2026-12-24 · 单测 `tests/CouiSpecsTest.java` · 门禁 `tests/elder_ui_guard.py`

## 1. 目标与架构约束

将计然（`IGNGserver/jiran-monitor`）中基于 `COUI-Demo` 规范与 ColorOS 17 真机实采沉淀的 **COUI 17 设计体系**，完整迁移并融合到 `agent-lite` 手机端界面，同时严守本仓库全部工程与无障碍约束：

1. **纯 Java 零第三方依赖**：沿用 `aapt2 → javac --release 11 → d8 → zipalign → apksigner` 命令行工具链，不引入 Gradle、Kotlin、Jetpack Compose 或任何外部 AAR。
2. **保留全部适老化与零门槛硬指标**：手机端最小字号 ≥ 18sp、触控高度 ≥ 60–96dp、不写死高度、16 组色对满足 WCAG 2.1 AA/AAA、原 5 个页面的全部控件 ID 零缺失。
3. **手表形态零改动**：手表布局与 `WatchSettingsActivity` 保持原深色紧凑风格，不引用手机端 COUI/适老化令牌。
4. **悬浮层安全红线零退化**：`OverlayController` 窗口类型（`TYPE_ACCESSIBILITY_OVERLAY`）、防吃点击触摸标志与 `taskActive` 定时器守卫保持不变。
5. **零 root 底线**：不新增或改动任何 root 路径。

## 2. 纯 Java COUI 17 核心引擎（`com.dsh.agentlite.coui`）

| 文件 | 职责 |
|---|---|
| `CouiSpecs.java` | 纯 Java（零 `android.*` 依赖）Token、8 套 WCAG AA 标定 ColorOS 17 精选配色、Oplus G2 `Lp` 超椭圆半角采样算法、`COUISwitch` 1.30x 拉伸曲线与 `CouiPressMotion` 面积/宽高比自适应缩放公式 |
| `CouiSquircleDrawable.java` | 原生 `Canvas` + `Path` 绘制真实 G2 连续超椭圆（卡片 `24dp / w=3.0`、内嵌瓷砖/输入框 `16dp / w=2.5`、弹窗与底抽屉 `36–42dp / w=3.0`、全圆角胶囊 `CouiCapsuleShape`）及 API 30+ `Outline.setPath` 硬件裁切 |
| `CouiPressFeedback.java` | 移植 `CouiPressMotion`：按控件面积与宽高比自适应计算按压缩放（`0.85x–0.97x`）与松手弹性回弹，遵循系统 `ANIMATOR_DURATION_SCALE == 0` 减动效设置 |
| `CouiIndicatorDrawable.java` | 移植计然 `CouiIndicatorIcons`：无底框双色半透明渐变指示图标（设置齿轮、时钟记录、安全锁、隐私盾、记忆星芒、钱包卡片、保活盾牌、三色液滴色板、用量柱状条、显示太阳、互联轨道、快捷瓷砖图标等）与右侧细箭头、4 色叠点预览 |
| `CouiSwitchStyler.java` | 原生 `<Switch>` 套用 ColorOS 17 胶囊轨道 + 柔和阴影纯白滑块，零水波纹且完全兼容 `ui_widget_guard.py` |
| `CouiThemeEngine.java` | 统一管理浅色 / OLED 纯黑深色 / 跟随系统与 8 套精选主题色，支持视图树递归着色（无需给 `activity_login.xml` 增删 ID） |

## 3. 逐页改造亮点

- **全局色彩与层次**：浅色默认采用 COUI 17 清爽灰画布 `#F0F1F2` + 纯白无边框 `24dp` G2 超椭圆卡片 `#FFFFFF`；深色采用 ColorOS 17 增强暗色纯黑 OLED `#000000` + `#1A1A1A` 卡片（附细微轮廓高光）+ `#1E1E1E` 浮层表面。全部 8 套主题色经脚本与 JVM 单测校验在浅色与 OLED 深色下均满足 WCAG AA（≥ 4.5:1）。
- **主页（`activity_main.xml` + `MainActivity`）**：
  - 顶部大标题 + 右侧悬浮胶囊「设置」键（配紫色双色渐变齿轮图标）；
  - 状态卡配纯圆形实时状态点 + 无厚框柔和语义胶囊；
  - 语音/打字整合进统一 `24dp` 主操作卡，内置 2×2 ColorOS 17 软灰快捷示例瓷砖与全圆角胶囊「我要说话」「开始/停止」；
  - 「更多功能」4 项收口进单一 `24dp` 分组卡片，配卡片外 `GroupTitle`、无底框双色渐变图标、标题/副文两级字阶、与标题左缘对齐的缩进细分隔线及右侧 `>` 指示。
- **设置页（`activity_settings.xml` + `SettingsActivity`）**：
  - 全页改为外部 `GroupTitle` + `24dp` 分组卡片 + 双色分组头图标 + COUI 胶囊开关；
  - 新增 **ColorOS 17 外观与配色** 卡片：内嵌 COUI 分段选择栏（浅色 / 深色 / 跟随系统）+ 8 套「个性化 → 颜色」四色叠点超椭圆主题色卡片，即时持久化至 `Prefs` 并跨页联动生效。
- **登录页 / 充值页 / 语音召唤底抽屉 / 弹窗与悬浮卡**：
  - 登录页在不新增任何控件 ID 的前提下完整接入 COUI 17 分组卡片与深浅色联动；
  - 充值页动态档位卡升级为 `16dp` G2 内嵌软灰瓷砖与 COUI 次胶囊按钮；
  - 语音召唤页（`AssistActivity`）重构为标准 ColorOS 17 BottomSheet（顶部 `42dp` G2 超椭圆、`36×4dp` 顶部拖把条、`CubicBezier(0.3, 0, 0.1, 1)` 250ms 滑入动画、API 31+ 背景模糊）；
  - `ElderUi` 对话框与 `OverlayController` 手机端介入卡片升级为 `32–36dp` G2 超椭圆表面、COUI 胶囊按钮与按压弹性。
