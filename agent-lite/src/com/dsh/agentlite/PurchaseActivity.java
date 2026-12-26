// SPDX-License-Identifier: Apache-2.0

package com.dsh.agentlite;

import android.animation.TimeInterpolator;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.PathInterpolator;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.ComponentActivity;

import com.dsh.agentlite.coui.CouiPressFeedback;
import com.dsh.agentlite.coui.CouiSpecs;
import com.dsh.agentlite.coui.CouiThemeEngine;
import com.dsh.agentlite.ui.AgentCouiHost;
import com.dsh.agentlite.ui.AgentPurchaseCallbacks;
import com.dsh.agentlite.ui.AgentPurchaseUiState;

import java.util.ArrayList;
import java.util.List;

/**
 * 充值页：跳 DeepSeek 官方充值 → 控制台创建 API Key → 回本页粘贴校验。
 *
 * <p>设计见 `docs/PURCHASE_REDIRECT_DESIGN.zh-CN.md`。对外表现是
 * **「前台只跳出付款界面，其余全自动」**，用户唯一的手动步骤是在**官方页面**点确认支付。
 *
 * <p><b>三条不可协商的红线</b>（本类逐条落实）：
 * <ol>
 *   <li><b>支付必须由用户本人在官方页完成。</b>不得用 WebView 注入脚本自动勾选/自动点确认——
 *       既违反阿里云服务条款，也违反项目红线（`software-interaction-logic` §7：支付扣费前
 *       必须取得用户明示许可）。所以这里**只打开浏览器**，把付款那一下留给用户。</li>
 *   <li><b>AccessKey 绝不离开设备。</b>只写 {@link AkStore}（Android Keystore 加密），
 *       不上传、不入日志、不进崩溃报告。Secret 用完即抹。</li>
 *   <li><b>不猜「用户付款了没」。</b>靠 {@link PurchaseFlow} 比对官方侧的真实差异，
 *       而不是 `onResume` 时间窗——否则「切出去看了眼微信再回来」会被误判为已付款。</li>
 * </ol>
 *
 * <p>原来的兑换码/下单/订单记录 UI 已按决策移除（`PURCHASE_REDIRECT_DESIGN` §1 决策 4：
 * 本地隐藏充值 API；服务端那套代码保留，另一条模式仍可用）。
 */
public final class PurchaseActivity extends ComponentActivity {

    /**
     * 默认充值对象：**DeepSeek 开放平台**（2026-09-15 用户决策，替换原百炼链路）。
     *
     * <p>与百炼的关键差别：DeepSeek **没有**「用 AK/SK 自动创建 API Key」的公开接口，
     * 所以流程从「自动创建」改为「跳官方充值 → 控制台建 Key → 回本页粘贴 + 应用内校验」。
     * 少了一步自动化，但少了一整套 AK/SK 凭据（对用户更安全、更少概念）。
     */
    private static final String BUY_URL = "https://platform.deepseek.com/top_up";
    /** 充值后在这里创建 API Key。 */
    private static final String KEYS_URL = "https://platform.deepseek.com/api_keys";
    /** DeepSeek 的 OpenAI 兼容入口与默认模型（V4.1 Flash）。 */
    private static final String DS_BASE_URL = "https://api.deepseek.com/v1";
    private static final String DS_MODEL = "deepseek-flash";

    /**
     * 缓动曲线：cubic-bezier(.23, 1, .32, 1)（emil-design-eng 的 --ease-out）。
     *
     * <p>平台自带的 DecelerateInterpolator 太弱——起手不够快、收尾拖沓，同样的 150ms
     * 看起来更慢。这条曲线让位移在头 1/3 就走完大半，观感上「立刻跟手」。
     */
    private static final TimeInterpolator EASE_OUT =
            new PathInterpolator(0.23f, 1f, 0.32f, 1f);

    /** 按压反馈时长：100–160ms 区间内取 120ms（按钮反馈需短到感觉是瞬时的）。 */
    private static final long PRESS_MS = 120L;

    /** 状态变化淡入时长：UI 过渡保持在 300ms 以内。 */
    private static final long FADE_MS = 180L;

