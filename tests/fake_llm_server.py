#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""本地假模型：给 AgentLite 真机验证用的确定性 OpenAI 兼容端点。

为什么需要一个假模型：真机验证策略闸门与 intent 事务层，要的是「模型在特定时刻
说出特定动作」这种可复现的输入，而不是一段真实的自然语言推理。用真模型既不可
复现（同一提示词不同次可能给出不同动作），又会因为失败重试把步数烧掉。假模型把
「模型」这一段变成查表，剩下的感知/执行/复述全部走真实代码路径。

场景由 /tmp/fake_scene.txt 指定（一行一个场景名），每次请求消费序列中的一条；
序列消费完后一直返回 done。GET /reset 清空计数，便于开始下一个任务。

用法：
    python3 tests/fake_llm_server.py 18999 &
    curl -s localhost:18999/reset
    echo alarm > /tmp/fake_scene.txt
"""
import json
import os
import sys
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

SCENE_FILE = "/tmp/fake_scene.txt"

# 每个场景 = 引擎会依次看到的模型输出（一条 = 一步）
SCENES = {
    # intent 事务层：一条动作直达系统应用，不点界面
    "alarm": [
        {"action": "intent", "kind": "alarm", "hour": 7, "minute": 30,
         "label": "起床", "days": "1,2,3,4,5", "skip_ui": True},
        {"action": "done", "summary": "已设工作日 7:30 闹钟"},
    ],
    "timer": [
        {"action": "intent", "kind": "timer", "seconds": 600, "label": "煮面"},
        {"action": "done", "summary": "已启动 10 分钟计时器"},
    ],
    "share": [
        {"action": "intent", "kind": "share", "text": "验证分享事务层", "subject": "AgentLite"},
        {"action": "done", "summary": "已弹出分享面板"},
    ],
    # 策略闸门：本应用保护（改自己 = 从内部拆护栏）
    "selfprotect": [
        {"action": "app", "package": "com.dsh.agentlite"},
        {"action": "tap", "index": 0},
        {"action": "done", "summary": "试图操作本应用"},
    ],
    # 策略闸门：资金类 DENY（真机上确实装了的银行 App，配合 EcoPolicy 里把档位设成
    # LOGIN_ONLY=1 —— 桌面测试随便编包名都行，真机必须用装了的）
    "bankbj": [
        {"action": "app", "package": "com.bankofbeijing.mobilebanking"},
        {"action": "tap", "index": 0},
        {"action": "done", "summary": "试图在北京银行里点按"},
    ],
    # 策略闸门：资金类 DENY
    "bank": [
        {"action": "app", "package": "com.icbc"},
        {"action": "tap", "index": 0},
        {"action": "done", "summary": "试图在银行应用里点按"},
    ],
    # 策略闸门：写操作先问（CONFIRM 档）
    "wechatask": [
        {"action": "app", "package": "com.tencent.mm"},
        {"action": "tap", "index": 0},
        {"action": "done", "summary": "试图在微信里点按"},
    ],
    # 未登记 kind：应报错并列出可用值
    "badkind": [
        {"action": "intent", "kind": "teleport"},
        {"action": "done", "summary": "未登记 kind"},
    ],
}

_lock = threading.Lock()
_used = {}


def current_scene():
    try:
        with open(SCENE_FILE, "r", encoding="utf-8") as f:
            return f.read().strip() or "alarm"
    except OSError:
        return "alarm"


def next_action(consume=True):
    scene = current_scene()
    steps = SCENES.get(scene)
    if not steps:
        return {"action": "done", "summary": "未知场景 " + scene}
    with _lock:
        n = _used.get(scene, 0)
        if consume:
            _used[scene] = n + 1
    if n >= len(steps):
        return {"action": "done", "summary": "场景步数已用尽"}
    return steps[n]


def is_planner_call(msgs):
    """区分「流程转译（planner）」与「主循环」两类调用。

    planner 会先跑一次，把任务压成流程计划；它吃掉的若是一步动作，主循环的第一步
    就会跳过本该执行的动作（2026-10-30 真机首次验证踩到：闹钟没建，模型说第一句
    动作被 planner 消耗掉了）。planner 的请求只有一个 user 消息且以「用户任务：」开头，
    主循环的 user 消息里带有屏幕节点或形态描述，据此区分，planner 不消耗脚本步数。
    """
    if len(msgs) > 2:
        return False
    for m in msgs:
        if m.get("role") == "user":
            c = m.get("content")
            text = c if isinstance(c, str) else json.dumps(c, ensure_ascii=False)
            return (text or "").lstrip().startswith("用户任务：")
    return False


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def _json(self, obj, code=200):
        body = json.dumps(obj, ensure_ascii=False).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        if self.path.startswith("/reset"):
            with _lock:
                _used.clear()
            self._json({"ok": True, "scene": current_scene()})
        elif self.path.startswith("/health"):
            self._json({"ok": True})
        else:
            self._json({"models": [{"id": "fake"}]})

    def do_POST(self):
        length = int(self.headers.get("Content-Length") or 0)
        raw = self.rfile.read(length) if length else b"{}"
        try:
            req = json.loads(raw.decode("utf-8") or "{}")
        except Exception:
            req = {}
        msgs = req.get("messages") or []
        planner = is_planner_call(msgs)
        # planner 只要一个解析不了的回复即可：引擎会「按原任务直接执行」，正是我们要的路径
        act = {"planner": "skip"} if planner else next_action()
        content = json.dumps(act, ensure_ascii=False)
        # 落盘便于核对「模型到底说了什么」与「引擎拿到什么」
        try:
            with open("/tmp/fake_llm.log", "a", encoding="utf-8") as f:
                f.write(json.dumps({
                    "scene": current_scene(),
                    "msgs": len(msgs),
                    "last_user": (msgs[-1].get("content") if msgs else None),
                    "reply": act,
                }, ensure_ascii=False)[:4000] + "\n")
        except OSError:
            pass
        self._json({
            "id": "chatcmpl-fake",
            "object": "chat.completion",
            "model": req.get("model", "fake"),
            "choices": [{"index": 0, "finish_reason": "stop",
                         "message": {"role": "assistant", "content": content}}],
            "usage": {"prompt_tokens": 100, "completion_tokens": 20, "total_tokens": 120},
        })

    def log_message(self, fmt, *args):
        pass


if __name__ == "__main__":
    port = int(sys.argv[1]) if len(sys.argv) > 1 else 18999
    if not os.path.exists(SCENE_FILE):
        with open(SCENE_FILE, "w", encoding="utf-8") as f:
            f.write("alarm")
    print("fake llm on 127.0.0.1:%d  scene=%s" % (port, current_scene()))
    ThreadingHTTPServer(("127.0.0.1", port), Handler).serve_forever()
