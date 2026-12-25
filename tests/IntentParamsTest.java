// SPDX-License-Identifier: Apache-2.0
//
// 桌面 JVM 回归：intent 事务层参数校验（纯逻辑，零 android / org.json 依赖）。
//   javac --release 11 -encoding UTF-8 -d "$TMP" tests/IntentParamsTest.java \
//     agent-lite/src/com/dsh/agentlite/IntentParams.java
//   java -cp "$TMP" IntentParamsTest
//
// 为什么值得单独测：intent 动作把「设闹钟 / 倒计时 / 建日程 / 分享一段文字」这类
// 一次点击就能完成的事，从「找图标→点加号→填表单→保存」的五步点击链里救了出来。
// 但代价是参数从「点哪个坐标」变成了「交给系统应用去落地」——一旦参数错了，
// 错的东西会被持久化进用户的真实闹钟/日历/发件框里，而且**系统不会报错**：
//   · days 映射错了 → 闹钟早响一天，用户第二天迟到才知道；
//   · minutes 被静默截断 → 日程长度不对，会议时间被挤掉；
//   · 空 title 被放过 → 日历里出现一条无名日程，用户不敢删。
// 所以这里的断言一律偏向「宁可拒绝，不可猜」：任何越界都必须是 error，不做截断/补默认。

import com.dsh.agentlite.IntentParams;
import com.dsh.agentlite.IntentParams.Kind;
import com.dsh.agentlite.IntentParams.Plan;

public final class IntentParamsTest {

    private static int pass = 0, fail = 0;

    public static void main(String[] args) {
        kinds();
        calendarDayMapping();
        alarms();
        alarmDays();
        timers();
        calendars();
        shares();
        receipts();

        System.out.println();
        System.out.println("通过 " + pass + " / 失败 " + fail);
        if (fail > 0) System.exit(1);
    }

    // ---------------------------------------------------------------- kind

    private static void kinds() {
        System.out.println("== kind 解析 ==");
        eq(Kind.ALARM, IntentParams.kindOf("alarm"), "alarm");
        eq(Kind.TIMER, IntentParams.kindOf("TIMER"), "大小写不敏感");
        eq(Kind.CALENDAR, IntentParams.kindOf(" calendar "), "首尾空白");
        eq(Kind.SHARE, IntentParams.kindOf("share"), "share");
        // 未登记必须给 UNKNOWN 而不是抛异常：执行层要用它拼出「可用值」提示回灌模型。
        eq(Kind.UNKNOWN, IntentParams.kindOf("navigate"), "navigate 未登记（本项目导航走 open_url）");
        eq(Kind.UNKNOWN, IntentParams.kindOf(""), "空串");
        eq(Kind.UNKNOWN, IntentParams.kindOf(null), "null");
    }

    // ------------------------------------------------------- day 映射（高风险）

    private static void calendarDayMapping() {
        System.out.println("== day 映射（1=周一…7=周日 → Calendar 常量）==");
        // Calendar.SUNDAY=1, MONDAY=2 … SATURDAY=7
        eq(2, IntentParams.toCalendarDay(1), "周一 → Calendar.MONDAY(2)");
        eq(3, IntentParams.toCalendarDay(2), "周二 → 3");
        eq(4, IntentParams.toCalendarDay(3), "周三 → 4");
        eq(5, IntentParams.toCalendarDay(4), "周四 → 5");
        eq(6, IntentParams.toCalendarDay(5), "周五 → 6");
        eq(7, IntentParams.toCalendarDay(6), "周六 → Calendar.SATURDAY(7)");
        eq(1, IntentParams.toCalendarDay(7), "周日 → Calendar.SUNDAY(1)");
        throwsOn(() -> IntentParams.toCalendarDay(0), "day=0 必须拒绝");
        throwsOn(() -> IntentParams.toCalendarDay(8), "day=8 必须拒绝");
    }

    // ---------------------------------------------------------------- alarm

    private static void alarms() {
        System.out.println("== alarm ==");
        Plan p = IntentParams.alarm(7, 30, "  起床  ", "", true);
        isNull(p.error, "合法闹钟不报错");
        eq(Kind.ALARM, p.kind, "kind");
        eq(7, p.hour, "hour");
        eq(30, p.minute, "minute");
        eq("起床", p.label, "label 首尾空白被裁掉");
        eq(0, p.days.length, "days 空 = 只响一次");
        eq(true, p.skipUi, "skip_ui 透传");

        isNull(IntentParams.alarm(0, 0, "", "", false).error, "00:00 合法");
        isNull(IntentParams.alarm(23, 59, "", "", false).error, "23:59 合法");
        hasError(IntentParams.alarm(24, 0, "", "", false), "hour=24 必须拒绝");
        hasError(IntentParams.alarm(-1, 0, "", "", false), "hour=-1 必须拒绝（缺字段的默认值）");
        hasError(IntentParams.alarm(7, 60, "", "", false), "minute=60 必须拒绝");
        hasError(IntentParams.alarm(7, -1, "", "", false), "minute=-1 必须拒绝");
        // 错误文案要能直接回灌给模型，必须带上收到的值，否则模型不知道该改成什么。
        contains(IntentParams.alarm(24, 0, "", "", false).error, "24", "错误文案回显 hour");
    }

