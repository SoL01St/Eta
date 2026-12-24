"""校验内置版 WebUI：JS 语法 + DOM 引用 + 关键文案。"""
import re
import sys
from pathlib import Path

P = Path('/workspace/eta-fork/app/src/main/assets/prompt_purge/webui/index.html')
s = P.read_text(encoding='utf-8')

m = re.search(r'<script>(.*)</script>', s, re.S)
if not m:
    print('FAIL: no script block')
    sys.exit(1)
Path('/tmp/w.js').write_text(m.group(1), encoding='utf-8')

refs = set(re.findall(r'\$\("([A-Za-z0-9_]+)"\)', s))
ids = set(re.findall(r'id="([A-Za-z0-9_]+)"', s))
missing = sorted(refs - ids)
dup = sorted(i for i in ids if s.count('id="%s"' % i) > 1)

checks = {
    'verBadge 无 v 前缀': '$("verBadge").textContent = mod.versionName || "内置版";' in s,
    'verBadge 初始值': 'id="verBadge">内置版' in s,
    'toast 浅色底': 'background:#ffffff' in s,
    'toast 无深底': '#2b2d33' not in s and '#1e2531' not in s,
    '无 LSPosed toast': '并推送到 LSPosed' not in s,
    'tUpdate 内置文案': '"内置规则，无需更新"' in s,
    '状态栏内边距由 Kotlin 处理': 'statusBarsPadding' in Path(
        '/workspace/eta-fork/app/src/main/kotlin/io/github/mangi/eta/ui/screens/promptpurge/PromptPurgeWebUi.kt'
    ).read_text(encoding='utf-8'),
}

ok = True
for k, v in checks.items():
    print(('  OK  ' if v else 'FAIL  ') + k)
    ok = ok and v
print('missing refs:', missing)
print('dup ids:', dup)
if missing or dup or not ok:
    sys.exit(1)
print('ALL CHECKS PASSED')
