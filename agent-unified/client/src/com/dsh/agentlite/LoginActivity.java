// SPDX-License-Identifier: Apache-2.0

package com.dsh.agentlite;

import android.app.AlertDialog;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.ComponentActivity;

import com.dsh.agentlite.coui.CouiThemeEngine;
import com.dsh.agentlite.ui.AgentCouiHost;
import com.dsh.agentlite.ui.AgentLoginCallbacks;
import com.dsh.agentlite.ui.AgentLoginUiState;

/**
 * 账号登录 / 注册页。
 *
 * 流程：本地校验账号名与密钥 → 后台线程调 /account/login 或 /account/register
 *      → 保存 account_token / account_id / 账号名 → 自动调 /device/bind 绑定本机并保存 device_id。
 *
 * 约定：
 *  - 所有网络 IO 都在 AccountClient 的后台线程里跑，本类只在主线程回调中改 UI；
 *  - 失败提示全部是可读中文（409 → 账号名已被占用，401 → 账号名或账号密钥错误）；
 *  - 「稍后再说」允许跳过登录直接使用本机功能，主页只保留引导，不强制登录。
 */
public class LoginActivity extends ComponentActivity {

    private Prefs prefs;
    private AgentLoginUiState couiLogin;
    private EditText etName, etKey;
    private Button btnLogin, btnRegister, btnSkip;
    private TextView tvMsg, tvCurrent;
    private boolean busy;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        // 手机：ColorOS 17 COUI × 适老化大字布局与主题；手表：改版前的原布局（两套布局 id 完全一致）
        boolean watch = UiForm.isWatch(this);
        if (!watch && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            getWindow().setDecorFitsSystemWindows(false);
        }
        ElderUi.applyTheme(this);
        prefs = new Prefs(this);

        if (!watch) {
            couiLogin = new AgentLoginUiState();
            couiLogin.setThemeMode(CouiThemeEngine.themeMode(this));
            couiLogin.setPaletteId(prefs.couiPaletteId());
            couiLogin.setName(prefs.accountName());
            couiLogin.setNameRule(AccountClient.NAME_RULE);
            couiLogin.setKeyRule(AccountClient.KEY_RULE);
            String server = SyncClient.serverBase(this);
            couiLogin.setSyncTarget("同步服务器：" + (server.isEmpty() ? "未配置（请在设置页填写）" : server));
            AgentCouiHost.mountLogin(this, couiLogin, new AgentLoginCallbacks() {
                @Override public void onBack() { finish(); }
                @Override public void onLogin() { doLogin(); }
                @Override public void onRegisterConfirmed() { doRegister(); }
                @Override public void onSkipOrLogout() { finish(); }
                @Override public void onLogoutConfirmed() { performLogout(); }
            });
            refreshCurrent();
            return;
        }

        setContentView(watch ? R.layout.activity_login_watch : R.layout.activity_login);

        // 圆形表盘：内容收进内接方形（手机保持 16dp 边距并适配状态栏/键盘 insets）
        if (UiForm.isWatch(this)) {
            int edge = UiForm.watchEdgePx(this);
            LinearLayout content = findViewById(R.id.loginContent);
            if (content != null) {
                content.setPadding(edge, content.getPaddingTop(), edge, content.getPaddingBottom());
            }
        } else {
            View root = findViewById(R.id.rootLogin);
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

        etName = findViewById(R.id.etName);
        etKey = findViewById(R.id.etKey);
        btnLogin = findViewById(R.id.btnLogin);
        btnRegister = findViewById(R.id.btnRegister);
        btnSkip = findViewById(R.id.btnSkip);
        tvMsg = findViewById(R.id.tvMsg);
        tvCurrent = findViewById(R.id.tvCurrent);

        // 「显示密钥」：只切换显示方式，不改变存储与提交（手表版布局无此控件）
        android.widget.CheckBox cbShow = findViewById(R.id.cbShowKey);
        if (cbShow != null) {
            cbShow.setOnCheckedChangeListener((btn, show) -> {
                int sel = etKey.getSelectionEnd();
                etKey.setInputType(android.text.InputType.TYPE_CLASS_TEXT | (show
                        ? android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                        : android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD));
                etKey.setSelection(Math.max(0, Math.min(sel, etKey.length())));
            });
        }

        // 已登录过则回填账号名，省得重新输入
        etName.setText(prefs.accountName());

        findViewById(R.id.btnBack).setOnClickListener(v -> finish());
        btnLogin.setOnClickListener(v -> doLogin());
        btnRegister.setOnClickListener(v -> confirmRegister());
        btnSkip.setOnClickListener(v -> {
            if (prefs.loggedIn()) {
                confirmLogout();
            } else {
                finish();   // 稍后再说：不强制登录，主页仍有登录入口
            }
        });

        TextView target = findViewById(R.id.tvSyncTarget);
        if (target != null) {
            String server = SyncClient.serverBase(this);
            target.setText("同步服务器：" + (server.isEmpty() ? "未配置（请在设置页填写）" : server));
        }
        refreshCurrent();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (couiLogin != null) {
            couiLogin.setThemeMode(CouiThemeEngine.themeMode(this));
            couiLogin.setPaletteId(prefs.couiPaletteId());
        }
        refreshCurrent();
    }

