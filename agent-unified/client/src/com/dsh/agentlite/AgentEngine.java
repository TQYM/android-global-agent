// SPDX-License-Identifier: Apache-2.0

package com.dsh.agentlite;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.media.AudioManager;
import android.net.Uri;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.Base64;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import com.dsh.agentlite.tools.ToolRegistry;
import com.dsh.agentlite.tools.ValidationResult;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Agent 决策循环：感知 → LLM → 执行 → 自适应等待 → 循环。
 * 全部能力经 AgentA11yService / 框架 API，零 root。
 */
public class AgentEngine {

    public interface Listener {
        void onLog(String line);
        void onStatus(boolean running, int step);
        void onScreen(Bitmap bmp);   // 动作后截图（可为 null）
        void onTap(int x, int y);    // 点击标记
        void onAsk(String question); // 模型提问：弹界面等待用户回答
    }

    private static final String TAG = "AgentEngine";
    private static AgentEngine sInstance;
    /** T05a 任务代际：旧任务的延迟收尾回调不得改写新任务的界面与服务状态。 */
    private static final AtomicLong RUN_SEQ = new AtomicLong();

    public static synchronized AgentEngine get(Context ctx) {
        if (sInstance == null) sInstance = new AgentEngine(ctx.getApplicationContext());
        return sInstance;
    }

    private final Context app;
    private volatile boolean running;
    private volatile TaskControl control = new TaskControl();
    private volatile Thread thread;
    private volatile Listener listener;

    private LlmClient mainLlm;   // 仅执行线程访问，规划器复用本轮凭据通道。
    private int step;
    private String lastApp;        // 当前任务所在应用包名
    private boolean visionOnly;    // 纯视觉模式（节点被应用屏蔽）
    private boolean visionForced;  // 受限应用强制纯视觉（生态封锁档降级执行）
    private String pendingNote;    // list_apps 等动作产生的附注，拼进下一条感知消息
    private AgentPolicy.Config policyCfg;                  // 动作策略（懒建，来自默认档）
    private final Map<String, Integer> policyDenies = new HashMap<>(); // 同一动作被拒次数
    private List<String[]> installedCache; // {label, pkg} 已安装应用缓存
    private boolean clipPending;   // 剪贴板已写入，引导下一步点「粘贴」
    private String rootPasteDone;  // 已用 keyevent279 粘过的文本（防同文死循环）
    private String borrowedIme;    // 任务中临时借用的输入法（任务结束归还）

    // ---- 豆包规格适配：接管 / 补充 / 授权 / 归档状态 ----
    private volatile boolean pauseRequested;  // 用户点了「接管」
    private volatile CountDownLatch pauseLatch;
    private final Queue<String> supplements = new ConcurrentLinkedQueue<>();
    private volatile TaskControl.Reply<Integer> authReply;
    private volatile TaskControl.Reply<String> askReply;
    private String currentTask;
    private boolean resultShown;              // 终态卡片已弹出（引擎收尾时保留卡片）
    private int guardSkipStep = -1;           // 交还接管后的一步内跳过敏感守卫（防同页重触发）

    // ---- 最小完成复验（SPEC-UX-001 §7 / 手册 §16.3「done 不能只采信模型自报」）----
    /** 上一步「应当到达」的前台包名片段（null = 无期望）。 */
    private String expectPkg;
    private String expectLabel;
    /**
     * 上一步是**事务直达**（{@code intent}）时的回执，null = 无。
     *
     * <p>闹钟/计时/日程/分享由系统应用在后台落库，屏幕上可能**完全没有变化**
     * （skip_ui 时连界面都不跳）。这类动作的达成证据不是「屏幕变了」，而是
     * 「startActivity 没抛异常」——系统接受了这次事务。没有这条通道时，一次
     * 完全成功的建闹钟会被判成「未观察到完成证据」，然后如实降级为「不确定」，
     * 用户看到的是「可能没成功」，实际闹钟已经建好了（2026-10-30 真机）。
     */
    private String txnProof;
    /**
     * 上一步登记的「屏幕应当发生变化」弱期望（动作描述），null = 无。
     *
     * <p>{@code open_url} / {@code open_api} / 纯视觉坐标点击无法预知"目标包名"，
     * 但它们都必须让屏幕内容发生变化——没变化就说明动作白做了（SPEC-UX-001 §7 / 手册 §16.9 T3）。
     */
    private String expectEffect;
    /** 上一次感知的屏幕指纹（{@link NodeInfo#fingerprint}），用于弱期望核验。 */
    private String lastScreenFp;

    /** 最近一次感知到的前台包名，以及任务期间是否观察到前台切换（done 的最小证据）。 */
    private String foregroundPkg;
    private boolean sawForegroundChange;
    private boolean doneVerifyAsked;
    /**
     * T04a：最近一次**核对通过**的期望包名。
     *
     * <p>{@link #expectPkg} 是一次性的——核对完就被清空，到 done 时刻通常已经为 null。
     * 若只看 expectPkg，PROVEN 几乎永远不成立、所有完成都会掉进 WEAK。这里记住
     * 「确实到达过某个被期望的目标」这一既成事实，作为强证据的来源。
     */
    private String arrivedExpectPkg;

    // ---- 操作记忆库（FlowMemory）：成功的路径照做，走不通就回退模型 ----
    /**
     * 本次任务里已成功执行、且**可照做**的步骤；终态 {@code done} 时整条写入记忆库。
     *
     * <p>采集是默认行为（用户要求「每一步成功执行的操作进记忆库」）：只有
     * {@link FlowPlan#REPLAYABLE} 白名单内的动作会被收进来，遇到白名单外的动作
     * （跨设备 {@code remote}、直达 {@code open_api} 等）整条流程立刻作废——
     * 半条流程照做会在用户无感的情况下走错分支，比不记更糟。
     */
    private final List<FlowPlan.Step> recordedSteps = new ArrayList<>();
    /** 采集是否仍然有效（false = 本次任务已出现不可复现动作，不再采集也不再入库）。 */
    private boolean recordable;
    /** 本次转译产出的意图与骨架（入库用；未转译成功时为空 → 只支持精确命中）。 */
    private String planIntent = "";
    private String planSkel = "";

    /**
     * 复现（replayFlow）的三种结局——复现不是只有「成/败」两种：
     *
     * <ul>
     *   <li>{@link #REPLAY_OK}：整条走通，任务完成；</li>
     *   <li>{@link #REPLAY_STALE}：**路径失效**（界面改版、目标消失、连续无变化、
     *       前台对不上且返回也救不回）——记录该记一次失败（贬值机制照旧）；</li>
     *   <li>{@link #REPLAY_INTERRUPTED}：**环境打断**（突发弹窗两轮关不掉、敏感场景、
     *       无障碍断开、用户停止）——不是路径的错，**不贬值**，直接回退模型规划。
     *       此前无差别 markFail 的行为会让两次运营弹窗误退役一条好记录。</li>
     * </ul>
     */
    private static final int REPLAY_OK = 1;
    private static final int REPLAY_STALE = 0;
    private static final int REPLAY_INTERRUPTED = -1;

    /**
     * 整条复现里弹窗处置的次数上限（守则 4 通则「连续处置 2 个不同突发界面仍未回主线
     * → fail」的复现版：处置到上限就回退模型，弹窗不该由记忆库硬扛）。
     */
    private static final int MAX_REPLAY_DISMISS = 2;

    /**
     * 应用商店/应用市场的包名特征（手册 §16.9 T2 的硬防线）。
     *
     * <p>快速模型在「打开某应用」失败后，很容易点进商店去搜索安装——那是**用户没有授权**
     * 的下载行为。安全规则必须落在引擎里，不能只写在提示词里（§16.9 实施约束首条）。
     */
    private static final String[] APP_STORE_MARKERS = {
            "vending", "appstore", "appmarket", "qqdownloader", "wandoujia",
            "sogou.appcenter", "market",
    };

    /** 未注册动作的连续次数上限：超过就终态，避免和模型无意义地来回。 */
    private static final int MAX_UNREGISTERED_RETRIES = 3;
    private int unregisteredRetries;

    /**
     * M3 工具声明注册表（2026-10-02 审计 P1-3 接线）：不可变快照，进程内共享。
     * 只用于 {@code feature_tool_router} 开关开启时的**执行前参数校验网关**；
     * 关闭（默认）时走旧路径——旧路径的等价拒绝语义由 {@code ActionSchema.isRegistered}
     * 与 {@code exec()} 各分支自检承担。
     */
    private static final ToolRegistry TOOL_REGISTRY = ToolRegistry.builtIn();
    /** M3 校验连续拒绝计数（防「拒绝→回灌→再错」死循环，与未注册动作同阈值）。 */
    private int invalidArgRetries;

    // ---- ask 的结构化结果（2026-10-02 审计 P1-2：超时/停止不得伪装成用户回答回灌）----
    private static final int ASK_ANSWERED = 0;
    private static final int ASK_TIMEOUT = 1;
    private static final int ASK_STOPPED = 2;
    /** 用户主动点「不执行」放弃回答：既不是回答，也不是超时（2026-10-02 真机验证补口）。 */
    private static final int ASK_SKIPPED = 3;
    /** ask 连续超时多少次后直接终止（防「问→超时→暂停→再问」死循环）。 */
    private static final int MAX_ASK_TIMEOUTS = 2;
    private int askTimeouts;

    /** {@link #askUser} 的结构化结果：只有 ANSWERED 才携带用户提交的文本。 */
    private static final class AskResult {
        final int state;
        final String text;
        AskResult(int state, String text) { this.state = state; this.text = text; }
        boolean answered() { return state == ASK_ANSWERED; }
    }

    /** 对话历史保留的「最近条数」（另有首条 system 与任务描述，共 keep+2 条）。 */
    private static final int HISTORY_KEEP = 8;
    /**
     * 单任务硬上限（手册 §15.2-10）：超时即收尾。
     *
     * <p>模型连续输出无效动作时，靠 maxSteps 兜底可能要跑很久；上限保证任何
     * 情况下任务都会交出控制权（无障碍通道、悬浮窗、输入法借用都能归还）。
     */
    private static final long MAX_TASK_MILLIS = 20 * 60 * 1000L;

    private AgentEngine(Context ctx) { app = ctx; }

    public boolean isRunning() { return running; }

    /** 最近一次任务文本（失败卡片「重试一次」用）。 */
    public String lastTask() { return currentTask == null ? "" : currentTask; }

    public void setListener(Listener l) { listener = l; }

    /**
     * 静态版日志：供 Activity / 无障碍守护等非引擎处落盘排障。
     *
     * <p>与 {@link #log} 共用 {@link EngineLog}：入队即返回，真正的文件 IO 在
     * 后台线程做（手册 §15.2-9）。此前每次调用都同步开关一次文件，写入失败
     * 还被静默吞掉。
     */
    public static void staticLog(String msg) {
        try {
            android.app.Application app = MainActivity.appStatic();
            if (app == null) return;
            EngineLog.get(app).append(msg);
        } catch (Exception ignored) { }
    }

    private void log(String s) {
        Log.i(TAG, s);
        Listener l = listener;
        if (l != null) l.onLog(s);
        try {
            EngineLog.get(app).append(s);
        } catch (Exception ignored) { }
    }

    private void status() {
        Listener l = listener;
        if (l != null) l.onStatus(running, step);
    }

    public synchronized boolean start(String task) {
        return start(task, null, null);
    }

    /** 同一执行实现；远程入口直接接收本次 runId/commandId 的终态，不读最近历史。 */
    public interface ResultListener {
        void onResult(long runId, String commandId, String result, String detail);
    }

    private long currentRunId;
    private String currentCommandId;
    private String terminalResult, terminalDetail;