    private LinearLayout packsContainer;
    private TextView tvQuota, tvPayHint, tvCurrentOrder, tvOrders, tvMsg, tvAkLabel;
    private EditText etCode, etAkId;
    private Switch swSingleModel;

    private Prefs prefs;
    private AkStore akStore;
    private AgentPurchaseUiState couiPurchase;

    /** 进入官方购买页前的 Key 快照；非空表示"正等用户回来自查"。 */
    private PurchaseFlow.Snapshot pendingSnapshot;
    /** 防止 onResume 重入导致重复创建 Key。 */
    private boolean busy;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (ElderUi.enabled(this) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            getWindow().setDecorFitsSystemWindows(false);
        }
        ElderUi.applyTheme(this);   // 手机：COUI 17 浅色/OLED 深色主题
        prefs = new Prefs(this);
        akStore = new AkStore(this);

        if (!UiForm.isWatch(this)) {
            couiPurchase = new AgentPurchaseUiState();
            couiPurchase.setThemeMode(CouiThemeEngine.themeMode(this));
            couiPurchase.setPaletteId(prefs.couiPaletteId());
            AgentCouiHost.mountPurchase(this, couiPurchase, new AgentPurchaseCallbacks() {
                @Override public void onBack() { finish(); }
                @Override public void onSaveOrClearKey() { onSecondaryAction(); }
                @Override public void onSingleModelChanged(boolean enabled) {
                    prefs.setSingleModelMode(enabled);
                    renderAkSection();
                    showOrderArea();
                    toast(enabled ? "已开启单模型模式" : "已关闭单模型模式");
                }
                @Override public void onOpenBuyPage() { openOfficialBuyPage(); }
                @Override public void onOpenKeysPage() { launchKeysUrl(); }
            });
            renderAkSection();
            showOrderArea();
            refreshQuota();
            return;
        }

        setContentView(R.layout.activity_purchase);

