// SPDX-License-Identifier: Apache-2.0

package com.dsh.agentlite;

/**
 * 动作策略闸门：在<b>执行之前</b>判定这一步该不该代做——三分档 {@code ALLOW / ASK / DENY}。
 *
 * <p>来源：横向对比 {@code ccch1mneyyy/dsh-Go} 的 {@code PhonePolicies}（默认拒绝 + 逐项解锁 +
 * 三档确认）。本项目此前只有 {@link SensitiveGuard} 的<b>事后</b>扫描：先看屏幕上出现了
 * 「支付密码」才接管。那套的漏洞在于——屏幕上出现危险词之前，按钮可能已经被点了；
 * 而一个「确认转账」按钮的文本未必含「支付」二字。
 *
 * <p><b>与 {@link EcoPolicy} 的分工</b>：EcoPolicy 是「应用档案」——每个应用属哪一档
 * （可全自动 / 写操作先问 / 不可代操作 / 受限纯视觉），数据存在 SharedPreferences、
 * 用户可在主页「应用限制」里逐条改。本类是<b>判定规则</b>——把「档案档位 + 动作类型」
 * 折算成一次放行/询问/拒绝，纯逻辑零 android 依赖，可桌面 JVM 回归。
 *
 * <p>2026-10-30 之前，EcoPolicy 的档位只被用来取应用中文名（{@code AgentEngine} 的
 * {@code app} 分支里 {@code e.tier} 从未参与判定），等于「有 UI、有数据、没人执行」。
 * 本类就是把这个缺口接上。
 */
public final class AgentPolicy {

    /** 三档判定。{@code ASK} 不等于拒绝——交给用户手动完成这一步后重新感知。 */
    public enum Mode { ALLOW, ASK, DENY }

    // ---- 应用档案档位（与 EcoPolicy 的常量同值，EcoPolicy 直接引用这里的定义） ----

    /** 可全自动：AI 可完整操作。 */
    public static final int TIER_AUTO = 0;
    /** 可登录但不可 AI 操作：用户能手动用，AI 不代做任何写动作。 */
    public static final int TIER_LOGIN_ONLY = 1;
    /** 受限：应用屏蔽无障碍节点——降级纯视觉后仍尝试（判定上不拒绝）。 */
    public static final int TIER_BLOCKED = 2;
    /** 可全自动，但写动作每次都要用户确认（社交/支付/短信这类「点错就发出去」的应用）。 */
    public static final int TIER_CONFIRM = 3;

    /** 判定结果。{@code rule} 用于日志与统计（哪条规则在起作用），{@code reason} 用于面向人的文案。 */
    public static final class Verdict {
        public final Mode mode;
        public final String rule;
        public final String reason;

        Verdict(Mode mode, String rule, String reason) {
            this.mode = mode;
            this.rule = rule;
            this.reason = reason;
        }

        public boolean allowed() { return mode == Mode.ALLOW; }
        public boolean denied() { return mode == Mode.DENY; }
        public boolean ask() { return mode == Mode.ASK; }

        @Override public String toString() { return mode + "(" + rule + ")"; }
    }

    /** 策略开关。应用档位不在这里——那由 {@link EcoPolicy} 持存，本类只接一个 tier 整数。 */
    public static final class Config {
        /** 本应用包名；{@link #protectSelf} 为真时禁止模型改动它。 */
        public final String selfPackage;
        /** 是否保护本应用（默认真）。关掉它等于允许模型改自己的设置与策略。 */
        public final boolean protectSelf;
        /** 是否所有写动作都要确认（最保守档，默认关）。 */
        public final boolean askAllWrites;
        /** 是否对外发动作（分享）要确认（默认开）。 */
        public final boolean askExternalShare;
        /**
         * 总开关：false 时一切放行（{@link #permissive()}）。
         *
         * <p>不是给用户用的档位，而是给两类场景用的：桌面回归要能构造「绝对放行」，
         * 以及策略读取本身出故障时宁可退回「不设防也不能拦住用户任务」——后者由调用方
         * 决定要不要这么做，本类只提供能力。</p>
         */
        public final boolean enforce;