    // ---------- 状态展示 ----------

    private void refreshCurrent() {
        if (couiLogin != null) {
            couiLogin.setLoggedIn(prefs.loggedIn());
            if (prefs.loggedIn()) {
                couiLogin.setCurrentText("已登录：" + prefs.accountName() + "（" + prefs.accountId() + "）\n"
                        + "剩余额度 " + prefs.accountQuota() + " · 已用 " + prefs.accountQuotaUsed()
                        + (prefs.syncDeviceId().isEmpty() ? " · 本机尚未绑定" : " · 本机已绑定"));
            } else {
                String why = prefs.accountInvalid() ? "上次登录已失效，请重新登录" : "当前未登录";
                couiLogin.setCurrentText(why + "\n未登录时任务历史与记忆只保存在本机，不会同步到账号。");
            }
            return;
        }
        if (prefs.loggedIn()) {
            tvCurrent.setText("已登录：" + prefs.accountName() + "（" + prefs.accountId() + "）\n"
                    + "剩余额度 " + prefs.accountQuota() + " · 已用 " + prefs.accountQuotaUsed()
                    + (prefs.syncDeviceId().isEmpty() ? " · 本机尚未绑定" : " · 本机已绑定"));
            btnSkip.setText("退出登录");
        } else {
            String why = prefs.accountInvalid() ? "上次登录已失效，请重新登录" : "当前未登录";
            tvCurrent.setText(why + "\n未登录时任务历史与记忆只保存在本机，不会同步到账号。");
            btnSkip.setText("稍后再说");
        }
    }

    /** 消息区：error=true 用警示色（COUI 浅/深色自适应语义底块）。 */
    private void msg(String text, boolean error) {
        if (couiLogin != null) {
            couiLogin.setMessage(text);
            couiLogin.setMessageError(error);
            return;
        }
        tvMsg.setVisibility(View.VISIBLE);
        tvMsg.setText(text);
        if (ElderUi.enabled(this)) {
            boolean dark = CouiThemeEngine.isDark(this);
            tvMsg.setTextColor(error ? CouiThemeEngine.errText(dark) : CouiThemeEngine.okText(dark));
            CouiThemeEngine.styleStatusPill(tvMsg, this, dark,
                    error ? CouiThemeEngine.errBg(dark) : CouiThemeEngine.okBg(dark), 0, 0f);
            int pad = getResources().getDimensionPixelSize(R.dimen.elder_gap_s);
            tvMsg.setPadding(pad, pad, pad, pad);
        } else {
            tvMsg.setTextColor(error ? 0xFFF87171 : 0xFF34D399);
        }
    }

    private void setBusy(boolean v) {
        busy = v;
        if (couiLogin != null) {
            couiLogin.setBusy(v);
            return;
        }
        btnLogin.setEnabled(!v);
        btnRegister.setEnabled(!v);
        btnSkip.setEnabled(!v);
        btnLogin.setAlpha(v ? 0.6f : 1f);
        btnRegister.setAlpha(v ? 0.6f : 1f);
    }

    // ---------- 登录 ----------

    private void doLogin() {
        if (busy) return;
        String rawName = couiLogin != null ? couiLogin.getName() : etName.getText().toString();
        String key = couiLogin != null ? couiLogin.getKey() : etKey.getText().toString();
        String name = AccountClient.normalizeName(rawName);
        String err = AccountClient.nameError(name);
        if (err == null) err = AccountClient.keyError(key);
        if (err != null) {
            msg(err, true);
            return;
        }
        setBusy(true);
        msg("登录中…", false);
        AccountClient.login(this, name, key, new AccountClient.ApiCallback<AccountClient.Session>() {
            @Override
            public void onOk(AccountClient.Session s) {
                afterAuthOk(s, key, "登录成功，正在绑定本机设备…");
            }

            @Override
            public void onErr(String message) {
                setBusy(false);
                msg(message, true);
            }
        });
    }

    // ---------- 注册 ----------