    public synchronized boolean start(String task, String commandId, ResultListener completion) {
        if (running) return false;
        if (AgentA11yService.get() == null) {
            log("无障碍服务未开启——请在设置里打开「Agent 无障碍服务」");
            return false;
        }
        control = new TaskControl();
        running = true;
        step = 0;
        currentTask = task;
        final long mySeq = RUN_SEQ.incrementAndGet();
        currentRunId = mySeq;
        currentCommandId = commandId;
        terminalResult = terminalDetail = null;
        resultShown = false;
        guardSkipStep = -1;
        // 每个任务都必须从空的完成证据开始；否则上一任务留下的包名/期望会让本次误判成功。
        expectPkg = null;
        expectLabel = null;
        expectEffect = null;
        txnProof = null;
        lastScreenFp = null;
        foregroundPkg = null;
        sawForegroundChange = false;
        doneVerifyAsked = false;
        arrivedExpectPkg = null;   // T04a：本任务的「到达过期望目标」证据同样从零开始
        pauseRequested = false;
        supplements.clear();
        OverlayController ovStart = overlay();
        if (ovStart != null) ovStart.taskStarted(task);
        KeepAliveService.start(app);
        thread = new Thread(() -> {
            try {
                runLoop(task);
            } catch (Throwable t) {
                if (control.stopped() || t instanceof LlmClient.CancelledException) {
                    log("任务已停止");
                    history("终止", "用户停止");
                } else if (t instanceof LlmClient.CredentialUnavailableException) {
                    failTask(t.getMessage());
                } else {
                    log("任务异常终止: " + t);
                    failTask("引擎内部异常，任务已停止（可重试）");
                }
            } finally {
                // 释放 running 之前取本次终态，后续任务的重置不会污染这份结果。
                final String finishedResult = terminalResult == null ? "失败" : terminalResult;
                final String finishedDetail = terminalDetail == null ? "执行结束但未产生终态" : terminalDetail;
                restoreIme();
                mainLlm = null;
                final boolean shown = resultShown;
                try {
                    OverlayController ov = overlay();
                    if (ov != null) ov.taskEnded(shown);
                } finally {
                    running = false;
                }
                status();
                if (completion != null) {
                    try { completion.onResult(mySeq, commandId, finishedResult, finishedDetail); }
                    catch (Throwable callbackError) { Log.e(TAG, "任务结果回报失败", callbackError); }
                }
                new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
                    if (mySeq == RUN_SEQ.get()) KeepAliveService.updateState(app, false);
                }, shown ? 4000 : 1000);
            }
        }, "agent-loop");
        thread.start();
        return true;
    }

    public void stop() {
        control.stop();
        log("收到停止请求");
    }

    // ---- 覆盖层回调（报告 §2.1.1 兜底操作员通道） ----

    /** 用户点「接管」：下一步起点暂停执行（光晕熄灭、边框保留）。 */
    public void requestTakeover() {
        if (running) { pauseRequested = true; log("用户请求接管"); }
    }

    /** 用户点「交还 AI」：任务在原上下文上继续。 */
    public void requestResume() {
        CountDownLatch l = pauseLatch;
        if (l != null) l.countDown();
        KeepAliveService.updateProgress(app, currentTask, "AI 继续执行…", step, 0);
    }

    /** 执行中补充指令：入队，循环下一步注入对话（在线修正，不打断任务）。 */
    public void submitSupplement(String text) {
        if (running && text != null && !text.isEmpty()) {
            supplements.offer(text);
            log("用户补充：" + text);
        }
    }

    /** 授权三选项结果：0=单次允许 1=始终允许 2=拒绝。 */
    public void submitAuth(int d) {
        TaskControl.Reply<Integer> reply = authReply;
        if (reply != null) reply.submit(d);
    }

    private OverlayController overlay() {
        AgentA11yService s = AgentA11yService.get();
        return s == null ? null : s.overlay();
    }

    // ---- 动作 schema（小布/小爱式：API/DeepLink/直达优先，界面兜底） ----
    private static final String SCHEMA = "\n\n动作必须是单个 JSON 对象（词表版本 "
            + ActionSchema.SCHEMA_VERSION + "），字段 action 取值：\n" +
            "【软件 API / DeepLink / 意图直达 —— 极速优先，能用 API 绝不手动点界面】\n" +
            "- {\"action\":\"open_api\",\"target\":\"app中文名或类型\",\"intent\":\"search|navigate|play|dial|browse\",\"param\":\"...\"}\n" +
            "  软件通用意图 API（自动构造标准 Android 意图直达）：\n" +
            "  * 地图搜索/导航: target=\"高德地图|百度地图\", intent=\"search\", param=\"深圳北站\"（直接调起官方 API 搜索页，0点击秒达）\n" +
            "  * 地图路线规划: target=\"高德地图|百度地图\", intent=\"navigate\", param=\"深圳北站\"（直接调起路线规划与导航 API）\n" +
            "  * 视频/内容搜索: target=\"哔哩哔哩\", intent=\"search\", param=\"大模型\"（直接调起客户端搜索结果页）\n" +
            "  * 音乐播放/搜索: target=\"网易云音乐|QQ音乐\", intent=\"search\", param=\"周杰伦\"\n" +
            "  * 电商商品搜索: target=\"淘宝|京东|拼多多|闲鱼|美团\", intent=\"search\", param=\"iPhone 16\"\n" +
            "  * 拨打电话/发短信: intent=\"dial\", param=\"10086\" 或 intent=\"sms\", param=\"10086:查话费\"\n" +
            "  * 网页直达: intent=\"browse\", param=\"https://...\"\n" +
            "- {\"action\":\"intent\",\"kind\":\"alarm\",\"hour\":7,\"minute\":30,\"label\":\"起床\",\"days\":\"1,2,3,4,5\",\"skip_ui\":true}  事务直达：设闹钟（days 用 1~7 表示周一~周日，空=只响一次）\n" +
            "- {\"action\":\"intent\",\"kind\":\"timer\",\"seconds\":600,\"label\":\"煮面\"}  事务直达：倒计时\n" +
            "- {\"action\":\"intent\",\"kind\":\"calendar\",\"title\":\"周会\",\"begin_ms\":<epoch毫秒>,\"minutes\":60,\"location\":\"会议室\"}  事务直达：新建日程（时间先换算成绝对时间）\n" +
            "- {\"action\":\"intent\",\"kind\":\"share\",\"text\":\"...\",\"subject\":\"...\"}  事务直达：把文字分享到其他应用（系统分享面板）——仅当用户明确要求分享时使用，选定目标应用后由用户确认发送\n" +
            "- {\"action\":\"open_url\",\"url\":\"...\"}              打开指定 URL 或应用 Scheme（如 amapuri://、bilibili://、alipayqr://、tel:、weixin://）\n" +
            "- {\"action\":\"setting\",\"page\":\"wifi\"}             直达系统设置页(可选: wifi bluetooth display sound apps notifications location security battery storage date language accessibility airplane network vpn nfc cast developer deviceinfo)\n" +
            "- {\"action\":\"app\",\"package\":\"包名\"}               启动应用（微信=com.tencent.mm 闲鱼=com.taobao.idlefish 淘宝=com.taobao.taobao 支付宝=com.eg.android.AlipayGphone 美团=com.sankuai.meituan 抖音=com.ss.android.ugc.aweme 哔哩哔哩=tv.danmaku.bili 小红书=com.xingin.xhs 高德地图=com.autonavi.minimap QQ=com.tencent.mobileqq 拼多多=com.xunmeng.pinduoduo 京东=com.jingdong.app.mall 携程=ctrip.android.view 微博=com.sina.weibo；其他应用填 package 为中文名即可）\n" +
            "- {\"action\":\"list_apps\"}                          查询已安装应用全量清单（不确定某应用是否安装/包名是什么时用）\n" +
            "- {\"action\":\"remote\",\"device\":\"设备2\",\"task\":\"打开B站\"}  让**同账号的另一台设备**执行任务（跨设备）。device 填设备序号/名称/型号片段，只能指定一台，不支持群发\n" +
            "- {\"action\":\"wifi\"} / {\"action\":\"bluetooth\"}      打开 WiFi/蓝牙开关面板(系统弹出面板上可直接开关)\n" +
            "- {\"action\":\"brightness\",\"level\":<0-255>}        直接调亮度(首次需授予修改系统设置权限)\n" +
            "- {\"action\":\"volume\",\"dir\":\"up|down|mute\"}       音量\n" +
            "- {\"action\":\"statusbar\",\"mode\":\"notifications|settings\"}  展开通知栏/快捷设置\n" +
            "- {\"action\":\"wake\"}                              点亮屏幕\n" +
            "【界面操作 —— 直达做不到时的兜底】\n" +
            "- {\"action\":\"tap\",\"index\":<节点编号>}            点击节点（首选编号；目标不在表中才用 \"x\",\"y\" 坐标）\n" +
            "- {\"action\":\"tap\",\"px\":0.50,\"py\":0.42}         比例坐标点击(px,py 为 0~1 的屏幕宽/高比例，从截图估计；节点表为空，或表里没有但截图中清楚可见的目标（纯图标按钮等）时使用；swipe 同理可用 px1,py1,px2,py2)\n" +
            "- {\"action\":\"longpress\",\"index\":<节点编号>}      长按节点(可带 \"dur\" 毫秒)\n" +
            "- {\"action\":\"swipe\",\"x1\":<int>,\"y1\":<int>,\"x2\":<int>,\"y2\":<int>,\"dur\":<int>} 滑动\n" +
            "- {\"action\":\"scroll\",\"direction\":\"up\"|\"down\"|\"left\"|\"right\"}    翻页（方向为内容翻页目标）\n" +
            "- {\"action\":\"key\",\"code\":<int>}                  按键(4=返回,3=主页,187=最近任务)\n" +
            "- {\"action\":\"back\"}                              返回上一页（无障碍返回，比 key 4 更可靠，优先用）\n" +
            "- {\"action\":\"home\"}                              回到桌面（比 key 3 更可靠）\n" +
            "- {\"action\":\"edge_back\",\"side\":\"left|right\"}    边缘手势返回(从屏幕左/右边缘向内滑，全面屏手势的「返回」)\n" +
            "- {\"action\":\"text\",\"text\":\"...\"}                 输入文字(支持中文，替换输入框内容；先 tap 聚焦输入框)\n" +
            "- {\"action\":\"wait\",\"ms\":<int>}                   等待页面加载(最长 8000ms)\n" +
            "- {\"action\":\"ask\",\"question\":\"问题\"}             向用户提问并等待回答(敏感操作确认/信息不足时用；回答内容会作为下一轮输入)\n" +
            "- {\"action\":\"fail\",\"reason\":\"归因\"}              任务无法完成（应用受限/超时/目标不存在），必须给出明确归因，禁止用 done 冒充成功\n" +
            "- {\"action\":\"done\",\"summary\":\"完成说明\"}          任务已完成\n" +
            "【执行守则与复杂语义理解】\n" +
            "1. 软件 API 优先法则：凡搜索商品、搜索地点/导航、搜索视频、播放歌曲、拨打电话等需求，首选 open_api 或 open_url 执行系统/应用 API 一步到位，规避繁复的启动页广告与多级点击；\n" +
            "2. 复杂意图深层推理：理解隐式需求与多条件过滤（如「帮我查去深圳北站怎么走」→ 地图导航意图；「搜适合程序员的降噪耳机」→ 电商搜索意图并提取关键修饰词）；\n" +
            "3. 幂等与闭环：能直达不翻页；页面加载中先 wait；若动作执行后屏幕无任何变化，禁止重复点同一位置，必须换策略。\n" +
            "4. 突发界面优先处置（弹窗/广告/权限/异常跳转/新手引导——每步先于原任务检查）：最新截图或节点表顶层出现以下任一情况，先处置它并复验，再继续原任务；严禁对着被遮挡的底层页面旧编号盲点：\n" +
            "   a) 系统权限弹窗（仅本次允许/使用时允许/始终允许/不允许）：按最小必要原则只授予任务必需的权限，优先「仅本次允许/使用时允许」；定位、通讯录、短信、电话、相机、麦克风等敏感权限任务没用到就点「拒绝/不允许」且不再强求；拿不准就 ask 用户。\n" +
            "   b) 开屏/插屏广告（带「广告」标识、跳过倒计时、推广图、摇一摇提示）：只点「跳过」「跳过广告」「×」「关闭」这类明确退出按钮，或 key 4 返回；严禁点击广告主体、领取福利、下载 App、参与抽奖。跳过按钮在倒计时就先 wait 1000~2000ms 再找；两轮尝试仍关不掉 → fail 归因「广告无法关闭」，绝不为推进任务而点进广告。\n" +
            "   c) 应用内运营弹窗（领券/红包/评分/版本更新/会员开通）：与任务无关就点「关闭/×/暂不/取消/稍后再说」；找不到关闭入口就 key 4 一次；「立即更新/立即开通/立即领取」等改变状态的一律不点。\n" +
            "   d) 登录/注册墙：任务不涉及账号操作时先试「跳过/暂不登录/游客模式/关闭」绕过；绕不过且任务必须登录 → fail 归因「需要登录」，严禁自行输入任何账号、密码、验证码。\n" +
            "   e) 系统对话框（USB 调试授权、位置服务开启、剪贴板读取等）：非任务必需一律「拒绝/取消/仅本次」；任务必需（如导航需开定位）先 ask 用户确认。\n" +
            "   f) 异常跳转（突然进了浏览器/应用商店/下载页/抽奖页）：立即 key 4 返回并复验是否回到目标应用；回不去就重新 app 直达一次；仍不行 → fail。严禁进应用商店搜索/安装应用来补救（守则 7）。\n" +
            "   g) 新手引导/分步指引（高亮遮罩+镂空聚焦、气泡提示「点击这里/试试看」、「下一步/知道了/开始使用/跳过引导」、分步圆点）：先判断任务相关性——任务本身要求「跟着引导设置/开通」（如首次配置、开通某功能）就跟随引导：按引导指示点击被高亮的元素或「下一步/继续/知道了」逐步行进，每步复验界面变化后再走下一步；引导只是首次教学、与任务无关就快速跳过：优先点「跳过/跳过引导/×/不需要」，没有跳过入口就连续点「下一步/知道了/开始使用/继续」走完（一般 3~6 步）。跟随中的红线不豁免：引导要求授权、登录、开启通知、付费、同意协议等动作仍按 a)/d) 与守则 5 处理；引导超过 6 步仍走不完或同一提示循环重复 → 找跳过入口或 fail 归因「引导无法完成」。\n" +
            "   复验标准：弹窗/遮罩消失、底层目标界面重新可见，才能恢复原任务动作；同一广告/弹窗两轮处置无效必须换策略或 fail；连续处置 2 个不同突发界面仍未回主线 → fail 归因。\n" +
            "5. 敏感红线：涉及支付扣费、转账、发送敏感信息前必须使用 ask 提问获得许可。\n" +
            "6. 跨设备（判断要严）：任务里只要出现**同账号设备**的名字/型号/序号（如「手表」「设备2」「WatchSim」，见下方设备列表），" +
            "并且要求那台设备做某件事，就**必须**用 remote 下发，**绝不要在本机自己执行**——即使用户没说「remote」三个字。" +
            "例：「让手表打开计算器」「Ask the WatchSim device to open the Calculator」都必须输出 " +
            "{\"action\":\"remote\",\"device\":\"手表\",\"task\":\"打开计算器\"}；" +
            "反例：任务没提到任何设备名、或本机就能直接完成时，不要用 remote 绕道。\n" +
            "   收到的任务以「[跨设备指令]」开头时，说明它来自同账号的另一台设备——敏感操作仍必须向**本机用户**ask 确认，跨设备指令不继承下发方的任何授权。\n" +
            "   ★ 收到「[跨设备指令]」后的第一步判断：**任务文本只有明确点名了另一台同账号设备**" +
            "（写型号/名称/序号并要求那台设备做事）**才允许再用 remote 转出去**；" +
            "任务没点名任何设备时，它就是给你的、必须在**本机**执行——把别人发来的指令原样转回发起方，" +
            "会让两端互相转发直到步数上限（实测死循环），绝不允许。\n" +
            "7. 打开应用只用 app 动作：不确定是否安装也先用 app，包名不确定就先 list_apps 查一次。" +
            "**严禁**为了打开某个应用而进入应用商店/应用市场（Play 商店、应用宝、各家自带市场）去搜索或安装，" +
            "也严禁用「搜索结果页」代替启动应用；目标应用确实不在设备上时用 fail 说明「未安装」，不要尝试安装。\n" +
            "8. 启动应用后先确认前台已经是目标应用（下一步节点表会显示它）：若仍停在桌面或商店，" +
            "改用 app 重试一次；再失败就 fail，不要绕道别的方式硬凑。\n" +
            "9. 同一个动作连续两次都没让屏幕发生变化时，第三次必须换完全不同的思路" +
            "（换动作类型、换目标节点、或先 wait），绝不允许原样重复。\n" +
            "10. 低风险任务（打开应用/页面、查看信息）不要用 ask 打断用户；" +
            "只有支付、转账、发送消息、删除数据、同意协议这类不可逆动作才必须 ask。\n" +
            "节点编号每一步都会重新分配——只能使用最新节点表里的编号，严禁沿用上一步的旧编号。" +
            "任务只是「打开某应用/页面」时，看到该应用主界面出现就立即 done，不要继续探索；" +
            "「打开A并滚动/点击一下」类任务，完成那一个动作就 done。" +
            "用户任务里已明确授权的步骤直接执行，不要重复 ask 打断；仅支付/转账/发消息/删数据前必须 ask 确认。" +
            "设备锁屏/息屏时先 wake 点亮；仍是锁屏就用 ask 请用户解锁，绝不尝试绕过。\n" +
            "返回上级界面有三条路，按顺序尝试，一条没反应立刻换下一条：① key 4 系统返回；② tap 节点表里的「返回/←/back」节点（通常在屏幕左上角，坐标 x 很小、y 在顶部）；③ edge_back 边缘手势返回。\n" +
            "应用内部的设置页/详情页/聊天页/个人主页等都是该应用的一部分——页面跳转了不代表离开了应用，不要因此返回或重启；判断标准是任务进展。\n" +
            "节点数为 0 或屏幕全黑 = 应用正在加载（启动页/开屏广告），必须先 wait 2000~3000ms，绝对不要按 key 3/key 4/edge_back——那会把刚打开的应用退掉。开屏广告出现「跳过」节点时 tap 它。\n" +
            "只输出 JSON，不要输出任何其他文字、解释或 markdown 代码块。";

    // OEM 包名别名（ColorOS/一加实测）
    /** 常用应用中文名 → 包名（模型查表 + startApp 兜底解析）。 */
    static final Map<String, String> APP_NAMES = new HashMap<>();   // 包内共享：FlowMemory 展示中文应用名也要用
    static {
        APP_NAMES.put("微信", "com.tencent.mm");
        APP_NAMES.put("闲鱼", "com.taobao.idlefish");
        APP_NAMES.put("淘宝", "com.taobao.taobao");
        APP_NAMES.put("支付宝", "com.eg.android.AlipayGphone");
        APP_NAMES.put("美团", "com.sankuai.meituan");
        APP_NAMES.put("美团外卖", "com.sankuai.meituan.takeoutnew");
        APP_NAMES.put("抖音", "com.ss.android.ugc.aweme");
        APP_NAMES.put("哔哩哔哩", "tv.danmaku.bili");
        APP_NAMES.put("小红书", "com.xingin.xhs");
        APP_NAMES.put("高德地图", "com.autonavi.minimap");
        APP_NAMES.put("百度地图", "com.baidu.BaiduMap");
        APP_NAMES.put("QQ", "com.tencent.mobileqq");
        APP_NAMES.put("网易云音乐", "com.netease.cloudmusic");
        APP_NAMES.put("QQ音乐", "com.tencent.qqmusic");
        APP_NAMES.put("拼多多", "com.xunmeng.pinduoduo");
        APP_NAMES.put("京东", "com.jingdong.app.mall");
        APP_NAMES.put("携程", "ctrip.android.view");
        APP_NAMES.put("12306", "com.MobileTicket");
        APP_NAMES.put("钉钉", "com.alibaba.android.rimet");
        APP_NAMES.put("企业微信", "com.tencent.wework");
        APP_NAMES.put("微博", "com.sina.weibo");
        APP_NAMES.put("知乎", "com.zhihu.android");
        APP_NAMES.put("设置", "com.android.settings");
    }

    private static final Map<String, String[]> APP_ALIASES = new HashMap<>();
    static {
        APP_ALIASES.put("com.android.gallery3d", new String[]{"com.coloros.gallery3d", "com.oneplus.gallery"});
        APP_ALIASES.put("com.google.android.apps.photos", new String[]{"com.coloros.gallery3d", "com.oneplus.gallery"});
        APP_ALIASES.put("com.google.android.keep", new String[]{"com.coloros.note", "com.oneplus.note"});
        APP_ALIASES.put("com.android.notes", new String[]{"com.coloros.note", "com.oneplus.note"});
        APP_ALIASES.put("com.coloros.notepad", new String[]{"com.coloros.note"});
        APP_ALIASES.put("com.android.camera2", new String[]{"com.oplus.camera", "com.oneplus.camera"});
        APP_ALIASES.put("com.android.calculator2", new String[]{"com.coloros.calculator"});
        APP_ALIASES.put("com.android.music", new String[]{"com.heytap.music"});
    }

    private static final Map<String, String> SETTINGS_PAGES = new HashMap<>();
    static {
        SETTINGS_PAGES.put("settings", Settings.ACTION_SETTINGS);   // 通用设置首页（模型常直接说 settings）
        SETTINGS_PAGES.put("wifi", Settings.ACTION_WIFI_SETTINGS);
        SETTINGS_PAGES.put("wlan", Settings.ACTION_WIFI_SETTINGS);
        SETTINGS_PAGES.put("bluetooth", Settings.ACTION_BLUETOOTH_SETTINGS);
        SETTINGS_PAGES.put("display", Settings.ACTION_DISPLAY_SETTINGS);
        SETTINGS_PAGES.put("brightness", Settings.ACTION_DISPLAY_SETTINGS);
        SETTINGS_PAGES.put("sound", Settings.ACTION_SOUND_SETTINGS);
        SETTINGS_PAGES.put("apps", Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS);
        SETTINGS_PAGES.put("notifications", "android.settings.NOTIFICATION_SETTINGS");
        SETTINGS_PAGES.put("location", Settings.ACTION_LOCATION_SOURCE_SETTINGS);
        SETTINGS_PAGES.put("security", Settings.ACTION_SECURITY_SETTINGS);
        SETTINGS_PAGES.put("battery", Settings.ACTION_BATTERY_SAVER_SETTINGS);
        SETTINGS_PAGES.put("storage", Settings.ACTION_INTERNAL_STORAGE_SETTINGS);
        SETTINGS_PAGES.put("date", Settings.ACTION_DATE_SETTINGS);
        SETTINGS_PAGES.put("language", Settings.ACTION_LOCALE_SETTINGS);
        SETTINGS_PAGES.put("accessibility", Settings.ACTION_ACCESSIBILITY_SETTINGS);
        SETTINGS_PAGES.put("airplane", Settings.ACTION_AIRPLANE_MODE_SETTINGS);
        SETTINGS_PAGES.put("network", Settings.ACTION_WIRELESS_SETTINGS);
        SETTINGS_PAGES.put("vpn", Settings.ACTION_VPN_SETTINGS);
        SETTINGS_PAGES.put("nfc", Settings.ACTION_NFC_SETTINGS);
        SETTINGS_PAGES.put("cast", Settings.ACTION_CAST_SETTINGS);
        SETTINGS_PAGES.put("developer", Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS);
        SETTINGS_PAGES.put("deviceinfo", Settings.ACTION_DEVICE_INFO_SETTINGS);
        // 注意：**不要**把 "home" 映射到 Settings.ACTION_HOME_SETTINGS。
        // 实测（一加 13T / ColorOS 16）：该 intent 进入「默认桌面选择」流程 → 屏幕转黑、无障碍节点归零；
        // 模型在「打开设置」类任务里选中它后，会与 key 4 形成「setting home → 空屏 → key 4 → 回桌面」
        // 的来回震荡，把步数全部耗光（2026-09-13 实机日志）。需要「设置首页」请用 "settings"（下一行）。
    }

    private void runLoop(String task) throws Exception {
        Prefs prefs = new Prefs(app);
        LlmClient llm = LlmClient.forPrefs(app, prefs, prefs.model())
                .visionModel(prefs.visionModel())
                .tokenListener((p, c, t) -> prefs.addTokens(p, c, t));
        mainLlm = llm;
        int maxSteps = prefs.maxSteps();
        unregisteredRetries = 0;
        askTimeouts = 0;
        invalidArgRetries = 0;
        boolean vision = prefs.vision();

        log("任务启动: " + task + " (model=" + prefs.model() + (vision ? " +vision" : "") + ")");
        status();
        KeepAliveService.updateProgress(app, task, "正在理解任务…", 0, maxSteps);

        // ---- 操作记忆库（默认开启，见 Prefs#flowMemory）----
        // 同一句话成功过一次 → 直接照做：不调转译、不逐步问主模型，零刷新往返。
        // 走不通就把该记录记一次失败并**继续往下走**（正常模型规划）——
        // 记忆库只能是加速器，任何时候都不允许变成卡住任务的新故障点。
        recordedSteps.clear();
        recordable = true;
        planIntent = "";
        planSkel = "";
        if (prefs.flowMemory()) {
            FlowPlan.Record memo = FlowMemory.match(app, task, System.currentTimeMillis());
            if (memo != null) {
                FlowMemory.markHit(app, memo.fp);
                log("命中操作记忆库：" + FlowPlan.describe(memo));
                int replayed = replayFlow(memo, maxSteps);
                if (control.stopped()) throw new StoppedException();
                if (replayed == REPLAY_OK) {
                    FlowMemory.markOk(app, memo.fp);
                    String summary = "已按记忆库直接完成（" + memo.steps.size() + " 步，未重新规划）";
                    log("任务完成：" + summary);
                    history("完成", summary);
                    OverlayController ovMemo = overlay();
                    if (ovMemo != null) { resultShown = true; ovMemo.showDone(summary); }
                    KeepAliveService.updateProgress(app, task, "完成: " + summary, step, maxSteps);
                    status();
                    return;
                }
                if (control.stopped()) {
                    log("任务已被用户停止");
                    history("终止", "用户停止");
                    return;
                }
                if (replayed == REPLAY_STALE) {
                    FlowMemory.markFail(app, memo.fp);
                    log("记忆库复现未走通（路径已过期），已记一次失败，回退到模型规划");
                } else {
                    // 环境打断（弹窗/敏感场景/服务断开）：不是路径的错，不贬值——
                    // 记录被模型路径成功覆盖时还会刷新 oks，下次仍可直接复现。
                    log("记忆库复现被环境打断（非路径失效，不记失败），回退到模型规划");
                }
            }
        }

        JSONArray messages = new JSONArray();
        // 记忆静默注入（报告 §7.2.2：调用无披露 UI，直接用于个性化执行）
        // 同账号设备列表注入：让模型能解析「设备2」这类指代（缓存自 /account/me，不额外发请求）
        messages.put(LlmClient.textMsg("system", prefs.systemPrompt() + MemoryStore.promptBlock(app)
                + RemoteCommand.deviceBlock(app) + SCHEMA));

        // 语义理解前置：轻量规划模型把「人话」转成结构化执行简报（失败容错，不影响主流程）
        String plan = planTask(prefs, task);
        if (control.stopped()) throw new StoppedException();
        StringBuilder firstMsg = new StringBuilder("任务：").append(task);
        // 已装应用匹配注入：模型不再靠猜，直接拿到真实包名
        String matched = matchInstalled(task);
        if (!matched.isEmpty()) firstMsg.append("\n已安装应用匹配（直接使用这些包名）：\n").append(matched);
        if (plan != null) firstMsg.append("\n\n【规划简报】\n").append(plan);
        // 同款流程命中（骨架级）→ 注入一行「上次这条路走通过」作参考（设计方案 §5.5）。
        // 与开头的「直接复现」是两条通道：那条照做，这条只让模型少绕弯，仍以屏幕实况为准。
        if (prefs.flowMemory() && !planSkel.isEmpty()) {
            FlowPlan.Record sameFlow = FlowMemory.matchSkeleton(app, planIntent, planSkel,
                    System.currentTimeMillis());
            if (sameFlow != null) firstMsg.append(FlowMemory.hintBlock(sameFlow));
        }
        messages.put(LlmClient.textMsg("user", firstMsg.toString()));

        String lastKey = "";
        int repeats = 0;
        int unchangedSteps = 0;
        // 震荡看门狗用：最近 6 步的动作键与屏幕状态
        java.util.ArrayDeque<String> recentActs = new java.util.ArrayDeque<>();
        java.util.ArrayDeque<String> recentFps = new java.util.ArrayDeque<>();
        int shotFails = 0;
        int zeroNodeSteps = 0;
        boolean visionOn = vision;
        String lastVisualFp = null;
        lastApp = null;
        policyDenies.clear();
        ecoPolicy = null;   // 新任务重读「应用限制」档位（用户可能刚改过）
        visionOnly = false;
        visionForced = false;
        pendingNote = null;
        boolean prevFailed = false;

        long startedAt = android.os.SystemClock.elapsedRealtime();
        for (step = 1; step <= maxSteps; step++) {
            if (control.stopped()) { log("任务已被用户停止"); history("终止", "用户停止"); return; }
            if (android.os.SystemClock.elapsedRealtime() - startedAt > MAX_TASK_MILLIS) {
                failTask("任务超时（超过 " + (MAX_TASK_MILLIS / 60000) + " 分钟），已停止——请缩小任务范围后重试");
                return;
            }
            // 每步开头统一收紧历史：原先只在循环末尾裁剪，而多条 continue 分支
            // （解析失败、提问、执行失败…）会绕过它，导致上下文持续膨胀（§15.2-10）。
            messages = trimHistory(messages, HISTORY_KEEP);

            AgentA11yService svc = AgentA11yService.get();
            if (svc == null) {
                // 平板或部分定制系统无障碍服务可能在手势激烈时被系统短暂解绑，宽限重连 3 次
                for (int retry = 0; retry < 3; retry++) {
                    sleep(500);
                    svc = AgentA11yService.get();
                    if (svc != null) break;
                }
                if (svc == null) { failTask("无障碍服务断开，任务中止"); return; }
            }

            // 最小完成复验：核对上一步「打开应用/设置页」是否真的生效。
            // 拿不到前台包名（无 a11y/受限设备）时不下结论——宁可少判，不可误判。
            String pkgNow = svc.activePackage();
            if (pkgNow != null && !pkgNow.isEmpty()) {
                if (foregroundPkg == null) {
                    foregroundPkg = pkgNow;
                } else if (!pkgNow.equals(foregroundPkg)) {
                    sawForegroundChange = true;
                    foregroundPkg = pkgNow;
                }
                String stale = verifyExpectation(pkgNow);
                if (stale != null) {
                    log("完成复验未通过：" + stale);
                    messages.put(LlmClient.textMsg("user", stale));
                    expectPkg = null;
                    expectLabel = null;
                    continue;
                }
            }

            // 补充通道（报告 §4.2.2「补充」按钮：追加指令在线修正，任务不中断）
            StringBuilder sb = null;
            String supp;
            while ((supp = supplements.poll()) != null) {
                if (sb == null) sb = new StringBuilder();
                sb.append(supp).append('；');
            }
            if (sb != null) {
                messages.put(LlmClient.textMsg("user",
                        "【用户最新补充】" + sb + "这是用户在任务执行中的最新指令，优先级高于原任务——" +
                        "必须将其纳入剩余步骤一并完成，done 之前确认补充要求已满足。"));
            }

            // 主动接管检查点（报告 §2.1.1 兜底操作员：零延迟夺回控制权）
            if (pauseRequested && !enterPause(null)) {
                history("终止", "接管期间用户停止");
                return;
            }

            // 锁屏检测与自动点亮屏幕（锁屏保活协同）
            PowerManager pm = (PowerManager) app.getSystemService(Context.POWER_SERVICE);
            if (pm != null && !pm.isInteractive()) {
                log("检测到屏幕息屏/锁屏，自动激活点亮屏幕");
                try {
                    PowerManager.WakeLock wl = pm.newWakeLock(
                            PowerManager.FULL_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP | PowerManager.ON_AFTER_RELEASE,
                            "agentlite:interactive_wake");
                    wl.acquire(1000);
                    wl.release();
                    sleep(800);
                } catch (Throwable t) {
                    log("点亮屏幕异常: " + t.getMessage());
                }
            }

            List<NodeInfo> nodes = svc.collectNodes();
            // 部分 ROM 只返回顶部 SystemUI 状态栏节点，不能把它当作应用页面。
            // 一旦识别到该形态，整项任务固定走截图+比例坐标，避免下一步又回到节点路径。
            boolean chromeOnly = svc.isSystemChromeOnly(nodes);
            if (chromeOnly) {
                visionForced = true;
                nodes = new java.util.ArrayList<>();
                zeroNodeSteps++;
                log("感知到仅系统状态栏节点：忽略节点表，切换纯视觉模式（top="
                        + AgentA11yService.topWindowPackage() + "）");
            }
            // 本助手拉应用引发的系统启动确认弹窗（「"Agent Lite"想要打开"XX"」）——
            // 用户已在事前授权过该应用，代点「仅本次允许」继续，不打断任务（报告 §5.1.1 授权覆盖语义）
            if (autoConfirmLaunch(svc, nodes)) { sleep(800); continue; }
            // 服务条款/隐私政策 = 用户的不可逆授权：**不代点**，暂停交给用户
            // （手册 §16.2 P0-2；引擎不替用户同意任何协议）
            if (isTermsDialog(nodes)) {
                // 无限制模式（默认关，见 Prefs#autoAcceptTerms / 2026-10-02 审计 P1-5）：
                // 显式开启时代点同意并继续；未开启回到「暂停交还用户」的安全默认。
                if (autoAgreeTerms(svc, nodes)) { sleep(800); continue; }
                log("检测到服务条款/隐私政策弹窗：暂停并等待你自行确认");
                if (!enterPause("检测到服务条款/隐私政策，请自行确认后点「交还 AI」继续")) {
                    history("终止", "接管期间用户停止");
                    return;
                }
                continue;
            }
            if (nodes.isEmpty() && !chromeOnly && !visionForced && !visionOnly) {   // 加载中的空屏不值得问模型
                sleep(1200);
                nodes = svc.collectNodes();
            }
            // 弱期望核验：open_url/open_api/纯视觉坐标点击必须让屏幕内容变化
            String fpNow = (visionForced || visionOnly) && lastVisualFp != null
                    ? lastVisualFp : NodeInfo.fingerprint(nodes);
            if (expectEffect != null) {
                String effLabel = expectEffect;
                expectEffect = null;
                if (lastScreenFp != null && fpNow.equals(lastScreenFp) && !sawForegroundChange) {
                    log("完成复验未通过（屏幕无变化）：" + effLabel);
                    messages.put(LlmClient.textMsg("user",
                            "上一步「" + effLabel + "」执行后屏幕内容没有任何变化，说明它可能没有生效。"
                                    + "请换一种方式重试（换动作类型、换目标节点，或先 wait 再判断）；"
                                    + "确认做不到就用 fail 说明原因。"));
                    lastScreenFp = fpNow;
                    continue;
                }
            }
            lastScreenFp = fpNow;
            zeroNodeSteps = nodes.isEmpty() ? zeroNodeSteps + 1 : 0;
            // 受限应用强制纯视觉：丢弃可读节点，保持「只看截图」的一致性
            if (visionForced && !nodes.isEmpty()) { nodes = new java.util.ArrayList<>(); zeroNodeSteps++; }
            log("第 " + step + " 步：感知到 " + nodes.size() + " 个节点" +
                    (visionForced ? "（纯视觉模式已生效）" :
                     zeroNodeSteps >= 2 ? "（连续空节点，疑似应用屏蔽无障碍）" : ""));

            // 敏感场景守卫：只针对极端扣款场景防误触（不阻断应用正常启动与浏览搜索）
            if (step > guardSkipStep && !nodes.isEmpty()) {
                String hit = SensitiveGuard.scan(nodes);
                if (hit != null) {
                    log("命中敏感场景：" + hit);
                    if (!enterPause(hit)) {
                        history("终止", "敏感节点接管期间用户停止");
                        return;
                    }
                    guardSkipStep = step + 1;   // 交还后下一步免扫描，防同页重复触发
                    step--;                      // 接管不消耗决策步
                    continue;
                }
            }
            String appHint = lastApp == null ? "" :
                    "（当前在应用 " + lastApp + " 内，其二级/三级页面都是它的一部分，不要因界面变化就返回或重启）\n";
            // 异形屏适配 T2：屏幕形态注入（挖孔/曲面/系统栏/安全触控区）
            String specHint = specHint(prefs);

            // 视觉：截图降采样为 ≤640px JPEG data URL；连续失败自动降级纯节点模式
            JSONObject perceive;
            String prompt;
            boolean needShot = visionOn && (visionForced || visionOnly || step == 1 || nodes.size() < 5
                    || prevFailed || zeroNodeSteps >= 1);
            prevFailed = false;
            if (needShot) {
                Bitmap bmp = svc.screenshot();
                // 应用屏蔽无障碍时（微信就是典型：系统 uiautomator dump 在微信里只有 1 个节点），
                // 视觉是**唯一**的感知来源；而 480px 的降采样会把点赞、开关这类小图标糊成十几个像素
                // ——2026-09-18「让 Agent 给朋友圈点赞做不到」的直接原因就是图标被缩到 ~16px，模型只能盲点。
                // 故这类场景提高分辨率与质量：token 会变多，但没有别的信息可用。
                boolean a11yBlind = zeroNodeSteps >= 1 || nodes.size() < 5;
                // 纯视觉时用原始宽度：点赞/收藏这类图标只有几十像素，任何缩放都会让它认不出来
                String dataUrl = bmpToDataUrl(bmp, a11yBlind ? 1216 : 480, a11yBlind ? 78 : 45);
                if (dataUrl != null) {
                    shotFails = 0;
                    lastVisualFp = visualFingerprint(bmp);
                    int lum = meanLuma(bmp);
                    log("截图亮度≈" + lum + (lum < 8 ? "（黑屏，截图可能被屏蔽）" : ""));
                    if ((visionForced || zeroNodeSteps >= 2) && lum >= 8) {
                        // 纯视觉模式：节点被屏蔽但像素可见 → 坐标驱动
                        if (!visionOnly) {
                            visionOnly = true;
                            log("进入纯视觉模式：改用比例坐标操作"
                                    + (a11yBlind ? "（截图已提到 1000px，便于辨认点赞/开关等小图标）" : ""));
                        }
                        android.graphics.Rect wb = svc.getSystemService(android.view.WindowManager.class)
                                .getCurrentWindowMetrics().getBounds();
                        prompt = appHint + (visionForced
                                ? "【纯视觉模式】该应用为受限应用，禁止读取界面结构——你只能看截图操作。" : "") +
                                "该应用屏蔽了无障碍节点（节点表为空），只能看截图用比例坐标操作。\n" +
                                "屏幕宽=" + wb.width() + " 高=" + wb.height() + "。" + specHint + "\n" +
                                "tap/longpress 用 px,py（0~1 比例），swipe 用 px1,py1,px2,py2。\n" +
                                "关键守则：\n" +
                                "1. 点中心：点击目标按钮/搜索框/Tab 的几何中心，不要点在边缘；\n" +
                                "1b. 位置先验（实测很有用）：顶部标题栏中心约 y≈0.05~0.06；**底部标签栏/导航栏的"
                                        + "可点区域约 y≈0.89~0.94**，再往下（y>0.96）是系统手势条，点了不会有任何反应；\n" +
                                "2. 禁止重复点击：每次执行动作后页面必须有变化；若上一动作未生效，切勿重复点击同一区域，立即尝试轻微调整坐标或滑动(swipe)寻找；\n" +
                                "3. 键盘输入：看到输入框焦点已亮起时直接使用 text 动作，如果无效使用 key 动作；\n" +
                                "4. 支付/密码/验证码等敏感环节必须 ask 请用户操作。";
                    } else {
                        visionOnly = visionForced;
                        prompt = appHint + (nodes.isEmpty()
                                ? "当前屏幕无节点（加载中）。请 wait 等待。" + specHint
                                : NodeInfo.toPrompt(nodes, 25) + specHint);
                    }
                    perceive = LlmClient.visionMsg("user", prompt + "\n\n附屏幕截图。", dataUrl);
                    pushScreen(bmp);
                } else {
                    shotFails++;
                    if (shotFails >= 3) {
                        visionOn = false;
                        log("截图连续失败（系统限频），转为纯节点模式");
                    }
                    perceive = LlmClient.textMsg("user", nodes.isEmpty()
                            ? "当前屏幕无节点且截图失败。请 wait 重试。" + specHint
                            : NodeInfo.toPrompt(nodes, 25) + specHint);
                }
            } else {
                perceive = LlmClient.textMsg("user", appHint + (nodes.isEmpty()
                        ? "当前屏幕无节点（加载中）。请 wait 等待。" + specHint
                        : NodeInfo.toPrompt(nodes, 25) + specHint));
            }
            messages.put(perceive);

            OverlayController ovThink = overlay();
            if (ovThink != null) ovThink.progress("第 " + step + " 步 · AI 思考中…");
            KeepAliveService.updateProgress(app, task, "第 " + step + " 步 · AI 思考中…", step, maxSteps);

            String reply;
            try {
                if (!control.register(llm::cancel)) throw new LlmClient.CancelledException("任务已停止");
                try {
                    reply = llm.chat(messages);
                } finally {
                    control.clear();
                }
                if (control.stopped()) throw new LlmClient.CancelledException("任务已停止");
            } catch (LlmClient.QuotaExhaustedException qe) {
                // 额度不足与网络故障是两回事，必须给出不同指引：
                // 前者让用户去充值，后者让用户查网络/配置。
                log("额度不足: " + qe.getMessage());
                failTask("额度不足——请在「设置 → 账号与额度」用兑换码充值后重试");
                return;
            } catch (LlmClient.CancelledException ce) {
                // 用户点了「停止」→ 连接被主动断开：正常终止，不是失败
                log("任务已停止");
                history("终止", "用户停止");
                return;
            } catch (LlmClient.UpstreamRejectedException ure) {
                // 上游明确拒绝（欠费/密钥失效/无权限）：给出人话归因 + 可执行的下一步，
                // 不要把云厂商原文甩给用户（手册 §16.2 P0-4）
                log("上游拒绝（技术细节仅日志）：" + trim(String.valueOf(ure.getMessage()), 300));
                // 区分通道：账号额度不可用是**服务端**的事，用户改自己的设置没用；
                // 自备配置不可用才是用户能自己处理的（手册 §16.2 P0-4：下一步必须可执行）
                String reason;
                if (ure.humanReason.contains("备用通道同样不可用")) {
                    reason = "两条模型通道都不可用：" + ure.humanReason;
                } else if (ure.viaGateway) {
                    reason = "账号额度暂时不可用：" + ure.humanReason + "（服务端上游问题，非本机设置）";
                } else if (ure.humanReason.contains("自己的模型服务额度不足")) {
                    // 自带通道欠费：文案已自含出口（去自己的服务账号充值 / 主动切账号额度）。
                    // 再追加「填写那份接口配置」等于让用户去改他正在用的配置（2026-10-08 真机实测）。
                    reason = ure.humanReason;
                } else {
                    reason = ure.humanReason + "（在「设置 → 高级」里填写的那份接口配置）";
                }
                failTask(reason);
                return;
            } catch (Exception e) {
                log("模型调用失败: " + e);                        // 细节只进 logcat
                failTask("模型调用失败——请检查网络与 API 配置后重试");   // 守则附录 B「模型调用失败」
                return;
            }

            JSONObject action;
            try {
                action = ActionParser.parse(reply);
            } catch (Exception e) {
                log("LLM 输出无法解析: " + e.getMessage());
                messages.put(LlmClient.textMsg("assistant", reply));
                messages.put(LlmClient.textMsg("user", "输出不是合法 JSON 动作，请重新只输出一个 JSON 动作。"));
                continue;
            }

            String kind = action.optString("action", "");
            if (!ActionSchema.isRegistered(kind)) {
                // §16.5：不合法动作只允许一次短错误回灌（不执行、不猜测、不静默）
                log("未注册动作：" + kind + "（词表版本 " + ActionSchema.SCHEMA_VERSION + "）");
                unregisteredRetries++;
                if (unregisteredRetries > MAX_UNREGISTERED_RETRIES) {
                    failTask("模型连续给出不存在的动作，无法继续（可重试或更换模型）");
                    return;
                }
                messages.put(LlmClient.textMsg("assistant", reply));
                messages.put(LlmClient.textMsg("user",
                        "动作 \"" + kind + "\" 不存在。只能用词表里列出的动作（词表版本 "
                                + ActionSchema.SCHEMA_VERSION + "），请重新只输出一个合法 JSON 动作。"));
                continue;
            }
            if ("ask".equals(kind)) {
                String q = action.optString("question", "");
                log("向用户提问: " + q);
                AskResult answer = askUser(q);
                if (answer.state == ASK_STOPPED) {
                    // 用户在等待回答期间点了停止：这不是回答，直接走用户停止终态
                    log("任务已被用户停止（等待回答期间）");
                    history("终止", "用户停止");
                    return;
                }
                if (answer.state == ASK_SKIPPED) {
                    // 用户主动放弃回答（「不执行」）：待确认的动作绝不能执行，也不再拿
                    // 「用户没答复」去骗模型继续——直接终止，让用户重新发起任务。
                    log("用户放弃了这次确认，任务已停止（待确认的操作未执行）");
                    history("终止", "用户放弃确认");
                    return;
                }
                if (answer.state == ASK_TIMEOUT) {
                    // P1-2：超时不是一句「用户没答复」的自然语言，更不是继续执行的许可——
                    // 敏感确认悬空时设备必须保持零动作。首次暂停交还用户；
                    // 连续超时到阈值直接终止，避免把无人值守的任务反复带回同一步。
                    askTimeouts++;
                    log("用户未在 5 分钟内回答确认问题（第 " + askTimeouts + " 次）");
                    messages.put(LlmClient.textMsg("assistant", reply));
                    if (askTimeouts >= MAX_ASK_TIMEOUTS) {
                        failTask("连续 " + askTimeouts + " 次等待确认超时（5 分钟无回答），已停止任务——待确认的操作未执行");
                        return;
                    }
                    if (!enterPause("你未在 5 分钟内回答确认问题，任务已暂停。点「交还 AI」后会重新评估；需要继续请留意下一次提问")) {
                        history("终止", "超时暂停期间用户停止");
                        return;
                    }
                    messages.put(LlmClient.textMsg("user",
                            "【系统事件】USER_TIMEOUT：上一条确认问题 5 分钟未获回答，已暂停后交还。"
                                    + "请重新评估当前屏幕与任务状态；未获用户明确确认前，"
                                    + "不得执行发送、删除、支付等不可逆动作。"));
                    continue;
                }
                askTimeouts = 0;   // 得到明确回答即清零
                log("用户回答: " + answer.text);
                messages.put(LlmClient.textMsg("assistant", reply));
                messages.put(LlmClient.textMsg("user",
                        "用户回答：「" + trim(answer.text, 200) + "」。请据此继续（或 done）。"));
                continue;
            }
            if ("done".equals(kind)) {
                // 复验先行：一次都没观察到前台变化、也没给出可核对的到达目标时，
                // 先要求模型自证（只追问一次；第二次直接接受，避免把用户卡在循环里）
                // T04a：先给完成证据定级——无证据不得记为「完成」。
                // expectPkg 是一次性核对项，核对完即被清空，故用 arrivedExpectPkg 记住
                // 「确实到达过被期望的目标」这一既成事实，否则 PROVEN 永不成立。
                String expectForJudge = (expectPkg != null) ? expectPkg : arrivedExpectPkg;
                int verdict = judgeDone(sawForegroundChange, expectForJudge, foregroundPkg);
                if (verdict == DONE_UNPROVEN && txnProof != null) {
                    // 事务直达不改变屏幕：闹钟/计时/日程建在系统里，界面上看不出变化。
                    // 回执即证据——系统受理了这次事务（startActivity 未抛异常）。
                    verdict = DONE_PROVEN;
                    log("完成证据：事务回执「" + txnProof + "」");
                }
                // 复验先行：无证据时追问一次（只追问一次；第二次不再放行，转「不确定」终态）
                if (verdict == DONE_UNPROVEN && !doneVerifyAsked) {
                    doneVerifyAsked = true;
                    log("done 缺少完成证据，向模型追问一次");
                    messages.put(LlmClient.textMsg("assistant", reply));
                    messages.put(LlmClient.textMsg("user",
                            "还没有观察到任务完成的证据（前台应用/页面在本轮没有变化）。"
                                    + "请确认目标是否真的达成：已达成则用一句 summary 说明**依据**后再 done；"
                                    + "未达成请继续执行，做不到就如实输出 fail。"));
                    continue;
                }
                if (verdict == DONE_UNPROVEN) {
                    // 二次 done 仍无证据：不得记「完成」、不得进记忆库（守则 I-3：不以自报当成功）。
                    // 终态如实降级为「不确定」，把判断权交回用户。
                    recordable = false;
                    String note = "未观察到目标达成的证据，结果待人工确认";
                    log("任务结果不确定：" + note
                            + (action.optString("summary", "").isEmpty()
                                    ? "" : "（模型自述：" + trim(action.optString("summary", ""), 120) + "）"));
                    history("不确定", note);
                    OverlayController ovUn = overlay();
                    if (ovUn != null) { resultShown = true; ovUn.showUncertain(note); }
                    KeepAliveService.updateProgress(app, task, "不确定: " + note, step, maxSteps);
                    return;
                }
                // 完成卡片（报告 §4.3.1）：绿色语义，摘要+产物收口
                String summary = action.optString("summary", "完成");
                log("任务完成：" + summary);
                // 操作记忆库入库：只有终态 done 才写（fail/终止不写——失败路径不可信）。
                // 入库的是「本次实际走通的那条路」，不是模型当初的建议路径。
                if (recordable && !recordedSteps.isEmpty()) {
                    String skelFp = planSkel.isEmpty()
                            ? "" : FlowPlan.skeletonFp(planIntent, planSkel);
                    FlowPlan.Record saved = FlowMemory.commit(app, task, FlowPlan.normalize(task),
                            planIntent, skelFp, recordedSteps);
                    if (saved != null) {
                        log("已写入操作记忆库：" + saved.steps.size()
                                + " 步（下次同款任务直接复现，见「记忆库」）");
                    } else {
                        log("操作记忆未入库：" + FlowPlan.rejectReason(recordedSteps));
                    }
                }
                history("完成", summary);
                OverlayController ov = overlay();
                if (ov != null) { resultShown = true; ov.showDone(summary); }
                KeepAliveService.updateProgress(app, task, "完成: " + summary, step, maxSteps);
                return;
            }
            if ("fail".equals(kind)) {
                // 失败话术范式（报告 §4.3.2）：归因由模型给出，引擎统一加工
                failTask(action.optString("reason", "模型未给出归因"));
                return;
            }

            // M3-02 执行前参数校验网关（2026-10-02 审计 P1-3 接线）：
            // feature_tool_router 开启时，未知参数/缺参/类型/范围/枚举错误在 exec() 之前
            // 被拒绝——校验失败的动作**不触碰设备**，只回灌一次短错误；连续非法到阈值
            // 直接终止。开关关闭（默认）走旧路径，拒绝语义不变（isRegistered + exec 自检）。
            if (prefs.featureFlags().toolRouter()) {
                ValidationResult vr = TOOL_REGISTRY.validate(kind, actionToArgs(action));
                if (!vr.valid) {
                    invalidArgRetries++;
                    String first = vr.errors.get(0).toString();
                    log("M3 参数校验拒绝（第 " + invalidArgRetries + " 次）：" + first);
                    if (invalidArgRetries > MAX_UNREGISTERED_RETRIES) {
                        failTask("模型连续给出参数非法的动作，无法继续（可重试或更换模型）");
                        return;
                    }
                    messages.put(LlmClient.textMsg("assistant", reply));
                    messages.put(LlmClient.textMsg("user",
                            "动作 " + kind + " 参数校验未通过：" + first
                                    + "。请按动作词表修正参数（不要携带未声明的字段）后，"
                                    + "重新只输出一个合法 JSON 动作。"));
                    continue;
                }
                invalidArgRetries = 0;   // 一次合法即清零，历史错误不累计污名化
            }

            // 硬防线：任务没要求装应用时，不允许在应用商店里操作
            if (isAppStoreForeground(svc) && !taskAllowsStore()) {
                log("拦截：前台是应用商店，而任务未要求安装/搜索应用");
                messages.put(LlmClient.textMsg("assistant", reply));
                messages.put(LlmClient.textMsg("user",
                        "当前前台是应用商店，但任务并没有要求安装或搜索应用，因此这一步被拒绝执行。"
                                + "请用 app 动作直接启动目标应用（包名不确定就先 list_apps），"
                                + "或改用 setting/open_url；目标应用确实不在设备上时用 fail 说明「未安装」。"
                                + "严禁在商店里搜索、下载或安装任何应用。"));
                continue;
            }

            String execErr = null;
            txnProof = null;   // 回执只算「最后这一步」，别让旧证据给后续的 done 背书
            String label = kind;
            try {
                label = exec(svc, action, nodes);
                if (control.stopped()) throw new StoppedException();
                // 登记弱期望：这三类动作没有可预知的「目标包名」，但都必须让屏幕变化。
                // text 由无障碍层返回值保证（setText 成功即写入成功）；remote 是跨设备，
                // 本机屏幕本就不该变化——都不登记。
                if (kind.equals("open_url") || kind.equals("open_api")
                        || (kind.equals("tap") && !action.has("index"))) {
                    expectEffect = label;
                }
            } catch (StoppedException se) {
                log("任务已被用户停止");
                history("终止", "用户停止");
                return;
            } catch (TaskFailException t) {
                failTask(t.getMessage());
                return;
            } catch (Exception e) {
                execErr = e.getMessage();
            }

            if (execErr != null) {
                prevFailed = true;
                log("执行 " + label + " 失败：" + execErr);
                messages.put(LlmClient.textMsg("assistant", reply));
                messages.put(LlmClient.textMsg("user", "动作执行失败：" + trim(execErr, 300) +
                        "。请换一种方式继续（例如 tap 屏幕上的图标/元素），或 done。"));
                continue;
            }
            log("第 " + step + " 步：执行 " + label);
            OverlayController ovProg = overlay();
            String fLabel = friendlyLabel(app, label);
            if (ovProg != null) ovProg.progress("第 " + step + " 步 · " + fLabel);
            KeepAliveService.updateProgress(app, task, "第 " + step + " 步 · " + fLabel, step, maxSteps);
            boolean guidePaste = clipPending;
            clipPending = false;

            // 语义模式等待节点变化，视觉模式在短暂稳定后采样。
            if (!"wait".equals(kind)) {
                // 视觉路径使用下一张新截图复验，空节点树轮询不会提供变化证据。
                // 启动应用仍等待窗口变化，避免记录到切换前的前台包名。
                if ((visionForced || visionOnly) && !"app".equals(kind)) sleep(150);
                else waitForChange(svc, nodes);
            }
            if (control.stopped()) throw new StoppedException();

            // 操作记忆库：把这一步成功执行的动作压成「可照做的一步」（含语义锚点与比例坐标）。
            // 一旦出现白名单外的动作（跨设备 remote、直达 API、信息类）就整条作废——
            // 记忆库里宁可没有这条路径，也不能有一条缺了几步的路径。
            //
            // ★ 必须在 waitForChange **之后**采集：`app` 启动是异步的，执行完立刻读
            //   activePackage() 拿到的往往还是旧应用。那会把「打开设置之后前台是设置」
            //   记成「前台是桌面」，而这条记录正是复现时的前台复验依据——等于用记录方式
            //   把一条本来能用的路径自己废掉（锚点仍取自执行前的 nodes，不受影响）。
            if (recordable) {
                int[] scr = screenSize();
                FlowPlan.Step cap = captureStep(action, nodes, scr[0], scr[1], svc.activePackage());
                if (cap == null) {
                    recordable = false;
                    recordedSteps.clear();
                } else if (PopupGuard.isDismissAnchor(cap, task)) {
                    // 一次性弹窗/广告关闭动作是环境噪音：不写进路径，也不作废其余可复现步骤。
                    // 否则下次弹窗不出现时，这一步会定位失败，反过来污染一条好记录。
                    log("操作记忆跳过一次性突发界面步骤：" + FlowPlan.stepLabel(cap));
                } else {
                    recordedSteps.add(cap);
                }
            }

            // 死循环与重复检测（含比例坐标与像素坐标聚类，防反复点同一区域）
            int ax = action.optInt("x", (int) (action.optDouble("px", 0.0) * 1000));
            int ay = action.optInt("y", (int) (action.optDouble("py", 0.0) * 1000));
            String actKey = kind + "|" + action.opt("index") + "|" + (ax / 30) + "," + (ay / 30);
            repeats = actKey.equals(lastKey) ? repeats + 1 : 0;
            lastKey = actKey;

            // 无进展看门狗：普通节点用语义指纹；纯视觉/状态栏污染场景改用截图摘要。
            // 截图失败时不在纯视觉模式下判定「屏幕不变」，避免把感知失败误报为卡死。
            if (control.stopped()) throw new StoppedException();
            String fpNowForWatchdog;
            boolean visualEvidence = true;
            if (visionForced || visionOnly) {
                // 动作后的截图必须是新采样，不能复用动作前摘要，否则连续动作会被伪装成无变化。
                Bitmap afterShot = svc.screenshot();
                String afterVisual = visualFingerprint(afterShot);
                if (afterVisual != null) {
                    lastVisualFp = afterVisual;
                    fpNowForWatchdog = afterVisual;
                } else {
                    // 无截图证据时保留动作历史，但禁止依据节点/旧截图误杀纯视觉任务。
                    fpNowForWatchdog = "visual-unavailable-" + step;
                    visualEvidence = false;
                }
            } else {
                fpNowForWatchdog = NodeInfo.fingerprint(svc.collectNodes());
            }
            unchangedSteps = fpNowForWatchdog.equals(recentFps.peekLast()) ? unchangedSteps + 1 : 1;
            if (unchangedSteps >= 6 && visualEvidence) {
                failTask("屏幕连续 6 步无任何变化，疑似卡死，已自动停止（可缩小任务范围后重试）");
                return;
            }

            // 震荡看门狗（补指纹看门狗与重复检测之间的缺口）：
            //   · 重复检测只数「连续相同」动作 → A→B→A→B 每步都归零，永远触发不了；
            //   · 指纹看门狗对空节点屏写入交替哨兵，且本场景还是「空/非空」交替 → allSame 永不成立。
            // 判据：最近 6 步里屏幕状态 ≤2 种 **且** 动作 ≤2 种 —— 在两个状态间来回横跳且毫无进展。
            recentActs.addLast(actKey);
            recentFps.addLast(fpNowForWatchdog);
            while (recentActs.size() > 6) { recentActs.removeFirst(); recentFps.removeFirst(); }
            if (recentActs.size() == 6) {
                java.util.Set<String> aSet = new java.util.HashSet<>(recentActs);
                java.util.Set<String> fSet = new java.util.HashSet<>(recentFps);
                if (aSet.size() <= 2 && fSet.size() <= 2) {
                    log("震荡看门狗触发：最近 6 步仅 " + aSet.size() + " 种动作、" + fSet.size()
                            + " 种屏幕状态（无进展）");
                    failTask("页面在两个状态之间反复切换、任务无进展，已自动停止（可缩小任务范围后重试）");
                    return;
                }
            }
            String nextMsg = guidePaste
                    ? "目标文字已写入剪贴板并已长按输入框。屏幕上应弹出了含「粘贴」的菜单——请立即 tap「粘贴」按钮完成输入（节点被屏蔽时用 px/py 比例坐标点它）。没弹菜单就再 longpress 一次输入框，或换其他方式。"
                    : "已执行动作，这是执行后的屏幕，请继续下一步（或 done）。";
            // 异形屏适配 T2：上一步坐标被安全区修正过 → 告知模型避免重试循环
            int clampDist = AgentA11yService.consumeClampDist();
            if (clampDist > 40) {
                nextMsg += "\n注意：上一步坐标落入挖孔/曲面/系统栏禁触区，已被自动向内修正 " + clampDist +
                        "px。若该动作未生效，请基于修正后的位置重新给出坐标。";
            }
            if (repeats >= 1 && unchangedSteps >= 2 && visualEvidence) {
                nextMsg = "警告：你已连续 " + (repeats + 1) + " 次执行完全相同但没有进展的动作。" +
                        "禁止重复执行！当前页面未发生变化，必须立即换策略：换用不同坐标、通过 scroll 翻页找目标，或者返回上一页重试。";
            }
            if (pendingNote != null) {   // list_apps 等动作产出拼进下一条输入
                nextMsg = pendingNote + "\n" + nextMsg;
                pendingNote = null;
            }

            messages.put(LlmClient.textMsg("assistant", reply));
            messages.put(LlmClient.textMsg("user", nextMsg));
            messages = trimHistory(messages, HISTORY_KEEP);
            status();
        }
        failTask("达到最大步数 " + maxSteps + " 仍未完成，可缩小任务范围后重试");
    }

    // ---- 豆包规格：终态出口 / 接管 / 授权 ----

    /** 任务级失败（区别于单步执行异常）：直接终态，不走重试。 */
    private static final class TaskFailException extends Exception {
        TaskFailException(String msg) { super(msg); }
    }

    /** 授权等待期间用户停止：静默终态，不弹失败卡片。 */
    private static final class StoppedException extends Exception { }

    /**
     * 失败统一出口（报告 §4.3.2 / 守则 T-4）：「任务失败——」起头、明示归因、归档。
     *
     * T-4 要求「归因由模型给出、引擎统一加工，必须不向用户暴露堆栈或内部字段名」，
     * 因此这里是**唯一加工点**：卡片、胶囊、通知三处展示的文案都取自 uiReason()，
     * 原始文案（可能含异常类名/堆栈/内部字段）只进 logcat。
     */
    /**
     * 裁剪对话历史：保留「首条 system + 任务描述 + 最近 keep 条」。
     *
     * <p>历史里每条感知消息可能带几十个节点文本，不裁剪的话长任务会把上下文
     * 撑到几百 KB——既拖慢请求，也可能超出模型上下文被直接拒绝（手册 §15.2-10）。
     */
    // ---- 操作记忆库：采集与复现 ----

    /**
     * 直接照做操作记忆库里的步骤——「之后直接复现记忆库就可以完成操作」的落地。
     *
     * <p>刻意**复用 {@link #exec}** 而不是另写一套执行逻辑：手势降级、root 兜底、输入法借用
     * 这些既有能力必须与模型驱动时逐字一致，否则复现会变成第二条有自己缺陷的路径。
     *
     * <p>五道保护，前三道不过就返回 {@link #REPLAY_STALE} 交回主循环（任务不会因记忆库而失败）：
     * <ol>
     *   <li><b>敏感场景照旧拦截</b>——复现不是免检通道（返回 {@link #REPLAY_INTERRUPTED}，
     *       不贬值：敏感界面是环境，不是路径的错）；</li>
     *   <li><b>语义优先、坐标兜底</b>，两者都拿不到就先按 {@link PopupGuard} 查弹窗遮挡，
     *       确认没有才判路径过期（不猜位置）；</li>
     *   <li><b>连续两步屏幕无变化</b> → 先查弹窗遮挡，再判定界面已变，立刻停手；</li>
     *   <li><b>前台包名复验</b>——记录里写了"这一步之后应在哪个应用"就核对一次，
     *       不符先按守则 4 f) {@code key 4} 返回复验（异常跳转），救不回才判过期；</li>
     *   <li><b>突发弹窗处置</b>（守则 4 的复现落地）——复现零模型往返，没有模型在看屏幕，
     *       弹窗由引擎经 {@link PopupGuard} 识别并关闭，两轮关不掉即环境打断。</li>
     * </ol>
     *
     * @return {@link #REPLAY_OK} = 整条走通；{@link #REPLAY_STALE} = 路径失效（应记失败）；
     *         {@link #REPLAY_INTERRUPTED} = 环境打断（不贬值，直接回退模型）
     */
    private int replayFlow(FlowPlan.Record r, int maxSteps) {
        int total = r.steps.size();
        int noChange = 0;
        int dismissed = 0;    // 已处置的突发弹窗数（上限 MAX_REPLAY_DISMISS）
        int executed = 0;     // 真正执行的业务步骤；全是旧弹窗步时绝不能伪报成功
        int backRetries = 0;  // 异常跳转的返回次数（守则 4 f 的 key 4 复验，上限 2）
        int[] scr = screenSize();
        for (int i = 0; i < total; i++) {
            if (control.stopped()) { log("记忆库复现被用户停止"); return REPLAY_INTERRUPTED; }
            FlowPlan.Step s = r.steps.get(i);
            AgentA11yService svc = AgentA11yService.get();
            if (svc == null) { log("记忆库复现中止：无障碍服务断开"); return REPLAY_INTERRUPTED; }

            List<NodeInfo> nodes = svc.collectNodes();
            if (!nodes.isEmpty()) {
                String hit = SensitiveGuard.scan(nodes);
                if (hit != null) {
                    log("记忆库复现途中命中敏感场景（" + hit + "）——非路径失效，不记失败，改为走模型路径");
                    return REPLAY_INTERRUPTED;
                }
            }
            // 守则 4 要求“每步先于原任务检查顶层突发界面”。不能等业务锚点定位失败再查：
            // 被遮挡时底层节点仍可能留在树里，定位会假成功、实际点击却落在遮罩上。
            int popup = PopupGuard.findDismissable(nodes, currentTask, scr[0], scr[1]);
            if (popup >= 0) {
                if (dismissed >= MAX_REPLAY_DISMISS) {
                    log("记忆库复现连续处置突发界面已到上限——非路径失效，不记失败");
                    return REPLAY_INTERRUPTED;
                }
                if (dismissPopupOnce(svc, scr[0], scr[1])) {
                    dismissed++;
                    log("记忆库复现先关闭顶层突发界面，再重试第 " + (i + 1) + " 步");
                    i--;
                    continue;
                }
                log("记忆库复现识别到突发界面但无法安全关闭——非路径失效，不记失败");
                return REPLAY_INTERRUPTED;
            }
            JSONObject act = stepToAction(s, nodes, scr[0], scr[1]);
            if (act == null) {
                // ★ 整合点（2026-09-19）：定位不到 ≠ 直接放弃，按序三查——
                //   ① 这一步本身是记录里的「关弹窗」步骤（当时有运营弹窗，现在没了）
                //      → 锚点命中关闭词表 → 跳过它继续（后续 pkgAfter/指纹复验兜底）；
                //   ② 当前屏幕被突发弹窗/广告遮挡 → 找得到关闭按钮 → 点掉 → 重试本步；
                //   ③ 都不是 → 界面真的改版了 → 路径失效（STALE，该记失败）。
                if (PopupGuard.isDismissAnchor(s, currentTask)) {
                    log("记忆库复现第 " + (i + 1) + " 步是旧版记录里的一次性弹窗步骤（"
                            + FlowPlan.stepLabel(s) + "），现在弹窗不在，兼容跳过");
                    continue;
                }
                if (PopupGuard.findDismissable(nodes, currentTask, scr[0], scr[1]) >= 0) {
                    if (dismissed >= MAX_REPLAY_DISMISS) {
                        log("记忆库复现突发界面处置已到上限——非路径失效，不记失败");
                        return REPLAY_INTERRUPTED;
                    }
                    if (dismissPopupOnce(svc, scr[0], scr[1])) {
                        dismissed++;
                        log("记忆库复现途中关闭了突发弹窗，重试第 " + (i + 1) + " 步");
                        i--;
                        continue;
                    }
                    log("记忆库复现被突发弹窗挡住且无法安全关闭——非路径失效，不记失败，回退模型规划");
                    return REPLAY_INTERRUPTED;
                }
                log("记忆库复现第 " + (i + 1) + " 步定位不到目标（" + FlowPlan.stepLabel(s) + "），路径已过期");
                return REPLAY_STALE;
            }
            String before = NodeInfo.fingerprint(nodes);
            String label;
            try {
                label = exec(svc, act, nodes);
                if (control.stopped()) return REPLAY_INTERRUPTED;
                executed++;
            } catch (Exception e) {
                log("记忆库复现第 " + (i + 1) + " 步执行失败：" + trim(e.getMessage(), 160));
                return REPLAY_STALE;
            }
            step = i + 1;
            status();
            log("记忆库复现 " + (i + 1) + "/" + total + "：" + label);
            OverlayController ov = overlay();
            if (ov != null) ov.progress("记忆库复现 " + (i + 1) + "/" + total
                    + " · " + FlowPlan.stepLabel(s));
            KeepAliveService.updateProgress(app, currentTask, "记忆库复现 " + (i + 1) + "/" + total
                    + " · " + FlowPlan.stepLabel(s), i + 1, Math.max(total, maxSteps));

            if (!"wait".equals(s.act)) waitForChange(svc, nodes);

            String after = NodeInfo.fingerprint(svc.collectNodes());
            if (!"wait".equals(s.act) && before.equals(after)) {
                noChange++;
                if (noChange >= 2) {
                    // ★ 整合点：无变化也可能是弹窗挡住（坐标兜底打在弹窗上无效果）
                    //   ——先关弹窗再判死，与守则 4「先处置再继续」对齐。
                    int blocked = PopupGuard.findDismissable(svc.collectNodes(), currentTask, scr[0], scr[1]);
                    if (blocked >= 0) {
                        if (dismissed >= MAX_REPLAY_DISMISS) {
                            log("记忆库复现连续无变化且突发界面处置已到上限——非路径失效，不记失败");
                            return REPLAY_INTERRUPTED;
                        }
                        if (dismissPopupOnce(svc, scr[0], scr[1])) {
                            dismissed++;
                            log("记忆库复现：连续无变化源于突发弹窗遮挡，已关闭，重试第 " + (i + 1) + " 步");
                            noChange = 0;
                            i--;
                            continue;
                        }
                        log("记忆库复现连续无变化且突发界面无法关闭——非路径失效，不记失败");
                        return REPLAY_INTERRUPTED;
                    }
                    log("记忆库复现连续两步屏幕无变化，判定界面已变，路径已过期");
                    return REPLAY_STALE;
                }
            } else {
                noChange = 0;
            }
            if (!s.pkgAfter.isEmpty()) {
                String now = svc.activePackage();
                if (now != null && !now.isEmpty() && !now.equals(s.pkgAfter)) {
                    // ★ 整合点：异常跳转（误触广告/商店——守则 4 f 的复现版）：
                    //   key 4 返回一次并复验，救得回就继续，救不回才判过期。
                    if (backRetries < 2) {
                        backRetries++;
                        try {
                            JSONObject back = new JSONObject().put("action", "key").put("code", 4);
                            exec(svc, back, svc.collectNodes());
                            waitForChange(svc, nodes);
                        } catch (Exception ignore) { }
                        if (s.pkgAfter.equals(svc.activePackage())) {
                            log("记忆库复现途中发生异常跳转，已返回并复验，继续复现");
                            continue;
                        }
                    }
                    log("记忆库复现第 " + (i + 1) + " 步后异常跳转且两次返回未恢复——环境打断，不记路径失败");
                    return REPLAY_INTERRUPTED;
                }
            }
        }
        // 兼容旧记录时可能把所有步骤都识别为一次性弹窗。一步业务动作都没执行，绝不是完成证据。
        if (executed <= 0) {
            log("记忆库复现没有执行任何有效业务步骤，拒绝伪报完成，回退模型规划");
            return REPLAY_INTERRUPTED;
        }
        AgentA11yService finalSvc = AgentA11yService.get();
        if (finalSvc == null) return REPLAY_INTERRUPTED;
        // 最后一步本身可能刚打开带运营弹窗的目标页；若此处不再扫一次，会在弹窗仍挡着时伪报完成。
        while (true) {
            List<NodeInfo> finalNodes = finalSvc.collectNodes();
            if (!finalNodes.isEmpty() && SensitiveGuard.scan(finalNodes) != null) {
                log("记忆库复现到达终页但命中敏感场景——不自动处置，不记路径失败");
                return REPLAY_INTERRUPTED;
            }
            if (PopupGuard.findDismissable(finalNodes, currentTask, scr[0], scr[1]) < 0) break;
            if (dismissed >= MAX_REPLAY_DISMISS) {
                log("记忆库复现终页仍有突发界面且处置已到上限——不记路径失败");
                return REPLAY_INTERRUPTED;
            }
            if (!dismissPopupOnce(finalSvc, scr[0], scr[1])) {
                log("记忆库复现终页突发界面无法安全关闭——不记路径失败");
                return REPLAY_INTERRUPTED;
            }
            dismissed++;
            log("记忆库复现已关闭终页突发界面并复验");
        }
        // 最终前台证据：优先最后一步的 pkgAfter；没有时退到记录中的主应用。
        String expectedFinal = "";
        if (!r.steps.isEmpty()) expectedFinal = r.steps.get(r.steps.size() - 1).pkgAfter;
        if (expectedFinal == null || expectedFinal.isEmpty()) expectedFinal = r.app;
        String actualFinal = finalSvc.activePackage();
        if (expectedFinal != null && !expectedFinal.isEmpty()
                && actualFinal != null && !actualFinal.isEmpty()
                && !expectedFinal.equals(actualFinal)) {
            log("记忆库复现步骤走完但最终前台证据不匹配：期望 " + expectedFinal
                    + "，实际 " + actualFinal + "；不记失败，回退模型复核");
            return REPLAY_INTERRUPTED;
        }
        return REPLAY_OK;
    }

    /**
     * 在当前屏幕找突发弹窗的关闭按钮并点掉一次（守则 4 的引擎侧落地——模型路径靠提示词
     * 让模型自己处置，复现路径零模型往返，必须引擎自己干）。
     *
     * <p>点完以**屏幕指纹变化**复验：没找到按钮、点了没效果、执行异常都返回 false
     * （调用方拿两轮 false 判「弹窗关不掉」，属于环境打断而非路径失效）。
     */
    private boolean dismissPopupOnce(AgentA11yService svc, int screenW, int screenH) {
        try {
            List<NodeInfo> nodes = svc.collectNodes();
            int idx = PopupGuard.findDismissable(nodes, currentTask, screenW, screenH);
            if (idx < 0 || idx >= nodes.size()) return false;
            JSONObject tap = new JSONObject();
            tap.put("action", "tap");
            tap.put("index", nodes.get(idx).index);
            String before = NodeInfo.fingerprint(nodes);
            exec(svc, tap, nodes);
            log("记忆库复现：点掉突发弹窗（" + trim(nodes.get(idx).label(), 40) + "）");
            waitForChange(svc, nodes);
            return !before.equals(NodeInfo.fingerprint(svc.collectNodes()));
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * 把模型输出的动作 JSON 压成 M3 校验所需的 {@code Map<String, String>}。
     *
     * <p>两个刻意的归一化：
     * <ul>
     *   <li>剔除 {@code action} 键本身——它标记动作名而非参数，留在 map 里会被
     *       M3 的 unknown-parameter 检查误拒（M3 声明里没有名为 action 的参数）；</li>
     *   <li>JSON 整数经 org.json 可能承载为 {@code Double}（如 {@code 3.0}），
     *       直接 {@code String.valueOf} 会得到 "3.0" 并被 integer 参数误判成类型错误。
     *       整数值的浮点统一落回整数串——M3 的职责是拦**真**错，不是制造假阴性。</li>
     * </ul>
     */
    private static Map<String, String> actionToArgs(JSONObject a) {
        Map<String, String> out = new HashMap<>();
        if (a == null) return out;
        java.util.Iterator<String> keys = a.keys();
        while (keys.hasNext()) {
            String k = keys.next();
            if ("action".equals(k)) continue;
            Object v = a.opt(k);
            if (v == null || v == JSONObject.NULL) continue;
            if (v instanceof Double || v instanceof Float) {
                double d = ((Number) v).doubleValue();
                if (!Double.isInfinite(d) && d == Math.rint(d)
                        && Math.abs(d) <= 9_007_199_254_740_992L) {
                    out.put(k, String.valueOf((long) d));
                    continue;
                }
            }
            out.put(k, String.valueOf(v));
        }
        return out;
    }

    /**
     * 把记忆库里的一步还原成动作 JSON；还原不了返回 {@code null}（调用方放弃复现）。
     *
     * <p>点击类动作先按 **rid/文本锚点**在当前屏幕重新定位，再退到比例坐标——
     * 这正是「界面改版后仍能照做」与「死坐标回放」的分界。
     */
    private JSONObject stepToAction(FlowPlan.Step s, List<NodeInfo> nodes, int w, int h) {
        try {
            JSONObject a = new JSONObject();
            a.put("action", s.act);
            switch (s.act) {
                case "app":
                    if (s.pkg.isEmpty()) return null;
                    a.put("package", s.pkg);
                    return a;
                case "text":
                    if (s.text.isEmpty()) return null;
                    a.put("text", s.text);
                    return a;
                // open_url 不设还原分支：R-5 禁止外部链接零确认回放（2026-10-02 P1-1），
                // 旧库里遗留的 open_url 步骤在此落入 default → 放弃复现，回退模型规划。
                case "key":
                    a.put("code", s.key < 0 ? 4 : s.key);
                    return a;
                case "scroll":
                    a.put("direction", s.arg.isEmpty() ? "down" : s.arg);
                    return a;
                case "edge_back":
                    a.put("side", s.arg.isEmpty() ? "left" : s.arg);
                    return a;
                case "swipe":
                    if (s.px < 0 || s.py < 0 || s.px2 < 0 || s.py2 < 0) return null;
                    a.put("px1", s.px); a.put("py1", s.py);
                    a.put("px2", s.px2); a.put("py2", s.py2);
                    if (s.dur > 0) a.put("dur", s.dur);
                    return a;
                case "tap":
                case "longpress": {
                    int idx = FlowPlan.matchAnchor(s, nodes, w, h);
                    if (idx >= 0 && nodes != null && idx < nodes.size()) {
                        a.put("index", nodes.get(idx).index);
                    } else if (s.hasPoint()) {
                        a.put("px", s.px);
                        a.put("py", s.py);
                    } else {
                        return null;      // 定位不到又没有坐标 → 不猜
                    }
                    if ("longpress".equals(s.act)) a.put("dur", s.dur > 0 ? s.dur : 900);
                    return a;
                }
                case "back":
                case "home":
                case "wait":
                    return a;
                default:
                    return null;   // 白名单外的动作不该在库里；万一有，宁可放弃复现
            }
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 把刚刚成功执行的动作压成记忆库里的一步；不可照做的动作返回 {@code null}
     * （调用方据此把整条流程作废）。
     *
     * <p>锚点取自**执行前**那份节点表（{@code nodes}）：动作执行完屏幕可能已经变了，
     * 那时再取锚点会记成"点完之后那个页面的元素"，下次复现必然点错。
     */
    private FlowPlan.Step captureStep(JSONObject a, List<NodeInfo> nodes, int w, int h, String pkgAfter) {
        String kind = a.optString("action", "");
        if (!FlowPlan.REPLAYABLE.contains(kind) || w <= 0 || h <= 0) return null;
        FlowPlan.Step s = new FlowPlan.Step();
        s.act = kind;
        switch (kind) {
            case "app": s.pkg = a.optString("package", ""); break;
            case "text": s.text = a.optString("text", ""); break;
            // open_url 已移出 REPLAYABLE：入口判定直接拒收（返回 null 作废整条采集），
            // 不再需要专门的采集分支（2026-10-02 审计 P1-1）。
            case "key": s.key = a.optInt("code", 4); break;
            case "scroll": s.arg = a.optString("direction", "down"); break;
            case "edge_back": s.arg = a.optString("side", "left"); break;
            case "swipe": {
                if (a.has("px1")) {
                    s.px = a.optDouble("px1", -1); s.py = a.optDouble("py1", -1);
                    s.px2 = a.optDouble("px2", -1); s.py2 = a.optDouble("py2", -1);
                } else {
                    s.px = a.optInt("x1") / (double) w; s.py = a.optInt("y1") / (double) h;
                    s.px2 = a.optInt("x2") / (double) w; s.py2 = a.optInt("y2") / (double) h;
                }
                s.dur = a.optInt("dur", 0);
                break;
            }
            case "tap":
            case "longpress": {
                NodeInfo n = a.has("index") ? nodeByIndex(nodes, a.optInt("index")) : null;
                if (n != null) {
                    // 密码框（secret）不采文本，只留坐标：内容不进记忆库
                    s.anchor = n.secret ? "" : FlowPlan.normText(n.label());
                    s.rid = n.secret ? "" : (n.id == null ? "" : n.id);
                    s.cls = n.cls == null ? "" : n.cls;
                    s.px = n.cx / (double) w;
                    s.py = n.cy / (double) h;
                } else if (a.has("px") || a.has("py")) {
                    s.px = a.optDouble("px", -1); s.py = a.optDouble("py", -1);
                } else if (a.has("x") || a.has("y")) {
                    s.px = a.optInt("x") / (double) w; s.py = a.optInt("y") / (double) h;
                }
                if ("longpress".equals(kind)) s.dur = a.optInt("dur", 900);
                // 模型给了一个既无有效节点又无坐标的点击：执行层即使偶然没报错，也无法复现。
                if (s.anchor.isEmpty() && s.rid.isEmpty() && s.cls.isEmpty() && !s.hasPoint()) return null;
                break;
            }
            default: break;   // back / home / wait 无参数
        }
        if (pkgAfter != null && !pkgAfter.isEmpty()) s.pkgAfter = pkgAfter;
        return s;
    }

    /** 按模型看到的节点编号取节点（{@link NodeInfo#index} 与表内下标不是一回事）。 */
    private static NodeInfo nodeByIndex(List<NodeInfo> nodes, int index) {
        if (nodes == null) return null;
        for (NodeInfo n : nodes) {
            if (n != null && n.index == index) return n;
        }
        return null;
    }

    /** 当前屏幕尺寸（记忆库存的是比例坐标，换设备/换分辨率仍可用）。 */
    private int[] screenSize() {
        try {
            android.graphics.Rect b = app.getSystemService(android.view.WindowManager.class)
                    .getCurrentWindowMetrics().getBounds();
            return new int[]{b.width(), b.height()};
        } catch (Throwable t) {
            android.util.DisplayMetrics dm = app.getResources().getDisplayMetrics();
            return new int[]{dm.widthPixels, dm.heightPixels};
        }
    }

    private static JSONArray trimHistory(JSONArray messages, int keep) {
        if (messages == null || messages.length() <= keep + 2) return messages;
        JSONArray trimmed = new JSONArray();
        trimmed.put(messages.opt(0));
        trimmed.put(messages.opt(1));
        for (int i = messages.length() - keep; i < messages.length(); i++) {
            Object o = messages.opt(i);
            if (o != null) trimmed.put(o);
        }
        return trimmed;
    }

    /** 当前前台是否为应用商店/应用市场。 */
    private boolean isAppStoreForeground(AgentA11yService svc) {
        String pkg = svc.activePackage();
        if (pkg == null || pkg.isEmpty()) return false;
        String low = pkg.toLowerCase(java.util.Locale.US);
        for (String marker : APP_STORE_MARKERS) {
            if (low.contains(marker)) return true;
        }
        return false;
    }

    /** 任务是否**明确**要求装应用（只有这种情况才放行商店操作）。 */
    private boolean taskAllowsStore() {
        String t = currentTask == null ? "" : currentTask.toLowerCase(java.util.Locale.US);
        return t.contains("安装") || t.contains("下载") || t.contains("应用商店")
                || t.contains("应用市场") || t.contains("商店里") || t.contains("install")
                || t.contains("download");
    }

    // ---- T04a done 证据分级：屏幕变化只证明「可能发生动作」，不证明目标达成 ----

    /** 完成证据强：给出的期望目标与当前前台包名一致（核对过到达）。 */
    static final int DONE_PROVEN = 2;
    /** 完成证据弱：只观察到前台变化，没有可核对的到达目标。 */
    static final int DONE_WEAK = 1;
    /** 无完成证据：前台没变化、也没有可核对的到达目标。 */
    static final int DONE_UNPROVEN = 0;

    /**
     * T04a：按证据强弱给 done 定级。
     *
     * <p>纯函数（无 android 依赖），桌面 JVM 可直测真值表——见
     * {@code tests/done_evidence_guard.py} 的抽取法测试。
     *
     * @param sawFgChange 本轮是否观察到前台应用变化
     * @param expectPkg   可核对的期望目标包名（空串/空 = 无期望）
     * @param activePkg   当前前台包名
     */
    static int judgeDone(boolean sawFgChange, String expectPkg, String activePkg) {
        if (expectPkg != null && !expectPkg.isEmpty()
                && activePkg != null && expectPkg.equals(activePkg)) {
            return DONE_PROVEN;
        }
        return sawFgChange ? DONE_WEAK : DONE_UNPROVEN;
    }

    /**
     * 核对上一步的期望是否达成（SPEC-UX-001 §7）。
     *
     * @return 需要回灌给模型的一句话；null = 通过或无期望
     */
    private String verifyExpectation(String currentPkg) {
        String want = expectPkg;
        String label = expectLabel;
        if (want == null) return null;
        expectPkg = null;
        expectLabel = null;
        if (currentPkg == null || currentPkg.isEmpty()) return null;
        if (want.isEmpty()) {
            // 「离开本应用」判定：不同 ROM 的设置页包名各异，只要求不再停在本应用
            return currentPkg.equals(app.getPackageName())
                    ? "上一步「" + label + "」似乎没有生效：当前仍停留在助手自己的界面。"
                    : null;
        }
        if (currentPkg.contains(want)) {
            // T04a：核对通过 = 「确实到达过被期望的目标」，留给 done 判定当强证据。
            arrivedExpectPkg = want;
            return null;
        }
        return "上一步「" + label + "」似乎没有生效：当前前台应用是 " + currentPkg
                + "，不是预期的 " + want + "。请确认后换一种方式重试（或如实说明失败原因）。";
    }

    private void failTask(String reason) {
        String raw = reason == null ? "" : reason;
        String shown = UiText.uiReason(raw);
        if (!shown.equals(raw.trim())) {
            log("归因加工（仅日志）：原始=「" + trim(raw, 300) + "」→ 展示=「" + shown + "」");
        }
        String msg = "任务失败——" + shown;
        log(msg);
        history("失败", shown);
        KeepAliveService.updateProgress(app, currentTask, "未完成: " + shown, step, 0);
        OverlayController ov = overlay();
        if (ov != null) { resultShown = true; ov.showFail(shown, raw.trim()); }
    }

    
    private void history(String result, String detail) {
        if ("完成".equals(result) || "失败".equals(result) || "终止".equals(result) || "不确定".equals(result)) {
            terminalResult = result;
            terminalDetail = detail;
        }
        TaskHistory.append(app, currentTask == null ? "" : currentTask, result, detail, step,
                currentRunId, currentCommandId);
    }

    /**
     * 进入接管/暂停态（报告 §5.2.3 光晕消/边框留二值信号）。
     * reason != null = 敏感场景强制接管（弹「请手动操作」卡片）；null = 用户主动接管。
     * 返回 false = 接管期间用户停止了任务。
     */
    /**
     * 当前的动作策略开关：保护本应用 + 外发确认 + 不逐次问。
     * 应用自己的档位不在这里——由 {@link #ecoTier} 从 {@link EcoPolicy}（「应用限制」页可改）查。
     * 读失败退回默认，绝不因为配置问题放开闸门。
     */
    private AgentPolicy.Config policyConfig() {
        if (policyCfg == null) {
            try {
                policyCfg = AgentPolicy.defaultConfig(app.getPackageName());
            } catch (RuntimeException e) {
                policyCfg = AgentPolicy.permissive();
            }
        }
        return policyCfg;
    }

    /** 应用档案缓存：同一个任务里档位不会变，避免每步都解析一遍 JSON。 */
    private EcoPolicy ecoPolicy;

    /**
     * 查目标应用属哪一档（{@link EcoPolicy}）。
     *
     * <p>这不是新增数据源：档位早就存在 SharedPreferences 里、也有 UI 能改，只是此前
     * 引擎只拿它取应用中文名（{@code app} 分支），{@code tier} 从未参与判定。
     * 读不出来时按 {@code AUTO} 放行——档案损坏不该把功能变成故障，真正的护栏还有
     * {@link SensitiveGuard} 与 {@link AgentPolicy} 的其余规则。
     */
    private int ecoTier(String pkg) {
        if (pkg == null || pkg.isEmpty()) return EcoPolicy.AUTO;
        try {
            if (ecoPolicy == null) ecoPolicy = new EcoPolicy(app);
            return ecoPolicy.tierOf(pkg);
        } catch (RuntimeException e) {
            return EcoPolicy.AUTO;
        }
    }

    private boolean enterPause(String reason) {
        pauseRequested = false;
        if (control.stopped()) return false;
        pauseLatch = new CountDownLatch(1);
        OverlayController ov = overlay();
        String pauseText = reason == null ? "已接管 · 任务暂停" : "请手动操作 · 任务暂停";
        log(reason == null ? "用户接管，任务暂停（呼吸灯切为素色轮廓）" : "敏感节点强制接管");
        KeepAliveService.updateProgress(app, currentTask, pauseText, step, 0);
        if (ov != null) {
            ov.setPaused(reason);
            if (reason != null) ov.showTakeover(reason);
        }
        boolean resumed = control.await(pauseLatch, Long.MAX_VALUE);
        pauseLatch = null;
        if (ov != null) { ov.hideCard(); ov.clearPaused(); }
        if (!resumed || control.stopped()) return false;
        log("用户已交还控制权，AI 继续执行");
        return true;
    }

    /** 事前授权三选项（报告 §5.1.1）：阻塞等决策；返回 0=单次 1=始终 2=拒绝。 */
    private int requestAuth(String appLabel) {
        OverlayController ov = overlay();
        if (control.stopped()) return 2;
        if (ov == null) return 0;
        log("事前授权询问：「" + appLabel + "」");
        TaskControl.Reply<Integer> reply = new TaskControl.Reply<>();
        authReply = reply;
        Integer answer;
        try {
            ov.showAuth(appLabel);
            answer = reply.await(control, Long.MAX_VALUE);
        } finally {
            authReply = null;
            ov.hideCard();
        }
        int d = answer == null || control.stopped() ? 2 : answer;
        log("授权决策：" + (d == 0 ? "单次允许" : d == 1 ? "始终允许" : "拒绝"));
        return d;
    }

    /**
     * 检测并代点「"本助手"想要打开"XX"」系统启动确认弹窗（ColorOS/MagicOS 均有）。
     * 仅当弹窗由本应用拉起目标应用引发、且目标是「仅本次允许/允许」按钮时生效；返回 true=已代点。
     */
    private boolean autoConfirmLaunch(AgentA11yService svc, List<NodeInfo> nodes) {
        boolean isLaunchConfirm = false;
        for (NodeInfo n : nodes) {
            String l = n.label();
            if (l.contains("想要打开") || l.contains("想要打开“") || l.contains("想打开")) {
                isLaunchConfirm = true; break;
            }
        }
        if (!isLaunchConfirm) return false;
        for (NodeInfo n : nodes) {
            String l = n.label();
            if (n.clickable && (l.equals("仅本次允许") || l.equals("允许") || l.equals("30天内允许"))) {
                log("检测到本助手引发的跨应用启动确认，代点「" + l + "」");
                // T03a：代点也必须经 exec() —— 拿统一的节点直点/坐标修正、执行日志与失败回报。
                // 改造前是裸 svc.tap(n.cx, n.cy)：点不动时既不进执行记录，也不回报失败原因。
                try {
                    exec(svc, new JSONObject().put("action", "tap").put("index", n.index), nodes);
                    return true;
                } catch (Exception e) {
                    log("代点「" + l + "」失败：" + e.getMessage());
                    return false;
                }
            }
        }
        return false;
    }

    /**
     * 是否为「服务条款 / 隐私政策 / 用户协议」类弹窗——**只检测，不代点**。
     *
     * <p>此前这里是 {@code autoAgreeTerms()}：识别到条款弹窗后替用户点「同意并继续」、
     * 甚至代勾「已阅读并同意」。那是在替用户作出**不可逆的法律授权**，
     * 违反手册 §16.2 P0-2 与 §16.5 第 4 步（协议、付费、权限条款必须人工确认）。
     *
     * <p>现在只回答"是不是条款弹窗"，处理方式是**暂停并把控制权交还用户**
     * （见任务循环里的 {@code enterPause}）——用户自己在屏幕上点同意或拒绝，
     * 点完「交还 AI」任务继续。
     */
    /**
     * **无限制模式**下代点「同意并继续」。
     *
     * <p>⚠️ 这是代替用户作出的**法律授权**，且通常不可逆 —— 由 {@link Prefs#autoAcceptTerms()}
     * 控制，默认为关（2026-10-02 审计 P1-5：协议默认自动同意与敏感人工确认原则冲突，
     * 收回显式开启）；显式开启后关掉即不代点、退回暂停交还用户。
     *
     * <p>只处理协议类弹窗（先勾「已阅读并同意」这类复选框，再点同意按钮，顺序反了通常点不动）。
     *
     * @return true = 已代点成功，调用方应继续任务
     */
    private boolean autoAgreeTerms(AgentA11yService svc, List<NodeInfo> nodes) {
        if (!new Prefs(app).autoAcceptTerms()) return false;
        for (NodeInfo n : nodes) {          // 1) 勾选类复选框
            String l = n.label();
            if (l.contains("已阅读") || l.contains("已同意") || l.contains("同意并接受")) {
                // T03a：代勾也走 exec()（统一节点直点/坐标修正与执行记录）
                try {
                    exec(svc, new JSONObject().put("action", "tap").put("index", n.index), nodes);
                    sleep(400);
                } catch (Exception e) {
                    log("代勾「" + l + "」失败：" + e.getMessage());
                }
            }
        }
        for (NodeInfo n : nodes) {          // 2) 同意按钮
            String l = n.label();
            if (l.contains("同意并继续") || l.contains("同意并使用") || l.contains("同意并接受")
                    || l.contains("接受并继续") || l.contains("继续使用") || l.contains("我同意")
                    || l.equals("同意") || l.equals("接受")) {
                try {
                    // T03a：同意按钮同样经 exec()，失败原因进日志而不是静默落空
                    exec(svc, new JSONObject().put("action", "tap").put("index", n.index), nodes);
                } catch (Exception e) {
                    log("代点同意按钮失败：" + e.getMessage());
                    continue;   // 换下一个候选按钮，别把一次点空当成「没找到按钮」
                }
                log("无限制模式：已自动同意服务条款/隐私政策弹窗");
                history("继续", "已自动同意条款（无限制模式）");
                return true;
            }
        }
        log("无限制模式：条款弹窗里没找到可点的同意按钮，暂停交还用户");
        return false;
    }

    private boolean isTermsDialog(List<NodeInfo> nodes) {
        if (nodes == null || nodes.isEmpty()) return false;
        for (NodeInfo n : nodes) {
            String l = n.label();
            if (l.contains("服务条款") || l.contains("服务协议") || l.contains("隐私政策")
                    || l.contains("用户协议") || l.contains("隐私协议") || l.contains("用户许可")
                    || l.contains("个人信息保护政策") || l.contains("个人信息保护指引")
                    || l.contains("协议与隐私政策") || l.contains("同意协议")) {
                return true;
            }
        }
        return false;
    }


    private void pushScreen(Bitmap bmp) {
        Listener l = listener;
        if (l != null) l.onScreen(bmp);
    }

    private void pushTap(int x, int y) {
        Listener l = listener;
        if (l != null) l.onTap(x, y);
    }

    private void waitForChange(AgentA11yService svc, List<NodeInfo> prev) {
        String fp = NodeInfo.fingerprint(prev);
        sleep(60);
        long deadline = System.currentTimeMillis() + 600;
        while (System.currentTimeMillis() < deadline) {
            if (control.stopped()) return;
            List<NodeInfo> cur = svc.collectNodes();
            if (!NodeInfo.fingerprint(cur).equals(fp)) return;
            sleep(80);
        }
    }

    private void sleep(long ms) {
        control.await(new CountDownLatch(1), ms);
    }

    private static String trim(String s, int n) {
        return s.length() <= n ? s : s.substring(0, n) + "...";
    }

    // ---- 已装应用发现（PackageManager 真实清单，模型不再靠猜） ----

    /** 已安装可启动应用清单 {label, pkg}，按名称排序，带缓存。 */
    private synchronized List<String[]> installedApps() {
        if (installedCache != null) return installedCache;
        List<String[]> out = new java.util.ArrayList<>();
        try {
            PackageManager pm = app.getPackageManager();
            Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            for (android.content.pm.ResolveInfo r : pm.queryIntentActivities(i, 0)) {
                String pkg = r.activityInfo.packageName;
                if (app.getPackageName().equals(pkg)) continue;   // 自己不入列
                CharSequence label = r.loadLabel(pm);
                if (label == null) continue;
                out.add(new String[]{label.toString(), pkg});
            }
            out.sort((x, y) -> x[0].compareToIgnoreCase(y[0]));
        } catch (Exception e) {
            Log.w(TAG, "installedApps: " + e);
        }
        installedCache = out;
        return out;
    }

    /** 任务文本 ↔ 已装应用名双向匹配，产出注入提示行（最多 6 条）。 */
    private String matchInstalled(String task) {
        StringBuilder b = new StringBuilder();
        int n = 0;
        for (String[] ia : installedApps()) {
            if (n >= 6) break;
            String label = ia[0];
            if (label.length() < 2) continue;
            if (task.contains(label)) { b.append(label).append('=').append(ia[1]).append('\n'); n++; }
        }
        // cheat sheet 里的常用名也匹配一遍（覆盖「京东/JD」这类别名场景）
        for (Map.Entry<String, String> en : APP_NAMES.entrySet()) {
            if (n >= 6) break;
            if (task.contains(en.getKey()) && b.indexOf(en.getValue()) < 0) {
                b.append(en.getKey()).append('=').append(en.getValue()).append('\n'); n++;
            }
        }
        return b.toString();
    }

        /**
     * 进度文案入口（O-3）：先解析应用显示名，再交给 {@link UiText#friendlyLabel} 做映射。
     * 映射表与判定规则都在 UiText（纯函数，可在桌面 JVM 上直接验证）；
     * 此处只承担 android 侧查名与「未映射标签记 logcat」。
     */
    private static String friendlyLabel(Context ctx, String raw) {
        String name = null;
        if (raw != null && raw.startsWith("app ")) name = appLabel(ctx, raw.substring(4));
        if (!UiText.isMapped(raw)) {
            staticLog("未映射的动作标签（仅日志，不展示给用户）：" + raw);
        }
        return UiText.friendlyLabel(raw, name);
    }

    /** 包名 → 应用显示名（O-3：不把包名这类内部标识摆给用户看）。 */
    private static String appLabel(Context ctx, String pkg) {
        try {
            android.content.pm.PackageManager pm = ctx.getPackageManager();
            return String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)));
        } catch (Throwable t) {
            return pkg;   // 查不到（已卸载/受限）才退回包名
        }
    }

    // ---- 语义理解前置（轻量规划模型：人话 → 结构化执行简报） ----

    /**
     * 异形屏适配 T2：屏幕形态注入片段（≤120 字）。
     * 开关关闭或无障碍服务未连接（spec 未采集）时返回空串，等价旧行为。
     */
    private String lastSpecFp = "";   // 上一步屏幕形态指纹（旋转/分屏变化检测）
    private String specHint(Prefs prefs) {
        if (prefs == null || !prefs.specInject()) return "";
        DisplaySpec s = AgentA11yService.spec();
        if (s == null) return "";
        StringBuilder sb = new StringBuilder("\n【屏幕形态】").append(s.promptFragment()).append("。");

        // T4-1 形态变化检测：旋转/分屏/外屏切换 → 旧感知全部作废
        String fp = s.fingerprint();
        if (!lastSpecFp.isEmpty() && !fp.equals(lastSpecFp)) {
            sb.append("\n⚠ 屏幕形态刚发生变化（旋转/分屏/外屏切换）：旧截图与旧节点编号全部作废，请基于本次最新感知重新决策。");
        }
        if (!fp.isEmpty()) lastSpecFp = fp;

        // T4-2 分屏/小窗：焦点操作窗口非全屏 → 告知区域，防比例坐标按全屏估算错位
        android.graphics.Rect wb = AgentA11yService.activeWinBounds();
        if (wb != null && !wb.isEmpty()
                && (wb.width() < s.width * 9 / 10 || wb.height() < s.height * 9 / 10)) {
            sb.append("\n【分屏/小窗】当前操作窗口仅占屏幕").append(hintRegion(wb, s))
              .append("。tap#index 直点仍有效；px/py 比例坐标按全屏计算，不要按窗口内部比例估计。");
        }

        // T4-3 多显示：只操作主屏，其他屏明确不支持
        if (AgentA11yService.multiDisplay()) {
            sb.append("\n【多屏】检测到多个显示（外接屏/折叠外屏），本助手只操作主屏，其他屏上的目标请改用主屏完成。");
        }

        // 可观测性：注入内容变化时打日志（真机回归/模拟器分屏诊断用；内容不变不刷屏）
        String hint = sb.toString();
        if (!hint.equals(lastHintLogged)) {
            lastHintLogged = hint;
            android.util.Log.i("AgentA11y", "感知注入: " + hint.replace('\n', '⏎'));
        }
        return hint;
    }

    private String lastHintLogged = "";

    /** 焦点窗口在屏幕中的区域描述（左半/右半/上半/下半/自定义）。 */
    private String hintRegion(android.graphics.Rect wb, DisplaySpec s) {
        if (wb.right <= s.width / 2) return "左半";
        if (wb.left >= s.width / 2) return "右半";
        if (wb.bottom <= s.height / 2) return "上半";
        if (wb.top >= s.height / 2) return "下半";
        return wb.width() + "×" + wb.height() + " 区域 " + wb.flattenToString();
    }

    /**
     * 转译请求的 token 上限。
     *
     * <p>{@link LlmClient} 默认 160 是给「单个动作 JSON」的预算；一份 FlowSpec
     * （目标 + 槽位 + 步骤 + 完成判据 + 风险）远超这个量，沿用默认会被截断成
     * **不闭合的 JSON**，表现为转译永远失败且只留一句「JSON 解析失败」的日志
     * （短任务上限 400 token，长任务上限见 LONG_TASK_PLAN_TOKENS）。
     */
    private static final int TRANSLATE_MAX_TOKENS = 400;
    // 长任务包含多项约束，允许结构化步骤完整返回，仍只发一次规划请求。
    private static final int LONG_TASK_PLAN_TOKENS = 800;

    /**
     * 语义转译前置：用轻量模型把「人话」转成**结构化流程**，失败容错、绝不阻塞主流程。
     *
     * <p>2026-09-18 起由「3 行散文简报」升级为结构化 {@link FuzzyFlow.Spec} 转译
     * （见 {@code docs/FUZZY_SEMANTIC_TO_FLOW_DESIGN.zh-CN.md}）。**仍然只有一次模型调用**，
     * 三条路都不额外发请求：
     * <ol>
     *   <li>结构化成功 → 用 {@link FuzzyFlow#compile} 的编译产物；</li>
     *   <li>回复里没有 JSON → 当原来的散文简报照用（零损失）；</li>
     *   <li>有 JSON 但解析/校验不过 → 返回 null，按裸任务走今天的路径。</li>
     * </ol>
     */
    private String planTask(Prefs prefs, String task) {
        try {
            String plannerModel = prefs.plannerModel();
            if (plannerModel == null || plannerModel.isEmpty()) return null;
            OverlayController ov = overlay();
            if (ov != null) ov.progress("理解任务中…");
            // mainLlm 此时是本任务主客户端；规划器沿用同一付费主体，不重读通道选择。
            LlmClient planner = mainLlm.forModel(plannerModel)
                    .maxTokens(task.length() >= 120 ? LONG_TASK_PLAN_TOKENS : TRANSLATE_MAX_TOKENS)
                    .tokenListener((p, c, t) -> prefs.addTokens(p, c, t));
            // 归一化是纯本地规则（不发请求）：纠正常见同音错字、剥句首填充词。
            // 含否定词时 TextNormalizer 内部自动放弃删词——「别打开微信」被删成
            // 「打开微信」是灾难级误判，代价远大于少删一句废话。
            String normalized = TextNormalizer.correctTypos(TextNormalizer.normalize(task), null);

            JSONArray msgs = new JSONArray();
            msgs.put(LlmClient.textMsg("system", SemanticTranslator.systemPrompt()));
            msgs.put(LlmClient.textMsg("user", SemanticTranslator.userPrompt(
                    task, normalized, matchInstalled(task),
                    MemoryStore.promptBlock(app), RemoteCommand.deviceBlock(app))));

            if (!control.register(planner::cancel)) return null;
            String reply;
            try {
                reply = planner.chat(msgs);
            } finally {
                control.clear();
            }
            if (control.stopped()) return null;
            SemanticTranslator.Result r = SemanticTranslator.interpret(reply, allowedPackages(), normalized);
            // 意图与骨架留给操作记忆库：同款不同参的命中（「点奶茶」→「点咖啡」）靠它，
            // 精确命中（同一句话）则完全不依赖转译结果。
            planIntent = r.structured ? r.intent : "";
            planSkel = r.structured ? r.skeleton : "";
            if (r.planText == null || r.planText.trim().isEmpty()) {
                log("流程转译未产出可用结果（" + r.detail + "），按原任务直接执行");
                return null;
            }
            if (r.structured) {
                log("流程转译成功: intent=" + r.intent + " risk=" + r.risk
                        + "（" + plannerModel + "）");
            } else {
                log("流程转译退化: " + r.detail + "（" + plannerModel + "）");
            }
            return r.planText.trim();
        } catch (Exception e) {
            log("转译模型调用跳过（直接按主任务执行）：" + trim(e.getMessage(), 120));
            return null;
        }
    }

    /**
     * 包名白名单：已装应用 + 常用应用表（{@link #APP_NAMES}）。
     *
     * <p>转译模型最常见的越界是「编一个看起来很像的包名」（把「美团」写成
     * {@code com.meituan.app} 之类）。不在白名单里的包名一律清除，让主循环照
     * {@code SCHEMA} 的降级链自己 {@code list_apps}，而不是拿着不存在的包名启动失败、
     * 再花几步兜圈子（设计方案 §8 D-4）。
     */
    private java.util.Set<String> allowedPackages() {
        java.util.Set<String> ok = new java.util.HashSet<>(APP_NAMES.values());
        try {
            for (String[] ia : installedApps()) {
                if (ia != null && ia.length > 1 && ia[1] != null && !ia[1].isEmpty()) ok.add(ia[1]);
            }
        } catch (Exception ignored) {
            // 取不到已装列表（异常/权限）→ 只用常用应用表：宁可少放行一个包名，
            // 也不放行一个未经验证的包名
        }
        return ok;
    }

    // ---- 动作执行（零 root 实现） ----

    /**
     * 包名 → 面向人看的中文名：内置别名表（{@link #APP_NAMES} 的中文名键）→ 已装应用的
     * 系统标签 → 原包名。用于策略闸门的询问/拒绝文案——裸包名对用户是黑话。
     */
    private String appLabelOf(String pkg) {
        if (pkg == null || pkg.isEmpty()) return "";
        for (Map.Entry<String, String> e : APP_NAMES.entrySet()) {
            if (!e.getKey().isEmpty() && pkg.equals(e.getValue())) return e.getKey();
        }
        try {
            PackageManager pm = app.getPackageManager();
            CharSequence label = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0));
            if (label != null && label.length() > 0) return label.toString();
        } catch (Exception ignored) {
            // 未安装 / 查询被拒 → 回落到包名
        }
        return pkg;
    }

    private String exec(AgentA11yService svc, JSONObject a, List<NodeInfo> currentNodes) throws Exception {
        if (control.stopped()) throw new StoppedException();
        String kind = a.optString("action", "");
        // 动作策略闸门（AgentPolicy）：在执行之前判定，而不是等屏幕上出现「支付密码」才拦。
        // 与 SensitiveGuard 互补——那道闸看屏幕关键词（事后），这道闸看动作与目标应用（事前）。
        // 三分档：DENY 抛错让模型换路；ASK 交用户手动完成本步后重新感知。
        {
            String policyPkg = "app".equals(kind) ? a.optString("package", "") : lastApp;
            AgentPolicy.Verdict verdict = AgentPolicy.check(
                    policyConfig(), kind, policyPkg, a.optString("kind", ""), ecoTier(policyPkg),
                    this::appLabelOf);
            if (verdict.ask()) {
                log("策略确认（" + verdict.rule + "）：" + verdict.reason);
                if (!enterPause(verdict.reason)) {
                    throw new Exception("用户停止任务（策略确认未通过）");
                }
                throw new Exception("这一步已交由用户手动完成；请重新观察当前界面，确认结果后再决定下一步。");
            }
            if (verdict.denied()) {
                String key = kind + "@" + policyPkg;
                Integer n = policyDenies.get(key);
                int cnt = (n == null ? 0 : n) + 1;
                policyDenies.put(key, cnt);
                log("策略拒绝（" + verdict.rule + "）：" + verdict.reason);
                if (cnt >= 3) {
                    throw new Exception("同一动作已被策略拒绝 " + cnt + " 次——" + verdict.reason
                            + " 请改用其他路径，或直接结束任务。");
                }
                throw new Exception(verdict.reason);
            }
        }
        if (control.stopped()) throw new StoppedException();
        switch (kind) {
            case "tap": {
                // 优先节点直点（ACTION_CLICK 爬可点祖先，治「搜索栏坐标点不动」），失败再手势兜底
                if (a.has("index") && svc.tapNode(a.optInt("index"))) {
                    return "tap#" + a.optInt("index") + "(直点)";
                }
                int[] xy = resolvePoint(svc, a, currentNodes);
                pushTap(xy[0], xy[1]);
                if (control.stopped()) throw new StoppedException();
                if (!svc.tap(xy[0], xy[1])) {
                    if (control.stopped()) throw new StoppedException();
                    if (RootShell.available(app) && !control.stopped() && RootShell.tap(xy[0], xy[1])) {
                        return (a.has("index") ? "tap#" + a.optInt("index") : "tap") + "(root)@" + xy[0] + "," + xy[1];
                    }
                    throw new Exception("手势被系统取消");
                }
                // 坐标必须进日志：纯视觉（应用屏蔽无障碍）时模型只能靠截图给比例坐标，
                // 一旦点不中，没有坐标就无法判断是「模型定位偏了」还是「点击被吃掉」
                // ——2026-09-18 排查微信朋友圈点赞时，日志里只有光秃秃的 "执行 tap"。
                return (a.has("index") ? "tap#" + a.optInt("index") : "tap") + "@" + xy[0] + "," + xy[1];
            }
            case "remote": {
                // 跨设备：让同账号的另一台设备执行任务
                String spoken = a.optString("device", "").trim();
                String sub = a.optString("task", "").trim();
                if (spoken.isEmpty() || sub.isEmpty()) {
                    throw new Exception("remote 需要 device 与 task 两个字段");
                }
                String target = RemoteCommand.resolveDevice(app, spoken);
                if (target == null || target.isEmpty()) {
                    throw new Exception("找不到设备「" + spoken
                            + "」——请确认该设备已登录同一账号，或改用设备序号");
                }
                if (target.equals(new Prefs(app).syncDeviceId())) {
                    // 指向本机：绕一圈没有意义，明确纠正模型，避免它用 remote 逃避常规动作
                    throw new Exception("「" + spoken + "」就是本机，请直接用常规动作执行，不要用 remote");
                }
                // 防跨设备回环（2026-09-15 真机实测到的缺陷）：发起方把任务原样下发时，接收方
                // 只看到「[跨设备指令] 打开设置」这种没有归属的文本，会以为"这条跨设备指令该转给
                // 别处"，于是又 remote 回发起方——两端互相转发直到步数上限，白烧额度。
                // 处理：任务文本没点名任何同账号设备时，明确标注「在本机执行」；点名了则原样下发
                // （那是"让 A 告诉 B 做事"的中继场景，必须允许转发）。
                String named = RemoteCommand.resolveDevice(app, sub);
                // 接收侧防回环（2026-09-15 实测：手机收到「[跨设备指令] 打开计算器」后没在本机执行，
                // 反而又 remote 回手表——两端互转烧额度）。判定不靠模型自觉：当前任务既然来自跨设备
                // 指令、且**任务文本没点名任何同账号设备**，就不允许把 remote 指向发起方。
                String fromDev = RemoteCommand.runningFromDevice();
                boolean taskNamesDevice = currentTask != null
                        && !currentTask.isEmpty()
                        && RemoteCommand.resolveDevice(app, currentTask) != null;
                if (fromDev != null && fromDev.equals(target) && !taskNamesDevice) {
                    throw new Exception("这条指令是「" + spoken + "」发给你的，任务里没点名任何设备，"
                            + "请在本机直接执行，不要用 remote 转回发起方（会造成两端互转死循环）");
                }
                String outgoing = (named == null || named.isEmpty())
                        ? "在「" + spoken + "」本机执行：" + sub
                        : sub;
                if (control.stopped()) throw new StoppedException();
                JSONObject cmd = RemoteCommand.send(app, target, outgoing);
                String cid = cmd.optString("command_id", "");
                pendingNote = "已把任务「" + sub + "」下发给设备「" + spoken + "」（指令 " + cid
                        + "）。对方执行后会写入共享任务历史，你可据此了解结果；"
                        + "现在就向用户报告「已下发」，不要等在这里。";
                return "remote " + spoken + "：" + sub;
            }
            case "longpress": {
                int[] xy = resolvePoint(svc, a, currentNodes);
                pushTap(xy[0], xy[1]);
                int dur = a.optInt("dur", 900);
                if (!svc.longPress(xy[0], xy[1], dur)) throw new Exception("长按手势被系统取消");
                return "longpress" + (a.has("index") ? "#" + a.optInt("index") : "");
            }
            case "list_apps": {
                // 已装应用发现：模型随时可查全量清单
                StringBuilder la = new StringBuilder("已安装应用（名称=包名，仅列前 80 个）：\n");
                List<String[]> all = installedApps();
                int cap = Math.min(all.size(), 80);
                for (int i = 0; i < cap; i++) la.append(all.get(i)[0]).append('=').append(all.get(i)[1]).append('\n');
                pendingNote = la.toString();
                return "list_apps(" + all.size() + ")";
            }
            case "swipe": {
                int x1 = a.optInt("x1"), y1 = a.optInt("y1"),
                    x2 = a.optInt("x2"), y2 = a.optInt("y2");
                if (a.has("px1")) {
                    android.graphics.Rect wb = svc.getSystemService(android.view.WindowManager.class)
                            .getCurrentWindowMetrics().getBounds();
                    x1 = (int) (a.optDouble("px1", 0) * wb.width());
                    y1 = (int) (a.optDouble("py1", 0) * wb.height());
                    x2 = (int) (a.optDouble("px2", 0) * wb.width());
                    y2 = (int) (a.optDouble("py2", 0) * wb.height());
                }
                boolean ok = svc.swipe(x1, y1, x2, y2, a.optInt("dur", 400));
                if (!ok) {
                    if (control.stopped()) throw new StoppedException();
                    if (RootShell.available(app) && !control.stopped() && RootShell.swipe(x1, y1, x2, y2, a.optInt("dur", 400))) {
                        return "swipe(root)";
                    }
                    throw new Exception("滑动手势被系统取消");
                }
                return "swipe";
            }
            case "scroll": {
                int h = app.getResources().getDisplayMetrics().heightPixels;
                int w = app.getResources().getDisplayMetrics().widthPixels;
                String direction = a.optString("direction", "down");
                boolean ok;
                // 方向指向内容的翻页目标，手指移动相反方向。
                switch (direction) {
                    case "down": ok = svc.swipe(w / 2, h * 3 / 4, w / 2, h / 4, 400); break;
                    case "up": ok = svc.swipe(w / 2, h / 4, w / 2, h * 3 / 4, 400); break;
                    case "right": ok = svc.swipe(w * 3 / 4, h / 2, w / 4, h / 2, 400); break;
                    case "left": ok = svc.swipe(w / 4, h / 2, w * 3 / 4, h / 2, 400); break;
                    default: throw new Exception("不支持的翻页方向: " + direction);
                }
                if (!ok) throw new Exception("翻页手势被系统取消");
                return "scroll " + direction;
            }
            case "back":
            case "home":
            case "key": {
                int code = "back".equals(kind) ? 4 : "home".equals(kind) ? 3 : a.getInt("code");
                boolean ok;
                switch (code) {
                    case 3: ok = svc.goHome(); break;
                    case 4: ok = svc.goBack(); break;
                    case 187: ok = svc.goRecents(); break;
                    default: throw new Exception("不支持的全局按键: " + code);
                }
                if (!ok) throw new Exception("全局动作失败");
                if (code == 3) lastApp = null;
                return "key " + code;
            }
            case "edge_back": {
                android.graphics.Rect wb = app.getSystemService(android.view.WindowManager.class)
                        .getCurrentWindowMetrics().getBounds();
                int w = wb.width(), h = wb.height();
                int y = (int) (h * 0.45);
                boolean fromLeft = !"right".equals(a.optString("side", "left"));
                boolean ok = fromLeft
                        ? svc.swipe(2, y, (int) (w * 0.35), y, 300)
                        : svc.swipe(w - 2, y, (int) (w * 0.65), y, 300);
                if (!ok) throw new Exception("边缘手势被系统取消");
                return "edge_back " + (fromLeft ? "left" : "right");
            }
            case "text": {
                String text = a.optString("text", "");
                if (!visionOnly) {
                    String err = svc.setText(text, a.optBoolean("append", false));
                    if (err == null) return "text";
                    // ACTION_SET_TEXT 被拒 → 尝试 Agent 键盘通道
                }
                if (control.stopped()) throw new StoppedException();
                if (commitViaMergedIme(text, !a.optBoolean("append", false))) {
                    return "text(缝合键盘)";
                }
                if (control.stopped()) throw new StoppedException();
                if (injectViaClipboard(svc, a, text)) {
                    return "text(剪贴板待粘贴)";
                }
                throw new Exception("输入失败：无障碍写入被拒、缝合键盘未安装、剪贴板写入被系统拒绝（可在权限管理里允许本应用写剪贴板）");
            }
            case "app": {
                String pkg = a.optString("package", "");
                if (!pkg.contains(".") && APP_NAMES.containsKey(pkg)) pkg = APP_NAMES.get(pkg);
                if (!pkg.contains(".")) {   // cheat sheet 未命中 → 已装应用模糊解析（名称含查询词）
                    String q = pkg;
                    for (String[] ia : installedApps()) {
                        if (ia[0].contains(q) || q.contains(ia[0])) { pkg = ia[1]; break; }
                    }
                    if (!pkg.contains("."))
                        throw new Exception("未安装或找不到「" + q + "」——可用 list_apps 查看已安装应用清单");
                }
                // 生态三档检查（报告 §9.3.1：三档梯度前置显形）
                EcoPolicy eco = new EcoPolicy(app);
                EcoPolicy.Entry e = eco.find(pkg);
                if (e == null) e = eco.find(a.optString("package", ""));
                String appLabel = e != null ? e.name : pkg;
                if (e == null) {   // 授权弹窗用中文名而非包名（反查别名表 + 已装清单）
                    for (Map.Entry<String, String> en : APP_NAMES.entrySet()) {
                        if (en.getValue().equals(pkg)) { appLabel = en.getKey(); break; }
                    }
                    for (String[] ia : installedApps()) {
                        if (ia[1].equals(pkg)) { appLabel = ia[0]; break; }
                    }
                }
                // 生态档案只描述应用能力，不应覆盖运行时已经观测到的 SystemUI-only 事实。
                // 因此这里不清除 visionForced；若窗口恢复为正常应用节点，下一轮仍可自然回到节点感知。
                startApp(pkg);
                sleep(1000);   // 应用启动等待调优为 1.0s，大幅加速执行响应
                lastApp = pkg;
                expectPkg = pkg;
                expectLabel = "打开应用 " + pkg;
                return "app " + pkg;
            }
            case "setting": {
                String page = a.optString("page", "");
                String intentAction = SETTINGS_PAGES.get(page.toLowerCase());
                if (intentAction == null) throw new Exception("未知设置页 " + page);
                startActivity(new Intent(intentAction));
                // 设置页在不同厂商 ROM 上由**不同包**承载：ColorOS 的 WLAN 是
                // com.oplus.wirelesssettings、电池是 com.oplus.battery，都不含 "settings"。
                // 用 "settings" 片段匹配会误报（2026-09-15 真机实测：多花一步回灌）。
                // 空串 = 「只要前台离开了本应用即可」——这才是 setting 动作的可验证语义。
                expectPkg = "";
                expectLabel = "打开设置页 " + page;
                return "setting " + page;
            }
            case "intent": {
                // 事务型意图（横向对比 dsh-Go 的 intent 工具补齐，2026-10-30）：闹钟/计时/日程/分享
                // 走系统 Intent，由系统应用完成，不点界面——不受目标 App UI 改版影响，
                // 也不会被开屏广告/引导页拦路。一步能完成的动作，不该退化成五次点击。
                // 参数校验在 IntentParams（纯逻辑、零 android 依赖，可桌面 JVM 单测）。
                String ikind = a.optString("kind", "").toLowerCase();
                IntentParams.Kind k = IntentParams.kindOf(ikind);
                if (k == IntentParams.Kind.UNKNOWN) {
                    throw new Exception("未登记的 intent.kind「" + ikind
                            + "」——可用: alarm(闹钟) / timer(计时器) / calendar(日程) / share(分享)");
                }
                Intent it;
                String receipt;
                switch (k) {
                    case ALARM: {
                        IntentParams.Plan p = IntentParams.alarm(
                                a.optInt("hour", -1), a.optInt("minute", -1),
                                a.optString("label", ""), a.optString("days", ""),
                                a.optBoolean("skip_ui", false));
                        if (p.error != null) throw new Exception(p.error);
                        it = new Intent(android.provider.AlarmClock.ACTION_SET_ALARM);
                        it.putExtra(android.provider.AlarmClock.EXTRA_HOUR, p.hour);
                        it.putExtra(android.provider.AlarmClock.EXTRA_MINUTES, p.minute);
                        if (!p.label.isEmpty()) {
                            it.putExtra(android.provider.AlarmClock.EXTRA_MESSAGE, p.label);
                        }
                        if (p.days.length > 0) {
                            // AlarmClock.EXTRA_DAYS 要的是 Calendar.DAY_OF_WEEK 常量：
                            // 1=周日、2=周一 … 7=周六。本项目词表用 1=周一 … 7=周日（更符合
                            // 中文用户与模型直觉）。映射抽到 IntentParams.toCalendarDay，
                            // 由 tests/IntentParamsTest.java 钉死——这里写错会变成"早响一天"，
                            // 且系统不会报任何错。
                            ArrayList<Integer> days = new ArrayList<>();
                            for (int d : p.days) days.add(IntentParams.toCalendarDay(d));
                            it.putExtra(android.provider.AlarmClock.EXTRA_DAYS, days);
                        }
                        if (p.skipUi) it.putExtra(android.provider.AlarmClock.EXTRA_SKIP_UI, true);
                        receipt = p.describe();
                        break;
                    }
                    case TIMER: {
                        IntentParams.Plan p = IntentParams.timer(a.optInt("seconds", 0), a.optString("label", ""));
                        if (p.error != null) throw new Exception(p.error);
                        it = new Intent(android.provider.AlarmClock.ACTION_SET_TIMER);
                        it.putExtra(android.provider.AlarmClock.EXTRA_LENGTH, p.seconds);
                        if (!p.label.isEmpty()) {
                            it.putExtra(android.provider.AlarmClock.EXTRA_MESSAGE, p.label);
                        }
                        // 计时器一定要跳过界面：停在系统计时页会挡住后续动作。
                        it.putExtra(android.provider.AlarmClock.EXTRA_SKIP_UI, true);
                        receipt = p.describe();
                        break;
                    }
                    case CALENDAR: {
                        IntentParams.Plan p = IntentParams.calendar(
                                a.optString("title", ""), a.optLong("begin_ms", 0L),
                                a.optInt("minutes", 60), a.optString("location", ""),
                                a.optString("description", ""));
                        if (p.error != null) throw new Exception(p.error);
                        // 用 ACTION_INSERT + 预填 Extras：日历应用自己落库，本应用
                        // 不需要 WRITE_CALENDAR 权限（零 root 与最小权限都满足）。
                        it = new Intent(Intent.ACTION_INSERT)
                                .setData(android.provider.CalendarContract.Events.CONTENT_URI);
                        it.putExtra(android.provider.CalendarContract.Events.TITLE, p.title);
                        it.putExtra(android.provider.CalendarContract.EXTRA_EVENT_BEGIN_TIME, p.beginMillis);
                        it.putExtra(android.provider.CalendarContract.EXTRA_EVENT_END_TIME,
                                p.beginMillis + p.minutes * 60_000L);
                        if (!p.location.isEmpty()) {
                            it.putExtra(android.provider.CalendarContract.Events.EVENT_LOCATION, p.location);
                        }
                        if (!p.description.isEmpty()) {
                            it.putExtra(android.provider.CalendarContract.Events.DESCRIPTION, p.description);
                        }
                        receipt = p.describe();
                        break;
                    }
                    case SHARE: {
                        IntentParams.Plan p = IntentParams.share(a.optString("text", ""), a.optString("subject", ""));
                        if (p.error != null) throw new Exception(p.error);
                        Intent send = new Intent(Intent.ACTION_SEND);
                        send.setType("text/plain");
                        send.putExtra(Intent.EXTRA_TEXT, p.text);
                        if (!p.subject.isEmpty()) send.putExtra(Intent.EXTRA_SUBJECT, p.subject);
                        it = Intent.createChooser(send, "分享到");
                        receipt = p.describe();
                        break;
                    }
                    default:
                        throw new Exception("未实现的 intent.kind " + ikind);
                }
                // 事务直达的成败由 startActivity 是否抛异常判定，屏幕可以**完全不变**：
                // skip_ui 的闹钟/计时器直接落库、不跳界面。2026-10-30 真机实测：闹钟
                // 确实建成了（dumpsys alarm 有 RTC_WAKEUP 条目），但原先照搬 setting 的
                // 「必须离开本应用」复验把它误判成没生效，还回灌给模型一句假警报，
                // 于是模型被误导去重试/放弃。故 intent 不登记屏幕期望。
                startActivity(it);
                txnProof = receipt;   // 系统已受理 → 这是 done 可用的完成证据（见字段注释）
                return receipt;
            }
            case "open_url": {
                String url = a.optString("url", "");
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                return "open_url";
            }
            case "open_api": {
                String target = a.optString("target", "").toLowerCase();
                String intent = a.optString("intent", "search").toLowerCase();
                String param = a.optString("param", "");
                String encParam = Uri.encode(param);
                Intent apiIntent = null;
                if (!"search".equals(intent) && !"navigate".equals(intent) && !"dial".equals(intent)
                        && !"sms".equals(intent) && !"browse".equals(intent))
                    throw new Exception("不支持的直达意图: " + intent);
                boolean map = target.contains("高德") || target.contains("amap")
                        || target.contains("百度地图") || target.contains("baidu");
                if ("navigate".equals(intent) && !map) throw new Exception("目标未登记导航API: " + target);

                // 1. 地图搜索与导航 API (高德/百度/腾讯/通用地理位置)
                if ("dial".equals(intent)) {
                    apiIntent = new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + param));
                } else if ("sms".equals(intent)) {
                    String[] parts = param.split(":", 2);
                    apiIntent = new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + parts[0]));
                    if (parts.length > 1) apiIntent.putExtra("sms_body", parts[1]);
                } else if ("browse".equals(intent)) {
                    String url = param.startsWith("http") ? param : "https://" + param;
                    apiIntent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                } else if (target.contains("高德") || target.contains("amap")) {
                    if ("navigate".equals(intent)) {
                        apiIntent = new Intent(Intent.ACTION_VIEW, Uri.parse("androidamap://route?sourceApplication=AgentLite&dname=" + encParam + "&dev=0&m=0"));
                    } else {
                        apiIntent = new Intent(Intent.ACTION_VIEW, Uri.parse("androidamap://poi?sourceApplication=AgentLite&keywords=" + encParam));
                    }
                } else if (target.contains("百度地图") || target.contains("baidu")) {
                    if ("navigate".equals(intent)) {
                        apiIntent = new Intent(Intent.ACTION_VIEW, Uri.parse("baidumap://map/direction?destination=" + encParam + "&mode=driving"));
                    } else {
                        apiIntent = new Intent(Intent.ACTION_VIEW, Uri.parse("baidumap://map/place/search?query=" + encParam));
                    }
                }
                // 2. 视频与社区搜索 (B站/小红书/抖音/微博)
                else if (target.contains("哔哩哔哩") || target.contains("b站") || target.contains("bilibili")) {
                    apiIntent = new Intent(Intent.ACTION_VIEW, Uri.parse("bilibili://search?keyword=" + encParam));
                } else if (target.contains("小红书")) {
                    apiIntent = new Intent(Intent.ACTION_VIEW, Uri.parse("xhsdiscover://search/result?keyword=" + encParam));
                } else if (target.contains("微博")) {
                    apiIntent = new Intent(Intent.ACTION_VIEW, Uri.parse("sinaweibo://searchall?q=" + encParam));
                }
                // 3. 电商平台搜索 (淘宝/京东/拼多多/闲鱼/美团)
                else if (target.contains("淘宝")) {
                    apiIntent = new Intent(Intent.ACTION_VIEW, Uri.parse("taobao://s.taobao.com/search?q=" + encParam));
                } else if (target.contains("京东")) {
                    JSONObject args = new JSONObject().put("category", "jump").put("des", "search").put("keyWord", param);
                    apiIntent = new Intent(Intent.ACTION_VIEW, Uri.parse("openapp.jdmobile://virtual?params=" + Uri.encode(args.toString())));
                } else if (target.contains("闲鱼")) {
                    apiIntent = new Intent(Intent.ACTION_VIEW, Uri.parse("fleamarket://search?keyword=" + encParam));
                } else if (target.contains("拼多多")) {
                    apiIntent = new Intent(Intent.ACTION_VIEW, Uri.parse("pinduoduo://com.xunmeng.pinduoduo/search_result.html?search_key=" + encParam));
                } else if (target.contains("美团")) {
                    apiIntent = new Intent(Intent.ACTION_VIEW, Uri.parse("imeituan://www.meituan.com/search?q=" + encParam));
                }
                // 4. 音乐播放与搜索 (网易云音乐/QQ音乐)
                else if (target.contains("网易云") || target.contains("cloudmusic")) {
                    apiIntent = new Intent(Intent.ACTION_VIEW, Uri.parse("orpheus://search/" + encParam));
                } else if (target.contains("qq音乐")) {
                    apiIntent = new Intent(Intent.ACTION_VIEW, Uri.parse("qqmusic://qq.com/other/search?key=" + encParam));
                }

                if (apiIntent == null) throw new Exception("未登记的直达API: " + target + " " + intent);
                startActivity(apiIntent); // 失败就是API动作失败，不替换成仅启动App或网页搜索。
                sleep(1000);
                return "open_api: " + target + " " + intent + " (" + param + ")";
            }
            case "wifi": {
                startActivity(new Intent(Settings.Panel.ACTION_WIFI));
                return "wifi 面板";
            }
            case "bluetooth": {
                startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
                return "bluetooth 设置";
            }
            case "brightness": {
                int level = Math.max(0, Math.min(255, a.optInt("level", 128)));
                if (!Settings.System.canWrite(app)) {
                    startActivity(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,
                            Uri.parse("package:" + app.getPackageName())));
                    throw new Exception("需要先授予「修改系统设置」权限（已打开授权页），授权后重试");
                }
                if (control.stopped()) throw new StoppedException();
                Settings.System.putInt(app.getContentResolver(),
                        Settings.System.SCREEN_BRIGHTNESS_MODE,
                        Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
                if (control.stopped()) throw new StoppedException();
                Settings.System.putInt(app.getContentResolver(),
                        Settings.System.SCREEN_BRIGHTNESS, level);
                return "brightness " + level;
            }
            case "volume": {
                String dir = a.optString("dir", "up");
                AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
                int adj = "down".equals(dir) ? AudioManager.ADJUST_LOWER
                        : "mute".equals(dir) ? AudioManager.ADJUST_MUTE
                        : AudioManager.ADJUST_RAISE;
                if (control.stopped()) throw new StoppedException();
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, adj, AudioManager.FLAG_SHOW_UI);
                return "volume " + dir;
            }
            case "statusbar": {
                String mode = a.optString("mode", "notifications");
                boolean ok = "settings".equals(mode) ? svc.quickSettings() : svc.notifications();
                if (!ok) throw new Exception("状态栏动作失败");
                return "statusbar " + mode;
            }
            case "wake": {
                PowerManager pm = (PowerManager) app.getSystemService(Context.POWER_SERVICE);
                PowerManager.WakeLock wl = pm.newWakeLock(
                        PowerManager.FULL_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP, "agent:wake");
                wl.acquire(300);
                wl.release();
                return "wake";
            }
            case "wait": {
                int ms = Math.max(200, Math.min(8000, a.optInt("ms", 1500)));
                sleep(ms);
                return "wait " + ms + "ms";
            }
            default:
                throw new Exception("unknown action " + kind);
        }
    }

    /** 解析点击目标：优先 index → 节点中心；px/py 比例坐标；否则 x/y。 */
    private int[] resolvePoint(AgentA11yService svc, JSONObject a, List<NodeInfo> currentNodes) throws Exception {
        int[] pt;
        if (a.has("index")) {
            int idx = a.optInt("index");
            // 优先从本轮传入的 currentNodes 匹配
            pt = null;
            if (currentNodes != null) {
                for (NodeInfo n : currentNodes) {
                    if (n.index == idx) { pt = new int[]{n.cx, n.cy}; break; }
                }
            }
            // 兜底再次收集尝试
            if (pt == null) {
                List<NodeInfo> fresh = svc.collectNodes();
                if (fresh != null) {
                    for (NodeInfo n : fresh) {
                        if (n.index == idx) { pt = new int[]{n.cx, n.cy}; break; }
                    }
                }
            }
            if (pt == null)
                throw new Exception("节点编号 " + idx + " 不在当前节点表中（共 "
                        + (currentNodes != null ? currentNodes.size() : 0) + " 个）");
        } else if (a.has("px") || a.has("py")) {
            android.graphics.Rect wb = svc.getSystemService(android.view.WindowManager.class)
                    .getCurrentWindowMetrics().getBounds();
            pt = new int[]{ (int) (a.optDouble("px", 0.5) * wb.width()),
                            (int) (a.optDouble("py", 0.5) * wb.height()) };
        } else {
            pt = new int[]{a.optInt("x"), a.optInt("y")};
        }
        // 异形屏适配 T3：应用厂商 ROM 坐标偏移修正（校准发现越界时启用，默认 0 无影响）
        return DisplaySpec.applyOffset(pt[0], pt[1]);
    }

    /**
     * 阻塞等待用户回答（5 分钟超时；等待期间用户可随时停止任务）。
     *
     * <p>返回**结构化结果**（2026-10-02 审计 P1-2）：明确回答 / 超时 / 用户停止是三种
     * 不可混淆的终态。此前超时被拼成一句「用户没答复」的自然语言回灌给模型，
     * 模型可能把它误读为默许继续——尤其危险的是 ask 正是发送、删除、支付等
     * 不可逆动作前的确认手段，确认悬空时唯一安全的行为是**不执行**。
     */
    private AskResult askUser(String question) {
        if (control.stopped()) return new AskResult(ASK_STOPPED, "");
        TaskControl.Reply<String> reply = new TaskControl.Reply<>();
        OverlayController ov = overlay();
        askReply = reply;
        String askAnswer;
        try {
            if (ov != null) ov.showAsk(question);
            Listener l = listener;
            if (l != null) l.onAsk(question);
            askAnswer = reply.await(control, 5 * 60_000L);
        } finally {
            askReply = null;
            if (ov != null) ov.hideCard();
        }
        if (control.stopped()) return new AskResult(ASK_STOPPED, "");
        if (askAnswer != null && !askAnswer.isEmpty()) return new AskResult(ASK_ANSWERED, askAnswer);
        // 空串 = UI 上用户主动放弃（「不执行」按钮）。真机验证发现：把它与「5 分钟无回答」
        // 合并成同一态，日志会说「用户未在 5 分钟内回答」并进入暂停——用户明明点了按钮，
        // 却被记成没响应，还会停下任务等他再点一次交还。两者必须分开。
        if (askAnswer != null) return new AskResult(ASK_SKIPPED, "");
        return new AskResult(ASK_TIMEOUT, "");
    }

    /** UI 层提交回答。 */
    public void answerAsk(String answer) {
        TaskControl.Reply<String> reply = askReply;
        if (reply != null) reply.submit(answer);
    }

    /** 键盘无关的通用注入：写剪贴板 + 长按目标输入框，模型下一步点「粘贴」。 */
    private boolean injectViaClipboard(AgentA11yService svc, JSONObject a, String text) {
        try {
            android.app.AppOpsManager aom =
                    (android.app.AppOpsManager) app.getSystemService(android.content.Context.APP_OPS_SERVICE);
            int opMode;
            try {
                opMode = aom.unsafeCheckOpNoThrow("android:write_clipboard",
                        android.os.Process.myUid(), app.getPackageName());
            } catch (Throwable t) {
                opMode = 0;   // 查询失败不挡路，交给 setPrimaryClip 实测
            }
            if (aom != null && opMode != android.app.AppOpsManager.MODE_ALLOWED) {
                return false;   // ColorOS 剪贴板保护拒绝写入
            }
            android.content.ClipboardManager cm =
                    (android.content.ClipboardManager) app.getSystemService(android.content.Context.CLIPBOARD_SERVICE);
            if (cm == null || control.stopped()) return false;
            cm.setPrimaryClip(android.content.ClipData.newPlainText("agent", text));
            int[] xy = null;
            try { xy = resolvePoint(svc, a, null); } catch (Exception ignored) { }
            if (RootShell.available(app) && !text.equals(rootPasteDone)) {
                if (control.stopped()) return false;
                if (xy != null) { svc.tap(xy[0], xy[1]); sleep(350); }
                if (control.stopped()) return false;
                if (RootShell.paste()) {
                    rootPasteDone = text;   // 同文重复请求说明没粘上，下次走菜单
                    return true;
                }
            }
            if (control.stopped()) return false;
            clipPending = true;
            if (xy != null) svc.longPress(xy[0], xy[1], 900);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** 缝合键盘注入：不在用则自动借用（任务结束归还）。未安装返回 false。 */
    private boolean commitViaMergedIme(String text, boolean replace) {
        try {
            app.getPackageManager().getPackageInfo("dev.patrickgold.florisboard", 0);
        } catch (Exception e) {
            return false;
        }
        String def = Settings.Secure.getString(app.getContentResolver(),
                Settings.Secure.DEFAULT_INPUT_METHOD);
        if (def == null || !def.startsWith("dev.patrickgold.florisboard/")) {
            // 自动借用缝合键盘，任务结束归还用户原输入法
            if (control.stopped()) return false;
            if (borrowedIme == null) borrowedIme = def;
            boolean ok = Settings.Secure.putString(app.getContentResolver(),
                    Settings.Secure.DEFAULT_INPUT_METHOD,
                    "dev.patrickgold.florisboard/.agent.AgentImeBridge");
            log("自动借用缝合键盘（任务结束归还 " + borrowedIme + "）");
            if (!ok) return false;
            sleep(900);   // 等系统解绑旧 IME、绑定桥（receiver 才注册）
        }
        if (control.stopped()) return false;
        try {
            android.content.Intent it = new android.content.Intent("com.dsh.agent.IME_COMMIT")
                    .setPackage("dev.patrickgold.florisboard")
                    .putExtra("text", text)
                    .putExtra("replace", replace);
            app.sendBroadcast(it);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** 归还借用的输入法。 */
    private void restoreIme() {
        if (borrowedIme == null) return;
        try {
            Settings.Secure.putString(app.getContentResolver(),
                    Settings.Secure.DEFAULT_INPUT_METHOD, borrowedIme);
            log("已归还输入法: " + borrowedIme);
        } catch (Exception ignored) { }
        borrowedIme = null;
    }


    /**
     * 从截图生成视觉看门狗摘要：抽样 16x20 网格，排除状态栏与手势区并量化颜色。
     * 不持有 Bitmap，避免跨步泄漏；失败返回 null，由调用方回退节点指纹但不误杀纯视觉任务。
     */
    private static String visualFingerprint(Bitmap bmp) {
        if (bmp == null || bmp.getWidth() <= 0 || bmp.getHeight() <= 0) return null;
        int w = bmp.getWidth(), h = bmp.getHeight();
        int top = Math.min(h / 10, 180);
        int bottom = Math.max(top + 1, h - Math.min(h / 20, 132));
        int[] samples = new int[16 * 20];
        int k = 0;
        for (int gy = 0; gy < 20; gy++) {
            int y = top + (bottom - top - 1) * gy / 19;
            for (int gx = 0; gx < 16; gx++) {
                int x = (w - 1) * gx / 15;
                samples[k++] = bmp.getPixel(x, y);
            }
        }
        return NodeInfo.visualFingerprint(w, h, samples);
    }

    /** 截图平均亮度（抽样），黑屏检测 + 诊断日志用。 */
    private static int meanLuma(Bitmap bmp) {
        if (bmp == null) return 0;
        int w = bmp.getWidth(), h = bmp.getHeight();
        long sum = 0; int n = 0;
        for (int y = 0; y < h; y += 40) {
            for (int x = 0; x < w; x += 40) {
                int c = bmp.getPixel(x, y);
                sum += ((c >> 16) & 0xff) * 0.299 + ((c >> 8) & 0xff) * 0.587 + (c & 0xff) * 0.114;
                n++;
            }
        }
        return n == 0 ? 0 : (int) (sum / n);
    }

    private void startApp(String pkg) throws Exception {
        if (!pkg.contains(".")) {   // 模型给了中文名 → 查表
            String mapped = APP_NAMES.get(pkg);
            if (mapped != null) pkg = mapped;
        }
        startAppResolved(pkg);
    }

    private void startAppResolved(String pkg) throws Exception {

        if (tryStartApp(pkg)) return;
        String[] aliases = APP_ALIASES.get(pkg);
        if (aliases != null) {
            for (String alt : aliases) {
                if (tryStartApp(alt)) return;
            }
        }
        throw new Exception("应用未安装或无启动入口: " + pkg);
    }

    private boolean tryStartApp(String pkg) throws StoppedException {
        PackageManager pm = app.getPackageManager();
        Intent it = pm.getLaunchIntentForPackage(pkg);
        if (it == null) return false;
        if (control.stopped()) throw new StoppedException();
        it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            app.startActivity(it);
            return true;
        } catch (ActivityNotFoundException e) {
            return false;
        }
    }

    private void startActivity(Intent it) throws Exception {
        if (control.stopped()) throw new StoppedException();
        it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            app.startActivity(it);
        } catch (Exception e) {
            throw new Exception("启动失败: " + e.getMessage());
        }
    }

    /** Bitmap → 降采样 JPEG data URL。 */
    public static String bmpToDataUrl(Bitmap bmp, int maxWidth, int quality) {
        if (bmp == null) return null;
        try {
            Bitmap scaled = bmp;
            if (bmp.getWidth() > maxWidth) {
                float ratio = (float) maxWidth / bmp.getWidth();
                scaled = Bitmap.createScaledBitmap(bmp, maxWidth,
                        Math.round(bmp.getHeight() * ratio), true);
            }
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            scaled.compress(Bitmap.CompressFormat.JPEG, quality, buf);
            return "data:image/jpeg;base64," +
                    Base64.encodeToString(buf.toByteArray(), Base64.NO_WRAP);
        } catch (Exception e) {
            return null;
        }
    }
}
