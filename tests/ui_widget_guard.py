#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""ui_widget_guard.py — 布局控件类 ↔ Java 转型一致性门禁（守则 §12.1「产物可安装启动」）。

    python3 tests/ui_widget_guard.py

为什么需要：M3 迁移把布局里的 `<Switch>` 换成 `com.google.android.material.materialswitch.MaterialSwitch`，
但 Java 侧的 `private Switch swVision;` / `(Switch) findViewById(...)` 没跟着改。两者**看起来**是
同一个控件，实际 `MaterialSwitch extends SwitchCompat extends CompoundButton`——**不是**
`android.widget.Switch`。于是打开设置页必 `ClassCastException`，而这只有真机点进去才会暴露。

判定不靠猜、也不靠名字后缀（`MaterialSwitch` 恰好以 `Switch` 结尾，名字法会漏）：
按 Activity 加载的布局逐一核对平台短名和全限定类，必要时用 javap 读取继承链。
返回 0 表示有有效检查且全部通过，1 表示不一致或无覆盖，2 表示缺 Android SDK。
"""
import xml.etree.ElementTree as ET
import glob
import os
import re
import subprocess
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = os.path.join(ROOT, "agent-lite", "src", "com", "dsh", "agentlite")
LAYOUTS = os.path.join(ROOT, "agent-lite", "res", "layout")
BUILD_LIBS = os.path.join(ROOT, "agent-lite", "build", "libs")

SDK = os.environ.get("ANDROID_HOME", os.path.expanduser("~/Library/Android/sdk"))
PLATFORMS = sorted(glob.glob(os.path.join(SDK, "platforms", "android-*")))
ANDROID_JAR = os.path.join(PLATFORMS[-1], "android.jar") if PLATFORMS else ""


def classpath():
    if not os.path.isfile(ANDROID_JAR):
        return None
    jars = sorted(glob.glob(os.path.join(BUILD_LIBS, "*", "classes.jar")))
    return os.pathsep.join([ANDROID_JAR] + jars)


def layout_ids():
    out = {}
    for path in glob.glob(os.path.join(LAYOUTS + "*", "*.xml")):
        layout = os.path.splitext(os.path.basename(path))[0]
        for node in ET.parse(path).iter():
            resource = node.get("{http://schemas.android.com/apk/res/android}id", "")
            if not resource.startswith(("@+id/", "@id/")):
                continue
            tag = node.get("class", node.tag)
            if "." not in tag:
                tag = ("android.view." if tag in ("View", "ViewStub", "SurfaceView", "TextureView")
                       else "android.widget.") + tag
            key = layout, resource.split("/")[-1]
            out.setdefault(key, []).append((os.path.relpath(path, ROOT), tag))
    return out


def java_id_types():
    found = {}
    for f in sorted(glob.glob(os.path.join(SRC, "*.java"))):
        code = open(f, encoding="utf-8", errors="replace").read()
        rel = os.path.relpath(f, ROOT)
        layouts = set()
        for call in re.findall(r"setContentView\(([^;]+)\)", code):
            layouts.update(re.findall(r"R\.layout\.(\w+)", call))
        imports = {name.split(".")[-1]: name for name in re.findall(r"import ([\w.]+);", code)}
        # 同包自绘控件无需 import，XML 使用完整类名，比较前按源文件所在包补全。
        package = re.search(r"^package ([\w.]+);", code, re.M)
        if package:
            for local in glob.glob(os.path.join(SRC, "*.java")):
                short = os.path.basename(local)[:-5]
                imports.setdefault(short, package.group(1) + "." + short)
        type_pattern = r"((?:\w+\.)*[A-Z]\w*)"
        fields = {}
        for kind, names in re.findall(r"\b(?:private|protected|public)\s+" + type_pattern
                                      + r"\s+(\w+(?:\s*,\s*\w+)*)\s*;", code):
            for name in names.split(","):
                fields[name.strip()] = kind
        helpers = {"findText": "TextView", "findEdit": "EditText", "findButton": "Button"}
        for i, line in enumerate(code.splitlines(), 1):
            for match in re.finditer(r"\b(findViewById|findText|findEdit|findButton)\(\s*R\.id\.(\w+)\s*\)", line):
                method, iid = match.groups()
                prefix = line[:match.start()]
                cast = re.search(r"\(" + type_pattern + r"\)\s*$", prefix)
                assign = re.search(r"(?:" + type_pattern + r"\s+)?(\w+)\s*=\s*$", prefix)
                kind = helpers.get(method)
                if cast:
                    kind = cast.group(1)
                elif assign and not kind:
                    kind = assign.group(1) or fields.get(assign.group(2))
                if kind:
                    for layout in layouts:
                        found.setdefault((layout, iid), set()).add((imports.get(kind, kind), f"{rel}:{i}"))
    return found


_ANC_CACHE = {}


def ancestors(fq, cp):
    """沿真实继承链向上走，返回祖先集合（用 javap 读 classpath 里的字节码，结果缓存）。"""
    if fq in _ANC_CACHE:
        return _ANC_CACHE[fq]
    check = _ancestors_uncached(fq, cp)
    _ANC_CACHE[fq] = check[0]
    _ANC_CACHE[fq + "|chain"] = check[1]
    return check[0]


def _ancestors_uncached(fq, cp):
    chain, order, cur, guard = set(), [fq], fq, 0
    while cur and cur != "java.lang.Object" and guard < 12:
        guard += 1
        r = subprocess.run(["javap", "-cp", cp, cur], capture_output=True, text=True)
        # 只解析类声明，方法的泛型上界也可能有 extends。
        m = re.search(r"\bclass\s+" + re.escape(cur) + r"\s+extends\s+([\w.$]+)", r.stdout)
        if not m:
            break
        cur = m.group(1)
        chain.add(cur)
        order.append(cur)
    return chain, order


def main():
    cp = classpath()
    if cp is None:
        print("缺少 android.jar，请检查 ANDROID_HOME")
        return 2

    widgets = layout_ids()
    bindings = java_id_types()
    checked, bad = 0, []
    for key, targets in sorted(bindings.items()):
        for path, tag in widgets.get(key, []):
            for expected, where in sorted(targets):
                if expected == tag or expected in ancestors(tag, cp):
                    checked += 1
                else:
                    bad.append((key[1], tag, expected, f"{where} ↔ {path}"))

    print(f"布局控件转型检查 {checked + len(bad)} 处，未匹配布局的绑定 {len(bindings.keys() - widgets.keys())} 个")
    # 手表版首页与登录页精简了手机专属控件，Java 端有判空或占位处理。
    optional = {("activity_login_watch", "cbShowKey")} | {
        ("activity_main_watch", name) for name in
        ("flScreen", "ivScreen", "svLog", "tvAccount", "tvLastMsg", "tvLog", "tvMicHint", "vTap", "orbit",
         # 手机首页已由 Jetpack Compose 挂载，不再 inflate activity_main；
         # 下列旧 XML 控件只在遗留适配代码里容错占位，手表布局本就没有。
         "couiBottomDockContainer", "couiMainShell", "tvSectionManage", "vStatusDot")
    }
    missing = bindings.keys() - widgets.keys() - optional
    if missing:
        print("FAIL 缺少绑定控件", sorted(missing))
        return 1
    if not checked and not bad:
        print("FAIL 未覆盖任何控件转型")
        return 1
    if bad:
        print("发现 %d 处不一致（布局控件与 Java 转型不是同一类型，也不是其祖先——运行时会 ClassCastException）：" % len(bad))
        for iid, tag, tfq, where in bad:
            print("  FAIL  id=%-16s 布局=%-56s Java=%s  (%s)" % (iid, tag, tfq, where))
            print("        实际继承链：%s" % " → ".join(_ANC_CACHE.get(tag + "|chain", [tag])[:5]))
        print()
        print("通过 %d 项，失败 %d 项" % (checked, len(bad)))
        return 1

    print("  PASS  %d 处转型全部与布局控件类型一致（或为其祖先）" % checked)
    print()
    print("通过 %d 项，失败 0 项" % checked)
    print("控件类型一致 ✅")
    return 0


if __name__ == "__main__":
    sys.exit(main())
