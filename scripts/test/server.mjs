#!/usr/bin/env node
// 测试后台（本地 Web 界面）。
//
// 起法：node scripts/test/server.mjs [--port 7788]
// 打开：http://127.0.0.1:7788
//
// 它只做三件事：
//   1. 页面上点按钮，后台起 `run.mjs` 子进程跑检查（静态 / +编译 / +真机）
//   2. 结果实时回传（前端每秒轮询 /api/state）
//   3. 历史趋势与真机截图直接看
//
// 零依赖：只用 node:http / node:child_process。不监听 0.0.0.0，只给本机用。

import { createServer } from 'node:http';
import { spawn } from 'node:child_process';
import { existsSync, readFileSync, statSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const HERE = dirname(fileURLToPath(import.meta.url));
const REPO = join(HERE, '..', '..');
const OUT = join(REPO, 'build', 'test');
const RUNNER = join(HERE, 'run.mjs');
const NODE = process.execPath;

const argv = process.argv.slice(2);
const portArg = argv.indexOf('--port');
const PORT = portArg >= 0 ? Number(argv[portArg + 1]) : 7788;

/** 当前状态：正在跑的进程 + 最近一次结果 + 日志 */
const state = {
  running: false,
  mode: null, // 'static' | 'build' | 'all'
  startedAt: null,
  finishedAt: null,
  log: '',
  exit: null,
};

function readLatest() {
  try {
    return JSON.parse(readFileSync(join(OUT, 'latest.json'), 'utf8'));
  } catch {
    return null;
  }
}

function readHistory() {
  try {
    return readFileSync(join(OUT, 'history.jsonl'), 'utf8')
      .split(/\r?\n/)
      .filter(Boolean)
      .slice(-40)
      .map((l) => {
        try {
          return JSON.parse(l);
        } catch {
          return null;
        }
      })
      .filter(Boolean);
  } catch {
    return [];
  }
}

function startRun(mode) {
  if (state.running) return { ok: false, error: '已经有一个测试在跑' };
  const args = [RUNNER];
  if (mode === 'build') args.push('--build');
  if (mode === 'all') args.push('--all');

  state.running = true;
  state.mode = mode;
  state.startedAt = new Date().toISOString();
  state.finishedAt = null;
  state.log = '';
  state.exit = null;

  const child = spawn(NODE, args, { cwd: REPO, env: process.env });
  const push = (buf) => {
    state.log += buf.toString('utf8');
    if (state.log.length > 200_000) state.log = state.log.slice(-150_000);
  };
  child.stdout.on('data', push);
  child.stderr.on('data', push);
  child.on('close', (code) => {
    state.running = false;
    state.exit = code;
    state.finishedAt = new Date().toISOString();
  });
  return { ok: true };
}

// ---- HTTP -------------------------------------------------------------------

const json = (res, code, body) => {
  const data = JSON.stringify(body);
  res.writeHead(code, { 'content-type': 'application/json; charset=utf-8', 'cache-control': 'no-store' });
  res.end(data);
};

const server = createServer((req, res) => {
  const url = new URL(req.url, `http://127.0.0.1:${PORT}`);

  if (url.pathname === '/api/state') {
    return json(res, 200, {
      ...state,
      latest: readLatest(),
      history: readHistory(),
      deviceShot: existsSync(join(OUT, 'device-home.png'))
        ? '/shots/device-home.png?v=' + statSync(join(OUT, 'device-home.png')).mtimeMs
        : null,
    });
  }

  if (url.pathname === '/api/run' && req.method === 'POST') {
    const mode = url.searchParams.get('mode') || 'static';
    const r = startRun(mode);
    return json(res, r.ok ? 200 : 409, r);
  }

  if (url.pathname.startsWith('/shots/')) {
    const file = join(OUT, url.pathname.slice('/shots/'.length));
    if (existsSync(file)) {
      res.writeHead(200, { 'content-type': 'image/png', 'cache-control': 'no-store' });
      return res.end(readFileSync(file));
    }
    res.writeHead(404).end('not found');
    return;
  }

  if (url.pathname === '/') {
    res.writeHead(200, { 'content-type': 'text/html; charset=utf-8', 'cache-control': 'no-store' });
    return res.end(HTML);
  }

  res.writeHead(404).end('not found');
});

server.listen(PORT, '127.0.0.1', () => {
  console.log(`测试后台已启动：http://127.0.0.1:${PORT}`);
  console.log('按 Ctrl+C 退出.');
});

// ---- 前端（单文件，无外部资源）-----------------------------------------------

const HTML = String.raw`<!doctype html><html lang="zh"><meta charset="utf-8">
<title>测试后台</title>
<style>
  :root { color-scheme: light dark; --ok:#16a34a; --bad:#dc2626; --line:#ddd; }
  * { box-sizing: border-box; }
  body { font: 14px/1.55 system-ui,"Microsoft YaHei",sans-serif; margin:0; background:#f6f7f9; color:#111; }
  header { padding:16px 22px; background:#fff; border-bottom:1px solid var(--line); display:flex; gap:14px; align-items:center; flex-wrap:wrap; }
  header h1 { font-size:18px; margin:0; }
  .meta { color:#666; font-size:12px; }
  main { padding:18px 22px; max-width:1180px; }
  button { font:inherit; padding:7px 14px; border-radius:8px; border:1px solid #ccc; background:#fff; cursor:pointer; }
  button:hover:not(:disabled) { background:#f0f0f0; }
  button.primary { background:#2563eb; color:#fff; border-color:#2563eb; }
  button.primary:hover:not(:disabled) { background:#1d4ed8; }
  button:disabled { opacity:.5; cursor:not-allowed; }
  .card { background:#fff; border:1px solid var(--line); border-radius:10px; padding:14px 16px; margin-bottom:16px; }
  .banner { padding:10px 14px; border-radius:8px; font-weight:600; margin-bottom:14px; }
  .banner.ok { background:#dcfce7; color:#166534; }
  .banner.bad { background:#fee2e2; color:#991b1b; }
  .banner.run { background:#dbeafe; color:#1e40af; }
  table { border-collapse:collapse; width:100%; }
  th,td { border-bottom:1px solid #eee; padding:7px 9px; text-align:left; vertical-align:top; }
  th { background:#fafafa; font-weight:600; font-size:12px; color:#555; }
  td.num { text-align:right; white-space:nowrap; color:#666; }
  .dot { display:inline-block; width:9px; height:9px; border-radius:50%; margin-right:6px; }
  .dot.ok { background:var(--ok); } .dot.bad { background:var(--bad); }
  pre { margin:6px 0 0; max-height:260px; overflow:auto; background:#fafafa; padding:10px; border-radius:6px; font-size:12px; }
  .grid { display:grid; grid-template-columns: 1fr 340px; gap:16px; }
  @media (max-width:900px){ .grid{ grid-template-columns:1fr; } }
  img.shot { width:100%; border-radius:8px; border:1px solid var(--line); }
  .hint { color:#888; font-size:12px; }
</style>
<header>
  <h1>测试后台</h1>
  <span class="meta" id="meta">读取中…</span>
  <span style="flex:1"></span>
  <button class="primary" id="btnStatic">跑静态检查</button>
  <button id="btnBuild">+ 编译</button>
  <button id="btnAll">+ 真机</button>
</header>
<main>
  <div id="banner" class="banner run">读取状态…</div>
  <div class="grid">
    <div>
      <div class="card">
        <table>
          <thead><tr><th style="width:60px">结果</th><th>套件</th><th>摘要</th><th style="width:90px">耗时</th></tr></thead>
          <tbody id="rows"><tr><td colspan="4" class="hint">还没有跑过</td></tr></tbody>
        </table>
      </div>
      <div class="card">
        <div style="font-weight:600;margin-bottom:8px">运行日志</div>
        <pre id="log">（空）</pre>
      </div>
      <div class="card">
        <div style="font-weight:600;margin-bottom:8px">最近 40 次</div>
        <table><thead><tr><th>时间</th><th>提交</th><th>结果</th><th>套件</th></tr></thead><tbody id="hist">
          <tr><td colspan="4" class="hint">还没有历史</td></tr>
        </tbody></table>
      </div>
    </div>
    <div>
      <div class="card">
        <div style="font-weight:600;margin-bottom:8px">真机截图</div>
        <div id="shotBox" class="hint">还没有截图（跑「+ 真机」或手动跑 --device 后出现）</div>
      </div>
      <div class="card">
        <div style="font-weight:600;margin-bottom:6px">说明</div>
        <div class="hint">
          静态检查约 1 秒；+编译约 2 分钟；+真机需要 adb 连着实机（emulator 不算，跑不了 arm64 JVM）。<br><br>
          报告同时落盘：<code>build/test/latest.html</code>。
        </div>
      </div>
    </div>
  </div>
</main>
<script>
const $ = (id) => document.getElementById(id);
let busy = false;

function fmt(ms){ return ms>=1000 ? (ms/1000).toFixed(1)+' s' : ms+' ms'; }

async function refresh(){
  let s;
  try { s = await (await fetch('/api/state')).json(); }
  catch { $('banner').className='banner bad'; $('banner').textContent='连不上后台'; return; }

  const b = $('banner');
  if (s.running){
    b.className='banner run';
    b.textContent='正在跑' + (s.mode==='all'?'（静态 + 编译 + 真机）':s.mode==='build'?'（静态 + 编译）':'（静态检查）') + '…';
  } else if (s.latest){
    b.className='banner ' + (s.latest.ok?'ok':'bad');
    b.textContent = (s.latest.ok?'上次全部通过':'上次有失败项') + ' · ' + s.latest.suites.length + ' 个套件';
  } else {
    b.className='banner'; b.textContent='还没有跑过';
  }

  $('meta').textContent = s.latest ? (s.latest.at + ' · ' + s.latest.branch + ' @ ' + s.latest.commit + (s.latest.dirty?' · 有未提交改动':'')) : '';

  const rows = (s.latest?.suites ?? []).map(x =>
    '<tr><td><span class="dot ' + (x.ok?'ok':'bad') + '"></span>' + (x.ok?'通过':'失败') + '</td>' +
    '<td>' + esc(x.name) + '</td><td>' + esc(x.summary) + '</td><td class="num">' + fmt(x.ms) + '</td></tr>'
  ).join('');
  $('rows').innerHTML = rows || '<tr><td colspan="4" class="hint">还没有跑过</td></tr>';

  $('log').textContent = s.log ? s.log.slice(-6000) : '（空）';

  const hist = (s.history ?? []).slice(-40).reverse().map(h =>
    '<tr><td class="hint">' + esc(h.at) + '</td><td>' + esc(h.commit) + '</td>' +
    '<td><span class="dot ' + (h.ok?'ok':'bad') + '"></span>' + (h.ok?'通过':'失败') + '</td>' +
    '<td class="hint">' + h.suites.map(x => (x.ok?'✓':'✗') + ' ' + esc(x.id)).join(' · ') + '</td></tr>'
  ).join('');
  $('hist').innerHTML = hist || '<tr><td colspan="4" class="hint">还没有历史</td></tr>';

  $('shotBox').innerHTML = s.deviceShot
    ? '<img class="shot" src="' + s.deviceShot + '" alt="device screenshot">'
    : '<span class="hint">还没有截图（跑「+ 真机」后出现）</span>';

  busy = !!s.running;
  for (const id of ['btnStatic','btnBuild','btnAll']) $(id).disabled = busy;
}

function esc(s){ return String(s??'').replace(/[&<>"]/g, c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;'}[c])); }

async function run(mode){
  await fetch('/api/run?mode=' + mode, {method:'POST'});
  refresh();
}

$('btnStatic').onclick = ()=>run('static');
$('btnBuild').onclick  = ()=>run('build');
$('btnAll').onclick    = ()=>run('all');

refresh();
setInterval(refresh, 1000);
</script>
</html>`;
