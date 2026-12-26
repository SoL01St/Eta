#!/usr/bin/env bash
# 同步上游 All-in 子模块并应用最小内置适配补丁。
# 用法：
#   scripts/sync-allin.sh                 # 更新到上游最新 release tag（无 release 则 origin/main）
#   scripts/sync-allin.sh <tag-or-sha>    # 更新到指定 tag / commit
#   scripts/sync-allin.sh --pin-current   # 不更新，仅对当前 checkout 重新打补丁
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
SUBMODULE="$ROOT_DIR/third_party/All-in"

if [ ! -d "$SUBMODULE/.git" ] && [ ! -f "$SUBMODULE/.git" ]; then
    git -C "$ROOT_DIR" submodule update --init --depth 1 third_party/All-in
fi

TARGET="${1:-}"

# 先还原本地补丁，避免切换 tag 时工作区冲突
git -C "$SUBMODULE" checkout -- . 2>/dev/null || true

if [ "$TARGET" != "--pin-current" ]; then
    if [ -n "$TARGET" ]; then
        git -C "$SUBMODULE" fetch --depth 1 origin "$TARGET"
        git -C "$SUBMODULE" checkout -q FETCH_HEAD
    else
        LATEST_TAG="$(git -C "$SUBMODULE" ls-remote --tags --sort=-version:refname origin 'refs/tags/v*' \
            | head -n 1 | sed 's#.*/##')"
        if [ -n "$LATEST_TAG" ]; then
            echo "==> 最新上游 tag: $LATEST_TAG"
            git -C "$SUBMODULE" fetch --depth 1 origin "refs/tags/$LATEST_TAG:refs/tags/$LATEST_TAG"
            git -C "$SUBMODULE" checkout -q "$LATEST_TAG"
        else
            echo "==> 未发现 tag，跟随 origin/main"
            git -C "$SUBMODULE" fetch --depth 1 origin main
            git -C "$SUBMODULE" checkout -q FETCH_HEAD
        fi
    fi
fi

# 最小适配：All-in 面板中「去 ETA」的硬编码包名指向 EtaX（io.github.mangi.etaX）。
python3 - "$SUBMODULE/app/src/main/java/com/gaeul/allin/MainActivity.java" <<'PY'
import re
import sys
from pathlib import Path

path = Path(sys.argv[1])
text = path.read_text(encoding="utf-8")
patched, count = re.subn(r"io\.github\.mangi\.eta(?!X)", "io.github.mangi.etaX", text)
if count == 0 and "io.github.mangi.etaX" not in text:
    raise SystemExit("sync-allin: 未找到 ETA 包名引用，上游 MainActivity 结构可能已变更，请检查补丁")
path.write_text(patched, encoding="utf-8")
print(f"==> MainActivity ETA 包名适配补丁应用完成（替换 {count} 处）")
PY

# Apply the EtaX host heartbeat monitor after moving the submodule to an upstream revision.
python3 - "$SUBMODULE/app/src/main/java/com/gaeul/allin/GatewayService.java" <<'PYMON'
from pathlib import Path
import sys
p = Path(sys.argv[1])
t = p.read_text(encoding="utf-8")
if "scheduleEtaHostMonitor()" not in t:
    anchor = "    private volatile boolean networkAvailable = true;\n"
    fields = anchor + "    private java.util.concurrent.ScheduledFuture<?> etaHostMonitor;\n    private static final long ETA_HOST_GRACE_MS = 20_000L;\n    private static final long ETA_HOST_HEARTBEAT_TIMEOUT_MS = 30_000L;\n"
    if anchor not in t: raise SystemExit("sync-allin: GatewayService fields changed")
    t = t.replace(anchor, fields, 1)
    anchor = "        worker = executor;\n        registerNetworkCallback();\n"
    if anchor not in t: raise SystemExit("sync-allin: GatewayService onCreate changed")
    t = t.replace(anchor, "        worker = executor;\n        scheduleEtaHostMonitor();\n        registerNetworkCallback();\n", 1)
    anchor = "    private boolean enqueue(final String reason) {\n"
    methods = """    private void scheduleEtaHostMonitor() {
        try {
            android.content.SharedPreferences prefs = getSharedPreferences("magpie_prefs", MODE_PRIVATE);
            if (!prefs.getBoolean("etax_embedded", false)) return;
            java.util.concurrent.ScheduledExecutorService w = worker;
            if (w == null) return;
            etaHostMonitor = w.scheduleWithFixedDelay(new Runnable() {
                @Override public void run() { checkEtaHostTask(); }
            }, 2L, 2L, java.util.concurrent.TimeUnit.SECONDS);
        } catch (Throwable ignored) { }
    }

    private void checkEtaHostTask() {
        if (disposed || !isGatewayEnabled(this)) return;
        try {
            android.content.SharedPreferences prefs = getSharedPreferences("magpie_prefs", MODE_PRIVATE);
            if (!prefs.getBoolean("etax_embedded", false)
                    || System.currentTimeMillis() - createdAt < ETA_HOST_GRACE_MS) return;
            long heartbeat = prefs.getLong("etax_host_heartbeat", 0L);
            if (heartbeat > 0L && System.currentTimeMillis() - heartbeat <= ETA_HOST_HEARTBEAT_TIMEOUT_MS) return;
            prefs.edit().putBoolean("etax_host_active", false).putBoolean("gateway_enabled", false).apply();
            KeepAliveScheduler.cancel(this);
            try { stopForeground(true); } catch (Throwable ignored) { }
            stopSelf();
        } catch (Throwable ignored) { }
    }

"""
    if anchor not in t: raise SystemExit("sync-allin: GatewayService enqueue changed")
    t = t.replace(anchor, methods + anchor, 1)
    anchor = "        networkHandler.removeCallbacks(networkCheck);\n        if (backgroundKeepAlive != null) backgroundKeepAlive.close();\n"
    if anchor not in t: raise SystemExit("sync-allin: GatewayService onDestroy changed")
    t = t.replace(anchor, "        networkHandler.removeCallbacks(networkCheck);\n        if (etaHostMonitor != null) etaHostMonitor.cancel(false);\n        etaHostMonitor = null;\n        if (backgroundKeepAlive != null) backgroundKeepAlive.close();\n", 1)
    p.write_text(t, encoding="utf-8")
    print("==> EtaX heartbeat monitor patch applied")
else:
    print("==> EtaX heartbeat monitor patch already present")
PYMON

COMMIT="$(git -C "$SUBMODULE" rev-parse HEAD)"
git -C "$ROOT_DIR" update-index --add --cacheinfo "160000,$COMMIT,third_party/All-in"
echo "==> All-in 已同步: $COMMIT"
