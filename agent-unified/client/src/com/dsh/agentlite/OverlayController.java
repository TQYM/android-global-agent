// SPDX-License-Identifier: Apache-2.0

package com.dsh.agentlite;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.animation.LinearInterpolator;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.dsh.agentlite.coui.CouiPressFeedback;
import com.dsh.agentlite.coui.CouiSpecs;
import com.dsh.agentlite.coui.CouiSquircleDrawable;
import com.dsh.agentlite.coui.CouiThemeEngine;

/**
 * 代理可见性与底栏灵动胶囊控制器（零 root、免悬浮窗权限）：
 * 全部窗口经无障碍服务的 TYPE_ACCESSIBILITY_OVERLAY 挂载。
 *
 * 核心升级：
 * 1. 灵动岛下移至底部沉浸式手势栏上方（Bottom Dynamic Island）：
 *    - 彻底规避不同厂商顶栏挖孔（左侧/中置/药丸/双摄）、时间电池状态遮挡、Letterboxing 兼容性问题。
 *    - 悬浮在底部手势指示条上方（y = 28dp），手指点按更符合单手交互习惯。
 * 2. 自动贴合全屏幕真实曲面轮廓的 ScreenGlowView，杜绝预设直角长方形。
 * 3. 接入 Android 12+ 莫奈动态色彩（MonetColors），全局视觉一体化。
 * 4. 全局清除 Emoji，采用严谨原生风格纯净字元与标识符。
 */
public class OverlayController {

    private final Context svc;          // AccessibilityService 上下文（建窗前提）
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final WindowManager wm;

    private ScreenGlowView glowView;    // 全屏曲面自适应贴合呼吸灯
    private ValueAnimator breath;
    private ValueAnimator dotPulse;

    private LinearLayout capsule;       // 底部灵动胶囊
    private TextView tvIslandDot;       // 胶囊左侧指示点
    private TextView tvCapsule;         // 胶囊实时文案
    private ProgressBar islandSpin;     // 胶囊右侧微型进度环

    private View panel;                 // 展开控制面板
    private TextView tvPanelStatus;
    private Button btnTakeover;
    private EditText etSupp;
    private FrameLayout cardBox;        // 强制接管/授权卡片窗
    private boolean cardShowing;

    private String currentTask;
    private boolean taskActive;
    private boolean paused;

    /**
     * 适老化放大（手机形态）：卡片与控制面板是用户在**别的应用上面**做决定的地方
     * （停止 / 接管 / 授权 / 回答提问），原 12–15sp 小字与 40dp 矮按钮对老年用户太难点。
     * 手表小屏保持原尺寸，避免卡片撑出圆形表盘。
     */
    private final boolean roomy;

