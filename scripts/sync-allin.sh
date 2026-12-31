#!/usr/bin/env bash
# 同步上游 All-in 子模块，并把 EtaX 内嵌适配提交重放到目标版本之上。
# 用法：
#   scripts/sync-allin.sh                 # 更新到上游最新 release tag（无 release 则 origin/main）
#   scripts/sync-allin.sh <tag-or-sha>    # 更新到指定 tag / commit
#   scripts/sync-allin.sh --pin-current   # 不更新，仅校验当前 checkout 的适配点
#
# EtaX 的适配层是 submodule 本地分支 etax-embedded 上的提交：
#   1) GatewayService 宿主心跳监控 + MainActivity 的 ETA 包名指向 io.github.mangi.etaX
#   2) EtaHostHeartbeat（面板/登录页续心跳与网关自恢复）+ LoginActivity insets 适配
# 同步用 rebase --onto 把它们重放到上游目标版本，取代旧版脆弱的文本补丁。
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
SUBMODULE="$ROOT_DIR/third_party/All-in"
BRANCH="etax-embedded"
VERSION_FILE="$ROOT_DIR/allin/embedded-version.txt"

if [ ! -d "$SUBMODULE/.git" ] && [ ! -f "$SUBMODULE/.git" ]; then
    git -C "$ROOT_DIR" submodule update --init --depth 1 third_party/All-in
fi

if ! git -C "$SUBMODULE" rev-parse --verify -q "$BRANCH" >/dev/null; then
    echo "sync-allin: 缺少本地适配分支 $BRANCH（其上是 EtaX 内嵌适配提交）" >&2
    exit 1
fi
git -C "$SUBMODULE" checkout -q "$BRANCH"

TARGET="${1:-}"
if [ "$TARGET" != "--pin-current" ]; then
    if [ -z "$TARGET" ]; then
        TARGET="$(git -C "$SUBMODULE" ls-remote --tags --sort=-version:refname origin 'refs/tags/v*' \
            | head -n 1 | sed 's#.*refs/tags/##')"
        if [ -n "$TARGET" ]; then
            echo "==> 最新上游 tag: $TARGET"
            git -C "$SUBMODULE" fetch origin "refs/tags/$TARGET:refs/tags/$TARGET"
            TARGET="$(git -C "$SUBMODULE" rev-parse "$TARGET")"
        else
            echo "==> 未发现 tag，跟随 origin/main"
            git -C "$SUBMODULE" fetch --depth 1 origin main
            TARGET="$(git -C "$SUBMODULE" rev-parse FETCH_HEAD)"
        fi
    else
        git -C "$SUBMODULE" fetch --depth 1 origin "$TARGET"
        TARGET="$(git -C "$SUBMODULE" rev-parse FETCH_HEAD)"
    fi
    BASE="$(git -C "$SUBMODULE" merge-base "$BRANCH" "$TARGET")"
    if [ "$BASE" != "$TARGET" ]; then
        echo "==> 重放适配提交: ${BASE:0:8}..${BRANCH} -> ${TARGET:0:8}"
        git -C "$SUBMODULE" -c user.name='EtaX' -c user.email='etax@localhost' \
            rebase --onto "$TARGET" "$BASE" "$BRANCH"
    else
        echo "==> 已在目标版本上，无需重放"
    fi
fi

# 校验适配点：缺任何一个都说明上游结构变了，需要人工重做适配
python3 - "$SUBMODULE" <<'PY'
from pathlib import Path
import sys

root = Path(sys.argv[1]) / "app" / "src" / "main" / "java" / "com" / "gaeul" / "allin"
checks = [
    (root / "MainActivity.java", "io.github.mangi.etaX", "MainActivity ETA 包名"),
    (root / "EtaHostHeartbeat.java", "class EtaHostHeartbeat", "EtaHostHeartbeat"),
    (root / "GatewayService.java", "scheduleEtaHostMonitor", "GatewayService 宿主监控"),
    (root / "LoginActivity.java", "applyLoginWindowInsets", "LoginActivity insets"),
]
for path, needle, label in checks:
    if not path.is_file() or needle not in path.read_text(encoding="utf-8"):
        raise SystemExit(f"sync-allin: 适配点丢失：{label}（{path.name}），需人工重做适配")
print("==> EtaX 内嵌适配点校验通过")
PY

# 面板版本号：上游 app/build.gradle 的 versionName 不随 tag 更新，按最近的 tag 写入覆盖文件
TAG="$(git -C "$SUBMODULE" describe --tags --abbrev=0 2>/dev/null || true)"
if [ -n "$TAG" ]; then
    printf '%s\n' "${TAG#v}" > "$VERSION_FILE"
    echo "==> 写入 embedded-version.txt: ${TAG#v}"
else
    echo "sync-allin: 未能取到上游 tag，保留现有 $VERSION_FILE" >&2
fi

COMMIT="$(git -C "$SUBMODULE" rev-parse HEAD)"
git -C "$ROOT_DIR" update-index --add --cacheinfo "160000,$COMMIT,third_party/All-in"
echo "==> All-in 已同步: $COMMIT"
