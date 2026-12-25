// SPDX-License-Identifier: Apache-2.0
//
// 桌面 JVM 回归：动作策略闸门（AgentPolicy）纯逻辑判定。
//   javac --release 11 -encoding UTF-8 -d "$TMP" tests/AgentPolicyTest.java \
//     agent-lite/src/com/dsh/agentlite/AgentPolicy.java
//   java -cp "$TMP" AgentPolicyTest
//
// 为什么值得单独测：这道闸门决定「AI 能不能代替用户点下去」。它判错的两个方向都很贵：
//   · 判松了 —— 在微信里把一条草稿发给了错误的人、在银行 App 里点了转账。没有撤销键。
//   · 判紧了 —— 什么都要确认，用户第三次就会把闸门整个关掉，等于没装。
// 所以断言分成两组：一组守「该拦必须拦」（本应用保护、资金类 DENY），
// 一组守「不该拦别拦」（启动应用、翻页、导航这些无副作用动作必须放行）。
// 另有一条容易漏掉的性质：判定顺序即优先级，更严的一档必须赢——否则一个既属资金类
// 又命中全局保守档的应用，会落到较松的那条规则上。

import com.dsh.agentlite.AgentPolicy;
import com.dsh.agentlite.AgentPolicy.Config;
import com.dsh.agentlite.AgentPolicy.Mode;
import com.dsh.agentlite.AgentPolicy.Verdict;

public final class AgentPolicyTest {

    private static int pass = 0, fail = 0;

    private static final String SELF = "com.dsh.agentlite";
    private static final String BANK = "com.icbc";
    private static final String WECHAT = "com.tencent.mm";
    private static final String TAOBAO = "com.taobao.taobao";

    public static void main(String[] args) {
        writeActions();
        selfProtect();
        loginOnly();
        confirmTier();
        externalShare();
        askAll();
        precedence();
        permissiveMode();
        defaultConfigCase();
        labels();
        nullSafety();

        System.out.println();
        System.out.println("通过 " + pass + " / 失败 " + fail);
        if (fail > 0) System.exit(1);
    }

    // ------------------------------------------------------------ 写动作集合

    private static void writeActions() {
        for (String a : new String[]{"tap", "longpress", "text", "key", "intent", "open_api"}) {
            check(AgentPolicy.isWriteAction(a), "「" + a + "」应算写动作");
            check(AgentPolicy.isWriteAction(a.toUpperCase()), "「" + a.toUpperCase() + "」大小写不该影响判定");
        }
        // 无副作用动作必须放行，否则闸门会退化成「什么都问」
        for (String a : new String[]{
                "app", "open_url", "swipe", "scroll", "back", "home", "edge_back",
                "wifi", "volume", "wait", "list_apps", "setting", "remote", "ask", "done", "fail"}) {
            check(!AgentPolicy.isWriteAction(a), "「" + a + "」不应算写动作");
        }
        check(!AgentPolicy.isWriteAction(null), "null 不应算写动作");
        check(!AgentPolicy.isWriteAction("  "), "空白不应算写动作");
        check(AgentPolicy.isWriteAction("  tap  "), "首尾空白应被裁掉");
    }

    // ------------------------------------------------------------ 本应用保护

    private static void selfProtect() {
        Config c = AgentPolicy.defaultConfig(SELF);
        // 改自己的设置 = 从内部拆护栏（关授权、改额度、换端点），必须拒绝
        for (String a : new String[]{"tap", "text", "open_api", "intent"}) {
            eq(Mode.DENY, AgentPolicy.check(c, a, SELF, 0).mode, "本应用的 " + a + " 应 DENY");
        }
        // 只是打开自己的界面看状态，不算改动
        eq(Mode.ALLOW, AgentPolicy.check(c, "app", SELF, 0).mode, "启动本应用应放行");
        eq(Mode.ALLOW, AgentPolicy.check(c, "back", SELF, 0).mode, "在本应用里返回应放行");
        // 关掉保护后不再拦
        Config off = new Config(SELF, false, false, true);
        eq(Mode.ALLOW, AgentPolicy.check(off, "tap", SELF, 0).mode, "关掉保护后本应用可操作");
    }