    public OverlayController(Context serviceCtx) {
        svc = serviceCtx;
        wm = (WindowManager) svc.getSystemService(Context.WINDOW_SERVICE);
        roomy = ElderUi.enabled(serviceCtx);
    }

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                svc.getResources().getDisplayMetrics());
    }

    /** 字号：手机放大约 1.4 倍且不低于 18sp（胶囊等纯展示文字由调用方单独取值）。 */
    private float ts(float base) {
        return roomy ? Math.max(18f, Math.round(base * 1.4f)) : base;
    }

    /** 可点控件高度：手机不低于 60dp（适老化规范触控区 ≥ 60×60dp）。 */
    private int th(int baseDp) {
        return dp(roomy ? Math.max(baseDp, 60) : baseDp);
    }

    /** 构造底部沉浸窗口参数 */
    private WindowManager.LayoutParams lpBottom(int w, int h, int flags) {
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(w, h,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, flags,
                PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        p.flags |= WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                | WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS;
        return p;
    }

    /** 全屏背景参数 */
    private WindowManager.LayoutParams lpFull(int flags) {
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, flags,
                PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.START;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        p.flags |= WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                | WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS;
        return p;
    }

    private static final int FLAGS_PASS = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
    private static final int FLAGS_TOUCH = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL;
    private static final int FLAGS_FOCUS = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL;
    // 纯展示层（底部进度胶囊）：必须完全不吃触摸。
    // 2026-09-21 实测胶囊窗口 frame=[264,2437][952,2542]，正压在应用底部导航 Tab 栏
    // （微信「发现」Tab 的命中区）上；FLAGS_TOUCH 会吃掉该区域内的点击，导致 Agent 的
    // tap(766,2442) 变更比例为 0%（同一坐标无悬浮窗时 36.6%），任务永远进不了朋友圈。
    // 进度文案无需交互，控制面板由「暂停接管」等卡片入口唤起，故此处不可点。
    private static final int FLAGS_DISPLAY = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;

    // ================= 任务生命周期 =================

    /** 任务开始：底部胶囊 + 曲面贴合呼吸灯上线。 */
    public void taskStarted(String task) {
        ui.post(() -> {
            try {
                // 上一轮的结果卡片必须先撤掉。2026-09-18 定位到「微信朋友圈点不动」的真凶就在这：
                // 卡片窗口 frame 一直铺到屏幕最底（实测 [56,1133][1160,2556]），而卡片用的是
                // FLAGS_TOUCH（会吃掉自己区域内的触摸），于是**残留的失败卡片会把底部导航、点赞按钮
                // 这些区域的点击全部吃掉**——新任务点不动，用户手动点也点不动，且日志里看不出原因。
                hideCardSync();
                currentTask = task;
                taskActive = true;
                paused = false;
                ensureGlow();
                ensureCapsule();
                setGlowMode(false);
                startBreath();
                setCapsuleState(true, "正在理解任务…");
                AgentEngine.staticLog("overlay: 底部灵动胶囊+曲面贴合呼吸灯已上线");
            } catch (Throwable t) {
                AgentEngine.staticLog("overlay taskStarted 失败: " + t);
            }
        });
    }

    /** 进展文案（每步动作后更新底部胶囊）。 */
    public void progress(String text) {
        ui.post(() -> {
            if (taskActive) setCapsuleState(true, text);
        });
    }

    /** 任务结束：胶囊/面板/光晕退场；resultShown=false 时连卡片一起撤。 */
    public void taskEnded(boolean keepCard) {
        ui.post(() -> {
            taskActive = false;
            paused = false;
            stopBreath();
            stopDotPulse();
            removeView(glowView); glowView = null;
            removeView(panel); panel = null;
            if (!keepCard) {
                removeView(capsule); capsule = null;
                hideCardSync();
            } else {
                // 若保留结果，让胶囊保持成功态 4 秒后淡出。
                // T05a：必须与 15 秒分支同样带 taskActive 守卫——本任务是留了结果，
                // 但若 4 秒内用户已启动新任务，这个定时器撤掉的是**新任务的胶囊**。
                ui.postDelayed(() -> {
                    if (!taskActive) { removeView(capsule); capsule = null; }
                }, 4000);
                // 结果卡片给足阅读时间后**也要自动撤下**：卡片窗口 frame 铺到屏幕最底
                // （实测 [56,1133][1160,2556]，高约 406dp），而卡片会吃掉自己区域内的触摸，
                // 长期停在屏幕上等于把底部导航/点赞按钮那一带的点击全封死——
                // 2026-09-18「微信朋友圈无法点赞」就是这么来的。taskActive 判断避免误撤新任务的卡片。
                ui.postDelayed(() -> {
                    if (!taskActive) hideCardSync();
                }, 15000);
            }
        });
    }

    /** 全部撤下（服务断开时调用）。 */
    public void hideAll() {
        ui.post(() -> {
            taskActive = false;
            stopBreath();
            stopDotPulse();
            removeView(glowView); glowView = null;
            removeView(capsule); capsule = null;
            removeView(panel); panel = null;
            hideCardSync();
        });
    }

    // ================= 接管 / 暂停 =================

    /** 进入接管态：呼吸灯切为素色细轮廓（任务未终止），胶囊改暂停文案。 */
    public void setPaused(String reason) {
        ui.post(() -> {
            paused = true;
            setGlowMode(true);
            stopBreath();
            setCapsulePaused(reason == null ? "已接管 · 任务暂停" : "请手动操作 · 任务暂停");
            if (btnTakeover != null) btnTakeover.setText("交还 AI");
        });
    }

    /** 退出接管态：曲面呼吸灯恢复。 */
    public void clearPaused() {
        ui.post(() -> {
            paused = false;
            if (taskActive) {
                setGlowMode(false);
                startBreath();
                setCapsuleState(true, "AI 继续执行…");
            }
            if (btnTakeover != null) btnTakeover.setText("暂停接管");
        });
    }

    // ================= 卡片（接管 / 授权 / 终态） =================

    /** 强制接管卡片：白底圆角 + 感叹号标识 + 「请手动操作」+ 莫奈强调按钮 + 补充/停止常驻。 */
    public void showTakeover(String scenario) {
        ui.post(() -> {
            LinearLayout box = cardShell();
            box.addView(cardHead(roomy ? CouiThemeEngine.dangerText(CouiThemeEngine.isDark(svc)) : 0xFFF85149, "!", "请手动操作"));
            box.addView(cardText(scenario + "。完成后点击下方按钮，把主动权交还 AI。"));
            box.addView(monetButton("我已完成，交还 AI", v -> {
                AgentEngine.get(svc).requestResume();
            }));
            box.addView(bottomRow(true));
        });
    }

    /** 事前授权卡片：单次允许（主）/ 始终允许（次）/ 拒绝（文本）三选项。 */
    public void showAuth(String appLabel) {
        ui.post(() -> {
            LinearLayout box = cardShell();
            boolean dark = roomy && CouiThemeEngine.isDark(svc);
            CouiSpecs.PaletteSpec palette = CouiThemeEngine.palette(svc);
            box.addView(cardHead(roomy ? palette.primary(dark) : MonetColors.primary(svc), "A", "授权请求"));
            box.addView(cardText("AI 助手想要操作「" + appLabel
                    + "」。\n「始终允许」后同类操作不再打断（可随时在主界面「授权」中撤回）。"));
            box.addView(monetButton("单次允许", v -> AgentEngine.get(svc).submitAuth(0)));
            Button always = new Button(svc);
            always.setText("始终允许");
            always.setTextSize(ts(15));
            always.setAllCaps(false);
            always.setStateListAnimator(null);
            if (roomy) {
                always.setTypeface(null, android.graphics.Typeface.BOLD);
                CouiThemeEngine.styleSecondaryButton(always, svc, dark, palette);
            } else {
                always.setTextColor(0xFF3A3F4B);
                always.setBackgroundResource(R.drawable.btn_ghost);
            }
            box.addView(always, vMargin());
            always.setOnClickListener(v -> AgentEngine.get(svc).submitAuth(1));
            Button deny = new Button(svc);
            deny.setText("拒绝");
            deny.setTextSize(ts(15));
            deny.setAllCaps(false);
            deny.setTextColor(roomy ? CouiThemeEngine.textSecondary(dark) : 0xFF8B93A3);
            deny.setBackground(null);
            if (roomy) CouiPressFeedback.attach(deny);
            box.addView(deny, vMargin());
            deny.setOnClickListener(v -> AgentEngine.get(svc).submitAuth(2));
        });
    }

    /** 绿色完成卡片：一句话结论 + 关键产物。 */
    public void showDone(String summary) {
        ui.post(() -> {
            try {
                setCapsuleDone("完成: " + summary);
                LinearLayout box = cardShell();
                box.addView(cardHead(roomy ? CouiThemeEngine.okText(CouiThemeEngine.isDark(svc)) : 0xFF10B981, "OK", "任务已完成"));
                box.addView(cardText(summary));
                box.addView(monetButton("知道了", v -> hideCardSync()));
                AgentEngine.staticLog("overlay: 完成卡片与灵动胶囊已就绪");
            } catch (Throwable t) {
                AgentEngine.staticLog("overlay showDone 失败: " + t);
            }
        });
    }

    /**
     * 琥珀色「结果不确定」卡片（T04a）：二次 done 仍拿不出完成证据时使用。
     *
     * <p>刻意不复用 {@link #showDone}：绿色卡片 + 胶囊「完成:」是**完成语义位**，
     * 而这里的实情恰恰是「没有任何证据表明目标达成了」——配色、标题、胶囊文案
     * 都不能借用完成语义（守则 I-3：不以模型自报当成功）。
     */
    public void showUncertain(String note) {
        ui.post(() -> {
            try {
                setCapsuleState(true, "结果不确定");
                LinearLayout box = cardShell();
                box.addView(cardHead(roomy ? CouiThemeEngine.warnText(CouiThemeEngine.isDark(svc)) : 0xFFF59E0B, "?", "结果不确定"));
                box.addView(cardText(note));
                box.addView(monetButton("知道了", v -> hideCardSync()));
                AgentEngine.staticLog("overlay: 不确定卡片已展示");
            } catch (Throwable t) {
                AgentEngine.staticLog("overlay showUncertain 失败: " + t);
            }
        });
    }

    /** 提问卡片的按钮布局参数：手表横排按权重分宽；手机竖排、每个占满一行。 */
    private LinearLayout.LayoutParams askBtnLp(float weight, boolean gapAfter) {
        if (roomy) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, th(42));
            if (gapAfter) lp.bottomMargin = dp(8);
            return lp;
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(42), weight);
        if (gapAfter) lp.rightMargin = dp(8);
        return lp;
    }

    /** 灵动岛 Agent 提问交互卡片：直接悬浮前台，提供输入框/快速确认/跳过 */
    public void showAsk(String question) {
        ui.post(() -> {
            try {
                setCapsulePaused("Agent 提问中 · 等待回答");
                LinearLayout box = cardShell();
                boolean dark = roomy && CouiThemeEngine.isDark(svc);
                CouiSpecs.PaletteSpec palette = CouiThemeEngine.palette(svc);
                box.addView(cardHead(roomy ? palette.primary(dark) : MonetColors.primary(svc), "?", "Agent 提问"));
                box.addView(cardText(question));

                // 输入框
                final EditText etAnswer = new EditText(svc);
                etAnswer.setHint("输入回答，或直接点击下方选项…");
                etAnswer.setTextSize(ts(14));
                if (roomy) {
                    CouiThemeEngine.styleInput(etAnswer, svc, dark, palette);
                } else {
                    etAnswer.setHintTextColor(0xFF9E9E9E);
                    etAnswer.setTextColor(0xFF1B1F27);
                    etAnswer.setBackgroundResource(R.drawable.bg_input);
                }
                etAnswer.setPadding(dp(14), dp(10), dp(14), dp(10));
                etAnswer.setSingleLine(true);
                LinearLayout.LayoutParams etLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, th(44));
                etLp.topMargin = dp(12);
                box.addView(etAnswer, etLp);

                // 快捷操作栏（确认完成 / 是 / 否 / 提交）
                LinearLayout btnRow = new LinearLayout(svc);
                // 手机放大后三个按钮挤在一行会折行被裁：改为上下排列、每个占满一行
                btnRow.setOrientation(roomy ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
                btnRow.setGravity(Gravity.CENTER_VERTICAL);
                LinearLayout.LayoutParams btnRowLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                btnRowLp.topMargin = dp(12);

                // 快捷回答「已完成/好」
                Button btnOk = new Button(svc);
                btnOk.setText("已确认/已完成");
                btnOk.setTextSize(ts(13));
                btnOk.setTypeface(null, android.graphics.Typeface.BOLD);
                btnOk.setAllCaps(false);
                btnOk.setStateListAnimator(null);
                if (roomy) {
                    CouiThemeEngine.stylePrimaryButton(btnOk, svc, dark, palette);
                } else {
                    btnOk.setTextColor(0xFFFFFFFF);
                    btnOk.setBackgroundResource(R.drawable.btn_primary);
                }
                LinearLayout.LayoutParams okLp = askBtnLp(1.3f, true);
                btnRow.addView(btnOk, okLp);

                // 提交自定义输入
                Button btnSubmit = new Button(svc);
                btnSubmit.setText("发送输入");
                btnSubmit.setTextSize(ts(13));
                btnSubmit.setAllCaps(false);
                btnSubmit.setStateListAnimator(null);
                if (roomy) {
                    btnSubmit.setTypeface(null, android.graphics.Typeface.BOLD);
                    CouiThemeEngine.styleSecondaryButton(btnSubmit, svc, dark, palette);
                } else {
                    btnSubmit.setTextColor(0xFF3A3F4B);
                    btnSubmit.setBackgroundResource(R.drawable.btn_ghost);
                }
                LinearLayout.LayoutParams submitLp = askBtnLp(1.0f, true);
                btnRow.addView(btnSubmit, submitLp);

                // 跳过
                Button btnSkip = new Button(svc);
                btnSkip.setText("跳过");
                btnSkip.setTextSize(ts(13));
                btnSkip.setAllCaps(false);
                btnSkip.setTextColor(roomy ? CouiThemeEngine.textSecondary(dark) : 0xFF8B93A3);
                btnSkip.setBackground(null);
                if (roomy) CouiPressFeedback.attach(btnSkip);
                LinearLayout.LayoutParams skipLp = askBtnLp(0.7f, false);
                btnRow.addView(btnSkip, skipLp);

                box.addView(btnRow, btnRowLp);

                btnOk.setOnClickListener(v -> {
                    hideCardSync();
                    AgentEngine.get(svc).answerAsk("已确认完成，请继续下一步");
                });

                btnSubmit.setOnClickListener(v -> {
                    String ans = etAnswer.getText().toString().trim();
                    if (ans.isEmpty()) ans = "好的，请继续";
                    hideCardSync();
                    AgentEngine.get(svc).answerAsk(ans);
                });

                btnSkip.setOnClickListener(v -> {
                    hideCardSync();
                    AgentEngine.get(svc).answerAsk("");
                });

                AgentEngine.staticLog("overlay: 提问卡片已在灵动岛前台弹出");
            } catch (Throwable t) {
                AgentEngine.staticLog("overlay showAsk 失败: " + t);
            }
        });
    }

    /** 失败卡片：明示归因。 */
    /**
     * 失败卡片（SPEC-UX-001 §4「每个失败可恢复」）。
     *
     * <p>此前只有「关闭」一个按钮——用户看完仍然不知道该做什么。现在固定三段：
     * 人话归因 → 「下一步」建议 → 可点的出口（重试 / 为什么 / 关闭）。
     *
     * @param reason    已加工的**人话**归因（UiText.uiReason 产物）
     * @param detailRaw 原始归因，只在用户主动点「为什么」时才展开（技术细节不主动示人）
     */
    public void showFail(String reason, String detailRaw) {
        ui.post(() -> {
            try {
                setCapsuleFail("失败: " + reason);
                LinearLayout box = cardShell();
                box.addView(cardHead(roomy ? CouiThemeEngine.dangerText(CouiThemeEngine.isDark(svc)) : 0xFFEF4444, "X", "任务未完成"));
                box.addView(cardText(reason));
                String next = UiText.nextStep(reason);
                if (next != null && !next.isEmpty()) box.addView(cardText("下一步：" + next));
                box.addView(monetButton("重试一次", v -> {
                    hideCardSync();
                    AgentEngine engine = AgentEngine.get(svc);
                    String task = engine.lastTask();
                    if (task.isEmpty()) return;
                    if (!engine.start(task)) {
                        // 上一次任务还在收尾：不静默失败，给出可读反馈
                        AgentEngine.staticLog("overlay: 重试被跳过（上一个任务尚未收尾）");
                        setCapsuleFail("上一个任务还在收尾，稍后再点重试");
                    }
                }));
                box.addView(monetButton("为什么", v -> box.addView(cardText(
                        "技术细节：" + (detailRaw == null || detailRaw.isEmpty() ? "（无更多信息）" : detailRaw)))));
                box.addView(monetButton("关闭", v -> hideCardSync()));
                AgentEngine.staticLog("overlay: 失败卡片已弹出");
            } catch (Throwable t) {
                AgentEngine.staticLog("overlay showFail 失败: " + t);
            }
        });
    }

    /**
     * 把**与任务无关**的进度文本推到灵动岛胶囊（空闲时也生效）。
     *
     * <p>与 {@link #progress(String)} 的区别：后者带 taskActive 判断，只在任务执行中出现；
     * 本方法专门给「项目进度看板」这类常驻信息用，由 {@link ProgressBridge} 从文件驱动。
     */
    public void showProgressNote(String text) {
        ui.post(() -> {
            try {
                ensureCapsule();
                setCapsuleState(true, text);
            } catch (Throwable ignored) {
            }
        });
    }

    /** 收起进度提示：没有任务在跑时整条撤下，有任务则交回任务自己管理。 */
    public void hideProgressNote() {
        ui.post(() -> {
            try {
                if (!taskActive) hideAll();
            } catch (Throwable ignored) {
            }
        });
    }

    public void hideCard() { ui.post(this::hideCardSync); }

    // ================= 内部：底栏灵动胶囊与展开面板 =================

    /** 底部常驻灵动胶囊（位于手势导航栏上方，不遮挡屏幕内容） */
    private void ensureCapsule() {
        if (capsule != null) return;
        LinearLayout box = new LinearLayout(svc);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        boolean dark = roomy && CouiThemeEngine.isDark(svc);
        CouiSpecs.PaletteSpec pal = CouiThemeEngine.palette(svc);
        if (roomy) {
            CouiSquircleDrawable bg = CouiSquircleDrawable.capsule()
                    .fill(CouiThemeEngine.panelBg(dark));
            if (dark) bg.stroke(CouiSpecs.DARK_RIM_BORDER, dp(1) * 0.75f);
            box.setBackground(bg);
            CouiSquircleDrawable.applyOutline(box, dp(20), CouiSpecs.DIALOG_SQUIRCLE_WEIGHT, false, true);
        } else {
            box.setBackgroundResource(R.drawable.capsule_bg);
        }
        box.setPadding(dp(13), dp(6), dp(13), dp(6));
        box.setMinimumWidth(dp(160));

        // 左侧 AI 状态呼吸点
        tvIslandDot = new TextView(svc);
        tvIslandDot.setText("●");
        tvIslandDot.setTextSize(roomy ? 14 : 12);
        tvIslandDot.setTextColor(roomy ? pal.accentText(dark) : MonetColors.accent(svc));
        tvIslandDot.setGravity(Gravity.CENTER);
        box.addView(tvIslandDot, new LinearLayout.LayoutParams(dp(roomy ? 24 : 18), dp(roomy ? 24 : 18)));

        // 中间实时滚动文本
        tvCapsule = new TextView(svc);
        tvCapsule.setTextColor(roomy ? CouiThemeEngine.textPrimary(dark) : 0xFFFFFFFF);
        // 胶囊压在其它应用之上且会进入截图：只适度放大（13→16sp），不按卡片比例放大
        tvCapsule.setTextSize(roomy ? 16 : 13);
        tvCapsule.setTypeface(null, android.graphics.Typeface.BOLD);
        tvCapsule.setSingleLine(true);
        tvCapsule.setEllipsize(android.text.TextUtils.TruncateAt.MARQUEE);
        tvCapsule.setMarqueeRepeatLimit(-1);
        tvCapsule.setSelected(true);
        tvCapsule.setMaxWidth(dp(roomy ? 260 : 220));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tlp.leftMargin = dp(8);
        tlp.rightMargin = dp(8);
        box.addView(tvCapsule, tlp);

        // 右侧微型加载环
        islandSpin = new ProgressBar(svc, null, android.R.attr.progressBarStyleSmall);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(dp(16), dp(16));
        box.addView(islandSpin, slp);
        if (roomy) {
            try {
                islandSpin.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(pal.accentText(dark)));
            } catch (Throwable ignored) {
            }
        }

        // 胶囊是纯状态展示，不接管触摸（详见 FLAGS_DISPLAY 注释）

        capsule = box;
        WindowManager.LayoutParams p = lpBottom(WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT, FLAGS_DISPLAY);

        // 放置于屏幕底部，避让手势条（设置 y = 28dp 悬浮于底部手势条上方）
        p.y = dp(28);
        wm.addView(capsule, p);

        startDotPulse();
    }

    private void setCapsuleState(boolean running, String text) {
        if (tvCapsule != null) tvCapsule.setText(text);
        if (tvPanelStatus != null) tvPanelStatus.setText(text);
        if (tvIslandDot != null) {
            tvIslandDot.setText("●");
            boolean dark = roomy && CouiThemeEngine.isDark(svc);
            tvIslandDot.setTextColor(roomy ? CouiThemeEngine.palette(svc).accentText(dark)
                    : MonetColors.accent(svc));
        }
        if (islandSpin != null) islandSpin.setVisibility(View.VISIBLE);
    }

    private void setCapsulePaused(String text) {
        if (tvCapsule != null) tvCapsule.setText(text);
        if (tvPanelStatus != null) tvPanelStatus.setText(text);
        if (tvIslandDot != null) {
            tvIslandDot.setText("||");
            boolean dark = roomy && CouiThemeEngine.isDark(svc);
            tvIslandDot.setTextColor(roomy ? CouiThemeEngine.warnText(dark) : 0xFFFBBF24);
        }
        if (islandSpin != null) islandSpin.setVisibility(View.GONE);
    }

    private void setCapsuleDone(String text) {
        if (tvCapsule != null) tvCapsule.setText(text);
        if (tvPanelStatus != null) tvPanelStatus.setText(text);
        if (tvIslandDot != null) {
            tvIslandDot.setText("OK");
            boolean dark = roomy && CouiThemeEngine.isDark(svc);
            tvIslandDot.setTextColor(roomy ? CouiThemeEngine.okText(dark) : 0xFF34D399);
        }
        if (islandSpin != null) islandSpin.setVisibility(View.GONE);
        stopDotPulse();
    }

    private void setCapsuleFail(String text) {
        if (tvCapsule != null) tvCapsule.setText(text);
        if (tvPanelStatus != null) tvPanelStatus.setText(text);
        if (tvIslandDot != null) {
            tvIslandDot.setText("X");
            boolean dark = roomy && CouiThemeEngine.isDark(svc);
            tvIslandDot.setTextColor(roomy ? CouiThemeEngine.errText(dark) : 0xFFEF4444);
        }
        if (islandSpin != null) islandSpin.setVisibility(View.GONE);
        stopDotPulse();
    }

    private void startDotPulse() {
        stopDotPulse();
        if (tvIslandDot == null) return;
        dotPulse = ValueAnimator.ofFloat(0.85f, 1.15f);
        dotPulse.setDuration(1200);
        dotPulse.setRepeatMode(ValueAnimator.REVERSE);
        dotPulse.setRepeatCount(ValueAnimator.INFINITE);
        dotPulse.addUpdateListener(a -> {
            if (tvIslandDot != null) {
                float val = (float) a.getAnimatedValue();
                tvIslandDot.setScaleX(val);
                tvIslandDot.setScaleY(val);
            }
        });
        dotPulse.start();
    }

    private void stopDotPulse() {
        if (dotPulse != null) { dotPulse.cancel(); dotPulse = null; }
    }

    /** 展开控制面板（从底部平滑弹出） */
    private void togglePanel() {
        if (panel != null) { removeView(panel); panel = null; return; }
        LinearLayout box = new LinearLayout(svc);
        box.setOrientation(LinearLayout.VERTICAL);
        boolean dark = roomy && CouiThemeEngine.isDark(svc);
        CouiSpecs.PaletteSpec pal = CouiThemeEngine.palette(svc);
        if (roomy) {
            CouiSquircleDrawable bg = CouiSquircleDrawable.dialog(dp(36))
                    .fill(CouiThemeEngine.panelBg(dark));
            if (dark) bg.stroke(CouiSpecs.DARK_RIM_BORDER, dp(1));
            box.setBackground(bg);
            CouiSquircleDrawable.applyOutline(box, dp(36), CouiSpecs.DIALOG_SQUIRCLE_WEIGHT, false, true);
            box.setPadding(dp(20), dp(18), dp(20), dp(18));
        } else {
            box.setBackgroundResource(R.drawable.panel_bg);
            box.setPadding(dp(16), dp(14), dp(16), dp(14));
        }

        // 顶栏：标题 + 收起按钮
        LinearLayout header = new LinearLayout(svc);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView tvHead = new TextView(svc);
        tvHead.setText("Agent · 实时控制面板");
        tvHead.setTextColor(roomy ? CouiThemeEngine.textPrimary(dark) : 0xFFFFFFFF);
        tvHead.setTextSize(ts(14));
        tvHead.setTypeface(null, android.graphics.Typeface.BOLD);
        header.addView(tvHead, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));

        Button btnClose = new Button(svc);
        btnClose.setText("X");
        btnClose.setTextColor(roomy ? CouiThemeEngine.textSecondary(dark) : 0xFF94A3B8);
        btnClose.setTextSize(ts(14));
        if (roomy) {
            btnClose.setAllCaps(false);
            btnClose.setBackground(CouiSquircleDrawable.capsule()
                    .fill(CouiThemeEngine.innerBg(dark)));
            CouiPressFeedback.attach(btnClose);
        } else {
            btnClose.setBackground(null);
        }
        btnClose.setOnClickListener(v -> togglePanel());
        header.addView(btnClose, new LinearLayout.LayoutParams(th(36), th(36)));
        box.addView(header);

        // 任务目标卡片
        if (currentTask != null && !currentTask.isEmpty()) {
            TextView tvTarget = new TextView(svc);
            tvTarget.setText("任务：" + currentTask);
            tvTarget.setTextColor(roomy ? CouiThemeEngine.textSecondary(dark) : 0xFF94A3B8);
            tvTarget.setTextSize(ts(12));
            if (roomy) {
                tvTarget.setPadding(dp(12), dp(8), dp(12), dp(8));
                tvTarget.setBackground(CouiSquircleDrawable.tile(dp(12))
                        .fill(CouiThemeEngine.innerBg(dark)));
            } else {
                tvTarget.setPadding(dp(10), dp(6), dp(10), dp(6));
                tvTarget.setBackgroundResource(R.drawable.bg_card);
            }
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            tlp.topMargin = dp(8);
            box.addView(tvTarget, tlp);
        }

        // 当前实时动作展示
        tvPanelStatus = new TextView(svc);
        tvPanelStatus.setTextColor(roomy ? CouiThemeEngine.textPrimary(dark) : 0xFFF1F5F9);
        tvPanelStatus.setTextSize(ts(13));
        tvPanelStatus.setTypeface(null, android.graphics.Typeface.BOLD);
        tvPanelStatus.setText(tvCapsule == null ? "AI 正在执行…" : tvCapsule.getText());
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(8);
        box.addView(tvPanelStatus, slp);

        // 补充通道：追加指令在线修正，不打断任务
        LinearLayout suppRow = new LinearLayout(svc);
        suppRow.setOrientation(LinearLayout.HORIZONTAL);
        suppRow.setGravity(Gravity.CENTER_VERTICAL);
        etSupp = new EditText(svc);
        etSupp.setHint("补充指令，例如：只要上午的车次");
        etSupp.setTextSize(ts(13));
        etSupp.setSingleLine(true);
        if (roomy) {
            CouiThemeEngine.styleInput(etSupp, svc, dark, pal);
        } else {
            etSupp.setTextColor(0xFFF1F5F9);
            etSupp.setHintTextColor(0xFF64748B);
            etSupp.setBackgroundResource(R.drawable.bg_input);
            etSupp.setPadding(dp(12), 0, dp(12), 0);
        }
        suppRow.addView(etSupp, new LinearLayout.LayoutParams(0, th(42), 1));

        Button send = new Button(svc);
        send.setText("发送");
        send.setTextSize(ts(13));
        send.setAllCaps(false);
        send.setStateListAnimator(null);
        if (roomy) {
            CouiThemeEngine.stylePrimaryButton(send, svc, dark, pal);
        } else {
            send.setTextColor(0xFFFFFFFF);
            send.setBackgroundResource(R.drawable.btn_primary);
        }
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, th(42));
        blp.leftMargin = dp(8);
        suppRow.addView(send, blp);
        send.setOnClickListener(v -> {
            String t = etSupp.getText().toString().trim();
            if (t.isEmpty()) return;
            etSupp.setText("");
            AgentEngine.get(svc).submitSupplement(t);
            tvPanelStatus.setText("已补充指令：" + t);
        });
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = dp(10);
        box.addView(suppRow, rlp);

        // 控制行：接管/交还 + 停止 + 收起
        LinearLayout ctl = new LinearLayout(svc);
        ctl.setOrientation(LinearLayout.HORIZONTAL);
        btnTakeover = new Button(svc);
        btnTakeover.setText(paused ? "交还 AI" : "暂停接管");
        btnTakeover.setTextSize(ts(12));
        btnTakeover.setAllCaps(false);
        btnTakeover.setStateListAnimator(null);
        if (roomy) {
            CouiThemeEngine.stylePrimaryButton(btnTakeover, svc, dark, pal);
        } else {
            btnTakeover.setTextColor(0xFFFFFFFF);
            btnTakeover.setBackgroundResource(R.drawable.btn_chip);
        }
        btnTakeover.setOnClickListener(v -> {
            if (paused) AgentEngine.get(svc).requestResume();
            else AgentEngine.get(svc).requestTakeover();
        });
        ctl.addView(btnTakeover, new LinearLayout.LayoutParams(0, th(40), 1));

        Button stop = new Button(svc);
        stop.setText("停止任务");
        stop.setTextSize(ts(12));
        stop.setAllCaps(false);
        stop.setStateListAnimator(null);
        if (roomy) {
            CouiThemeEngine.styleDangerButton(stop, svc, dark);
        } else {
            stop.setTextColor(0xFFF87171);
            stop.setBackgroundResource(R.drawable.btn_ghost);
        }
        LinearLayout.LayoutParams slp2 = new LinearLayout.LayoutParams(0, th(40), 1);
        slp2.leftMargin = dp(8);
        ctl.addView(stop, slp2);
        stop.setOnClickListener(v -> AgentEngine.get(svc).stop());

        Button collapse = new Button(svc);
        collapse.setText("收起");
        collapse.setTextSize(ts(12));
        collapse.setAllCaps(false);
        collapse.setStateListAnimator(null);
        if (roomy) {
            CouiThemeEngine.styleSecondaryButton(collapse, svc, dark, pal);
        } else {
            collapse.setTextColor(0xFF94A3B8);
            collapse.setBackgroundResource(R.drawable.btn_ghost);
        }
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                dp(roomy ? 84 : 68), th(40));
        clp.leftMargin = dp(8);
        ctl.addView(collapse, clp);
        collapse.setOnClickListener(v -> togglePanel());

        LinearLayout.LayoutParams clpAll = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        clpAll.topMargin = dp(10);
        box.addView(ctl, clpAll);

        panel = box;
        WindowManager.LayoutParams p = lpBottom(WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT, FLAGS_FOCUS);
        p.y = dp(76);
        p.width = svc.getResources().getDisplayMetrics().widthPixels - dp(24);
        wm.addView(panel, p);
    }

    // ================= 内部：曲面贴合呼吸灯 =================

    private void ensureGlow() {
        if (glowView != null) return;
        glowView = new ScreenGlowView(svc);
        // 异形屏适配：全屏窗口的 insets 回调含瀑布禁触区（无窗口进程的 WindowMetrics 不暴露），
        // 回填 DisplaySpec，供 clampTouch/感知注入使用
        glowView.setOnApplyWindowInsetsListener((v, insets) -> {
            try {
                android.view.DisplayCutout dc = insets.getDisplayCutout();
                if (dc != null) {
                    android.graphics.Insets wf = dc.getWaterfallInsets();
                    if (wf != null && (wf.left > 0 || wf.right > 0)) {
                        DisplaySpec.setWaterfallFallback(wf.left, wf.top, wf.right, wf.bottom);
                    }
                }
            } catch (Throwable t) { }
            return insets;
        });
        wm.addView(glowView, lpFull(FLAGS_PASS));
    }

    private void setGlowMode(boolean borderOnly) {
        if (glowView != null) {
            glowView.setPausedMode(borderOnly);
        }
    }

    /** 呼吸式明暗动画（1.8s 周期），动态曲面贴合全屏。 */
    private void startBreath() {
        stopBreath();
        if (glowView == null) return;
        breath = ValueAnimator.ofFloat(0.35f, 1f);
        breath.setDuration(1800);
        breath.setRepeatMode(ValueAnimator.REVERSE);
        breath.setRepeatCount(ValueAnimator.INFINITE);
        breath.setInterpolator(new LinearInterpolator());
        breath.addUpdateListener(a -> {
            if (glowView != null) glowView.setBreathFactor((float) a.getAnimatedValue());
        });
        breath.start();
    }

    private void stopBreath() {
        if (breath != null) { breath.cancel(); breath = null; }
    }

    // ================= 内部：卡片构件 =================

    private LinearLayout cardShell() {
        ensureCardBox();
        cardBox.removeAllViews();
        LinearLayout box = new LinearLayout(svc);
        box.setOrientation(LinearLayout.VERTICAL);
        if (roomy) {
            boolean dark = CouiThemeEngine.isDark(svc);
            CouiSquircleDrawable bg = CouiSquircleDrawable.dialog(dp(32))
                    .fill(CouiThemeEngine.panelBg(dark));
            if (dark) bg.stroke(CouiSpecs.DARK_RIM_BORDER, dp(1));
            box.setBackground(bg);
            CouiSquircleDrawable.applyOutline(box, dp(32),
                    CouiSpecs.DIALOG_SQUIRCLE_WEIGHT, false, false);
            box.setPadding(dp(22), dp(20), dp(22), dp(18));
        } else {
            box.setBackgroundResource(R.drawable.card_white);
            box.setPadding(dp(20), dp(16), dp(20), dp(14));
        }
        cardBox.addView(box, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT));
        cardShowing = true;
        return box;
    }

    private void ensureCardBox() {
        if (cardBox != null) { cardShowing = true; return; }
        cardBox = new FrameLayout(svc);
        WindowManager.LayoutParams p = lpBottom(WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT, FLAGS_TOUCH);
        p.width = svc.getResources().getDisplayMetrics().widthPixels - dp(32);
        p.y = dp(24);
        wm.addView(cardBox, p);
        cardShowing = true;
    }

    private void hideCardSync() {
        if (!cardShowing) return;
        cardShowing = false;
        removeView(cardBox);
        cardBox = null;
    }

    /** 卡片头：标识字符 + 标题。 */
    private View cardHead(int color, String glyph, String title) {
        boolean dark = roomy && CouiThemeEngine.isDark(svc);
        LinearLayout row = new LinearLayout(svc);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        TextView icon = new TextView(svc);
        icon.setText(glyph);
        // 手机形态的语义圆标用 COUI 校准色：亮底配深色字、深底配白字；手表保持原白字。
        icon.setTextColor(roomy && CouiSpecs.contrastRatio(0xFFFFFFFF, color) < 4.5
                ? 0xFF191919 : 0xFFFFFFFF);
        icon.setTextSize(ts(14));
        icon.setTypeface(null, android.graphics.Typeface.BOLD);
        icon.setGravity(Gravity.CENTER);
        android.graphics.drawable.GradientDrawable circle =
                new android.graphics.drawable.GradientDrawable();
        circle.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        circle.setColor(color);
        icon.setBackground(circle);
        row.addView(icon, new LinearLayout.LayoutParams(dp(roomy ? 44 : 34), dp(roomy ? 44 : 34)));

        TextView tv = new TextView(svc);
        tv.setText(title);
        tv.setTextColor(roomy ? CouiThemeEngine.textPrimary(dark) : 0xFF1B1F27);
        tv.setTextSize(ts(17));
        tv.setTypeface(null, android.graphics.Typeface.BOLD);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(12);
        row.addView(tv, lp);
        return row;
    }

    private View cardText(String s) {
        boolean dark = roomy && CouiThemeEngine.isDark(svc);
        TextView tv = new TextView(svc);
        tv.setText(s);
        tv.setTextColor(roomy ? CouiThemeEngine.textSecondary(dark) : 0xFF3A3F4B);
        tv.setTextSize(ts(14));
        tv.setLineSpacing(0, 1.25f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        tv.setLayoutParams(lp);
        return tv;
    }

    private Button monetButton(String text, View.OnClickListener l) {
        Button b = new Button(svc);
        b.setText(text);
        b.setTextSize(ts(15));
        b.setTypeface(null, android.graphics.Typeface.BOLD);
        b.setAllCaps(false);
        b.setStateListAnimator(null);
        if (roomy) {
            boolean dark = CouiThemeEngine.isDark(svc);
            CouiThemeEngine.stylePrimaryButton(b, svc, dark, CouiThemeEngine.palette(svc));
        } else {
            b.setTextColor(0xFFFFFFFF);
            b.setBackgroundResource(R.drawable.btn_primary);
        }
        b.setLayoutParams(vMargin());
        b.setOnClickListener(l);
        return b;
    }

    private LinearLayout.LayoutParams vMargin() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, th(46));
        lp.topMargin = dp(12);
        return lp;
    }

    /** 底部常驻「补充 / 停止」双出口。 */
    private View bottomRow(boolean withSupplement) {
        LinearLayout row = new LinearLayout(svc);
        row.setOrientation(LinearLayout.HORIZONTAL);
        if (withSupplement) {
            boolean dark = roomy && CouiThemeEngine.isDark(svc);
            Button supp = new Button(svc);
            supp.setText("补充");
            supp.setTextSize(ts(15));
            supp.setAllCaps(false);
            supp.setTextColor(roomy ? CouiThemeEngine.textSecondary(dark) : 0xFF3A3F4B);
            supp.setBackground(null);
            if (roomy) CouiPressFeedback.attach(supp);
            supp.setOnClickListener(v -> {
                AgentEngine.get(svc).requestResume();
                ui.postDelayed(this::ensureCapsule, 300);
                ui.postDelayed(() -> { if (capsule != null && panel == null) togglePanel(); }, 600);
            });
            row.addView(supp, new LinearLayout.LayoutParams(0, th(44), 1));
        }
        Button stop = new Button(svc);
        stop.setText("停止");
        stop.setTextSize(ts(15));
        stop.setTypeface(null, android.graphics.Typeface.BOLD);
        // 手机：使用 COUI 警示红（浅/深色自适应高对比）
        boolean dark = roomy && CouiThemeEngine.isDark(svc);
        stop.setAllCaps(false);
        stop.setTextColor(roomy ? CouiThemeEngine.dangerText(dark) : 0xFFF85149);
        stop.setBackground(null);
        if (roomy) CouiPressFeedback.attach(stop);
        stop.setOnClickListener(v -> AgentEngine.get(svc).stop());
        row.addView(stop, new LinearLayout.LayoutParams(0, th(44), 1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(4);
        row.setLayoutParams(lp);
        return row;
    }

    // ================= 工具 =================

    private void removeView(View v) {
        if (v == null) return;
        try { wm.removeView(v); } catch (Exception ignored) { }
    }
}
