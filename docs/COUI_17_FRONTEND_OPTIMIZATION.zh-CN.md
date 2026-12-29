# Agent Lite ColorOS 17 (COUI 17) 前端优化说明

> 项目：`agent-lite`（镜像 `agent-unified/client` 已同步）· 2026-12-24 · 单测 `tests/CouiSpecsTest.java` · 门禁 `tests/elder_ui_guard.py`

## 1. 目标与架构约束

将计然（`IGNGserver/jiran-monitor`）中基于 `COUI-Demo` 规范与 ColorOS 17 真机实采沉淀的 **COUI 17 设计体系**，完整迁移并融合到 `agent-lite` 手机端界面，同时严守本仓库全部工程与无障碍约束：

1. **纯 Java 零第三方依赖**：沿用 `aapt2 → javac --release 11 → d8 → zipalign → apksigner` 命令行工具链，不引入 Gradle、Kotlin、Jetpack Compose 或任何外部 AAR。
2. **严格对齐 COUI-Demo 正常手机比例**：全面移除此前的老年机放大尺寸（18–32sp / 64–96dp），严格采用 `com.itos.coui` 原生字阶（GroupTitle `12sp`、Summary `13sp`、Segmented `14sp`、Body `15sp`、ItemTitle/Button `16sp`、TopBar `18sp`、Title `28sp`）与控件尺寸（按钮 `44dp`、列表行 `48–52dp`、输入框 `48dp`、开关 `44×24dp`、顶栏 `44dp` 圆形悬浮球、弹窗/底抽屉 `40–45dp` 超椭圆、4×2 色板卡片），不写死高度、全部控件 ID 零缺失。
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
| `CouiThemeEngine.java` | 统一管理浅色 / OLED 纯黑深色 / 跟随系统与 8 套精选主题色、悬浮毛玻璃容器、顶部状态栏渐进柔隐层与视图树递归着色 |
| `CouiBottomDock.java` | 1:1 复刻 `COUI-Demo` 底部三段式悬浮胶囊导航栏（左 `52dp` 深浅色一键切换球 + 中 `56dp` 悬浮毛玻璃 3 Tab 胶囊 + 右 `52dp` 主题色语音 FAB 球，键盘弹出自动避让） |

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

## 4. 直连复用真实 `com.itos.coui` 模块（Gradle + Jetpack Compose，2026-12-26）

为使手机端拥有与 `COUI-Demo` 100% 同源的滚动大标题缩小折叠、AGSL 渐进模糊顶栏、液态玻璃悬浮底栏与 RK4 回弹滚动物理，本分支进一步将真实 `com.itos.coui` 模块直接接入 `agent-lite/`（零 root 基线不变、手表 XML 布局不变、60+ 纯 Java 业务/引擎/无障碍/同步类零改写）：

- **构建配置**：`agent-lite/settings.gradle.kts`、`build.gradle.kts`、`app/build.gradle.kts`、`gradle/libs.versions.toml`（Gradle 9.4.1 / AGP 9.2.1 / Kotlin 2.3.0 / Compose BOM 2026.09.00），`generateAgentLiteConfig` 生成 `DevConfig.java`（强制 `API_KEY = ""`）与 `PinnedCa.java`，`./gradlew :app:assembleDebug` 一键产出 APK。
- **Compose 页面层**（`agent-lite/app/src/main/kotlin/com/dsh/agentlite/`）：
  - `ui/AgentCouiTheme.kt`：首页（Tab 0 `Agent Lite`）使用 `CollapsingTopAppBar` + 常驻 `SearchBar`，上滑时大标题完全淡出消失（对齐 `COUI-Demo` 与 ColorOS 17 系统设置首页），仅保留顶部悬浮毛玻璃搜索栏与 AGSL `useCouiBlur = true` 渐进模糊；二级页使用 `LargeTopAppBar` + `TopAppBarButton` 返回圆球实现 `40sp → 18sp` 弧线折叠；外层包裹 `ProvideCouiMenuBackdrop` 为全应用底部 `45dp` COUI 弹窗提供 Fast Kawase 毛玻璃材质；同步使用 `WindowCompat.getInsetsController` 保障 Android 17 首帧状态栏图标明暗对比。
  - `ui/AgentMainScreen.kt`：3 Tab（`助手` / `功能` / `设置`）`HorizontalPager` + 真实悬浮玻璃 `NavigationBar`（`showSelectionIndicator = false` 无灰块、拖拽跨项触感、左侧深浅色即时切换圆球、右侧主题色/红色焦散语音 FAB、IME/搜索展开自动隐藏）；首页采用适老友好的无术语文案（`我要说话`/`开始帮忙`/`立即停止`）、操作缺项置顶引导、点例句自动回顶提示与纯 `Group`/`Item`/`ItemValue` 卡片语法。
  - `ui/AgentSettingsBody.kt` & `AgentSettingsController.kt`：统一驱动主页设置 Tab 与独立二级 `SettingsActivity`，直接使用 `SegmentedControl`、4×2 四色叠点主题网格、`Switch`（1.3x 拖拽拉伸 + 302 振感）与无边框 `TextField`。
  - `ui/AgentSecondaryScreens.kt` & `ui/AgentCouiHost.kt`：`SettingsActivity`、`LoginActivity`、`PurchaseActivity`、`AssistActivity`（真实 `45dp` `BottomSheet`）与 Java `ComponentActivity` 桥接。
- **真机实测（PLK110 · Android 17 / API 37）**：`adb install -r` 直装通过、崩溃日志为 0，实机截屏验证首页/二级设置页上下滑大标题缩小与 AGSL 渐进模糊、`HorizontalPager` 切页、无灰块悬浮玻璃底栏、即时浅色/OLED 深色切换与底部 45dp Kawase 弹窗全部生效。

