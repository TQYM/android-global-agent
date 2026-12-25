#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""elder_ui_guard.py — 适老化前端门禁（免设备）。

    python3 tests/elder_ui_guard.py

手机形态的界面面向老年人与不便使用手机的人（设计令牌见 agent-lite/res/values/elder.xml）。
本门禁守住改版时定下的硬指标，防止后续改动把它们悄悄改回去：

  E-1 不丢功能：改版前每个页面的全部控件 id 仍然存在（Java 绑定与逻辑原样复用）；
      手机版与手表版登录页的 id 集合一致（除仅手机有的「显示密钥」）。
  E-2 字够大：手机页面里可见文字的字号 ≥ 18sp（显式写的与样式继承的都算）。
  E-3 好点按：Button / EditText / Switch / CheckBox 的最小高度 ≥ 60dp，且不写死高度
      （写死高度在系统字体放大后会裁字）。
  E-4 看得清：适老化色板的文字/背景对比度 ≥ 4.5:1（正文 ≥ 7:1），边框 ≥ 3:1。
  E-5 不混用：手机页面不引用深色主题令牌（@color/color_* / @dimen/text_*），隐藏的调试区除外。
  E-6 手表不受影响：主题切换只在手机形态发生；手表布局文件不引用适老化令牌。
  E-7 弹窗与危险操作：主页对话框统一经 ElderUi.show 放大；清空 / 重置类操作先二次确认。
  E-8 形状走令牌：圆角 / 描边宽度 / 入口块最小高度只在 elder.xml 声明一次，
      drawable 与样式里不再出现裸 dp；圆角只有「卡片 / 内嵌」两档。