    // ------------------------------------------------------------ 资金类 DENY

    private static void loginOnly() {
        Config c = AgentPolicy.defaultConfig(SELF);
        eq(Mode.DENY, AgentPolicy.check(c, "tap", BANK, AgentPolicy.TIER_LOGIN_ONLY).mode,
                "资金类应用的点按应 DENY");
        eq("tier_login_only", AgentPolicy.check(c, "tap", BANK, AgentPolicy.TIER_LOGIN_ONLY).rule,
                "拒绝规则名应为 tier_login_only");
        // 连「问」都不问：问多了手一滑就点了允许
        check(!AgentPolicy.check(c, "tap", BANK, AgentPolicy.TIER_LOGIN_ONLY).ask(),
                "资金类不该走 ASK 而应直接 DENY");
        // 打开银行 App 看余额/登录，仍允许——不能代操作 ≠ 不能启动
        eq(Mode.ALLOW, AgentPolicy.check(c, "app", BANK, AgentPolicy.TIER_LOGIN_ONLY).mode,
                "启动资金类应用应放行");
        eq(Mode.ALLOW, AgentPolicy.check(c, "scroll", BANK, AgentPolicy.TIER_LOGIN_ONLY).mode,
                "在资金类应用里翻页应放行（无副作用）");
        // 受限档（BLOCKED）判定上不拒绝，纯视觉降级由引擎另走
        eq(Mode.ALLOW, AgentPolicy.check(c, "tap", TAOBAO, AgentPolicy.TIER_BLOCKED).mode,
                "受限档不该在策略层拒绝");
    }

    // ------------------------------------------------------------ 写操作先问

    private static void confirmTier() {
        Config c = AgentPolicy.defaultConfig(SELF);
        Verdict v = AgentPolicy.check(c, "tap", WECHAT, AgentPolicy.TIER_CONFIRM);
        eq(Mode.ASK, v.mode, "CONFIRM 档的写动作应 ASK");
        eq("tier_confirm", v.rule, "ASK 规则名应为 tier_confirm");
        check(v.reason.contains("微信"), "询问文案应带应用中文名（实际「" + v.reason + "」）");
        // 非写动作不问
        eq(Mode.ALLOW, AgentPolicy.check(c, "app", WECHAT, AgentPolicy.TIER_CONFIRM).mode,
                "打开微信不该问");
        eq(Mode.ALLOW, AgentPolicy.check(c, "scroll", WECHAT, AgentPolicy.TIER_CONFIRM).mode,
                "在微信里翻页不该问");
        // AUTO 档不问
        eq(Mode.ALLOW, AgentPolicy.check(c, "tap", TAOBAO, AgentPolicy.TIER_AUTO).mode,
                "可全自动应用不该问");
    }

    // ------------------------------------------------------------ 外发确认

    private static void externalShare() {
        Config c = AgentPolicy.defaultConfig(SELF);
        Verdict v = AgentPolicy.check(c, "intent", "", "share", AgentPolicy.TIER_AUTO);
        eq(Mode.ASK, v.mode, "分享应 ASK");
        eq("external_share", v.rule, "分享规则名应为 external_share");
        // 其他 intent 子类型不受影响
        eq(Mode.ALLOW, AgentPolicy.check(c, "intent", "", "alarm", AgentPolicy.TIER_AUTO).mode,
                "设闹钟不该问");
        eq(Mode.ALLOW, AgentPolicy.check(c, "intent", "", "timer", AgentPolicy.TIER_AUTO).mode,
                "倒计时不该问");
        eq(Mode.ALLOW, AgentPolicy.check(c, "intent", "", "calendar", AgentPolicy.TIER_AUTO).mode,
                "建日程不该问");
        eq(Mode.ASK, AgentPolicy.check(c, "intent", "", "SHARE", AgentPolicy.TIER_AUTO).mode,
                "kind 大写不该漏判（应仍识别为 share）");
        // 关掉开关后放行
        Config off = new Config(SELF, true, false, false);
        eq(Mode.ALLOW, AgentPolicy.check(off, "intent", "", "share", AgentPolicy.TIER_AUTO).mode,
                "关掉外发确认后分享放行");
    }

