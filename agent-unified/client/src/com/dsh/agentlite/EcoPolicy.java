// SPDX-License-Identifier: Apache-2.0

package com.dsh.agentlite;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * 生态可达性清单（报告 §5.3.2 / §9.3.1）：App 四档梯度，数据化、可编辑、禁止写死。
 *  - AUTO       可全自动：可登录且可被 AI 完整操作
 *  - LOGIN_ONLY 可登录但不可 AI 操作：用户可手动用，AI 不得代操作（有替代 App 则自动切换）
 *  - BLOCKED    受限：应用风控屏蔽无障碍节点——降级为纯视觉模式（截图+模拟点击），
 *               用户授权后尝试，失败如实归因
 *  - CONFIRM    可全自动，但每个写动作都要用户确认（社交/支付/短信这类「点错就发出去」的应用）
 *
 * <p>档位常量定义在 {@link AgentPolicy}（纯逻辑、可桌面单测），本类只负责<b>存</b>，
 * 判定规则由 {@link AgentPolicy#check} 执行。
 *
 * 默认数据为 2025-12-10 新京报 23 款实测快照（报告 §9.3.1），属于历史时点数据，
 * 清单会随生态变化，用户可在「生态」管理页逐条改档。
 */
public final class EcoPolicy {
    public static final int AUTO = AgentPolicy.TIER_AUTO;
    public static final int LOGIN_ONLY = AgentPolicy.TIER_LOGIN_ONLY;
    public static final int BLOCKED = AgentPolicy.TIER_BLOCKED;
    public static final int CONFIRM = AgentPolicy.TIER_CONFIRM;

    public static final class Entry {
        public String name;     // 中文名（展示 + 任务文本扫描）
        public String pkg;      // 包名
        public int tier;
        public String altName;  // 替代应用名（可空）
        public String altPkg;   // 替代应用包名（可空）
    }

    private static final String FILE = "agent_eco";
    /** 一次性迁移标记：旧版每次构造都清空 json 键，导致 UI 改档永不生效（2026-10-30 修）。 */
    private static final String KEY_MIGRATED = "v2_migrated";
    private final SharedPreferences sp;

    public EcoPolicy(Context ctx) {
        sp = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE);
        // 旧版（2025-12 前）曾把 23 款实测的阻断结果直接写进 json，导致用户装了的购物 App
        // 一进来就是「不可操作」。迁移只做一次：清掉那批历史数据，之后尊重用户自己的改动。
        // 原实现无条件 remove("json")，等于每次启动都抹掉用户在「应用限制」里的选择。
        if (!sp.getBoolean(KEY_MIGRATED, false)) {
            sp.edit().remove("json").putBoolean(KEY_MIGRATED, true).apply();
        }
    }

    /** 全部条目（默认清单见 {@link #defaults()}）。 */
    public List<Entry> entries() {
        String json = sp.getString("json", null);
        if (json != null) {
            try {
                JSONArray arr = new JSONArray(json);
                List<Entry> out = new ArrayList<>();
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    Entry e = new Entry();
                    e.name = o.optString("name");
                    e.pkg = o.optString("pkg");
                    e.tier = o.optInt("tier");
                    e.altName = o.optString("altName", null);
                    e.altPkg = o.optString("altPkg", null);
                    out.add(e);
                }
                return out;
            } catch (Exception ignored) { }
        }
        return defaults();
    }

    public void save(List<Entry> list) {
        try {
            JSONArray arr = new JSONArray();
            for (Entry e : list) {
                JSONObject o = new JSONObject();
                o.put("name", e.name);
                o.put("pkg", e.pkg);
                o.put("tier", e.tier);
                if (e.altName != null) o.put("altName", e.altName);
                if (e.altPkg != null) o.put("altPkg", e.altPkg);
                arr.put(o);
            }
            sp.edit().putString("json", arr.toString()).apply();
        } catch (Exception ignored) { }
    }

    public void reset() { sp.edit().remove("json").apply(); }

    /** 按包名或中文名查条目；未登记返回 null（=默认可全自动）。 */
    public Entry find(String pkgOrName) {
        if (pkgOrName == null) return null;
        for (Entry e : entries()) {
            if (e.pkg.equals(pkgOrName) || e.name.equals(pkgOrName)) return e;
        }
        return null;
    }

    /** 查档位；未登记或查询失败一律 {@link #AUTO}（保持历史行为：不认识的 App 不拦）。 */
    public int tierOf(String pkgOrName) {
        Entry e = find(pkgOrName);
        return e == null ? AUTO : e.tier;
    }

    /** 二档失败话术（报告 §4.3.2 范式：任务失败 + 实验室功能自我定位 + 归因）。 */
    public String loginOnlyMsg(Entry e) {
        return "本功能属于实验室能力，现不支持对「" + e.name
                + "」的 AI 操作（可手动登录使用）。如需继续，请手动完成该环节";
    }

    /** 三档话术：受限应用纯视觉模式也走不通时的归因。 */
    public String blockedMsg(Entry e) {
        return "「" + e.name
                + "」屏蔽了无障碍读取，纯视觉模式（截图+模拟点击）下仍无法完成，请手动使用该应用";
    }

    public static String tierLabel(int tier) {
        switch (tier) {
            case LOGIN_ONLY: return "可登录·不可AI操作";
            case BLOCKED: return "受限·纯视觉尝试";
            case CONFIRM: return "可全自动·写操作先问";
            default: return "可全自动";
        }
    }

    /**
     * 默认清单。
     *
     * <p>购物、生活、导航类默认全自动——这是本产品的核心价值场景，一进来就问东问西没有意义。
     * 但三类应用按「点错就不可撤销」的程度收紧：
     * <ul>
     *   <li>资金类 → {@link #LOGIN_ONLY}：转账、理财、还款这类动作错了没有撤销键，AI 不代做。</li>
     *   <li>社交/支付/短信 → {@link #CONFIRM}：发消息、付款、发短信一旦发出即抵达对方，
     *       保留 AI 操作能力但每一步都过用户。</li>
     * </ul>
     * 这些只是<b>默认值</b>：用户可在「应用限制」里逐条改回全自动。
     */
    private static List<Entry> defaults() {
        List<Entry> l = new ArrayList<>();
        // 资金类：AI 不代操作
        l.add(e("工商银行", "com.icbc", LOGIN_ONLY, null, null));
        l.add(e("建设银行", "com.chinamworld.main", LOGIN_ONLY, null, null));
        l.add(e("农业银行", "com.android.bankabc", LOGIN_ONLY, null, null));
        l.add(e("中国银行", "com.chinamworld.bocmbci", LOGIN_ONLY, null, null));
        l.add(e("招商银行", "cmb.pb", LOGIN_ONLY, null, null));
        l.add(e("交通银行", "com.bankcomm.Bankcomm", LOGIN_ONLY, null, null));
        l.add(e("邮储银行", "com.yitong.mbank.psbc", LOGIN_ONLY, null, null));
        l.add(e("云闪付", "com.unionpay", LOGIN_ONLY, null, null));
        // 社交/支付/短信：写操作先问
        l.add(e("微信", "com.tencent.mm", CONFIRM, null, null));
        l.add(e("QQ", "com.tencent.mobileqq", CONFIRM, null, null));
        l.add(e("支付宝", "com.eg.android.AlipayGphone", CONFIRM, null, null));
        l.add(e("短信", "com.android.mms", CONFIRM, null, null));
        // 购物/生活/导航：全自动（核心场景）
        l.add(e("淘宝", "com.taobao.taobao", AUTO, null, null));
        l.add(e("京东", "com.jingdong.app.mall", AUTO, null, null));
        l.add(e("拼多多", "com.xunmeng.pinduoduo", AUTO, null, null));
        l.add(e("闲鱼", "com.taobao.idlefish", AUTO, null, null));
        l.add(e("美团", "com.sankuai.meituan", AUTO, null, null));
        l.add(e("美团外卖", "com.sankuai.meituan.takeoutnew", AUTO, null, null));
        l.add(e("高德地图", "com.autonavi.minimap", AUTO, null, null));
        return l;
    }

    private static Entry e(String name, String pkg, int tier, String altName, String altPkg) {
        Entry en = new Entry();
        en.name = name; en.pkg = pkg; en.tier = tier;
        en.altName = altName; en.altPkg = altPkg;
        return en;
    }
}
