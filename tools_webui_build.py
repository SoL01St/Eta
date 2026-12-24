"""从 eta-purge 参考 WebUI 生成 EtaX 内置版 index.html（一次性、可重复执行）。

改动清单：
1) 浅色配色（CSS 变量 + ok/warn/bad 徽标色）
2) 隐藏「更新 / 备份 / 说明」三个 tab 及其 section
3) 隐藏内置模式不适用的按钮（检测更新 / 向 Eta 请求状态 / 打开 Eta /
   导出诊断 / 只推送到 LSPosed）——保留 DOM，避免 JS 取到 null
4) 隐藏「目标方法解析」卡片（LSPosed/DexKit 专有），「Hook 状态」→「功能项状态」
5) render() 与状态文案改为内置模式表述
6) 状态栏内边距：header 顶部留出 --inset-top（由 Kotlin 注入），标题不再压状态栏
7) toast 改为浅色胶囊（深底深字看不见）；右上角徽标去掉 "v" 前缀；
   可见 toast 文案去掉 LSPosed 措辞
"""
import re
from pathlib import Path

SRC = Path('/workspace/eta-purge-ref/app/src/main/assets/webui/index.html')
DST = Path('/workspace/eta-fork/app/src/main/assets/prompt_purge/webui/index.html')

s = SRC.read_text()


def sub(pattern, repl, flags=0, label=''):
    global s
    m = re.search(pattern, s, flags)
    assert m, label or pattern[:50]
    s = s[:m.start()] + repl + s[m.end():]


# ---------- 1) 浅色配色 ----------
old_vars = """  --bg:#0f1218; --panel:#171c25; --panel2:#1e2531; --line:#2a3342;
  --text:#e8edf5; --muted:#8a96a8; --accent:#5b8cff; --accent2:#38d39f;"""
assert old_vars in s
s = s.replace(old_vars, """  --bg:#f5f5f7; --panel:#ffffff; --panel2:#f0f1f4; --line:#e2e4e9;
  --text:#191a1c; --muted:#737780; --accent:#3478f6; --accent2:#15966a;""")

s = s.replace(
    ".ok{color:var(--accent2);border-color:rgba(56,211,159,.35);background:rgba(56,211,159,.08)}",
    ".ok{color:var(--accent2);border-color:rgba(21,150,106,.30);background:rgba(21,150,106,.08)}\n"
    ".warn{color:#a66b00;border-color:rgba(166,107,0,.28);background:rgba(166,107,0,.07)}\n"
    ".bad{color:#d93636;border-color:rgba(217,54,54,.28);background:rgba(217,54,54,.07)}")

# 浅色下写死的深色半透明底 / 边框
s = s.replace("header{position:sticky;top:0;z-index:10;background:rgba(15,18,24,.94);",
              "header{position:sticky;top:0;z-index:10;background:rgba(245,245,247,.94);")
s = s.replace(".row + .row{border-top:1px solid rgba(42,51,66,.55)}",
              ".row + .row{border-top:1px solid rgba(226,228,233,.9)}")
s = s.replace("--warn:#f5b84b; --bad:#ff6b6b;", "--warn:#a66b00; --bad:#d93636;")
s = s.replace(".slider{position:absolute;inset:0;background:#2a3342;",
              ".slider{position:absolute;inset:0;background:#d7d9de;")
s = s.replace("input:focus,textarea:focus{border-color:rgba(91,140,255,.6)}",
              "input:focus,textarea:focus{border-color:rgba(52,120,246,.55)}")
# toast：浅色主题下深底深字看不见，改为浅色胶囊
s = s.replace(".toast{position:fixed;left:50%;bottom:26px;transform:translateX(-50%);background:#1e2531;",
              ".toast{position:fixed;left:50%;bottom:26px;transform:translateX(-50%);background:#ffffff;")
s = s.replace(".toast{position:fixed;left:50%;bottom:26px;transform:translateX(-50%);background:#2b2d33;",
              ".toast{position:fixed;left:50%;bottom:26px;transform:translateX(-50%);background:#ffffff;")
# 浮层正文在浅色下用回默认文字色
s = s.replace(".sheet .body{padding:12px 16px;overflow:auto;font-size:12.5px;line-height:1.75;color:#c9d2e0;max-height:60vh}",
              ".sheet .body{padding:12px 16px;overflow:auto;font-size:12.5px;line-height:1.75;color:var(--text);max-height:60vh}")

