// SPDX-License-Identifier: Apache-2.0

package com.dsh.agentlite;

import java.util.ArrayList;
import java.util.List;

/**
 * {@code intent} 动作的参数校验与规范化——**纯逻辑层**（零 android / org.json 依赖，
 * 桌面 JVM 可直接回归，见 {@code tests/IntentParamsTest.java}）。
 *
 * <p>来源：横向对比 {@code ccch1mneyyy/dsh-Go} 的 {@code intent} 工具
 * （alarm/timer/calendar/dial/sms_draft/share/navigate/settings）。它的做法是
 * **走系统 Intent，不点界面**：闹钟、计时、日程、分享这类操作交给系统应用去完成，
 * 不依赖目标 App 的 UI 结构与版本，也不会被开屏广告/引导页拦路。
 *
 * <p>本项目此前只有 {@code open_api}（dial/sms/browse/应用内搜索）与 {@code open_url}
 * 两条直达路，闹钟/日程/分享都只能「找图标→点加号→填表单」，一步能完成的事要五步。
 * 本类补齐参数面，{@code AgentEngine.exec()} 的 {@code intent} 分支负责构造 Intent。
 *
 * <p><b>红线</b>：本类只做**校验与规范化**，不发起任何系统调用；参数不合法必须返回
 * {@link Plan#error}，执行层据此拒绝执行并回灌原因——绝不静默降级成「打开应用让用户自己填」。
 */
public final class IntentParams {

    /** 事务类型（与提示词里的 kind 取值一一对应）。 */
    public enum Kind { ALARM, TIMER, CALENDAR, SHARE, UNKNOWN }

    /** 计时器上限：24 小时（更长的周期应改用 alarm 或日程，避免定时器语义被滥用）。 */
    public static final int MAX_TIMER_SECONDS = 24 * 60 * 60;

    /** 分享正文上限：10000 字（超过说明模型把整篇文档塞进一次分享，属用法错误）。 */
    public static final int MAX_SHARE_CHARS = 10000;

    /**
     * 规范化后的执行计划。{@link #error} 非空表示**校验失败、不得执行**；
     * 其余字段在 error 为空时才有意义（按 {@link #kind} 取用对应字段）。
     */
    public static final class Plan {
        public final Kind kind;
        /** 非空 = 校验失败原因（执行层必须拒绝并回灌，不得执行半个动作）。 */
        public final String error;

        // ---- alarm ----
        public final int hour;
        public final int minute;
        /** 闹钟备注 / 计时器名称，可空。 */
        public final String label;
        /** 设置完是否直接跳过系统闹钟界面（EXTRA_SKIP_UI）。 */
        public final boolean skipUi;
        /** 重复日：1=周一 … 7=周日；空数组=只响一次。 */
        public final int[] days;

        // ---- timer ----
        public final int seconds;

        // ---- calendar ----
        public final long beginMillis;
        public final int minutes;
        public final String title;
        public final String location;
        public final String description;

        // ---- share ----
        public final String text;
        public final String subject;

        private Plan(Kind kind, String error, int hour, int minute, String label, boolean skipUi,
                     int[] days, int seconds, long beginMillis, int minutes, String title,
                     String location, String description, String text, String subject) {
            this.kind = kind;
            this.error = error;
            this.hour = hour;
            this.minute = minute;
            this.label = label;
            this.skipUi = skipUi;
            this.days = days;
            this.seconds = seconds;
            this.beginMillis = beginMillis;
            this.minutes = minutes;
            this.title = title;
            this.location = location;
            this.description = description;
            this.text = text;
            this.subject = subject;
        }

        private static Plan of(Kind kind, String error) {
            return new Plan(kind, error, 0, 0, "", false, new int[0], 0, 0L, 0,
                    "", "", "", "", "");
        }

        private static Plan alarm(int hour, int minute, String label, boolean skipUi, int[] days) {
            return new Plan(Kind.ALARM, null, hour, minute, label, skipUi, days, 0, 0L, 0,
                    "", "", "", "", "");
        }

        private static Plan timer(int seconds, String label) {
            return new Plan(Kind.TIMER, null, 0, 0, label, false, new int[0], seconds, 0L, 0,
                    "", "", "", "", "");
        }

        private static Plan calendar(long beginMillis, int minutes, String title, String location, String description) {
            return new Plan(Kind.CALENDAR, null, 0, 0, "", false, new int[0], 0, beginMillis, minutes,
                    title, location, description, "", "");
        }

        private static Plan share(String text, String subject) {
            return new Plan(Kind.SHARE, null, 0, 0, "", false, new int[0], 0, 0L, 0,
                    "", "", "", text, subject);
        }

        /** 一次可读的执行回执（写日志 / 回灌模型用）。 */
        public String describe() {
            switch (kind) {
                case ALARM: {
                    StringBuilder sb = new StringBuilder("intent alarm ")
                            .append(two(hour)).append(':').append(two(minute));
                    if (days.length > 0) {
                        sb.append(" 每周");
                        for (int i = 0; i < days.length; i++) {
                            if (i > 0) sb.append('/');
                            sb.append(dayName(days[i]));
                        }
                    }
                    if (label != null && !label.isEmpty()) sb.append(" 「").append(label).append('」');
                    return sb.toString();
                }
                case TIMER:
                    return "intent timer " + seconds + "s"
                            + (label == null || label.isEmpty() ? "" : " 「" + label + "」");
                case CALENDAR:
                    return "intent calendar 「" + title + "」 开始 " + beginMillis
                            + " 时长 " + minutes + "min";
                case SHARE:
                    return "intent share(" + (text == null ? 0 : text.length()) + "字)";
                default:
                    return "intent " + kind;
            }
        }
    }