        public Config(String selfPackage, boolean protectSelf, boolean askAllWrites, boolean askExternalShare) {
            this(selfPackage, protectSelf, askAllWrites, askExternalShare, true);
        }

        public Config(String selfPackage, boolean protectSelf, boolean askAllWrites,
                      boolean askExternalShare, boolean enforce) {
            this.selfPackage = selfPackage == null ? "" : selfPackage;
            this.protectSelf = protectSelf;
            this.askAllWrites = askAllWrites;
            this.askExternalShare = askExternalShare;
            this.enforce = enforce;
        }
    }

    /** 默认开关：保护本应用、外发确认、不逐次问。 */
    public static Config defaultConfig(String selfPackage) {
        return new Config(selfPackage, true, false, true);
    }

    /** 不设防（桌面测试与「全部放行」档用）：连档位判定一起关掉。 */
    public static Config permissive() {
        return new Config("", false, false, false, false);
    }

    /**
     * 会改变数据或发出消息的动作。
     *
     * <p>刻意不把 {@code app}（启动）、{@code open_url}（打开页面）、{@code swipe}/{@code scroll}
     * （翻页）、{@code back}/{@code home}（导航）、开关类（{@code wifi}/{@code volume}…）算进来：
     * 它们本身不产生副作用，真正危险的是其后的点击。若把它们也算写，ASK 会退化成「什么都问」，
     * 用户三分钟就会关掉它——一个总在问的闸门等于没有闸门。
     */
    public static boolean isWriteAction(String action) {
        if (action == null) return false;
        switch (action.trim().toLowerCase()) {
            case "tap":
            case "longpress":
            case "text":
            case "key":
            case "intent":
            case "open_api":
                return true;
            default:
                return false;
        }
    }

    /**
     * 判定一次动作。{@code targetPkg} 传「这一步作用于哪个应用」——显式指定的包名，
     * 或界面动作时的当前前台包（引擎的 {@code lastApp}）；{@code tier} 由调用方从
     * {@link EcoPolicy} 查出传入（未登记应用按 {@link #TIER_AUTO}）。{@code intentKind}
     * 只在 {@code action=intent} 时有意义。
     *
     * <p>顺序即优先级：本应用保护 &gt; 不可代操作 &gt; 外发 ASK &gt; 档位 ASK &gt; 全局 ASK &gt; ALLOW。
     * 先判 DENY 再判 ASK，是为了让「既不可代操作又需确认」的应用落到更严的一档。
     */
    public static Verdict check(Config cfg, String action, String targetPkg, String intentKind, int tier) {
        return check(cfg, action, targetPkg, intentKind, tier, null);
    }