# 标题与副标题改成内置版
s = s.replace('<title>Eta Purge</title>', '<title>提示词净化</title>')
s = s.replace('<h1>Eta Purge</h1>', '<h1>提示词净化</h1>')
s = s.replace('<div class="sub">Eta 提示词与运行策略集成 · 内置 WebUI</div>',
              '<div class="sub">EtaX 内置提示词清洗与注入</div>')

# 标题与副标题改成内置版
s = s.replace("<h1>Eta Purge<\\/h1>", "<h1>提示词净化<\\/h1>")
s = s.replace("<div class=\"sub\">Eta 提示词与运行策略集成 · 内置 WebUI<\\/div>",
              "<div class=\"sub\">EtaX 内置提示词清洗与注入<\\/div>")

# ---------- 2) 隐藏不适用的按钮（保留 DOM） ----------
for btn_id in ('btnCheckAll', 'btnAsk', 'btnOpenEta', 'btnExportDiag', 'btnPush'):
    pat = re.compile(r'(<button[^>]*id="%s"[^>]*?)(>)' % btn_id)
    m = pat.search(s)
    assert m, btn_id
    s = s[:m.start()] + m.group(1) + ' style="display:none">' + s[m.end():]

# ---------- 3) 隐藏 更新 / 备份 / 说明 ----------
for tab in ('update', 'backup', 'about'):
    old = '<button data-tab="%s"' % tab
    assert old in s, tab
    s = s.replace(old, old + ' style="display:none"')


def hide_section(text, sec_id):
    m = re.search(r'(  <section id="tab-%s"[^>]*>)(.*?)(  </section>)' % sec_id, text, re.S)
    assert m, sec_id
    return text[:m.start()] + m.group(1) + ' style="display:none">' + m.group(2) + m.group(3) + text[m.end():]


for sec in ('update', 'backup', 'about'):
    s = hide_section(s, sec)

# ---------- 4) 状态页字段名 ----------
for a, b in [('LSPosed 连接', '运行方式'), ('目标 Eta', '当前应用'),
             ('注入进程报告', '生效状态'), ('配置通道', '配置存储'),
             ('上游 dsh-purge', '规则来源')]:
    old = '<div class="k">%s</div>' % a
    assert old in s, a
    s = s.replace(old, '<div class="k">%s</div>' % b)

# ---------- 5) 隐藏「目标方法解析」卡片，改「Hook 状态」 ----------
m = re.search(r'    <div class="card">\n      <h2>目标方法解析.*?</div>\n    </div>\n\n', s, re.S)
assert m, 'target card'
s = s[:m.start()] + s[m.end():]

old = """      <h2>Hook 状态</h2>"""
assert old in s
s = s.replace(old, """      <h2>功能项状态</h2>
      <div class="hint">内置模式下全部集成点随应用代码生效，无需 LSPosed 作用域。</div>
      <div class="list" id="targetList" style="display:none"></div>""")

# ---------- 6) render() 内置模式文案 ----------
sub(r'  \$\("tLsp"\)\.textContent = lsp\.bound.*?\n  \$\("tEta"\)\.className = "v small " \+ \(eta\.installed \? "ok" : "bad"\);\n',
    '''  $("tLsp").textContent = "EtaX 内置模式";
  $("tLsp").className = "v small ok";
  $("tChannel").textContent = "应用本地配置";
  $("tChannel").className = "v small ok";
  $("tEta").textContent = "EtaX " + (eta.versionName || "");
  $("tEta").className = "v small ok";
''', re.S, 'tiles')

sub(r'  if\(S\.hooks && S\.hooks\.reportedAt\)\{\n    \$\("tHooks"\)\.textContent.*?\n  \}\n',
    '''  if(cfg.master){
    $("tHooks").textContent = "已启用";
    $("tHooks").className = "v small ok";
  } else {
    $("tHooks").textContent = "总开关关闭（不生效）";
    $("tHooks").className = "v small warn";
  }
''', re.S, 'tHooks')