        if (UiForm.isWatch(this)) {
            int edge = UiForm.watchEdgePx(this);
            LinearLayout content = findViewById(R.id.purchaseContent);
            if (content != null) {
                content.setPadding(edge, content.getPaddingTop(), edge, content.getPaddingBottom());
            }
        } else {
            View root = findViewById(R.id.rootPurchase);
            if (root != null) {
                root.setOnApplyWindowInsetsListener((v, insets) -> {
                    int top = insets.getSystemWindowInsetTop();
                    int bottom = insets.getSystemWindowInsetBottom();
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        int ime = insets.getInsets(android.view.WindowInsets.Type.ime()).bottom;
                        int nav = insets.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom;
                        bottom = Math.max(bottom, Math.max(ime, nav));
                    }
                    v.setPadding(0, top, 0, bottom);
                    return insets.consumeSystemWindowInsets();
                });
                CouiThemeEngine.applyTree(root, this,
                        CouiThemeEngine.isDark(this), CouiThemeEngine.palette(this));
            }
        }

        packsContainer = findViewById(R.id.packsContainer);
        tvQuota = findViewById(R.id.tvQuota);
        tvPayHint = findViewById(R.id.tvPayHint);
        tvCurrentOrder = findViewById(R.id.tvCurrentOrder);
        tvOrders = findViewById(R.id.tvOrders);
        tvMsg = findViewById(R.id.tvMsg);
        etCode = findViewById(R.id.etCode);
        etAkId = findViewById(R.id.etAkId);
        tvAkLabel = findViewById(R.id.tvAkLabel);
        swSingleModel = findViewById(R.id.swSingleModelBuy);

        findViewById(R.id.btnBack).setOnClickListener(v -> finish());
        findViewById(R.id.btnPay).setOnClickListener(v -> openOfficialBuyPage());
        findViewById(R.id.btnCancel).setOnClickListener(v -> onSecondaryAction());
        if (!ElderUi.enabled(this)) {
            pressFeedback(findViewById(R.id.btnBack));
            pressFeedback(findViewById(R.id.btnPay));
            pressFeedback(findViewById(R.id.btnCancel));
        }

        // 旧的订单记录区块（兑换码时代）与本流程无关，隐藏而非删布局（保留可回退）。
        // 隐藏的是整个 orderArea：改版后「订单记录（旧链路，已废弃）」标题没有 id，
        // 此前只隐藏 tvOrders，标题作为孤儿节点会永远挂在页面上。
        View orderArea = findViewById(R.id.orderArea);
        if (orderArea != null) {
            orderArea.setVisibility(View.GONE);
        } else if (tvOrders != null) {
            tvOrders.setVisibility(View.GONE);
        }

        swSingleModel.setOnCheckedChangeListener((btn, checked) -> {
            prefs.setSingleModelMode(checked);
            renderAkSection();
            toast(checked ? "已开启单模型模式" : "已关闭单模型模式");
        });

        renderAkSection();
        renderPacks();
        showOrderArea();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshQuota();
        // 从官方购买页返回 → 用快照比对官方侧是否真的新增了 Key（不猜时间窗）
        if (pendingSnapshot != null && !busy) {
            checkAfterPurchase();
        }
    }

    // ------------------------------------------------------------------
    // 套餐区（卡片只用于"去官方页购买"，App 内不再下单）
    // ------------------------------------------------------------------

    private void renderPacks() {
        tvPayHint.setText("购买方式：在 DeepSeek 官方页面充值（按量计费），"
                + "然后到「API Keys」页创建一把 Key 并粘贴到上方。"
                + "\n当前默认模型：deepseek-flash（DeepSeek-V4.1-Flash），充值的余额按实际用量扣减。");

        packsContainer.removeAllViews();
        packsContainer.addView(infoCard("选择要在官方页面购买的档位",
                "App 内不代收费用，也不会替你选择档位——官方页面无法用链接预选套餐，"
                        + "请在那里自行确认价格与用量后支付。"));

        String[] names = {"体验包 · 约 ￥5", "标准包 · 约 ￥18", "专业包 · 约 ￥48"};
        String[] notes = {"适合先试一小段", "日常使用", "重度使用"};
        for (int i = 0; i < names.length; i++) {
            final String name = names[i];
            packsContainer.addView(buyCard(name, notes[i]));
        }
    }

    private View infoCard(String title, String detail) {
        boolean dark = ElderUi.enabled(this) && CouiThemeEngine.isDark(this);
        LinearLayout card = card();
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(CouiThemeEngine.textPrimary(dark));
        textSize(t, R.dimen.elder_text_body);
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        card.addView(t);
        TextView d = new TextView(this);
        d.setText(detail);
        d.setTextColor(CouiThemeEngine.textSecondary(dark));
        textSize(d, R.dimen.elder_text_small);
        d.setPadding(0, dimen(R.dimen.space_xs), 0, 0);
        card.addView(d);
        return card;
    }

    private View buyCard(String name, String note) {
        boolean dark = ElderUi.enabled(this) && CouiThemeEngine.isDark(this);
        CouiSpecs.PaletteSpec palette = CouiThemeEngine.palette(this);
        LinearLayout card = card();
        TextView t = new TextView(this);
        t.setText(name);
        t.setTextColor(CouiThemeEngine.textPrimary(dark));
        textSize(t, R.dimen.elder_text_section);
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        card.addView(t);

        TextView d = new TextView(this);
        d.setText(note + "　·　点击后跳到 DeepSeek 官方充值页");
        d.setTextColor(CouiThemeEngine.textSecondary(dark));
        textSize(d, R.dimen.elder_text_small);
        d.setPadding(0, dimen(R.dimen.space_xs), 0, dimen(R.dimen.space_s));
        card.addView(d);

        Button buy = new Button(this);
        buy.setText("去官方页面购买");
        buy.setAllCaps(false);
        textSize(buy, R.dimen.coui_text_seg);
        buy.setTypeface(null, android.graphics.Typeface.BOLD);
        buy.setStateListAnimator(null);
        buy.setMinWidth(0);
        buy.setMinHeight(dimen(R.dimen.elder_touch));
        buy.setOnClickListener(v -> openOfficialBuyPage());
        CouiThemeEngine.styleSecondaryButton(buy, this, dark, palette);
        card.addView(buy);
        return card;
    }

    /**
     * 档位卡片（动态生成，位于「③ 在官方页面购买」卡片**内部**）。
     *
     * <p>用 COUI 16dp 超椭圆内嵌软灰瓷砖与外层 24dp 卡片分层。
     */
    private LinearLayout card() {
        boolean dark = ElderUi.enabled(this) && CouiThemeEngine.isDark(this);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        int padH = dimen(R.dimen.elder_card_padding);
        int padV = dimen(R.dimen.elder_gap);
        card.setPadding(padH, padV, padH, padV);
        CouiThemeEngine.styleInnerTile(card, this, dark);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dimen(R.dimen.elder_gap_s);
        card.setLayoutParams(lp);
        return card;
    }

    // ------------------------------------------------------------------
    // AccessKey 区
    // ------------------------------------------------------------------

    private void renderAkSection() {
        String saved = prefs.apiKey();
        boolean hasKey = saved != null && !saved.isEmpty();
        if (couiPurchase != null) {
            couiPurchase.setSingleModel(prefs.singleModelMode());
            couiPurchase.setHasKey(hasKey);
            couiPurchase.setKeyLabel(hasKey
                    ? "已配置 DeepSeek API Key：" + maskAkId(saved) + "（仅存本机，Keystore 加密）"
                    : "DeepSeek API Key（仅存本机，Keystore 加密）");
            couiPurchase.setKeyInput(hasKey ? maskAkId(saved) : "");
            return;
        }
        swSingleModel.setChecked(prefs.singleModelMode());
        tvAkLabel.setText(hasKey
                ? "已配置 DeepSeek API Key：" + maskAkId(saved) + "（仅存本机，Keystore 加密）"
                : "DeepSeek API Key（仅存本机，Keystore 加密）");
        // **不回显完整 Key**：界面明文显示会让截图/录屏/肩窥直接拿到凭据
        // （安全审查 2026-09-15 P1-1 同一类问题）。已配置时只显示掩码且不可编辑。
        etAkId.setText(hasKey ? maskAkId(saved) : "");
        etAkId.setEnabled(!hasKey);
        etAkId.setAlpha(hasKey ? 0.5f : 1.0f);
        Button btnSecondary = findViewById(R.id.btnCancel);
        btnSecondary.setText(hasKey ? "更换 API Key" : "保存 API Key");
        fadeIn(tvAkLabel);
        fadeIn(btnSecondary);
    }

    /** 只显示前 6 位与后 4 位——API Key 是凭据，界面上没必要整条展示。 */
    private static String maskAkId(String id) {
        if (id == null || id.length() <= 12) return id == null ? "" : id;
        return id.substring(0, 6) + "……" + id.substring(id.length() - 4);
    }

    /** 次级按钮：未配置时=保存 API Key；已配置时=清除后重新录入。 */
    private void onSecondaryAction() {
        if (prefs.apiKey() != null && !prefs.apiKey().isEmpty()) {
            // 先固定当前生效的主体；删除 Key 本身不代表改用账号额度。
            boolean wasOwn = prefs.credentialRoute(prefs.model()).channel == CredentialRoute.Channel.OWN_KEY;
            prefs.setUseOwnKey(wasOwn);
            prefs.setApiKey("");
            renderAkSection();
            msg("已清除本机保存的 API Key，未切换额度来源；可在设置中重新选择。", false);
            return;
        }
        final String key = (couiPurchase != null ? couiPurchase.getKeyInput() : etAkId.getText().toString()).trim();
        if (key.isEmpty()) {
            msg("请先粘贴 DeepSeek API Key（在「API Keys」页面创建后复制）", true);
            return;
        }
        busy = true;
        if (couiPurchase != null) couiPurchase.setBusy(true);
        msg("正在校验这把 Key…", false);
        new Thread(() -> {
            String err = validateKey(DS_BASE_URL, key, DS_MODEL);
            runOnUiThread(() -> {
                busy = false;
                if (couiPurchase != null) couiPurchase.setBusy(false);
                if (err != null) {
                    msg("这把 Key 不可用：" + err + "\n请确认它来自 DeepSeek 控制台且账号有余额。", true);
                    return;
                }
                prefs.setApiKey(key);
                prefs.setUseOwnKey(true);      // 网关让路：用用户自己的额度
                // 同步把直连地址与模型改成 DeepSeek，避免仍指向旧上游
                prefs.sp.edit().putString("base_url", DS_BASE_URL)
                        .putString("model", DS_MODEL).apply();
                renderAkSection();
                showOrderArea();
                msg("已保存并验证可用：之后任务会用你自己的 DeepSeek 额度。", false);
                toast("API Key 已启用");
            });
        }, "ds-validate-key").start();
    }

    // ------------------------------------------------------------------
    // 主流程：打开官方购买页 → 回来比对 → 自动创建
    // ------------------------------------------------------------------

    /** 主流程（DeepSeek）：打开官方充值页 → 控制台创建 Key → 回本页粘贴校验。 */
    private void openOfficialBuyPage() {
        launchBuyUrl();
    }

    private void launchBuyUrl() {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(BUY_URL));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            msg("已打开 DeepSeek 充值页：选择金额完成支付后，回到本页点「去创建 API Key」。", false);
        } catch (Throwable t) {
            msg("无法打开浏览器，请手动访问：" + BUY_URL, true);
        }
    }

    /** 打开 DeepSeek 的 API Keys 页（充值后在这里创建 Key）。 */
    private void launchKeysUrl() {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(KEYS_URL));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            msg("已打开 DeepSeek 的 API Keys 页：点「创建 API Key」，"
                    + "复制生成的 sk-… 后回到本页粘贴到上方输入框并保存。", false);
        } catch (Throwable t) {
            msg("无法打开浏览器，请手动访问：" + KEYS_URL, true);
        }
    }

    /** 次按钮「去创建 API Key」：直接引导到控制台建 Key（DeepSeek 无自动创建接口）。 */
    private void checkAfterPurchase() {
        launchKeysUrl();
    }

    /** 写入前先发一次真实请求验证这把 Key 确实可用。 */
    private void validateThenCommit(final String newKey) {
        msg("正在校验新 Key 是否可用…", false);
        final String base = DS_BASE_URL;
        final String model = DS_MODEL;
        new Thread(() -> {
            String err = validateKey(base, newKey, model);
            runOnUiThread(() -> {
                busy = false;
                if (err == null) {
                    prefs.setApiKey(newKey);
                    prefs.setUseOwnKey(true);      // 网关让路：用户用自己的额度
                    prefs.sp.edit().putString("base_url", DS_BASE_URL)
                            .putString("model", DS_MODEL).apply();
                    msg("完成：API Key 已验证可用，之后任务用你自己的 DeepSeek 额度。", false);
                    toast("API Key 已启用");
                    renderAkSection();
                    showOrderArea();
                } else {
                    // 回滚：**不写 Prefs、不置位 useOwnKey**，保持在改动前的可用状态
                    msg("新 Key 校验未通过，已放弃启用（未改动现有配置）：" + err
                            + "\n可点「去官方页面购买」重试，或在设置页用「更改 API」手动填写。", true);
                }
            });
        }, "bailian-validate-key").start();
    }

    /**
     * 用一把 key 发一次最小请求，验证它真的能用。
     *
     * @return null = 可用；非 null = 面向用户的失败原因（**已按 T-4 去掉堆栈/类名**）
     */
    static String validateKey(String baseUrl, String apiKey, String model) {
        try {
            LlmClient c = new LlmClient(baseUrl, apiKey, model);
            org.json.JSONArray msgs = new org.json.JSONArray()
                    .put(LlmClient.textMsg("user", "ping"));
            String out = c.chat(msgs);
            if (out == null || out.trim().isEmpty()) return "模型返回了空响应";
            return null;
        } catch (Throwable t) {
            // 不把异常原文抛给用户：可能是带 URL/密钥片段的 JVM 英文串
            return UiText.uiReason(String.valueOf(t.getMessage()));
        }
    }

    // ------------------------------------------------------------------
    // 状态区
    // ------------------------------------------------------------------

    private void showOrderArea() {
        String txt = "当前使用的 API Key：" + describeCurrentKey();
        if (couiPurchase != null) {
            couiPurchase.setCurrentKeyDesc(txt);
            return;
        }
        tvCurrentOrder.setText(txt);
    }

    private String describeCurrentKey() {
        String k = prefs.apiKey();
        if (k == null || k.isEmpty()) return "未配置（走我方额度网关或未登录）";
        return maskAkId(k) + "（" + (prefs.singleModelMode() ? "单模型模式" : "多模型模式") + "）";
    }

    private void refreshQuota() {
        String txt;
        if (!prefs.loggedIn()) {
            txt = "未登录 —— 官方购买模式不依赖账号登录";
        } else {
            long left = Math.max(0, prefs.accountQuota());
            txt = "我方额度：" + left + " units（官方购买模式下不使用）";
        }
        if (couiPurchase != null) {
            couiPurchase.setThemeMode(CouiThemeEngine.themeMode(this));
            couiPurchase.setPaletteId(prefs.couiPaletteId());
            couiPurchase.setQuotaText(txt);
            return;
        }
        tvQuota.setText(txt);
    }

    private void msg(String text, boolean error) {
        if (couiPurchase != null) {
            couiPurchase.setMessage(text);
            couiPurchase.setMessageError(error);
            return;
        }
        boolean dark = ElderUi.enabled(this) && CouiThemeEngine.isDark(this);
        tvMsg.setText(text);
        tvMsg.setTextColor(error ? CouiThemeEngine.errText(dark)
                : CouiThemeEngine.textPrimary(dark));
        fadeIn(tvMsg);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();   // 适老化：显示时间加长
    }

    // ------------------------------------------------------------------
    // 令牌与动效
    //
    // 布局用 @dimen / @color，动态生成的控件也必须走同一套令牌——否则同一个页面里
    // 会并存两种字阶与两套颜色（这正是本页改版前的状态）。
    //
    // 动效只做两件事：按压反馈、状态淡入。都是「偶尔看见」的操作，150ms 级别足够；
    // 不做位移型动画（长文案在 ScrollView 里位移会显得页面在抖）。
    // ------------------------------------------------------------------

    private int dimen(int res) {
        return getResources().getDimensionPixelSize(res);
    }

    /** 用资源令牌设字号（px 单位，直接吃 dimens.xml 里的 sp 值经密度换算后的像素）。 */
    private void textSize(TextView v, int dimenRes) {
        v.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, getResources().getDimension(dimenRes));
    }

    /**
     * 系统「动画时长缩放」——开发者选项/无障碍里可调到 0，等价于 CSS 的 prefers-reduced-motion。
     *
     * <p>为 0 时所有动效时长取 0：状态照常变化，只是不做过渡。项目此前没有这个开关，
     * 关掉系统动效的用户仍会看到本页的缩放与淡入。
     */
    private float animScale() {
        try {
            float s = android.provider.Settings.Global.getFloat(getContentResolver(),
                    android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
            return s < 0f ? 0f : Math.min(s, 2f);
        } catch (Throwable t) {
            return 1f;   // 读不到就按默认动效走，不影响功能
        }
    }

    private long ms(long base) {
        return (long) (base * animScale());
    }

    /**
     * 按压反馈：按下缩到 0.97、松开回弹（120ms）。
     *
     * <p>挂在 touch 而不是 click 上——click 要等手指抬起才触发，反馈就晚了。
     * 返回 false 不消费事件，点击照常派发。
     */
    private void pressFeedback(View v) {
        if (v == null || animScale() == 0f) return;   // 关动效时保留 drawable 的按压色态即可
        v.setOnTouchListener((view, e) -> {
            float to;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    to = 0.97f;
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    to = 1f;
                    break;
                default:
                    return false;
            }
            view.animate().scaleX(to).scaleY(to)
                    .setDuration(ms(PRESS_MS)).setInterpolator(EASE_OUT).start();
            return false;
        });
    }

    /** 状态淡入：新内容从 0.4 不透明度起来，避免文案「啪」地替换。 */
    private void fadeIn(View v) {
        if (v == null) return;
        if (animScale() == 0f) {
            v.setAlpha(1f);
            return;
        }
        v.setAlpha(0.4f);
        v.animate().alpha(1f).setDuration(ms(FADE_MS)).setInterpolator(EASE_OUT).start();
    }
}