    private static void alarmDays() {
        System.out.println("== alarm.days ==");
        int[] d = IntentParams.alarm(7, 0, "", "1,3,5", false).days;
        eq(3, d.length, "三个重复日");
        eq(1, d[0], "第 1 项");
        eq(3, d[1], "第 2 项");
        eq(5, d[2], "第 3 项");

        eq(5, IntentParams.alarm(7, 0, "", "1,2,3,4,5", false).days.length, "工作日 5 天");
        eq(2, IntentParams.alarm(7, 0, "", "1,1,3", false).days.length, "重复项去重（1,1,3 → 1,3）");
        eq(2, IntentParams.alarm(7, 0, "", " 7 , 1 ", false).days.length, "空白与周日");

        hasError(IntentParams.alarm(7, 0, "", "0", false), "day=0 必须拒绝");
        hasError(IntentParams.alarm(7, 0, "", "8", false), "day=8 必须拒绝");
        hasError(IntentParams.alarm(7, 0, "", "abc", false), "非数字必须拒绝（不做静默忽略）");
        hasError(IntentParams.alarm(7, 0, "", "1,x", false), "部分非法整串拒绝");
    }

    // ---------------------------------------------------------------- timer

    private static void timers() {
        System.out.println("== timer ==");
        Plan p = IntentParams.timer(600, "煮面");
        isNull(p.error, "合法计时器");
        eq(600, p.seconds, "seconds");
        eq("煮面", p.label, "label");

        isNull(IntentParams.timer(1, "").error, "1 秒合法");
        isNull(IntentParams.timer(IntentParams.MAX_TIMER_SECONDS, "").error, "24 小时上界合法");
        hasError(IntentParams.timer(0, ""), "0 秒必须拒绝");
        hasError(IntentParams.timer(-5, ""), "负数必须拒绝");
        hasError(IntentParams.timer(IntentParams.MAX_TIMER_SECONDS + 1, ""), "超上限必须拒绝（不做截断）");
    }

    // ------------------------------------------------------------- calendar

    private static void calendars() {
        System.out.println("== calendar ==");
        long begin = 1789000000000L;
        Plan p = IntentParams.calendar("周会", begin, 30, "会议室A", "讨论排期");
        isNull(p.error, "合法日程");
        eq("周会", p.title, "title");
        eq(begin, p.beginMillis, "beginMillis");
        eq(30, p.minutes, "minutes");
        eq("会议室A", p.location, "location");
        eq("讨论排期", p.description, "description");

        eq(60, IntentParams.calendar("x", begin, 0, "", "").minutes, "minutes 缺省补 60");
        eq(60, IntentParams.calendar("x", begin, -3, "", "").minutes, "负数 minutes 也补 60");
        hasError(IntentParams.calendar("", begin, 30, "", ""), "空 title 必须拒绝");
        hasError(IntentParams.calendar("   ", begin, 30, "", ""), "纯空白 title 必须拒绝");
        hasError(IntentParams.calendar("x", 0L, 30, "", ""), "begin_ms 缺失必须拒绝");
        hasError(IntentParams.calendar("x", -1L, 30, "", ""), "负数 begin_ms 必须拒绝");
        hasError(IntentParams.calendar("x", begin, 1441, "", ""), "超过一天必须拒绝");
    }

    // ---------------------------------------------------------------- share

    private static void shares() {
        System.out.println("== share ==");
        Plan p = IntentParams.share("  你好世界  ", "标题");
        isNull(p.error, "合法分享");
        eq("你好世界", p.text, "text 首尾空白");
        eq("标题", p.subject, "subject");

        isNull(IntentParams.share("x", "").error, "subject 可空");
        hasError(IntentParams.share("", "t"), "空正文必须拒绝");
        hasError(IntentParams.share("   ", "t"), "纯空白正文必须拒绝");

        StringBuilder big = new StringBuilder();
        for (int i = 0; i <= IntentParams.MAX_SHARE_CHARS; i++) big.append('a');
        hasError(IntentParams.share(big.toString(), ""), "超 10000 字必须拒绝（不静默截断）");
    }

    // -------------------------------------------------------------- receipt

    private static void receipts() {
        System.out.println("== describe 回执 ==");
        String a = IntentParams.alarm(7, 5, "起床", "1,2", true).describe();
        contains(a, "07:05", "闹钟回执补零");
        contains(a, "起床", "闹钟回执带备注");
        contains(a, "每周一/二", "闹钟回执带重复日");

        contains(IntentParams.alarm(9, 0, "", "", false).describe(), "09:00", "不重复时不出现「每周」");

        contains(IntentParams.timer(90, "").describe(), "90s", "计时器回执带秒数");

        String c = IntentParams.calendar("周会", 1789000000000L, 45, "", "").describe();
        contains(c, "周会", "日程回执带标题");
        contains(c, "45min", "日程回执带时长");

        contains(IntentParams.share("abc", "").describe(), "3字", "分享回执带字数");
    }

    // --------------------------------------------------------------- helpers

    private interface Boom { void run(); }

    private static void throwsOn(Boom b, String msg) {
        try {
            b.run();
            fail++;
            System.out.println("  ✗ " + msg + "（未抛异常）");
        } catch (IllegalArgumentException e) {
            pass++;
        } catch (RuntimeException e) {
            fail++;
            System.out.println("  ✗ " + msg + "（抛了 " + e.getClass().getSimpleName() + "）");
        }
    }

    private static void isNull(Object v, String msg) {
        check(v == null, msg + "（实际 " + v + "）");
    }

    private static void hasError(Plan p, String msg) {
        check(p.error != null && !p.error.isEmpty(), msg);
    }

    private static void contains(String hay, String needle, String msg) {
        check(hay != null && hay.contains(needle), msg + "（实际「" + hay + "」）");
    }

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

    private IntentParamsTest() { }
}
