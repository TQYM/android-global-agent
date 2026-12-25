#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
#
# release.sh — 把 dist/ 里的产物打成一个可交付的整合版发布件
#
#   bash scripts/release.sh
#
# 发布件内容（一个压缩包 = 完整一套系统，不需要再回仓库找东西）：
#   agentlite-unified-<ver>-android.apk              Android 客户端（含内嵌证书 pin）
#   agentlite-unified-<ver>-server-linux-amd64   同步/额度服务（静态单二进制）
#   server/install.sh + agentlite-server.service 服务端安装与 systemd 单元
#   server/server.crt                        服务端证书（客户端信任锚的来源）
#   RELEASE.json                             版本映射、来源快照、产物校验和
#   SHA256SUMS                               全部产物校验和
#   README.md                                整合版说明（含部署与排障）
set -euo pipefail

UNI="$(cd "$(dirname "$0")/.." && pwd)"
cd "$UNI"

set -a
# shellcheck disable=SC1090
. "$UNI/unified.conf"
set +a

DIST="$UNI/dist"
NAME="agentlite-unified-${UNIFIED_VERSION}"
TARBALL="$DIST/$NAME.tar.gz"

echo "== 1/3 检查完整构建清单"
if [ -e "$DIST/.build-incomplete" ] || [ ! -f "$DIST/RELEASE.json" ]; then
  echo "✗ 上一次构建未完成，请先运行 bash scripts/build-all.sh" >&2
  exit 1
fi

WORK=$(mktemp -d "$DIST/.release.XXXXXXXX")
trap 'rm -r "$WORK"' EXIT
STAGE="$WORK/$NAME"
mkdir -p "$STAGE/server" "$WORK/check"

echo "== 2/3 校验并收集本次构建的两端产物"
cp "$DIST/RELEASE.json" "$STAGE/"
python3 - "$DIST" "$STAGE" "$UNIFIED_VERSION" <<'PY'
import hashlib
import json
from pathlib import Path
import shutil
import sys

dist, stage = map(Path, sys.argv[1:3])
version = sys.argv[3]
manifest = json.loads((stage / "RELEASE.json").read_text(encoding="utf-8"))
required = {stage.name + "-android.apk", stage.name + "-server-linux-amd64"}
artifacts = manifest["artifacts"]
if manifest["unified_version"] != version or len(artifacts) != 2 or {a["file"] for a in artifacts} != required:
    sys.exit("✗ 需要同版本的完整两端构建，请重新运行 bash scripts/build-all.sh")
with (stage / "SHA256SUMS").open("w", encoding="utf-8") as sums:
    for item in artifacts:
        name = item["file"]
        target = stage / name
        shutil.copy2(dist / name, target)
        digest = hashlib.sha256(target.read_bytes()).hexdigest()
        if digest != item["sha256"] or target.stat().st_size != item["bytes"]:
            sys.exit(f"✗ 产物与构建记录不一致 {name}")
        sums.write(f"{digest}  {name}\n")
PY
cp "$UNI/README.md" "$STAGE/README.md"
cp "$UNI/server/tls/server.crt" "$STAGE/server/server.crt"
cp "$UNI/server/deploy/install.sh" "$UNI/server/deploy/agentlite-server.service" "$STAGE/server/"

echo "== 3/3 打包并解包复验"
tar czf "$WORK/package.tar.gz" -C "$WORK" "$NAME"
tar xzf "$WORK/package.tar.gz" -C "$WORK/check"
( cd "$WORK/check/$NAME" && shasum -a 256 -c SHA256SUMS )
mv "$WORK/package.tar.gz" "$TARBALL"
shasum -a 256 "$TARBALL" | awk '{print $1}' > "$TARBALL.sha256"

echo
echo "DONE: $TARBALL"
echo "      $(wc -c < "$TARBALL") bytes   sha256 $(cat "$TARBALL.sha256")"
echo
echo "包内："
tar tzf "$TARBALL" | sed 's/^/    /'