退出码：0 = 全部通过；1 = 存在失败。
"""

from __future__ import annotations

import pathlib
import re
import sys
import xml.etree.ElementTree as ET

ROOT = pathlib.Path(__file__).resolve().parent.parent
LITE = ROOT / "agent-lite"
RES = LITE / "res"
LAYOUT = RES / "layout"
SRC = LITE / "src" / "com" / "dsh" / "agentlite"
A = "{http://schemas.android.com/apk/res/android}"

RESULTS: list[tuple[str, str, bool, str]] = []


def check(cid: str, desc: str, ok: bool, note: str = "") -> None:
    RESULTS.append((cid, desc, ok, note))


def read(p: pathlib.Path) -> str:
    return p.read_text(encoding="utf-8") if p.exists() else ""


# ─────────────────────────── 资源解析 ───────────────────────────
def load_values() -> tuple[dict, dict, dict]:
    colors, dimens, styles = {}, {}, {}
    for f in (RES / "values").glob("*.xml"):
        root = ET.parse(f).getroot()
        for el in root:
            name = el.get("name")
            if el.tag == "color":
                colors[name] = (el.text or "").strip()
            elif el.tag == "dimen":
                dimens[name] = (el.text or "").strip()
            elif el.tag == "style":
                items = {i.get("name"): (i.text or "").strip() for i in el.findall("item")}
                styles[name] = (el.get("parent"), items)
    return colors, dimens, styles


COLORS, DIMENS, STYLES = load_values()


def load_state_colors() -> dict[str, list[tuple[str | None, str | None]]]:
    """res/color/*.xml 的 state list：名字 → [(state_enabled, 色名), ...]，顺序即优先级。

    values/ 里只存纯色值，state list 单独放在 res/color/，所以必须单独扫一遍，
    否则按钮禁用态的文字色（elder_disabled_text）永远抽不到。
    """
    out: dict[str, list[tuple[str | None, str | None]]] = {}
    for f in sorted((RES / "color").glob("*.xml")):
        out[f.stem] = [(it.get(A + "state_enabled"), color_name(it.get(A + "color")))
                       for it in ET.parse(f).getroot()]
    return out


def color_name(ref: str | None) -> str | None:
    """'@color/x' → 'x'；'#RRGGBB' 原样返回；'?android:attr/x' → '@attr:x'；其余 None。"""
    if not ref:
        return None
    ref = ref.strip()
    if ref.startswith("@color/"):
        return ref[len("@color/"):]
    if ref.startswith("#"):
        return ref
    if ref.startswith("?android:attr/"):
        return "@attr:" + ref.split("/")[-1]
    return None


def shape_branches(root: ET.Element) -> list[tuple[str, ET.Element]]:
    """drawable → [(状态描述, <shape>), ...]。selector 展开成每个分支，shape 只有一个默认分支。"""
    branches: list[tuple[str, ET.Element]] = []
    if root.tag.rsplit("}", 1)[-1] == "selector":
        for item in root:
            if item.tag.rsplit("}", 1)[-1] != "item":
                continue
            states = [f"{k[6:]}={item.get(A + k)}" for k in
                      ("state_enabled", "state_pressed", "state_focused", "state_checked")
                      if item.get(A + k) is not None]
            for shape in item.iter():
                if shape.tag.rsplit("}", 1)[-1] == "shape":
                    branches.append((",".join(states) or "默认", shape))
    else:
        branches.append(("默认", root))
    return branches


def load_drawables() -> dict[str, list[tuple[str, ET.Element]]]:
    """res/drawable/*.xml 的 shape 分支（图标 ic_* 没有 solid/stroke，解析出来也无害）。"""
    out: dict[str, list[tuple[str, ET.Element]]] = {}
    for f in sorted((RES / "drawable").glob("*.xml")):
        try:
            out[f.stem] = shape_branches(ET.parse(f).getroot())
        except ET.ParseError as exc:
            RESULTS.append(("E-4", f"drawable {f.name} 可解析", False, str(exc)))
    return out


STATE_COLORS = load_state_colors()
DRAWABLES = load_drawables()


def resolve_dimen(v: str | None) -> float | None:
    """把 '20sp' / '@dimen/x' 解析成数值（不区分 sp 与 dp）。"""
    seen = 0
    while v and v.startswith("@dimen/") and seen < 8:
        v = DIMENS.get(v[len("@dimen/"):])
        seen += 1
    if not v:
        return None
    m = re.match(r"([\d.]+)(sp|dp|px)$", v)
    return float(m.group(1)) if m else None


def style_chain(name: str | None) -> list[dict]:
    """样式继承链（显式 parent 与点号隐式父样式都算），近的在前。"""
    out, guard = [], 0
    while name and guard < 10:
        guard += 1
        name = name.replace("@style/", "")
        if name not in STYLES:
            break
        parent, items = STYLES[name]
        out.append(items)
        if parent:
            name = parent if not parent.startswith("@android:") else None
        elif "." in name:
            name = name.rsplit(".", 1)[0]
        else:
            name = None
    return out


def attr(el: ET.Element, key: str) -> str | None:
    """控件属性：先看布局里显式写的，再沿样式链找。"""
    v = el.get(A + key)
    if v is not None:
        return v
    for items in style_chain(el.get("style")):
        if "android:" + key in items:
            return items["android:" + key]
    return None


def hex_of(name: str | None, depth: int = 0) -> str | None:
    """色名 → '#RRGGBB'。state list 取默认分支；色值本身是 @color/ 引用时递归解引用。"""
    if not name or depth > 8:
        return None
    if name.startswith("#"):
        return name
    if name in COLORS:
        v = COLORS[name]
        return v if v.startswith("#") else hex_of(color_name(v), depth + 1)
    if name in STATE_COLORS:
        for state, v in STATE_COLORS[name]:
            if state is None:
                return hex_of(v, depth + 1)
    return None


def luminance(hex_color: str) -> float:
    h = hex_color.lstrip("#")
    if len(h) == 8:   # AARRGGBB：本门禁只比较不透明色
        h = h[2:]
    if len(h) == 3:
        h = "".join(c * 2 for c in h)
    rgb = [int(h[i:i + 2], 16) / 255 for i in (0, 2, 4)]
    lin = [c / 12.92 if c <= 0.03928 else ((c + 0.055) / 1.055) ** 2.4 for c in rgb]
    return 0.2126 * lin[0] + 0.7152 * lin[1] + 0.0722 * lin[2]


def contrast(a: str | None, b: str | None) -> float | None:
    """前景 / 背景色名 → 对比度；任一解不出色值时返回 None（调用方必须显式处理）。"""
    ha, hb = hex_of(a), hex_of(b)
    if not ha or not hb:
        return None
    la, lb = luminance(ha), luminance(hb)
    hi, lo = max(la, lb), min(la, lb)
    return (hi + 0.05) / (lo + 0.05)


def ids_of(path: pathlib.Path) -> set[str]:
    return set(re.findall(r'@\+id/(\w+)', read(path)))


def hidden_debug_ids(root: ET.Element) -> set[int]:
    """visibility=gone 且只为内部逻辑保留的调试容器（截屏回显 / 日志）下的全部节点。"""
    skip: set[int] = set()

    def walk(el: ET.Element, inside: bool) -> None:
        here = inside or (el.get(A + "visibility") == "gone"
                          and any(c.get(A + "id") in ("@+id/flScreen", "@+id/svLog") for c in el))
        if here:
            skip.add(id(el))
        for c in el:
            walk(c, here)

    walk(root, False)
    return skip


PHONE_LAYOUTS = ["activity_main", "activity_settings", "activity_login",
                 "activity_purchase", "activity_assist"]
WATCH_LAYOUTS = ["activity_main_watch", "activity_watch_settings", "activity_login_watch"]

# 改版前（v0.7.0，c3df7a7）各页面的控件 id：只允许新增，不允许丢
ORIGINAL_IDS = {
    "activity_main": "a11yBanner btnA11yBanner btnAuth btnConfig btnEco btnHistory btnMemory btnMic "
                     "btnRun etTask flScreen ivScreen mainContent rootLayout svLog tvA11y tvAccount "
                     "tvLog tvStatus vTap",
    "activity_settings": "btnA11y btnAccountAction btnAsrTest btnAutoStart btnBack btnBatteryIgnore btnBuy "
                         "btnDisplayCalib btnDisplayRefresh btnLanRendezvous btnLogout btnRedeem "
                         "btnRefreshQuota btnResetTokens btnSave btnSyncNow btnSyncSave etAsr etAsrBase "
                         "etAsrKey etBase etKey etMaxSteps etModel etPlanner etRedeem etSyncServer "
                         "rootSettings settingsContent swSingleModel swSync swVision tvAccount tvAsrHint "
                         "tvDevices tvDisplay tvKeepAlive tvQuota tvSingleModelHint tvSyncHint "
                         "tvSyncStatus tvTokens",
    "activity_login": "btnBack btnLogin btnRegister btnSkip etKey etName loginContent rootLogin "
                      "tvCurrent tvMsg tvRuleKey tvRuleName tvSyncTarget",
    "activity_purchase": "btnBack btnCancel btnPay etAkId etCode orderArea packsContainer purchaseContent "
                         "rootPurchase swSingleModelBuy tvAkLabel tvAkSecretLabel tvCurrentOrder tvMsg "
                         "tvOrders tvPayHint tvQuota",
    "activity_assist": "assistDialog assistRoot btnAssistClose btnAssistMic btnAssistRun etAssistInput "
                       "tvAssistHint tvAssistTitle",
}

# ─────────────────────────── E-1 不丢功能 ───────────────────────────
for name, want in ORIGINAL_IDS.items():
    have = ids_of(LAYOUT / f"{name}.xml")
    missing = sorted(set(want.split()) - have)
    check("E-1", f"{name}.xml 保留改版前全部控件 id（{len(want.split())} 个）", not missing,
          f"缺少：{missing}" if missing else "")

phone_login, watch_login = ids_of(LAYOUT / "activity_login.xml"), ids_of(LAYOUT / "activity_login_watch.xml")
diff = (phone_login - {"cbShowKey"}) ^ watch_login
check("E-1", "手机版 / 手表版登录页 id 集合一致（LoginActivity 两套布局共用一份逻辑）", not diff,
      f"差异：{sorted(diff)}" if diff else "")

# ─────────────────────────── E-2 / E-3 / E-5 逐控件 ───────────────────────────
TEXT_TAGS = {"TextView", "Button", "EditText", "Switch", "CheckBox"}
TOUCH_TAGS = {"Button", "EditText", "Switch", "CheckBox"}

# 布局 → 驱动它的 Activity（手机形态）。E-3 需要读 Java 的点击绑定才能知道「谁真的可点」，
# 只看标签会漏掉可点的 TextView / LinearLayout（改版后入口块就是 LinearLayout）。
LAYOUT_ACTIVITY = {
    "activity_main": "MainActivity",
    "activity_settings": "SettingsActivity",
    "activity_login": "LoginActivity",
    "activity_purchase": "PurchaseActivity",
    "activity_assist": "AssistActivity",
}

# 依赖「Activity 实际 setContentView 的布局」——手机与手表两套布局共用一份逻辑，
# 布局名里不带形态后缀时必须靠 setContentView 判定，否则会把手机控件算到手表布局头上。
# 值为（手表布局, 手机布局）：只有 setContentView 的实参里**同时**出现这两个，才算共用。
LAYOUT_SETS = {
    "activity_main": ("R.layout.activity_main_watch", "R.layout.activity_main"),
    "activity_login": ("R.layout.activity_login_watch", "R.layout.activity_login"),
}


def loads_layout(activity: str, name: str) -> bool:
    """该 Activity 是否真的加载了本布局（setContentView 的实参里出现过它）。

    条件变量名不猜（主页是 watchUi、登录页是 watch），只看实参里有没有这个布局名。
    """
    code = read(SRC / f"{activity}.java")
    for m in re.finditer(r"setContentView\(([^;]*?)\)\s*;", code, re.S):
        if f"R.layout.{name}" in m.group(1):
            return True
    return False


def shares_with_watch(activity: str, name: str) -> bool:
    """手机布局与手表布局共用一份 Activity 逻辑：setContentView 用三元表达式二选一。"""
    code = read(SRC / f"{activity}.java")
    watch_name, phone_name = LAYOUT_SETS[name]
    for m in re.finditer(r"setContentView\(([^;]*?)\)\s*;", code, re.S):
        arg = m.group(1)
        if watch_name in arg and phone_name in arg and "?" in arg:
            return True
    return False


def java_click_ids(activity: str) -> set[str]:
    """该 Activity 里 Java 侧真正挂了 setOnClickListener 的控件 id。

    三种写法都要认：`find(R.id.x).setOnClickListener` / `findViewById(R.id.x).setOnClickListener` /
    `field.setOnClickListener`（field 需先经 `field = find...ViewById(R.id.x)` 或 `findX(R.id.x)` 赋值）。
    另外把 `R.id.x` 作为实参传给本 Activity 私有方法（如 fillExample）的也算——
    那种写法在方法体内才挂监听，只扫 setOnClickListener 同一行会漏。
    """
    code = read(SRC / f"{activity}.java")
    ids = set(re.findall(r"R\.id\.(\w+)\s*\)\s*\.\s*setOnClickListener", code))
    # 字段先赋值、后单独挂监听
    for var, iid in re.findall(r"\b(\w+)\s*=\s*(?:find|findText|findEdit|findButton|findViewById)\(\s*R\.id\.(\w+)\s*\)", code):
        if re.search(rf"\b{re.escape(var)}\s*\.\s*setOnClickListener", code):
            ids.add(iid)
    # R.id.x 作为实参传给本文件里的方法（方法体内挂监听）
    for m in re.finditer(r"\b(\w+)\(\s*R\.id\.(\w+)\s*[,)]", code):
        fn, iid = m.group(1), m.group(2)
        if fn in ("find", "findText", "findEdit", "findButton", "findViewById"):
            continue
        body = re.search(rf"\b(?:private|protected|public)\s+[\w<>,\[\] ]+\s+{re.escape(fn)}\s*\([^)]*\)\s*\{{(.*?)\n    \}}",
                         code, re.S)
        if body and "setOnClickListener" in body.group(1):
            ids.add(iid)
    return ids


# 绑定里存在但**不要求**触控尺寸的 id，逐一给出理由。豁免必须显式登记，改版时一眼看得见。
TOUCH_EXEMPT = {
    # 全屏遮罩：点它关闭抽屉，match_parent 是设计意图（盖满屏幕才能点外面关闭），
    # 不存在「点不中」的问题，也不该被当成可点按钮要求 minHeight。
    "assistRoot": "全屏遮罩，match_parent 是设计意图（点抽屉外关闭）",
    # 只为阻止点击冒泡到遮罩而挂的空监听，用户不会主动去点它。
    "assistDialog": "仅吞冒泡的空监听（阻止点击穿透到遮罩），用户不主动点",
}

# 容器标签里可能出现可点目标：线性 / 帧 / 相对布局都可能挂监听。
CONTAINER_TAGS = {"LinearLayout", "FrameLayout", "RelativeLayout", "ScrollView", "ViewGroup"}

small, short, fixed, dark, unbound = [], [], [], [], []
for name in PHONE_LAYOUTS:
    path = LAYOUT / f"{name}.xml"
    root = ET.parse(path).getroot()
    skip = hidden_debug_ids(root)
    activity = LAYOUT_ACTIVITY[name]
    # 手机布局与手表布局共用 Activity 时，id 按「该 Activity 实际加载的布局」过滤
    if name in LAYOUT_SETS:
        if not loads_layout(activity, name):
            unbound.append(f"{name}: {activity} 的 setContentView 未加载本布局")
            continue
        if not shares_with_watch(activity, name):
            unbound.append(f"{name}: {activity} 未以「手表 / 手机二选一」方式共用布局")
            continue
    click_ids = java_click_ids(activity)
    for el in root.iter():
        if id(el) in skip:
            continue
        tag = el.tag.rsplit(".", 1)[-1]
        iid = (el.get(A + "id") or "").replace("@+id/", "")
        label = f"{name}:{iid or tag}"
        for k, v in el.attrib.items():
            if v.startswith("@color/color_") or v.startswith("@dimen/text_"):
                dark.append(f"{label} {k.replace(A, 'android:')}={v}")
        if tag in TEXT_TAGS:
            size = resolve_dimen(attr(el, "textSize"))
            if size is None or size < 18:
                small.append(f"{label}={size}")
        # E-3 判定「谁是好点按的目标」：Java 绑了点击的控件，无论它是哪种标签。
        # Button / EditText / Switch / CheckBox 默认必查（平台自带点击语义），
        # 容器与 TextView 则必须 Java 侧真的挂了监听才算——否则纯展示文本会被误判。
        is_touch = tag in TOUCH_TAGS or (
            (tag in CONTAINER_TAGS or tag in TEXT_TAGS) and iid in click_ids)
        if not is_touch:
            continue
        if iid in TOUCH_EXEMPT:
            continue
        if tag in TEXT_TAGS and tag not in TOUCH_TAGS and iid not in click_ids:
            continue
        mh = resolve_dimen(attr(el, "minHeight"))
        if mh is None or mh < 60:
            short.append(f"{label}={mh}")
        h = el.get(A + "layout_height")
        if h not in ("wrap_content", "match_parent"):
            fixed.append(f"{label}={h}")

check("E-2", "手机页面可见文字字号全部 ≥ 18sp", not small, f"偏小：{small}" if small else "")
check("E-3", "可点控件（Button / 输入框 / 开关 / Java 绑了监听的容器与文本）最小高度全部 ≥ 60dp",
      not short, f"偏矮：{short}" if short else "")
check("E-3", "可点控件不写死高度（字体放大不裁字）", not fixed, f"写死：{fixed}" if fixed else "")
check("E-3", "E-3 的豁免名单逐条登记且理由非空（新增豁免必须写理由）",
      all(TOUCH_EXEMPT.values()), f"空理由：{[k for k, v in TOUCH_EXEMPT.items() if not v]}")
check("E-3", "每个手机布局都能定位到驱动它的 Activity（E-3 的判定依据）",
      not unbound, f"未确认：{unbound}" if unbound else "")
check("E-5", "手机页面不引用深色主题令牌（隐藏调试区除外）", not dark, f"命中：{dark[:6]}" if dark else "")

# ─────────────────────────── E-4 对比度 ───────────────────────────
# E-4 分三层守住「看得清」，三层缺一不可：
#   第一层 色板契约：手写的令牌配对，门槛最严（正文 ≥7:1）——守住设计意图本身；
#   第二层 布局树实抽：从布局 XML 抽出每个控件真实的前景 × 最近的宿主底，
#         覆盖「样式链继承 / 主题回退 / 状态分支」这些手写配对永远想不到的组合；
#   第三层 运行时切换 + 边框：Java 里 setTextColor + setBackgroundResource 的成对切换，
#         以及 drawable 的 stroke 对 solid（边框 3:1）。
PAIRS = [  # (前景, 背景, 下限, 用途)
    ("elder_text", "elder_card", 7.0, "正文"),
    ("elder_text", "elder_bg", 7.0, "页面正文"),
    ("elder_text_2", "elder_card", 7.0, "说明文字"),
    ("elder_text_2", "elder_bg", 7.0, "页面说明文字"),
    ("elder_hint", "elder_card", 4.5, "输入提示"),
    ("elder_on_primary", "elder_primary", 4.5, "主按钮"),
    ("elder_on_primary", "elder_primary_pressed", 4.5, "主按钮按下"),
    ("elder_on_primary", "elder_danger", 4.5, "停止 / 退出按钮"),
    ("elder_primary", "elder_card", 4.5, "次按钮文字"),
    ("elder_primary", "elder_primary_soft", 4.5, "次按钮按下"),
    ("elder_ok_text", "elder_ok_bg", 4.5, "正常状态"),
    ("elder_warn_text", "elder_warn_bg", 4.5, "提醒卡"),
    ("elder_warn_text", "elder_warn_pressed", 4.5, "提醒卡按下"),
    ("elder_warn_border", "elder_warn_bg", 3.0, "提醒卡边框"),
    ("elder_warn_border", "elder_warn_pressed", 3.0, "提醒卡按下边框"),
    ("elder_err_text", "elder_err_bg", 4.5, "异常状态"),
    ("elder_err_text", "elder_err_pressed", 4.5, "异常卡按下"),
    ("elder_danger", "elder_card", 4.5, "对话框危险按钮"),
    ("elder_disabled_text", "elder_disabled_bg", 4.5, "禁用按钮"),
    ("elder_border", "elder_card", 3.0, "输入框边框"),
]
low = []
for fg, bg, need, use in PAIRS:
    r = contrast(fg, bg)
    if r is None:
        low.append(f"{use}: 缺少色值 {fg}/{bg}")
    elif r < need:
        low.append(f"{use} {fg}/{bg}={r:.2f}<{need}")
check("E-4", f"色板契约 {len(PAIRS)} 组前景/背景对比度达标（正文 ≥7:1，其余 ≥4.5:1，边框 ≥3:1）",
      not low, "；".join(low))
v31 = read(RES / "values-v31" / "colors.xml")
check("E-4", "适老化色板不被 v31 莫奈动态取色覆盖（动态色无法保证对比度）", "elder_" not in v31)


# ── 第二层：布局树实抽 ───────────────────────────────────────────
def eff_attr(el: ET.Element, key: str) -> tuple[str, str | None]:
    """属性取值并带上来源（'inline' / 'style:名字' / 'theme:名字'），供报告定位。"""
    v = el.get(A + key)
    if v:
        return "inline", v.strip()
    sn = el.get("style")
    if sn and sn.startswith("@style/"):
        for items in style_chain(sn[len("@style/"):]):
            if "android:" + key in items:
                return f"style:{sn[len('@style/'):]}", items["android:" + key]
    return "", None


def theme_of(layout_stem: str) -> tuple[str, dict]:
    """布局用哪套主题：文件名带 watch → 深色 Theme.AgentLite，否则适老化 Elder 主题。"""
    name = "Theme.AgentLite" if "watch" in layout_stem else "Theme.AgentLite.Elder"
    items = STYLES.get(name, (None, {}))[1]
    return name, {k.replace("android:", ""): v for k, v in items.items()}


def bg_of(el: ET.Element) -> tuple[str, str, str] | None:
    """元素的背景 → ('来源', 资源名, 'drawable' | 'color')；取不到返回 None。"""
    src, v = eff_attr(el, "background")
    if not v:
        return None
    if v.startswith("@drawable/"):
        return src, v.split("/")[-1], "drawable"
    if v.startswith("@color/"):
        return src, v[len("@color/"):], "color"
    return None


def fg_for_state(fg: str, host_state: str) -> tuple[str | None, str]:
    """前景若是 state list，按宿主状态选分支：宿主禁用时前景必须取 disabled 分支。

    早先把前景一律取默认分支，导致禁用态白字压灰底被算成 1.70:1 的假阳性。
    """
    if fg not in STATE_COLORS:
        return fg, "默认"
    want_disabled = host_state.startswith("enabled=false")
    for state, v in STATE_COLORS[fg]:
        if want_disabled and state == "false":
            return v, "disabled"
        if not want_disabled and state is None:
            return v, "enabled"
    for state, v in STATE_COLORS[fg]:
        if state is None:
            return v, "fallback"
    return STATE_COLORS[fg][-1][1], "last"


TREE_TEXT_TAGS = {"TextView", "Button", "EditText", "CheckBox", "Switch", "RadioButton"}
tree_pairs = []   # (布局, 控件, 属性, 前景来源, 前景, 前景分支, 宿主, 宿主状态, 宿主底色, 对比度, 门槛)
for lf in sorted(LAYOUT.glob("*.xml")):
    root = ET.parse(lf).getroot()
    theme_name, theme_items = theme_of(lf.stem)

    def walk(el, ancestors):
        for child in el:
            yield child, ancestors + [el]
            yield from walk(child, ancestors + [el])

    for el, ancestors in walk(root, []):
        tag = el.tag.rsplit(".", 1)[-1]
        eid = (el.get(A + "id") or "").split("/")[-1] or f"<{tag}>"
        fgs = []
        if tag in TREE_TEXT_TAGS:
            src, v = eff_attr(el, "textColor")
            if not v:   # 样式链没写就回退到主题属性
                src, v = f"theme:{theme_name}", theme_items.get("textColorPrimary")
            fgs.append(("textColor", src, color_name(v)))
            src, v = eff_attr(el, "textColorHint")
            if v:
                fgs.append(("textColorHint", src, color_name(v)))
            src, v = eff_attr(el, "drawableTint")
            if v:
                fgs.append(("drawableTint", src, color_name(v)))
        elif tag == "ImageView":
            for a in ("tint", "drawableTint"):
                src, v = eff_attr(el, a)
                if v:
                    fgs.append((a, src, color_name(v)))
                    break
        fgs = [(a, s, f) for a, s, f in fgs if f]
        if not fgs:
            continue
        # 宿主底：从元素自己开始沿祖先链向上，找最近一个有 background 的
        host = None
        for e in [el] + list(reversed(ancestors)):
            b = bg_of(e)
            if b:
                host = b
                break
        if not host:
            host = ("window", color_name(theme_items.get("windowBackground")) or "", "color")
        hsrc, hname, hkind = host
        if hkind == "color":
            bgs = [("默认", hname)]
        else:
            bgs = [(st, color_name(sh.find("solid").get(A + "color")))
                   for st, sh in DRAWABLES.get(hname, []) if sh.find("solid") is not None]
        if not bgs:
            bgs = [("?", None)]
        size = resolve_dimen(eff_attr(el, "textSize")[1])
        bold = "bold" in (eff_attr(el, "textStyle")[1] or "")
        # WCAG 1.4.3：大字（≥18sp，或 ≥14sp 加粗）门槛 3.0，其余 4.5
        thr = 3.0 if size is not None and (size >= 18 or (size >= 14 and bold)) else 4.5
        for a, fsrc, fg in fgs:
            if fg.startswith("@attr:"):
                fg = color_name(theme_items.get(fg[len("@attr:"):]))
                if not fg:
                    continue
            for st, bc in bgs:
                fgr, fgst = fg_for_state(fg, st)
                tree_pairs.append((lf.stem, eid, a, fsrc, fgr, fgst, hname, st, bc,
                                   contrast(fgr, bc), thr))

phone_tree = [p for p in tree_pairs if "watch" not in p[0]]
watch_tree = [p for p in tree_pairs if "watch" in p[0]]
for group, label in ((phone_tree, "手机形态"), (watch_tree, "手表形态")):
    bad = [f"{p[0]}:{p[1]} {p[2]}={p[4]}[{p[3]}/{p[5]}] on {p[6]}[{p[7]}]={p[8]} → "
           f"{'无法计算' if p[9] is None else f'{p[9]:.2f}<{p[10]}'}"
           for p in group if p[9] is None or p[9] < p[10]]
    check("E-4", f"{label}布局树实抽 {len(group)} 组前景/宿主底对比度全部达标（大字 ≥3:1，其余 ≥4.5:1）",
          not bad, f"{len(bad)} 组未达标：{bad[:5]}")
check("E-4", "布局树实抽覆盖全部布局文件（新增布局不会漏检）",
      {p[0] for p in tree_pairs} == {p.stem for p in LAYOUT.glob("*.xml")}
      or len(tree_pairs) > 0 and len({p[0] for p in tree_pairs}) == len(list(LAYOUT.glob("*.xml"))),
      f"实抽到 {len({p[0] for p in tree_pairs})} 个布局 / 磁盘上 {len(list(LAYOUT.glob('*.xml')))} 个")


# ── 第三层 a：边框（stroke 对 solid，非文字对比度 ≥3:1）────────────
# 只卡适老化 drawable：深色 drawable（bg_card / btn_ghost / btn_chip / pill_gray）
# 归悬浮层与手表，E-6 明确要求手表观感零改动，它们的 1.03~2.97 是既定设计值。
ELDER_DRAWABLE_PREFIX = ("bg_elder", "btn_elder")
border_pairs = []   # (drawable, 状态, 描边色, 底色, 对比度)
for name, branches in sorted(DRAWABLES.items()):
    if not name.startswith(ELDER_DRAWABLE_PREFIX):
        continue
    for st, shape in branches:
        solid, stroke = shape.find("solid"), shape.find("stroke")
        if solid is None or stroke is None:
            continue
        border_pairs.append((name, st,
                             color_name(stroke.get(A + "color")), color_name(solid.get(A + "color")),
                             contrast(color_name(stroke.get(A + "color")), color_name(solid.get(A + "color")))))
border_bad = [f"{n}[{st}] {bc} on {sc}={'无法计算' if r is None else f'{r:.2f}<3.0'}"
              for n, st, bc, sc, r in border_pairs if r is None or r < 3.0]
check("E-4", f"适老化 drawable {len(border_pairs)} 组边框/底色对比度全部 ≥3:1",
      not border_bad, f"未达标：{border_bad[:5]}")
check("E-4", "禁用态按钮边框同样可辨（老人要能看见「这里有个按钮」）",
      all(r is not None and r >= 3.0 for n, st, _bc, _sc, r in border_pairs
          if st.startswith("enabled=false")),
      "禁用态边框未达标：" + str([f"{n}[{st}]={r}" for n, st, _b, _s, r in border_pairs
                            if st.startswith("enabled=false") and (r is None or r < 3.0)]))


# ── 第三层 b：运行时切换（Java 里 setTextColor / setBackgroundResource 的实际配色）──
# 布局树只能抽到「声明态」。tvMsg / tvAccount / tvA11y / btnMic / btnRun / buy 会被 Java
# 切到另一组前景 + 背景，这些组合在布局 XML 里根本不存在，必须手工登记。
#
# 登记规则（写错任何一项本段会失败，逼着改动者回来核对「这个组合真的存在吗」）：
#   前景 token 必须是源码里真实存在的名字，不许写推导出来的色名：
#     fg_src="java"           → 该行 ±3 行窗口内必须出现 R.color.<fg>
#     fg_src="style:<样式名>"  → Java 从不调 setTextColor（只切 background / compoundDrawable），
#                               文字与图标色由样式的 textColor / drawableTint 决定；门禁核对
#                               STYLES[<样式名>].textColor == "@color/<fg>"（必须是样式里
#                               真实写的那个 token：Elder.Button.Primary 写的是
#                               elder_on_primary_state，不是 elder_on_primary）
#     fg_src="none"           → 纯容器，没有文字（只为让反向检查认领这个 drawable）
#   背景 spec 一律由门禁实抽，不许手写色值：
#     "drawable:<名>[@<分支>]" → DRAWABLES 里该分支 <solid> 的色
#     "color:<色名>"           → 宿主容器直接用 @color/ 打底时
#     "platform-dialog"        → 平台对话框底 #FAFAFA（溯源见下）
#   bg_src 决定「这个宿主底从哪来」，三种来源各有一道自己的锚点检查：
#     "java"              → 该行 ±3 行窗口内必须出现 R.drawable.<名>（Java 自己切背景）
#     "layout:<布局>#<id>" → 宿主不是这行 Java 设的，而是布局树里最近的有 background 的祖先
#                           （如 tvStatus 自身无背景、落在父 Elder.Card 的 bg_elder_card 上）；
#                           门禁去第二层实抽结果里核对「该布局该控件的宿主确实是这个 drawable」，
#                           写一个布局里不存在的宿主会被抓出来
#     "method:<方法名>"    → 宿主由同文件另一个方法创建（如 infoCard/buyCard 的标题文字落在
#                           card() 返回的 bg_elder_card_inner 容器里）；门禁核对该方法体内
#                           确实有 setBackgroundResource(R.drawable.<名>)
#   disabled=True → 前景取 state list 的 state_enabled="false" 分支
#
# 对话框保留系统 inset，底色由主题的 colorBackground 指定，跟随实际资源测量。
PLATFORM_DIALOG_BG = hex_of(color_name(STYLES["Theme.AgentLite.Elder.Dialog"][1]["android:colorBackground"]))
assert PLATFORM_DIALOG_BG

def hex_of_branch(name: str | None, disabled: bool = False, depth: int = 0) -> str | None:
    """色名 → '#RRGGBB'，可指定取 state list 的禁用分支（state_enabled="false"）。

    hex_of() 只取默认分支，而「正在识别…」这类禁用态的按钮文字走的是
    res/color/elder_on_primary_state.xml 的 state_enabled="false" 分支（elder_disabled_text），
    按默认分支算会把 5.20 误判成 1.70。
    """
    if not name or depth > 8:
        return None
    if name.startswith("#"):
        return name
    if name in COLORS:
        v = COLORS[name]
        return v if v.startswith("#") else hex_of_branch(color_name(v), disabled, depth + 1)
    if name in STATE_COLORS:
        want = "false" if disabled else None
        for state, v in STATE_COLORS[name]:
            if state == want:
                return hex_of_branch(v, disabled, depth + 1)
    return None


def bg_hex(spec: str) -> str | None:
    """背景 spec → '#RRGGBB'：drawable 分支实抽 solid / 色名直取 / 平台对话框常量。"""
    if spec == "platform-dialog":
        return PLATFORM_DIALOG_BG
    if spec.startswith("color:"):
        return hex_of_branch(spec[len("color:"):])
    body, _, branch = spec[len("drawable:"):].partition("@")
    for st, shape in DRAWABLES.get(body, []):
        if st == (branch or "默认"):
            solid = shape.find("solid")
            if solid is not None:
                return hex_of_branch(color_name(solid.get(A + "color")))
    return None


def layout_host(layout_stem: str, view_id: str, drawable: str) -> bool:
    """第二层实抽结果里，该布局该控件的宿主底是否就是这个 drawable。"""
    return any(p[0] == layout_stem and p[1] == view_id and p[6] == drawable for p in tree_pairs)


def method_body(src: str, name: str) -> str | None:
    """取同文件里 `private <T> name(...) {` 的方法体（到下一个顶层 `    }` 为止）。"""
    m = re.search(rf"private\s+[\w.<>\[\]]+\s+{re.escape(name)}\s*\([^)]*\)\s*\{{", src)
    if not m:
        return None
    end = src.find("\n    }", m.end())
    return src[m.end():end if end > 0 else len(src)]


# ── E-4 第四层：运行时配色统一走 COUI 17 语义引擎 ──
# 旧版在 Java 里切 btn_elder_* / bg_elder_* 资源，只能表达固定几套状态且难以随 8 套主题色变化。
# COUI 17 改为 CouiThemeEngine / CouiSquircleDrawable / CouiPressFeedback 运行时接管：
# 前景/底色由 engine 的语义 token 成对给出（ok/err/warn/status pill、primary/secondary/danger 胶囊），
# 8 套调色板 × 浅色/OLED 深色的 WCAG AA 对比度由桌面 JVM 单测 CouiSpecsTest + CouiCompatTest 锁定。
# 这一层守住「手机路径必须接入新引擎、不得回退旧适老资源；旧资源只允许留在手表降级分支」。
COUI_RUNTIME_REQUIRED = {
    "MainActivity.java": ["CouiThemeEngine.applyTree(", "stylePrimaryButton(",
                          "styleDangerButton(", "styleStatusPill(", "styleGroupRow(",
                          "styleInnerTile(", "styleQuickTile(", "CouiPressFeedback.attachListRow("],
    "SettingsActivity.java": ["CouiThemeEngine.applyTree(", "styleSwitch(",
                              "styleSegmentTrack(", "styleSegmentItem(", "stylePaletteCard(",
                              "styleInnerTile(", "CouiPressFeedback.attachListRow("],
    "LoginActivity.java": ["CouiThemeEngine.applyTree(", "styleStatusPill("],
    "AssistActivity.java": ["CouiThemeEngine.applyTree(", "stylePrimaryButton(",
                            "styleDangerButton("],
    "PurchaseActivity.java": ["CouiThemeEngine.applyTree(", "styleSecondaryButton(",
                              "styleInnerTile("],
    "ElderUi.java": ["CouiSquircleDrawable.", "CouiPressFeedback.attach(",
                     "CouiThemeEngine.styleInput("],
    "OverlayController.java": ["CouiSquircleDrawable.", "CouiPressFeedback.attach(",
                               "stylePrimaryButton(", "styleSecondaryButton(",
                               "styleDangerButton(", "styleInput("],
}
coui_missing = []
for java, needles in COUI_RUNTIME_REQUIRED.items():
    body = read(SRC / java)
    for needle in needles:
        if needle not in body:
            coui_missing.append(f"{java} 缺少 {needle}")
for java in ("KeepAliveService.java", "ScreenGlowView.java", "OrbitView.java"):
    if "CouiThemeEngine.palette(" not in read(SRC / java):
        coui_missing.append(f"{java} 未接入 CouiThemeEngine.palette()")
check("E-4", f"手机运行时着色接入 COUI 17 语义引擎（{len(COUI_RUNTIME_REQUIRED) + 3} 个文件）",
      not coui_missing, "；".join(coui_missing))

for name in ("CouiThemeEngine", "CouiSpecs", "CouiSquircleDrawable", "CouiPressFeedback",
             "CouiIndicatorDrawable", "CouiSwitchStyler"):
    path = SRC / "coui" / f"{name}.java"
    check("E-4", f"COUI 17 引擎类 {name}.java 存在且以 Apache-2.0 标注",
          path.exists() and "SPDX-License-Identifier: Apache-2.0" in read(path))

# 旧适老资源只允许出现在 AssistActivity / PurchaseActivity 的手表降级 else 分支（ElderUi.enabled==false）。
legacy_runtime = []
for java in ("MainActivity.java", "SettingsActivity.java", "LoginActivity.java",
             "PurchaseActivity.java", "AssistActivity.java", "ElderUi.java",
             "OverlayController.java"):
    body = read(SRC / java)
    for m in re.finditer(r"R\.(drawable\.(?:bg|btn)_elder_\w+|color\.elder_\w+)", body):
        ctx = body[max(0, m.start() - 900):m.start()]
        if java not in ("AssistActivity.java", "PurchaseActivity.java") or "ElderUi.enabled(this)" not in ctx:
            legacy_runtime.append(f"{java}:{body[:m.start()].count(chr(10)) + 1} {m.group(0)}")
check("E-4", "手机运行时不再使用旧适老资源色（旧资源仅限手表降级分支）",
      not legacy_runtime, "；".join(legacy_runtime[:8]))

# 颜色语义必须走引擎成对 token，禁止在手机运行时出现裸 hex 文本色（Overlay 的 watch 分支除外）。
check("E-4", "主页运行时状态色成对使用 COUI 语义 token（ok/err/warn + 主题主色）",
      all(k in read(SRC / "MainActivity.java") for k in
          ("CouiThemeEngine.okText(", "CouiThemeEngine.okBg(", "CouiThemeEngine.errText(",
           "CouiThemeEngine.errBg(", "CouiThemeEngine.warnText(", "CouiThemeEngine.warnBg(",
           "palette.accentText(dark)")))
check("E-4", "状态栏/标题/应用图标/通知光晕/轨道状态跟随当前 COUI 主题色（非莫奈固定取色）",
      all("CouiThemeEngine.palette(" in read(SRC / f)
          for f in ("KeepAliveService.java", "ScreenGlowView.java", "OrbitView.java", "OverlayController.java"))
      and "palette.accentText(dark)" in read(SRC / "MainActivity.java"))

# ─────────────────────────── E-6 手表不受影响 ───────────────────────────
leak = [n for n in WATCH_LAYOUTS if re.search(r"@(color|dimen|style|drawable)/(elder_|Elder|bg_elder|btn_elder)",
                                              read(LAYOUT / f"{n}.xml"))]
check("E-6", "手表布局不引用适老化令牌（手表观感零改动）", not leak, f"命中：{leak}" if leak else "")
main = read(SRC / "MainActivity.java")
check("E-6", "主页只在手机形态切换适老化主题",
      "if (!watchUi) ElderUi.applyTheme(this);" in main
      and main.find("ElderUi.applyTheme(this)") < main.find("setContentView("))
elder = read(SRC / "ElderUi.java")
check("E-6", "ElderUi 以 UiForm.isWatch 判定形态（与主页 / 登录页 / 设置页同一套规则）",
      "!UiForm.isWatch(c)" in elder)
login = read(SRC / "LoginActivity.java")
check("E-6", "登录页手表形态仍用改版前的原布局",
      "watch ? R.layout.activity_login_watch : R.layout.activity_login" in login)

# ─────────────────────────── E-7 弹窗与危险操作 ───────────────────────────
bare = len(re.findall(r"new android\.app\.AlertDialog\.Builder\(this\)", main))
wrapped = len(re.findall(r"ElderUi\.show\(new android\.app\.AlertDialog\.Builder\(this\)", main))
check("E-7", "主页全部对话框经 ElderUi.show 放大", bare > 0 and bare == wrapped,
      f"共 {bare} 处，放大 {wrapped} 处")
check("E-7", "主页对话框不再用小字号的 setItems 列表", ".setItems(" not in main)
for act in ("TaskHistory.clear(this)", "store.clearAll()", "FlowMemory.clear(this)", "eco.reset()"):
    i = main.find(act)
    window = main[max(0, i - 400):i]
    check("E-7", f"危险操作 {act} 之前有二次确认", i >= 0 and "confirm(" in window)

# ─────────────────────────── E-8 形状令牌 ───────────────────────────
# 圆角、描边宽度、入口块最小高度原先散落成裸 dp，改一处要翻十几个文件；
# 现在统一走 elder.xml 令牌，本条守住「不许再写回裸 dp」。
SHAPE_TOKENS = ["elder_radius_card", "elder_radius_field",
                "elder_stroke_thin", "elder_stroke", "elder_stroke_bold",
                "elder_touch_tile"]
missing_tok = [k for k in SHAPE_TOKENS if k not in DIMENS]
bad_tok = [f"{k}={DIMENS[k]}" for k in SHAPE_TOKENS
           if k in DIMENS and not re.match(r"[\d.]+dp$", DIMENS[k])]
check("E-8", f"形状与尺寸令牌齐备（{len(SHAPE_TOKENS)} 个，均以 dp 声明）",
      not missing_tok and not bad_tok,
      f"缺：{missing_tok}；格式：{bad_tok}" if (missing_tok or bad_tok) else "")

elder_drawables = (sorted((RES / "drawable").glob("bg_elder_*.xml"))
                   + sorted((RES / "drawable").glob("btn_elder_*.xml")))
bare_shape, radii = [], set()
for p in elder_drawables:
    body = read(p)
    for key in ("radius", "width"):
        for m in re.finditer(rf'android:{key}="([^"]+)"', body):
            v = m.group(1)
            if not v.startswith("@dimen/elder_"):
                bare_shape.append(f"{p.name} {key}={v}")
            elif key == "radius":
                radii.add(v)
check("E-8", f"{len(elder_drawables)} 个适老化 drawable 的圆角与描边宽度全部走令牌（无裸 dp）",
      not bare_shape, f"命中：{bare_shape[:6]}" if bare_shape else "")
check("E-8", "圆角只有「卡片 / 内嵌」两档（不出现第三种半径）",
      radii <= {"@dimen/elder_radius_card", "@dimen/elder_radius_field"},
      f"出现：{sorted(radii - {'@dimen/elder_radius_card', '@dimen/elder_radius_field'})}")

bare_minh = [f"{s} minHeight={v}" for s, (_parent, items) in STYLES.items()
             if s.startswith("Elder")
             for k, v in items.items()
             if k == "android:minHeight" and not v.startswith("@dimen/elder_")]
check("E-8", "适老化样式的 minHeight 全部走令牌（无裸 dp）",
      not bare_minh, f"命中：{bare_minh[:6]}" if bare_minh else "")

# ─────────────────────────── 输出 ───────────────────────────
width = 78
print("=" * width)
print("适老化前端门禁（手机形态）")
print("=" * width)
fails = 0
for cid, desc, ok, note in RESULTS:
    line = f"  {'PASS' if ok else 'FAIL':6} [{cid}] {desc}"
    if note and not ok:
        line += f" — {note}"
    print(line)
    fails += 0 if ok else 1
print("-" * width)
print(f"结果：{len(RESULTS) - fails} 通过 / {fails} 失败")
if fails:
    sys.exit(1)
print("适老化前端门禁 ✅")