sub(r'  if\(S\.hooks && S\.hooks\.reportedAt\)\{\n    const err = S\.hooks\.installError.*?\n  \}\n\n  const rt = ',
    '''  $("processLine").innerHTML =
    `内置模式：所有注入与清洗逻辑随 EtaX 代码直接生效，无需安装任何 LSPosed 模块。` +
    `<div class="small muted" style="margin-top:6px">总开关关闭时不生效；细分配置保存在应用本地。</div>`;

  const rt = ''', re.S, 'processLine')

sub(r'  \$\("lspTargets"\)\.textContent = !lsp\.bound\n.*?\n.*?\n',
    '  $("lspTargets").textContent = "提示词注入 · 56 项清洗 · 拒绝/空回复重试 · 压缩兜底 · 权限放宽 · 子代理深度";\n',
    re.S, 'lspTargets')

sub(r'  \$\("tUpstream"\)\.textContent = !up\.latestVersion \? "未检测"\n.*?\n  \$\("tUpstream"\)\.className = .*?;\n',
    '''  $("tUpstream").textContent = "内置 Eta Purge 规则";
  $("tUpstream").className = "v small ok";
''', re.S, 'tUpstream')

sub(r'  \$\("storageLine"\)\.innerHTML = granted\n.*?\n  \};\n',
    '''  $("storageLine").innerHTML =
    `<span class="ok">配置存储可用<\\/span>：所有细分配置保存在 EtaX 应用本地偏好中`;
''', re.S, 'storage')

# ---------- 7) 保存提示去掉 LSPosed 措辞（按位置替换整段 btnSave 处理器） ----------
_save_at = s.index('$("btnSave").onclick')
_save_end = s.index('};\n', _save_at) + len('};\n')
NEW_SAVE = (
    '  $("btnSave").onclick = () => {\n'
    '  const r = parse(B.saveConfig(JSON.stringify(collectConfig())));\n'
    '  toast(r.ok ? "已保存到应用本地配置" : ("保存失败：" + (r.error || "")));\n'
    '  window.__formDirty = false;\n'
    '  refresh();\n'
    '};\n'
)
s = s[:_save_at] + NEW_SAVE + s[_save_end:]

s = s.replace('回滚会覆盖本地配置并推送到 LSPosed。', '回滚会覆盖本地配置。')

# ---------- 8) 右上角徽标去掉 "v" 前缀（内置版无版本号概念） ----------
s = s.replace('$(\"verBadge\").textContent = \"v\" + (mod.versionName || \"-\");',
              '$(\"verBadge\").textContent = mod.versionName || \"内置版\";')
s = s.replace('<div class=\"ver\" id=\"verBadge\">v-</div>',
              '<div class=\"ver\" id=\"verBadge\">内置版</div>')

# 状态页「更新」在内置模式下恒为内置规则
s = s.replace('$(\"tUpdate\").textContent = hasUpd ? (\"发现 v\" + upd.latestVersion) : \"已是最新\";',
              '$(\"tUpdate\").textContent = \"内置规则，无需更新\";')
s = s.replace('$(\"tUpdate\").className = \"v small \" + (hasUpd ? \"warn\" : \"ok\");',
              '$(\"tUpdate\").className = \"v small ok\";')

# ---------- 9) 可见 toast 文案去掉 LSPosed 措辞 ----------
s = s.replace(
    'toast(r.ok ? (\"补丁已保存\" + (r.pushed ? \"并推送到 LSPosed\"',
    'toast(r.ok ? (\"补丁已保存\" + (r.pushed ? \"并同步到应用配置\"')
s = s.replace(
    'toast(r.ok ? (\"更新偏好已保存\" + (r.pushed ? \"并推送到 LSPosed\"',
    'toast(r.ok ? (\"更新偏好已保存\" + (r.pushed ? \"并同步到应用配置\"')
s = s.replace('if(r.ok) toast(\"已推送到 LSPosed\");', 'if(r.ok) toast(\"已同步到应用配置\");')
s = s.replace('toast(w.file ? \"LSPosed 未连接，已写入共享配置文件\" : \"推送失败：LSPosed 未连接且共享文件不可写\");',
              'toast(\"保存失败：应用配置不可写\");')
s = s.replace('(r.pushed ? \"并推送到 LSPosed\" : \"（LSPosed 未连接）\")',
              '(r.pushed ? \"并同步到应用配置\" : \"\")')

DST.parent.mkdir(parents=True, exist_ok=True)
DST.write_text(s)
print('written bytes =', len(s))