    // ------------------------------------------------------------ 全局保守档

    private static void askAll() {
        Config c = new Config(SELF, true, true, true);
        eq(Mode.ASK, AgentPolicy.check(c, "tap", TAOBAO, AgentPolicy.TIER_AUTO).mode,
                "askAllWrites 下任何写动作都要问");
        eq(Mode.ALLOW, AgentPolicy.check(c, "app", TAOBAO, AgentPolicy.TIER_AUTO).mode,
                "askAllWrites 下启动应用仍不问");
        eq(Mode.ALLOW, AgentPolicy.check(c, "swipe", TAOBAO, AgentPolicy.TIER_AUTO).mode,
                "askAllWrites 下滑动仍不问");
    }

    // ------------------------------------------------------------ 优先级

    private static void precedence() {
        Config askAll = new Config(SELF, true, true, true);
        // 本应用保护赢过一切：自己也算「保守档要问」，但改自己必须直接拒
        eq("self_protect", AgentPolicy.check(askAll, "tap", SELF, AgentPolicy.TIER_LOGIN_ONLY).rule,
                "本应用保护应优先于资金类");
        // 资金类赢过 CONFIRM：既标了资金类又标了写操作先问，判 DENY
        eq(Mode.DENY, AgentPolicy.check(askAll, "tap", BANK, AgentPolicy.TIER_LOGIN_ONLY).mode,
                "资金类应优先于 askAllWrites");
        // 资金类赢过外发：在银行应用里分享也不做
        eq(Mode.DENY,
                AgentPolicy.check(askAll, "intent", SELF, "share", AgentPolicy.TIER_LOGIN_ONLY).mode,
                "本应用 + 分享：本应用保护优先");
        // CONFIRM 赢过 askAll（规则名要落到更具体的那条，便于统计）
        eq("tier_confirm", AgentPolicy.check(askAll, "tap", WECHAT, AgentPolicy.TIER_CONFIRM).rule,
                "CONFIRM 档规则名应优先于 ask_all");
    }

    // ------------------------------------------------------------ 不设防

    private static void permissiveMode() {
        Config p = AgentPolicy.permissive();
        for (String a : new String[]{"tap", "text", "intent", "open_api"}) {
            eq(Mode.ALLOW, AgentPolicy.check(p, a, SELF, AgentPolicy.TIER_LOGIN_ONLY).mode,
                    "permissive 下 " + a + " 应放行");
        }
        eq(Mode.ALLOW, AgentPolicy.check(null, "tap", TAOBAO, 0).mode, "cfg=null 应按 permissive 处理");
    }

    // ------------------------------------------------------------ 默认档

    private static void defaultConfigCase() {
        Config c = AgentPolicy.defaultConfig(SELF);
        check(c.protectSelf, "默认应保护本应用");
        check(c.askExternalShare, "默认应对分享确认");
        check(!c.askAllWrites, "默认不应逐步确认");
        eq(SELF, c.selfPackage, "默认应带本应用包名");
        Config empty = AgentPolicy.defaultConfig(null);
        eq("", empty.selfPackage, "selfPackage 为 null 应归一成空串");
        check(empty.protectSelf, "selfPackage 为空时开关仍在（由包名相等判断守住）");
    }

    // ------------------------------------------------------------ 展示名

    private static void labels() {
        eq("微信", AgentPolicy.displayName(WECHAT), "微信包名应转中文");
        eq("工商银行", AgentPolicy.displayName(BANK), "银行包名应转中文");
        eq("com.unknown.app", AgentPolicy.displayName("com.unknown.app"), "未知包名应原样返回");
        eq("", AgentPolicy.displayName(null), "null 应返回空串");
        eq("", AgentPolicy.displayName("  "), "空白应返回空串");
        // 文案里不该出现裸包名（用户看不懂）
        String reason = AgentPolicy.check(AgentPolicy.defaultConfig(SELF), "tap", WECHAT,
                AgentPolicy.TIER_CONFIRM).reason;
        check(!reason.contains("com.tencent.mm"), "询问文案不该出现裸包名（实际「" + reason + "」）");
    }