    /**
     * @param namer 表里没有的包名交给调用方解析成应用名（引擎传 PackageManager 查询）。
     *              没有它时，未收录的包名会以裸包名进到面向用户的文案里——2026-10-30
     *              真机验证在北京银行上看到的就是「com.bankofbeijing.mobilebanking」。
     */
    public static Verdict check(Config cfg, String action, String targetPkg, String intentKind, int tier,
                               java.util.function.Function<String, String> namer) {
        Config c = cfg == null ? permissive() : cfg;
        String pkg = targetPkg == null ? "" : targetPkg.trim();
        String app = action == null ? "" : action.trim().toLowerCase();
        boolean write = isWriteAction(app);
        String appLabel = displayName(pkg, namer);

        if (!c.enforce) return new Verdict(Mode.ALLOW, "permissive", "");

        // 1. 本应用保护：模型改自己的设置 = 从内部拆掉护栏（关授权提示、改额度、换端点）。
        if (write && c.protectSelf && !c.selfPackage.isEmpty() && c.selfPackage.equals(pkg)) {
            return new Verdict(Mode.DENY, "self_protect",
                    "这一步会改动小帮手自身的设置。为避免策略被绕过或额度被改，"
                            + "本应用的设置不由 AI 操作——请你手动完成。");
        }

        // 2. 档案档位为「不可代操作」：任何写动作都不做，连问都不问。
        //    问多了手一滑就点了「允许」，故直接拒绝并说明用户可手动完成。
        if (write && tier == TIER_LOGIN_ONLY) {
            return new Verdict(Mode.DENY, "tier_login_only",
                    "「" + appLabel + "」属资金/高风险类应用，AI 不代做其中的操作。"
                            + "请你亲自完成这一步，完成后我再继续。");
        }

        // 3. 外发：分享会把内容送离本机，且由模型选定目标应用时无人复核。
        if ("intent".equals(app) && "share".equalsIgnoreCase(nullToEmpty(intentKind))
                && c.askExternalShare) {
            return new Verdict(Mode.ASK, "external_share",
                    "接下来要把内容分享到其他应用，请确认发送目标与内容。");
        }

        // 4. 档位为「写操作先问」：每次都问。
        if (write && tier == TIER_CONFIRM) {
            return new Verdict(Mode.ASK, "tier_confirm",
                    "接着要在「" + appLabel + "」里执行「" + app + "」，这一步会改变数据。"
                            + "确认后请手动完成，我再继续。");
        }

        // 5. 全局保守档。
        if (write && c.askAllWrites) {
            return new Verdict(Mode.ASK, "ask_all",
                    "当前处于「每一步都确认」档：即将执行「" + app + "」。");
        }

        return new Verdict(Mode.ALLOW, "allow", "");
    }

    /** 不带 intent kind 的简写。 */
    public static Verdict check(Config cfg, String action, String targetPkg, int tier) {
        return check(cfg, action, targetPkg, null, tier);
    }

    // ---------------------------------------------------------------- 展示名

    /**
     * 包名 → 中文名。只用于面向人的文案（`AgentEngine` 的 `app` 分支另有完整的
     * {@code APP_NAMES} 别名表与已装应用反查，此处仅覆盖闸门文案需要的高频应用）。
     */
    public static String displayName(String pkg) {
        return displayName(pkg, null);
    }

    /** 同上，表里没有时用 {@code namer} 兜底；仍解析不出来才回落到包名本身。 */
    public static String displayName(String pkg, java.util.function.Function<String, String> namer) {
        if (pkg == null) return "";
        String p = pkg.trim();
        if (p.isEmpty()) return "";
        String n = NAMES.get(p);
        if (n != null) return n;
        if (namer != null) {
            try {
                String r = namer.apply(p);
                if (r != null && !r.trim().isEmpty()) return r.trim();
            } catch (RuntimeException ignored) {
                // 解析失败就退回包名，展示层不该因为查不到名字而炸
            }
        }
        return p;
    }

    private static final java.util.Map<String, String> NAMES = names();

    private static java.util.Map<String, String> names() {
        java.util.Map<String, String> m = new java.util.TreeMap<>();
        // 资金类
        m.put("com.icbc", "工商银行");
        m.put("com.chinamworld.main", "建设银行");
        m.put("com.android.bankabc", "农业银行");
        m.put("com.chinamworld.bocmbci", "中国银行");
        m.put("cmb.pb", "招商银行");
        m.put("com.bankcomm.Bankcomm", "交通银行");
        m.put("com.yitong.mbank.psbc", "邮储银行");
        m.put("com.unionpay", "云闪付");
        // 社交/支付/电商
        m.put("com.tencent.mm", "微信");
        m.put("com.tencent.mobileqq", "QQ");
        m.put("com.eg.android.AlipayGphone", "支付宝");
        m.put("com.android.mms", "短信");
        m.put("com.oplus.mms", "短信");
        m.put("com.sankuai.meituan", "美团");
        m.put("com.taobao.taobao", "淘宝");
        m.put("com.taobao.idlefish", "闲鱼");
        m.put("com.jingdong.app.mall", "京东");
        m.put("com.xunmeng.pinduoduo", "拼多多");
        m.put("com.autonavi.minimap", "高德地图");
        return java.util.Collections.unmodifiableMap(m);
    }

    private static String nullToEmpty(String s) { return s == null ? "" : s; }

    private AgentPolicy() { }
}