    private void confirmRegister() {
        if (busy) return;
        // 注册前把规则与风险讲清楚（账号名不可改、密钥丢失无法找回）
        ElderUi.show(new AlertDialog.Builder(this)
                .setTitle("注册新账号")
                .setMessage("将创建新账号并获得 500 units 试用额度。\n\n"
                        + "· " + AccountClient.NAME_RULE + "\n"
                        + "· " + AccountClient.KEY_RULE + "\n\n"
                        + "账号密钥无法找回，请自行妥善保存。")
                .setNegativeButton("取消", null)
                .setPositiveButton("确认注册", (d, w) -> doRegister()));
    }

    private void doRegister() {
        String rawName = couiLogin != null ? couiLogin.getName() : etName.getText().toString();
        String key = couiLogin != null ? couiLogin.getKey() : etKey.getText().toString();
        String name = AccountClient.normalizeName(rawName);
        String err = AccountClient.nameError(name);
        if (err == null) err = AccountClient.keyError(key);
        if (err != null) {
            msg(err, true);
            return;
        }
        setBusy(true);
        msg("注册中…", false);
        AccountClient.register(this, name, key, new AccountClient.ApiCallback<AccountClient.Session>() {
            @Override
            public void onOk(AccountClient.Session s) {
                afterAuthOk(s, key, "注册成功（赠送 " + s.quota + " units），正在绑定本机设备…");
            }

            @Override
            public void onErr(String message) {
                setBusy(false);
                msg(message, true);
            }
        });
    }

    // ---------- 鉴权成功后的统一收尾 ----------

    /**
     * 登录 / 注册成功后的统一收尾。
     *
     * 关键点：**账号密钥明文只在这一刻存在**（回调参数 plainKey），
     * 局域网对称密钥必须在这里就地派生并保存（PBKDF2-HMAC-SHA256 10 万次，服务端不经手密钥）；
     * 派生之后明文随 Activity 一起被丢弃，不再落盘。
     *
     * 随后启动局域网直连服务：LanSync.start 只绑定站点本地地址（不绑 0.0.0.0），
     * 且对「已在运行」「未派生密钥」「局域网开关关闭」都安全跳过，重复调用无副作用。
     */
    private void afterAuthOk(AccountClient.Session s, String plainKey, String okMsg) {
        if (!AccountClient.saveSession(prefs, s)) {
            // 令牌进不了 Keystore（加密不可用）：绝不退化成明文落盘，
            // 也不假装登录成功——直接说清楚，让用户先解决存储问题。
            setBusy(false);
            msg("登录失败：本机安全存储（Keystore）不可用，无法安全保存登录状态。\n"
                    + "请解锁屏幕后重试；若仍失败，可能是系统凭据被重置，重启手机再试。", true);
            return;
        }
        LanSync.deriveAndStoreKey(this, s.accountId, plainKey);
        LanSync.start(this);
        msg(okMsg, false);
        bindThisDevice();
    }

    // ---------- 设备绑定 ----------

    private void bindThisDevice() {
        AccountClient.bindDevice(this, new AccountClient.ApiCallback<String>() {
            @Override
            public void onOk(String deviceId) {
                prefs.setSyncDeviceId(deviceId);
                setBusy(false);
                toast("登录成功");
                // 登录后立刻补一次同步：把本机已有的任务历史与记忆归到新账号名下（服务端按 id 去重）
                SyncClient.syncNow(LoginActivity.this);
                refreshCurrent();
                finish();
            }

            @Override
            public void onErr(String message) {
                setBusy(false);
                // 已登录但绑定失败：不阻塞使用，同步时 SyncClient 会自动补绑
                msg("已登录，但本机设备绑定失败：" + message + "\n（同步时会自动重试绑定）", true);
                toast("已登录，设备绑定待重试");
                refreshCurrent();
            }
        });
    }

    // ---------- 退出登录 ----------

    private void confirmLogout() {
        ElderUi.show(new AlertDialog.Builder(this)
                .setTitle("退出登录")
                .setMessage("将清除本机保存的账号令牌与设备绑定。\n"
                        + "任务历史与记忆仍保留在本机；下次登录会重新绑定本机设备。")
                .setNegativeButton("取消", null)
                .setPositiveButton("退出", (d, w) -> performLogout()));
    }

    private void performLogout() {
        LanSync.stop();          // 关掉局域网监听，避免残留已失效账号的密钥继续在网内服务
        prefs.clearAccount();    // 同时清除派生出的局域网密钥
        if (couiLogin != null) couiLogin.setKey("");
        else if (etKey != null) etKey.setText("");
        msg("已退出登录", false);
        refreshCurrent();
        toast("已退出登录");
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }
}