    // ------------------------------------------------------------ 健壮性

    private static void nullSafety() {
        Config c = AgentPolicy.defaultConfig(SELF);
        eq(Mode.ALLOW, AgentPolicy.check(c, null, TAOBAO, AgentPolicy.TIER_AUTO).mode,
                "action=null 应放行（下游会报未登记动作）");
        eq(Mode.ALLOW, AgentPolicy.check(c, "", TAOBAO, AgentPolicy.TIER_AUTO).mode,
                "action 空串应放行");
        eq(Mode.ALLOW, AgentPolicy.check(c, "tap", null, AgentPolicy.TIER_AUTO).mode,
                "targetPkg=null 时按未登记应用放行");
        eq(Mode.ALLOW, AgentPolicy.check(c, "tap", "", AgentPolicy.TIER_AUTO).mode,
                "targetPkg 空串时放行");
        eq(Mode.ALLOW, AgentPolicy.check(c, "tap", "  " + TAOBAO + "  ", AgentPolicy.TIER_AUTO).mode,
                "targetPkg 首尾空白应被裁掉");
        // 四参重载与五参重载一致
        eq(AgentPolicy.check(c, "intent", "", AgentPolicy.TIER_AUTO).mode,
                AgentPolicy.check(c, "intent", "", null, AgentPolicy.TIER_AUTO).mode,
                "四参重载应等价于 intentKind=null");

        // ---- 应用名兜底（2026-10-30 真机：闸门文案里出现过裸包名 com.bankofbeijing.mobilebanking）
        AgentPolicy.Config c2 = AgentPolicy.defaultConfig("com.dsh.agentlite");
        AgentPolicy.Verdict vRaw = AgentPolicy.check(c2, "tap", "com.bankofbeijing.mobilebanking",
                null, AgentPolicy.TIER_LOGIN_ONLY);
        check(vRaw.reason.contains("com.bankofbeijing.mobilebanking"),
                "没有 namer 时应如实回落到包名（不伪造名字）");
        AgentPolicy.Verdict vNamed = AgentPolicy.check(c2, "tap", "com.bankofbeijing.mobilebanking",
                null, AgentPolicy.TIER_LOGIN_ONLY, pkg -> "北京银行");
        check(!vNamed.reason.contains("com.bankofbeijing"),
                "有 namer 时拒绝文案不得出现裸包名：" + vNamed.reason);
        check(vNamed.reason.contains("北京银行"), "有 namer 时应显示应用名：" + vNamed.reason);
        // namer 抛异常 / 返回空 → 退回包名，不能把文案搞崩
        eq("com.bankofbeijing.mobilebanking",
                AgentPolicy.displayName("com.bankofbeijing.mobilebanking",
                        pkg -> { throw new IllegalStateException("boom"); }),
                "namer 抛异常时应退回包名");
        eq("com.bankofbeijing.mobilebanking",
                AgentPolicy.displayName("com.bankofbeijing.mobilebanking", pkg -> "  "),
                "namer 返回空白时应退回包名");
        // 表里已收录的不走 namer（单一真相源：别名表优先）
        eq("微信", AgentPolicy.displayName("com.tencent.mm", pkg -> "不该被调用"),
                "别名表命中时不应调用 namer");
    }

    // ---------------------------------------------------------------- 断言

    private static void eq(Object expect, Object actual, String msg) {
        boolean ok = expect == null ? actual == null : expect.equals(actual);
        check(ok, msg + "（期望 " + expect + "，实际 " + actual + "）");
    }

    private static void check(boolean ok, String msg) {
        if (ok) {
            pass++;
        } else {
            fail++;
            System.out.println("  ✗ " + msg);
        }
    }

    private AgentPolicyTest() { }
}
