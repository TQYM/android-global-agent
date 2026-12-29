#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
#
# sync-sources.sh — 把两个原项目的源码**逐字节**同步进 agent-unified/。
#
#   bash scripts/sync-sources.sh           同步（原项目 → 统一目录）
#   bash scripts/sync-sources.sh --check   只校验，不改动（CI / 发布前门禁）
#
# ── 整合第一原则：不修改任何功能与逻辑 ──────────────────────────────────────
# 统一目录里的 client/ 与 server/ 是原项目的**原样副本**，同步时强制重传，检查时独立比较文件清单和 SHA-256。
# 两者共用排除规则。新增、删除、内容变化、类型变化或读取失败均非零退出。
#
# ── 两处刻意排除（都不是「源码」，且都有专职脚本接管）──────────────────────
#   1) dev.local          客户端构建期注入的密钥文件，**不入 git**，由
#                         scripts/gen-client-env.sh 从 unified.conf + local.env 生成。
#   2) assets/agentlite_sync_ca.pem
#                         客户端内嵌的证书 pin，**真相源是服务端证书**
#                         （server/tls/server.crt），由 scripts/sync-cert.sh 下发。
#                         排除它，是为了让证书轮换只有一个入口。
#   另有 build/ build-m3/ 等构建产物被排除（可再生，且体积大）。
set -euo pipefail

UNI="$(cd "$(dirname "$0")/.." && pwd)"
ROOT="$(cd "$UNI/.." && pwd)"
CLIENT_SRC="$ROOT/agent-lite"
SERVER_SRC="$ROOT/agentlite-server"

# 3) vendor/asr/lib/  离线语音转写的原生库（18MB 构建产物，源项目里已被
#                      .gitignore 排除、由 build-mac.sh 本机准备）。它不是源码，
#                      两端都不入库，比较时一并跳过——否则干净检出后副本会
#                      因「源没有、副本有」被判成改写。
CLIENT_EXCLUDES=(--exclude 'build/' --exclude 'build-m3/' --exclude '.gradle/' --exclude '.kotlin/'
                 --exclude 'app/build/' --exclude 'coui/build/' --exclude 'local.properties'
                 --exclude 'dev.local' --exclude 'assets/agentlite_sync_ca.pem' --exclude '.DS_Store'
                 --exclude 'vendor/asr/lib/' --exclude 'debug.keystore')
SERVER_EXCLUDES=(--exclude 'agentlite-server' --exclude '.DS_Store')

CHECK=0
[ "${1:-}" = "--check" ] && CHECK=1

for d in "$CLIENT_SRC" "$SERVER_SRC"; do
  [ -d "$d" ] || { echo "✗ 找不到原项目：$d" >&2; exit 1; }
done

hr() { printf '%s\n' "------------------------------------------------------------"; }

# 排除规则只用字面路径或单个文件名，与下面的 rsync 参数共用。
compare_tree() {
  python3 - "$@" <<'PY'
import hashlib
import os
from pathlib import Path
import sys

src, dst, *options = sys.argv[1:]
excludes = set(options[1::2])

def snapshot(root):
    files = {}
    def visit(folder):
        for path in folder.iterdir():
            rel = path.relative_to(root).as_posix()
            directory = not path.is_symlink() and path.is_dir()
            suffix = "/" if directory else ""
            if rel + suffix in excludes or path.name + suffix in excludes:
                continue
            if path.is_symlink():
                files[rel] = ("link", os.readlink(path))
            elif directory:
                visit(path)
            elif path.is_file():
                files[rel] = ("file", hashlib.sha256(path.read_bytes()).digest())
            else:
                raise OSError(f"无法比较 {path}")
    visit(Path(root))
    return files

source, mirror = snapshot(src), snapshot(dst)
for name in sorted(source.keys() | mirror.keys()):
    if source.get(name) != mirror.get(name):
        reason = "副本多出" if name not in source else "副本缺失" if name not in mirror else "内容或类型不同"
        print(f"  {reason} {name}")
sys.exit(source != mirror)
PY
}

if [ "$CHECK" = "1" ]; then
  fail=0
  compare_tree "$CLIENT_SRC" "$UNI/client" "${CLIENT_EXCLUDES[@]}" || fail=1
  compare_tree "$SERVER_SRC" "$UNI/server" "${SERVER_EXCLUDES[@]}" || fail=1
  if [ "$fail" -ne 0 ]; then
    echo "✗ 源码比较失败，请核对差异或读取错误后再同步" >&2
    exit 1
  fi
  echo "✓ client / server 与原项目逐字节一致（不含排除项）"
  exit 0
fi

hr; echo "sync-sources：原项目 → agent-unified/{client,server}"; hr
echo "  agent-lite/         → client/"
echo "  agentlite-server/   → server/"
echo

rsync -aI --delete "${CLIENT_EXCLUDES[@]}" "$CLIENT_SRC/" "$UNI/client/"
rsync -aI --delete "${SERVER_EXCLUDES[@]}" "$SERVER_SRC/" "$UNI/server/"

echo "✓ 已同步"
echo "    client 文件数：$(find "$UNI/client" -type f | wc -l | tr -d ' ')"
echo "    server 文件数：$(find "$UNI/server" -type f | wc -l | tr -d ' ')"

# 记录来源快照，供发布清单溯源（上游有一次未提交改动也如实记录）
if git -C "$ROOT" rev-parse --git-dir >/dev/null 2>&1; then
  head_sha=$(git -C "$ROOT" rev-parse HEAD)
  branch=$(git -C "$ROOT" rev-parse --abbrev-ref HEAD)
  dirty_c=$(git -C "$ROOT" status --porcelain -- agent-lite | wc -l | tr -d ' ')
  dirty_s=$(git -C "$ROOT" status --porcelain -- agentlite-server | wc -l | tr -d ' ')
  python3 - "$UNI/sources.lock.json" "$head_sha" "$branch" "$dirty_c" "$dirty_s" <<'PY'
import json, sys, datetime
path, sha, branch, dc, ds = sys.argv[1:6]
lock = {
    "note": "由 scripts/sync-sources.sh 生成：记录本次同步的上游来源。",
    "generated_at": datetime.datetime.now(datetime.timezone.utc).isoformat(timespec="seconds"),
    "repo_head": sha,
    "branch": branch,
    "upstream": {
        "agent-lite": {"path": "agent-lite", "uncommitted_entries": int(dc)},
        "agentlite-server": {"path": "agentlite-server", "uncommitted_entries": int(ds)},
    },
}
json.dump(lock, open(path, "w"), ensure_ascii=False, indent=2)
open(path, "a").write("\n")
print("✓ 写入 sources.lock.json（HEAD %s，未提交条目 client=%s server=%s）" % (sha[:8], dc, ds))
PY
else
  echo "（非 git 检出，跳过 sources.lock.json）"
fi
hr
echo "下一步：bash scripts/build-all.sh"
