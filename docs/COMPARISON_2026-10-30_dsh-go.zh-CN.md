# 横向对比：dsh-Go vs Android Global Agent

> 对比日期：2026-10-30 · 项目标:`repo` · 目的：判断二者定位重叠度、可借鉴的工程与产品设计。
>
> 被对比对象：[`ccch1mneyyy/dsh-Go`](https://github.com/ccch1mneyyy/dsh-Go)（v1.0.2，2026-10-30，AGPL-3.0），
> 已克隆到本地 `/Users/tqym_16/Desktop/个人项目/dsh-Go`（浅克隆，仅 8 个提交、单人作者）。
> 本方：本仓库 `TQYM/android-global-agent`（agent-lite v0.7.0，Apache-2.0）。

---

## 0. 一句话结论

**两者都在解决「手机上让 AI 替你干活」，但站位相反：**

- **dsh-Go 把「通用 agent 框架」装进手机**——内置一套 proot Linux（Ubuntu 24.04 + Node 24 + DSH 0.2.1-rc.4），手机是宿主，AI 大脑是外来的成熟 agent 引擎；手机操控只是它通过 **MCP 工具** 暴露给模型的一项能力（13 个工具）。
- **本项目把「手机操作」做成产品**——自研 `AgentEngine` 感知-决策-执行循环，无障碍服务是执行底座，模型只是决策器；手机自动化是唯一主线，本地历史/账号/同步/额度/计费围绕它展开。

**结论：不是同一条赛道上的竞品，重叠区只在「手机操控」这一子域，且两边的实现范式不同（MCP 工具 vs JSON 动作词表）。** 互补点大于替代风险：它缺账号/同步/计费闭环，我们缺 agent 生态与客户端产品化。可借鉴项见 §7。

---

## 1. 定位与形态

| 维度 | dsh-Go | 本项目（android-global-agent） |
|---|---|---|
| 自称 | DeepSeek Harness 的 Android 客户端 | 面向 Android 的通用性 Agent |
| 核心卖点 | 手机上直接跑 DSH；也能遥控电脑/服务器上的 DSH | 自然语言→可验证的手机操作循环，零 root |
| 交付形态 | 单个 APK（arm64/x64 两个 flavor），**约 180 MB**（含 proot Ubuntu rootfs） | `agent-lite` **19 MB**（其中 whisper ASR 库约 16.6 MB）、`agent-client` **65 KB** |
| 引擎归属 | 外置/内置 DSH（Node 生态） | 自研 Java 引擎 + OpenAI 兼容 API |
| 目标用户 | 想「随身带一个能写代码/能干活 AI」的人 | 想「让 AI 操作手机」的人 / 长辈与手机不熟的人 |
| 平台 | Android（README 称 iOS/鸿蒙排期中） | Android 完整实现 + iOS Swift 包 + 鸿蒙原型 |
| 许可 | AGPL-3.0（强著佐权，商业闭源受限） | Apache-2.0 |
| 团队 | 单人（`git shortlog` 仅 ccch1mneyyy/chimney，8 个公开提交，历史压缩） | 5 位贡献者、185 提交、3.5 个月 |

---

## 2. 量化对比

| 指标 | dsh-Go | 本项目 | 倍数 |
|---|---|---|---|
| 受版本控制文件数 | 4257 | 578 | 7.4× |
| Dart（全仓 1,615 文件） | 480,168 行（app/lib 278,484 + app/test 148,249 + packages 39,393 等） | — | — |
| Kotlin（全仓 233 文件） | 38,195 行（主代码 29,346 + 测试 8,095） | — | — |
| Java（agent-lite + agent-client） | — | 22,289 行 | — |
| Go（agentlite-server + agentd-go） | 0（名字里的 Go 不是语言） | 8,049 行 | — |
| Swift（iOS） | — | 6,055 行 | — |
| XML 布局/资源 | 49 个 | 3,605 行 / 139 个 | — |
| JS/TS（官网/分享 Worker/论坛） | 164 文件 / 约 31,000 行 | 0 | — |
| 运行时脚本（mjs/py/sh） | 12,284 行（runtime/ 内） | 37 个 .sh | — |
| 测试 | Dart 753 文件（app/test 694 + client 50 + remote 9，共 148,249 行 ≈ 主代码 53%）、Kotlin 76、mjs 22、py 6、runtime/tests 107 | 79 项（45 py + 11 java + 11 sh + 6 jsonl + 3 fixture） | 10×+ |
| 文档 | 93 篇 md（含 official-parity、roadmap、guide） | 57 篇 md（含 323 KB 项目手册） | — |
| 最新版本 | 1.0.2（2026-10-30） | 0.7.0（Android）/ 1.0（agent-client） | — |

> 注释：dsh-Go 的「Go」不含 Go 代码，指的是产品名；本项目反过来，Go 是服务端与守护进程的真实实现语言。

---

## 3. 架构对比

### 3.1 dsh-Go 的分层（证据：`docs/architecture.md`、`runtime/build-runtime.sh`）

```
Flutter app（Dart 21 万行手写 + Riverpod 3）
  ├─ app/lib/{ui,state,runtime,sessions,chat,phone,pets,voice,remote,share_*,update,...}
  └─ MethodChannel `dsh/runtime` / EventChannel `dsh/runtime/events`
        ↓
Kotlin 原生层（29k 行）
  ├─ runtime/{RuntimeController,DshProcess,SafeMode,RuntimeInstaller}
  ├─ phone/{PhoneCore,PhoneTasks,SafetyGate,SystemActions,McpServer,PhoneBridge}
  ├─ phone/a11y/{PhoneA11yService,MainScreenDriver,ScreenFormat,ControlOverlay,OverlayBall,...}
  ├─ phone/background/{PrivilegedDisplayCore}（后台虚拟屏）
  └─ pet/PetOverlay（桌面宠物）、notify/ChatNotifier、voice、files、nativemedia
        ↓
proot Linux（Ubuntu 24.04 根文件系统，xz 压缩打进 APK 的 assets）
  ├─ Node 24.22.1 + pnpm + @deepseek-ai/dsh 0.2.1-rc.4
  ├─ runtime/patches/*.diff（对 DSH 本体打补丁，pins.json 锁版本，未审版本构建失败）
  └─ runtime/bridge/dsh-go-bridge（cordis 插件，暴露原生插件协议 v1）
        ↓
dsh web --host 127.0.0.1 --port 3080 → token 换 cookie → HTTP/WebSocket
```

关键设计点（值得记）：

- **`targetSdk = 28`**（与 Termux 一致），规避 Android 10+ 私有目录 `exec` 限制；`useLegacyPackaging = true` 让 proot 以 `lib*.so` 形式放 jniLibs 并解压成可执行文件。
- **对 DSH 本体打补丁**：`runtime/patches/` 有 11 个 diff（route-guard、fs-create-exclusive、plugin-manager-* 等），按 DSH 版本 pin 住，未审版本直接 fail build。
- **第二引擎 Direct（direct-glibc）**：`runtime/direct/preload.mjs` 用 `--import` 注入，重写 paths/dns/modules/processes 以绕过 proot；默认关、失败回退 proot（`DshProcess.kt:75,151-160`）。说明 proot 是**有性能税的**——它还得用 `runtime/boot/boot-cache.mjs` 对 `/opt/dsh`、`/opt/node` 的路径查找做 lstat 缓存，否则启动被 tracer 拖慢。
- **远程**不是自研：`packages/dsh_remote` 对接 MIT 项目 `ds-harness-remote`，Noise_IK_25519_ChaChaPoly_SHA256 端到端加密，经中继节点（Relay）连到电脑上的 Host 插件。
- **生态外围齐全**：官网 `site/home`、论坛 `infra/forum`（Discourse 容器）、分享服务 `services/share-worker`（Cloudflare Worker）、插件 SDK `sdk/plugin-kit`、示例插件 8 个（MIT）。

### 3.2 本项目的分层（证据：`PROJECT_OVERVIEW.zh-CN.md` §3、`agent-lite/src/...`）

```
MainActivity（Java 原生 UI + 设置 + 语音）
  ↓
AgentEngine（2713 行）：感知 → LLM → 执行 → 自适应等待 → 循环
  ├─ LlmClient（607 行，OpenAI 兼容 HTTP）
  ├─ ToolRegistry + ValidationResult（工具注册与参数校验）
  ├─ FlowMemory / FuzzyFlow（记忆与模糊流程）
  └─ ACTION_SCHEMA（JSON 动作词表：tap/swipe/scroll/text/key/app/...）
  ↓
AgentA11yService（683 行，AccessibilityService）
  ├─ getWindowsOnAllDisplays 节点采集
  ├─ takeScreenshot 截图
  ├─ dispatchGesture 手势
  └─ ACTION_SET_TEXT 文本注入
  ↓
（可选 root）agentd-go 守护进程：Go 单二进制 + 内置 WebUI + uiautomator dump 驱动
  ↓
agentlite-server（Go 纯标准库）：账号/设备绑定/同步/LAN rendezvous/额度网关/订单/兑换码
```

关键设计点：

- **零 root 是硬约束**（`AGENTS.md` 底线规则 + `PROJECT_OVERVIEW` §12.1 例外表），root 只能作为可选加速器且必须有无 root 等价路径。
- **契约与门禁**：`agent-unified/` 是发布镜像层，`scripts/sync-sources.sh --check` 保证与源码逐字节一致；契约测试、UI 文案/控件守卫、真机验证构成发布闸门。
- **服务端是完整产品后端**：账号（账号名+密钥，无短信）、设备绑定、历史与记忆同步（按账号归档）、局域网 P2P（PBKDF2 派生 + AES-256-GCM，服务器不经手密钥）、额度网关（`/v1/chat/completions` 代理 DashScope 按 usage 扣减，402 拦截）、订单/兑换码/支付。

### 3.3 架构范式差异（核心）

| 维度 | dsh-Go | 本项目 |
|---|---|---|
| Agent 循环归属 | 交给 DSH（成熟引擎，含工具编排、权限、审批、子代理、任务板） | 自研（2713 行单类；22 执行动作 + 3 终态 = 25 条词表，`SCHEMA_VERSION 2026-10-10.1`） |
| 手机能力出口 | **MCP server**（`McpServer.kt` + `PhoneToolCatalog.kt`，13 个工具，JSON Schema 描述） | **JSON 动作词表**（25 条，`ActionSchema.java` 单一真相源） |
| 扩展机制 | cordis 插件 + 原生插件协议 v1（`dsh-go-bridge`）+ 分享码；**插件是 npm 包，App 只渲染其 JSON 视图、不执行插件代码** | 无插件机制（ToolRegistry 内建） |
| 可复用性 | 手机能力可被任何支持 MCP 的 agent 复用 | 动作词表只能被本 App 的引擎使用 |
| 状态/会话 | DSH 会话模型（工作区、子代理、任务板、审批队列） | 本地历史记录 + 账号同步 |

> 一句话：**它是「宿主 + 通用大脑 + MCP 手」，我们是「专用大脑 + 专用手」。** MCP 化是二者最大的架构鸿沟，也是本项目最容易补齐的一环（见 §7.1）。

---

## 4. 手机操控子域对比（唯一实质重叠区）

### 4.1 工具/动作集

| dsh-Go 的 13 个 MCP 工具 | 语义层级 | 本项目的动作词表 |
|---|---|---|
| `apps`（列应用） | 高 | `list_apps` |
| `open`（app/url/background 屏打开） | 高 | `app`（仅包名） |
| **`intent`（闹钟/计时/日程/拨号/短信草稿/分享/导航/设置页）** | **最高（走系统 Intent，不点界面）** | **无对应能力** |
| `notify` / `clipboard` | 中 | 无（剪贴板仅作输入降级通道） |
| `screen`（读当前屏幕/截图） | 中 | 节点表 + 截图（内嵌在循环里） |
| `collect`（聚合读取） | 中 | 无 |
| `tap`（按语义节点）/ `tap_xy` | 中/低 | `tap`（index 或坐标）、`longpress` |
| `type` / `key` / `scroll` | 低 | `text` / `key` / `scroll` / `swipe` / `edge_back` |
| **`handoff`（交还用户，附原因）** | 交互 | 接管卡片（UI 层实现） |

**判断**：本项目的动作词表更「底层原语化」（25 条，贴近调度器实际能力），dsh-Go 的工具更「事务化」。`intent` 这一层是我们明显的空白——闹钟、日程、导航、分享这类操作，走系统 Intent 的成功率与速度远高于「找图标→点按钮→填表单」。

### 4.2 多屏与沙盒

- dsh-Go：屏幕有 ID（`s7` 主屏 / `b3` 后台屏），`open background:true` 在**后台虚拟屏**打开应用，不打扰用户；`PhoneCore` 注释明确「screen-id routing，never falling back across screens」。
- 本项目：root 限定「沙盒模式」把目标 App 迁入**隔离虚拟显示**，沙盒失效时停止操作、禁止降级到真实屏幕盲触——安全语义更强（dsh-Go 的后台屏是「不打扰」，我们的虚拟屏是「不污染真屏」）。
- 结论：同构异义。它的后台屏偏体验，我们的虚拟屏偏安全；两边都值得对方借鉴一点：我们可以学它的 `screen id` 显式路由，它可以学我们的「失效即停」。

### 4.3 安全与授权模型

| | dsh-Go | 本项目 |
|---|---|---|
| 应用黑名单 | `denyPackages`（默认含银行/支付类，既不读也不操作） | 生态策略：对特定应用限制自动操作 / 仅视觉模式 |
| 写操作确认 | `confirmEveryWritePackages`（逐应用，每次写都问） | 事前授权（**尚未接线**，DEV-4 登记） |
| 确认粒度 | 三档：每次都问 / 本任务免确认 / 始终免确认 | 敏感场景接管（支付、验证码、协议确认、系统权限） |
| 硬规则解锁 | `unlocks`：systemPages / secretFields / ownApp，逐项开启、需长按 1.5 秒确认 | 无对应「逐项解锁」设计 |
| 敏感页保护 | `ProtectedPages`（包名集合 + 标题词）、`SensitiveWords`、密码框永不记录 | 敏感场景识别（较粗） |

**差距诚实记录**：dsh-Go 的安全模型是「**默认拒绝 + 逐项解锁 + 三档确认**」，已落到代码（`SafetyGate.kt` 364 行、`PhonePolicies`/`PhoneUnlocks` 数据结构）；我们的「事前授权」在 `INTERACTION_LOGIC_SPEC` §10.2 里被登记为**尚未接线**。这一块它比我们成熟，且设计可直接照搬（数据结构都给了）。

### 4.4 运行时交互

- dsh-Go：悬浮条（状态文案 + 暂停/继续/停止/收起 + 点文字插话）→ 收起成可拖动贴边小球；确认卡在系统权限受限时降级为**通知**或回 App（`NotificationGate`）；3 分钟无新操作自动结束任务；任务结束自动返回对话。
- 本项目：胶囊 + 边缘光晕 + 授权卡片 + 接管卡片 + 终态卡片，有「震荡看门狗」（6 步内屏幕状态≤2 且动作≤2 → fail）。我们的循环治理更硬（防死循环），它的用户可见性更细（悬浮条可插话）。

---

## 5. 工程化对比

| 维度 | dsh-Go | 本项目 |
|---|---|---|
| 构建 | `tooling/build-apk.sh` + Gradle flavor（arm64/x64）+ 自建 runtime 交叉打包 | `Makefile` + `agent-lite/build-mac.sh`（无 Gradle，纯 aapt2/d8）+ `agent-unified` 一键发布 |
| 版本号 | versionCode = `(年-2026)×10^8 + MMDDhhmm`（UTC+8），可反查、单调递增、防 ROM 图标缓存 | 手写 versionCode/versionName（7 / 0.7.0） |
| 发版 | GitHub Release + `update.json` 清单 + `SHA256SUMS`，App 内检查/下载/校验/PackageInstaller 安装；v1+v2+v3 签名 | GitHub Release 侧载；无应用内更新（有 `apply.sh`/`rollback.sh` 部署脚本） |
| 签名 | 固定发布密钥 + 三套签名方案 | 未在文档中强调 v1/v2/v3 三签 |
| 测试密度 | 极高：Dart 148,249 行（≈ 主代码 53%）、753 个测试文件 / 3303 用例、Kotlin 76、`runtime/test-host.sh` 用 bwrap 跑真 rootfs（pnpm/插件增删/token 行/auth 交换/SIGTERM/离线启动/原生插件 e2e） | 中等：79 项（45 py + 11 java + 11 sh）、Go 单测 3384 行、静态门禁 15 个 300+ 断言 |
| 门禁自动化 | **无 CI**：无 `.github/`、无 issue/PR 模板、763 个测试全靠本地手跑 | **有 CI**：`contract-gate` matrix 五并行 job（go/contract/drill/ui/jvm），`make check` 与 CI 同源 |
| 文档同步 | `docs/guide/` 人工维护 + `guide_sync.py` **生成 App 内置技能**（文档即产品内引导） | 323 KB 手册 + 工作日志纪律 + 交互逻辑规范 |
| 可观测 | 诊断包导出、崩溃分类、安全模式（插件搞崩后纯净 profile 重启自愈）、日志上传 | 崩溃日志 + 真机验证目录（`.device-verify/`） |
| 供应链 | rootfs 每包 sha256 锁定、npm/pnpm lock、镜像全部国内源、`SOURCE_DATE_EPOCH` 可复现 | 零第三方库（aapt2→javac→d8→apksigner 直出），不引 Gradle/Maven 依赖 |

**差距**：dsh-Go 在「发版链路 / 客户端自更新 / 文档与产品内引导同步 / 测试密度」上做了完整闭环，我们在这几项上都还是手工或偏薄。反过来：

- **门禁方向相反**：它有 763 个测试却**没有任何 CI**（全靠作者自律手跑），我们有 CI 五并行 job + `make check` 同源——「测试数量」它赢，「质量守得住」我们赢；
- **运行时开销方向相反**：它要背 180 MB Linux + proot 性能税（还得用 `boot-cache.mjs` 打补丁），我们是零依赖直出 APK、无运行时层级；
- **提权路径我们更窄**：它除 proot/无障碍外还有 **Shizuku + 自连 ADB** 两条免 root 提权路（`Manifest:26`、`phone/background/`），我们只有「无障碍基线 + root 可选」两条，中间的 Shizuku 层是空白。

---

## 6. 商业模式与生态

| | dsh-Go | 本项目 |
|---|---|---|
| 收费 | 无，纯开源 + 求 Star | 服务端额度网关 + 兑换码 + 订单状态机（内购已实现） |
| 账号 | 借宿主的 OAuth（GitHub/知乎/密码）；远程账号与中继默认指向**作者自建服务器** `dsh.r2049.cn` | 自建账号（账号名+密钥，无手机号/短信），多设备同步 |
| 数据归属 | 本地引擎；远程协议是第三方上游 `liguobao/ds-harness-remote` 的 Dart 移植，Noise IK E2E 加密，可切中继 | 本地为主；同账号内网 P2P 直连，云端不经手密钥 |
| 生态 | 论坛、插件市场、分享码、示例插件、官网 | 无对外生态；有契约层（client/server 同仓同发） |

**判断**：dsh-Go 是「开源产品 + 社区运营」路线（AGPL 也意味着不接受闭源二次分发）；本项目是「自建服务闭环 + 可商业化」路线。二者商业模式不冲突。

---

## 7. 可借鉴清单（按性价比排序）

### 7.1 把手机能力包成 MCP server（最高价值，2-3 天可出原型）
现状：`AgentEngine` 的动作词表只能被自己的循环消费；`agentd-go` 内置 WebUI 也只服务自己。
做法：抽出 `PhoneToolCatalog` 式的 JSON Schema 工具描述（`tap/type/scroll/screen/apps/intent/handoff`），在 `agentd-go` 里加一个 `POST /mcp`（JSON-RPC）端点，复用现有 `uiautomator dump` + `input` 执行层。收益：
- 我们的手机能力立刻能被 DSH / Claude Desktop / 任意 MCP 客户端调用（等于白送一个大生态）；
- `agent-lite` 也可反向接入 DSH 当大脑，省掉自研循环的迭代成本。

### 7.2 补 `intent` 事务层（1-2 天）
`AlarmClock.ACTION_SET_ALARM`、`CalendarContract` 插入、`geo:` 导航、`ACTION_SEND` 分享、`ACTION_DIAL` 拨号盘。这类任务不点界面、不受 UI 改版影响、速度快 5-10 倍。当前项目里**完全没有**（grep 无 `AlarmClock`/`ACTION_INSERT`），是最容易拿到「体验跃升」的一处。

### 7.3 安全策略数据结构化（照搬 `PhonePolicies`/`PhoneUnlocks`）
把「敏感场景接管」升级成可配置策略：`denyPackages`（默认含银行/支付）、`confirmEveryWritePackages`、`confirmMode` 三档、`unlocks` 三项逐项解锁（长按确认）。这能顺带把 `INTERACTION_LOGIC_SPEC` §10.2 里「事前授权尚未接线」的 TODO 变成可测实现。

### 7.4 前台 agent 交互补「插话」与「降级确认通道」
我们的接管卡片在系统权限受限时只能干等；dsh-Go 的降级链是「卡片 → 通知 → 回 App」，并且悬浮条支持点文字插话、3 分钟无操作自动结束。可移植到 `OverlayController`（918 行，已有胶囊/卡片基建）。

### 7.5 发版工程三件套
versionCode 时间戳编码（可反查、单调、防 ROM 图标缓存）、应用内更新（SHA256 + PackageInstaller）、`guide_sync` 式文档→产品内引导生成。三项都不难，但能把「侧载安装 + 手动发版」升级成「自更新 + 文档即 UI」。

### 7.6 补一条「中间态提权」：Shizuku（半天评估，1-3 天接入）
我们现在的提权轴是二元的：无障碍基线 / root 可选。dsh-Go 有第三种——**Shizuku（`moe.shizuku.manager.permission.API_V23`）+ 自连 ADB**（`phone/background/AdbKeyStore`、`AdbStarter`、`PrivilegedDisplay`）。它不需要 root，但能拿到 `input` 注入、后台虚拟屏这类系统级能力，正好填我们「root 拿不到、无障碍又不够」的中间地带（例如无 root 的虚拟屏沙盒、同步 `input` 事件）。

### 7.7 反向输出（我们的强项，值得写进攻略）
- 自建账号/设备/同步/额度/订单闭环（它没有，且 AGPL 下它也不好接商业后端）；
- 零第三方依赖客户端（agent-client 65 KB、agent-lite 19 MB 其中 16.6 MB 是本地 ASR 模型）；
- 零 root 底线规则 + 契约门禁 + 真机验证纪律（它偏「代码+单测完成」，roadmap 里大量「待真机」标记）。

---

## 8. 结论与风险

1. **不是替代关系**：dsh-Go 解决「手机上有通用 AI」，本项目解决「手机被 AI 可靠地操作」。前者需要后者式的动作可靠性，后者需要前者式的生态与产品化。
2. **重叠区（手机操控）里，我们的执行底座更稳**（无障碍 + root 可选 + 虚拟屏 + 循环看门狗），**它的接入范式更先进**（MCP + 安全策略 + 事务化工具）。
3. **最大的战略风险不是 dsh-Go**：它 AGPL-3.0、单人、git 只有 8 条 squash 提交、无后端闭环、远程能力依赖第三方上游 + 作者个人服务器（`dsh.r2049.cn`），短期内不构成商业化威胁。它的短板也很实：无 CI、targetSdk 停在 28（自述「不是 Play 发布配置」）、proot 需专用缓存补丁、平台仅 arm64/x64 无 iOS/鸿蒙。真正的风险是「MCP 化的手机能力」成为行业标准后，本项目自研循环的封闭性变成劣势。
4. **建议**：把 §7.1（MCP server）+ §7.2（intent 层）作为下一迭代的最高优先级；§7.3/7.4 随安全接线一起做；§7.5 放到发版前一个迭代。

---

*证据均可在两仓库对应路径核对；本文只记录可从源码/文档直接验证的事实，未采纳 README 中的营销表述。*