    private static String two(int v) {
        return v < 10 ? "0" + v : String.valueOf(v);
    }

    private static String dayName(int d) {
        switch (d) {
            case 1: return "一";
            case 2: return "二";
            case 3: return "三";
            case 4: return "四";
            case 5: return "五";
            case 6: return "六";
            case 7: return "日";
            default: return String.valueOf(d);
        }
    }

    private IntentParams() { }

    /** kind 字符串 → 枚举；未登记返回 {@link Kind#UNKNOWN}（执行层必须拒绝）。 */
    public static Kind kindOf(String kind) {
        if (kind == null) return Kind.UNKNOWN;
        switch (kind.trim().toLowerCase()) {
            case "alarm": return Kind.ALARM;
            case "timer": return Kind.TIMER;
            case "calendar": return Kind.CALENDAR;
            case "share": return Kind.SHARE;
            default: return Kind.UNKNOWN;
        }
    }

    /** 闹钟：hour/minute 必填，days 用 "1,3,5" 表示每周一三五。 */
    public static Plan alarm(int hour, int minute, String label, String daysCsv, boolean skipUi) {
        if (hour < 0 || hour > 23) {
            return Plan.of(Kind.ALARM, "alarm 的 hour 必须在 0~23 之间（收到 " + hour + "）");
        }
        if (minute < 0 || minute > 59) {
            return Plan.of(Kind.ALARM, "alarm 的 minute 必须在 0~59 之间（收到 " + minute + "）");
        }
        int[] days;
        try {
            days = parseDays(daysCsv);
        } catch (IllegalArgumentException e) {
            return Plan.of(Kind.ALARM, e.getMessage());
        }
        return Plan.alarm(hour, minute, trim(label), skipUi, days);
    }

    /** 计时器：seconds 1~86400，超出上限直接拒绝（不做静默截断）。 */
    public static Plan timer(int seconds, String label) {
        if (seconds < 1) {
            return Plan.of(Kind.TIMER, "timer 的 seconds 必须 ≥1（收到 " + seconds + "）");
        }
        if (seconds > MAX_TIMER_SECONDS) {
            return Plan.of(Kind.TIMER, "timer 的 seconds 超过 24 小时上限（收到 " + seconds
                    + "）；更长的周期请改用 alarm 或 calendar");
        }
        return Plan.timer(seconds, trim(label));
    }

    /** 日程：开始时间用 epoch 毫秒（模型侧把「明天下午三点」换算好），默认 60 分钟。 */
    public static Plan calendar(String title, long beginMillis, int minutes, String location, String description) {
        String t = trim(title);
        if (t.isEmpty()) {
            return Plan.of(Kind.CALENDAR, "calendar 需要 title（日程标题不能为空）");
        }
        if (beginMillis <= 0L) {
            return Plan.of(Kind.CALENDAR, "calendar 需要 begin_ms（epoch 毫秒；请把用户说的时间换算成绝对时间）");
        }
        int m = minutes <= 0 ? 60 : minutes;
        if (m > 24 * 60) {
            return Plan.of(Kind.CALENDAR, "calendar 的 minutes 不能超过 1440（一天）");
        }
        return Plan.calendar(beginMillis, m, t, trim(location), trim(description));
    }

    /** 分享：text 必填；subject 可空（部分应用拿它当标题）。 */
    public static Plan share(String text, String subject) {
        String body = trim(text);
        if (body.isEmpty()) {
            return Plan.of(Kind.SHARE, "share 需要 text（要分享的内容不能为空）");
        }
        if (body.length() > MAX_SHARE_CHARS) {
            return Plan.of(Kind.SHARE, "share 的 text 超过 " + MAX_SHARE_CHARS
                    + " 字上限（收到 " + body.length() + "）");
        }
        return Plan.share(body, trim(subject));
    }

    /**
     * 本项目的 day（1=周一 … 7=周日）→ {@code java.util.Calendar} 的星期常量
     * （{@code Calendar.SUNDAY=1, MONDAY=2, … SATURDAY=7}）。
     *
     * <p>这是 intent 动作里最容易写错的一处：{@code AlarmClock.EXTRA_DAYS} 吃的是
     * Calendar 常量，而用户说「周一到周五」时天然是 1~5。直接把 1~5 塞进 EXTRA_DAYS
     * 会变成「周日到周四」——闹钟早响一天，且不会报错。故单独抽成可测函数。
     */
    public static int toCalendarDay(int day) {
        if (day < 1 || day > 7) {
            throw new IllegalArgumentException("day 必须在 1(周一)~7(周日) 之间（收到 " + day + "）");
        }
        return (day % 7) + 1;   // 1→2(周一) … 6→7(周六) … 7→1(周日)
    }

    /** "1,3,5" → {1,3,5}；空串/null → 空数组；越界/非数字抛 IllegalArgumentException。 */
    static int[] parseDays(String csv) {
        String s = trim(csv);
        if (s.isEmpty()) return new int[0];
        List<Integer> out = new ArrayList<>();
        for (String part : s.split(",")) {
            String p = part.trim();
            if (p.isEmpty()) continue;
            int d;
            try {
                d = Integer.parseInt(p);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException(
                        "alarm 的 days 必须是 1~7 的逗号分隔数字（收到「" + p + "」）");
            }
            if (d < 1 || d > 7) {
                throw new IllegalArgumentException(
                        "alarm 的 days 每项必须是 1(周一)~7(周日)（收到 " + d + "）");
            }
            if (!out.contains(d)) out.add(d);
        }
        int[] arr = new int[out.size()];
        for (int i = 0; i < arr.length; i++) arr[i] = out.get(i);
        return arr;
    }

    private static String trim(String s) {
        return s == null ? "" : s.trim();
    }
}
