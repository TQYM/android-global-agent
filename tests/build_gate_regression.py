#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""用临时工程验证构建、发布与测试退出码。无需设备、SDK 或网络。"""
import os
from pathlib import Path
import shutil
import subprocess
import tarfile
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]


class BuildGateTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.uni = self.root / "agent-unified"
        self.scripts = self.uni / "scripts"
        self.scripts.mkdir(parents=True)
        for name in ("build-all.sh", "sync-sources.sh", "release.sh"):
            shutil.copy(ROOT / "agent-unified/scripts" / name, self.scripts)
        self.env = {"PATH": os.environ["PATH"], "HOME": str(self.root)}

    def shell(self, script, *args, rc=0):
        result = subprocess.run(["bash", str(self.scripts / script), *args], env=self.env,
                                capture_output=True, text=True, timeout=30)
        self.assertEqual(result.returncode, rc, result.stdout + result.stderr)
        return result.stdout

    def test_mirror(self):
        for directory in ("agent-lite", "agentlite-server", "agent-unified/client", "agent-unified/server"):
            (self.root / directory).mkdir()
        original = self.root / "agent-lite/a"
        mirror = self.uni / "client/a"
        original.write_bytes(b"abc")
        mirror.write_bytes(b"abd")
        shutil.copystat(original, mirror)
        self.assertIn("不同", self.shell("sync-sources.sh", "--check", rc=1))
        shutil.copy2(original, mirror)
        (self.uni / "client/debug.keystore").touch()
        self.shell("sync-sources.sh", "--check")
        mirror.unlink()
        self.assertIn("缺失", self.shell("sync-sources.sh", "--check", rc=1))

    def test_release(self):
        (self.uni / "unified.conf").write_text(
            "UNIFIED_VERSION=test\nCLIENT_VERSION_NAME=test\nCLIENT_PACKAGE=test\n"
            "SERVER_VERSION=test\nSYNC_URL=localhost\nLAN_PORT=0\n")
        for name in ("README.md", "server/tls/server.crt", "server/deploy/install.sh",
                     "server/deploy/agentlite-server.service"):
            path = self.uni / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.touch()
        for name in ("sync-cert.sh", "gen-client-env.sh"):
            (self.scripts / name).write_text("exit 0\n")
        name = "agentlite-unified-test"
        (self.scripts / "build-client.sh").write_text(f"echo apk > dist/{name}-android.apk\n")
        server = self.scripts / "build-server.sh"
        server.write_text(f"echo server > dist/{name}-server-linux-amd64\necho local > dist/local-bin\n")
        self.shell("build-all.sh", "--no-verify")
        self.shell("release.sh")
        with tarfile.open(self.uni / f"dist/{name}.tar.gz") as archive:
            sums = archive.extractfile(f"{name}/SHA256SUMS").read().splitlines()
            self.assertEqual(len(sums), 2)
            self.assertNotIn(f"{name}/local-bin", archive.getnames())
        (self.uni / f"dist/{name}-android.apk").write_bytes(b"changed")
        self.shell("release.sh", rc=1)
        self.shell("build-all.sh", "--no-verify", "--skip-server")
        self.shell("release.sh", rc=1)
        server.write_text("exit 17\n")
        self.shell("build-all.sh", "--no-verify", "--skip-client", rc=17)
        self.assertTrue((self.uni / "dist/.build-incomplete").exists())
        self.shell("release.sh", rc=1)

    def test_swift_failure_after_passing_suite(self):
        ios = self.root / "ios"
        (ios / "App").mkdir(parents=True)
        (ios / "App/generate-project.py").touch()
        shutil.copy(ROOT / "ios/build-mac.sh", ios)
        self.env["PATH"] = str(ios) + os.pathsep + self.env["PATH"]
        for name, body in {
            "xcrun": "exit 1",
            "swift": """if [ "$1" = test ]; then
  echo 'Executed 13 tests, with 0 failures'
  echo 'Executed 33 tests, with 1 failure'
  exit 1
fi""",
        }.items():
            path = ios / name
            path.write_text("#!/bin/sh\n" + body + "\n")
            path.chmod(0o755)
        self.assertIn("离线测试失败", self.shell(ios / "build-mac.sh", rc=1))


if __name__ == "__main__":
    unittest.main()
