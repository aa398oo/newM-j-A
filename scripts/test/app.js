// 测试后台前端。零依赖，纯 DOM。
// 每秒拉 /api/state，按状态重绘；展开状态用 data-open 记住，重绘不丢。

const $ = (id) => document.getElementById(id);

/** 展开过的套件（按 name 记，重绘不收起） */
const expanded = new Set();
let lastKey = '';
let pollTimer = null;

function esc(s) {
  return String(s ?? '').replace(/[&<>"]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]));
}

function fmtMs(ms) {
  if (ms == null) return '—';
  if (ms < 1000) return `${ms} ms`;
  if (ms < 60_000) return `${(ms / 1000).toFixed(1)} s`;
  return `${Math.floor(ms / 60_000)} 分 ${Math.round((ms % 60_000) / 1000)} 秒`;
}

function fmtClock(iso) {
  if (!iso) return '—';
  const d = new Date(iso);
  return String(d.getHours()).padStart(2, '0') + ':' + String(d.getMinutes()).padStart(2, '0') + ':' + String(d.getSeconds()).padStart(2, '0');
}

function fmtSize(bytes) {
  if (!bytes) return '—';
  return (bytes / 1024 / 1024).toFixed(1) + ' MB';
}

// ---- 主状态区 ---------------------------------------------------------------

function renderHero(s) {
  const hero = $('hero');
  const latest = s.latest;
  const suites = latest?.suites ?? [];
  const failed = suites.filter((x) => !x.ok && !x.skipped);

  if (s.running) {
    hero.dataset.state = 'running';
    $('heroBadgeText').textContent = '正在跑';
    $('heroTitle').textContent = s.mode === 'all' ? '静态 + 编译 + 真机' : s.mode === 'build' ? '静态 + 编译' : '静态检查';
    $('heroSub').textContent = `已跑 ${fmtMs(s.elapsedMs)}，下面会实时刷新。`;
  } else if (!latest) {
    hero.dataset.state = 'idle';
    $('heroBadgeText').textContent = '等待第一次运行';
    $('heroTitle').textContent = '还没有跑过测试';
    $('heroSub').textContent = '点右上角的「跑静态检查」，一秒就能知道有没有碰坏什么。';
  } else if (latest.ok) {
    hero.dataset.state = 'ok';
    $('heroBadgeText').textContent = '全部通过';
    $('heroTitle').textContent = '一切正常';
    const skipped = suites.filter((x) => x.skipped).length;
    const extra = skipped ? `，${skipped} 项跳过` : '';
    $('heroSub').textContent = `${suites.length - skipped} 项检查通过${extra}，用时 ${fmtMs(latest.elapsedMs)}。可以放心继续。`;
  } else {
    hero.dataset.state = 'fail';
    $('heroBadgeText').textContent = `${failed.length} 项失败`;
    $('heroTitle').textContent = failed.length === 1 ? `「${failed[0].name}」没通过` : `${failed.length} 项检查没通过`;
    $('heroSub').textContent = '下面标红的项会自动展开输出，先看最后几行。';
  }

  $('metaBranch').textContent = latest?.branch ?? '—';
  $('metaCommit').textContent = latest?.commit ?? '—';
  $('metaElapsed').textContent = latest ? fmtMs(latest.elapsedMs) : '—';
  $('metaDirty').textContent = latest ? (latest.dirty ? '有改动' : '干净') : '—';
  $('metaDirty').style.color = latest?.dirty ? 'var(--amber)' : '';

  // 失败项默认展开，让用户一眼看到原因
  if (latest && !latest.ok) {
    for (const f of failed) expanded.add(f.name);
  }
}

// ---- 套件卡 -----------------------------------------------------------------

function renderSuites(s) {
  const box = $('suites');
  const suites = s.latest?.suites ?? [];
  if (!suites.length) {
    box.innerHTML = `<div class="card empty-state">
      <div class="empty-icon"></div>
      <div class="empty-title">还没有结果</div>
      <div class="empty-text">跑一次「静态检查」就知道现在的状态了。</div>
    </div>`;
    return;
  }

  box.innerHTML = suites
    .map((x, i) => {
      const state = x.skipped ? 'skip' : x.ok ? 'ok' : 'fail';
      const badge = x.skipped ? '跳过' : x.ok ? '通过' : '失败';
      const open = expanded.has(x.name);
      return `<article class="suite ${state}" style="animation-delay:${i * 40}ms" data-name="${esc(x.name)}">
        <div class="suite-head">
          <span class="badge ${state}">${badge}</span>
          <span class="suite-name">${esc(x.name)}</span>
          <span class="suite-summary" title="${esc(x.summary)}">${esc(x.summary || '（没有输出）')}</span>
          <span class="suite-time">${fmtMs(x.ms)}</span>
          <button class="suite-toggle" data-toggle="${esc(x.name)}">${open ? '收起' : '输出'}</button>
        </div>
        <pre class="suite-output" ${open ? '' : 'hidden'}>${esc(x.output || x.summary || '（没有输出）')}</pre>
      </article>`;
    })
    .join('');

  for (const btn of box.querySelectorAll('[data-toggle]')) {
    btn.addEventListener('click', () => {
      const name = btn.dataset.toggle;
      if (expanded.has(name)) expanded.delete(name);
      else expanded.add(name);
      const card = btn.closest('.suite');
      const pre = card.querySelector('.suite-output');
      const isOpen = expanded.has(name);
      pre.hidden = !isOpen;
      btn.textContent = isOpen ? '收起' : '输出';
    });
  }
}

// ---- 历史条 -----------------------------------------------------------------

function renderBars(s) {
  const box = $('bars');
  const axis = $('barsAxis');
  const hist = (s.history ?? []).slice(-40);
  if (!hist.length) {
    box.innerHTML = '<div class="hint">还没有历史</div>';
    axis.innerHTML = '';
    return;
  }

  const maxMs = Math.max(...hist.map((h) => h.elapsedMs || 1), 1);
  box.innerHTML = hist
    .map((h) => {
      const state = h.ok ? 'ok' : 'fail';
      const pct = Math.max(12, Math.round(((h.elapsedMs || 1) / maxMs) * 100));
      const title = `${fmtClock(h.at)} · ${h.commit ?? '?'} · ${h.ok ? '通过' : '失败'} · ${fmtMs(h.elapsedMs)}`;
      return `<div class="bar ${state}" style="height:${pct}%" title="${esc(title)}" data-at="${esc(h.at)}"></div>`;
    })
    .join('');

  const first = hist[0];
  const last = hist[hist.length - 1];
  axis.innerHTML = `<span>${fmtClock(first.at)}</span><span>${fmtClock(last.at)}</span>`;

  for (const bar of box.querySelectorAll('.bar')) {
    bar.addEventListener('click', () => {
      const row = (s.history ?? []).find((h) => h.at === bar.dataset.at);
      if (row) showHistoryDetail(row);
    });
  }
}

/** 点历史条：把那次的结果灌进套件区和日志区（只影响显示，不改后端状态） */
function showHistoryDetail(row) {
  const pending = (row.suites ?? []).map((x) => ({
    name: x.id ?? x.name ?? '套件',
    ok: !!x.ok,
    skipped: !!x.skipped,
    summary: x.summary ?? '',
    output: x.output ?? '',
    ms: x.ms ?? 0,
  }));
  renderSuites({ latest: { suites: pending } });
  $('logHint').textContent = `正在看 ${fmtClock(row.at)} 那次（${row.commit ?? '?'}）的结果，点「刷新」回到最新`;
}

// ---- 真机 -------------------------------------------------------------------

function renderDevice(s) {
  const box = $('deviceBox');
  const dev = s.env?.device;
  const hint = $('deviceHint');

  if (s.deviceShot) {
    hint.textContent = '最近一次真机冒烟的截图';
    box.innerHTML = `<div class="device-card">
      <img class="device-shot" src="${esc(s.deviceShot)}" alt="真机截图">
      <div>
        <div class="device-name">${esc(dev?.model ?? '真机')}</div>
        <div class="device-meta">
          ${dev?.serial ? `serial ${esc(dev.serial)}<br>` : ''}
          截图来自最近一次「+ 真机」
        </div>
      </div>
    </div>`;
    return;
  }

  if (dev?.connected) {
    hint.textContent = dev.emulator ? '连着的是模拟器' : '设备已连接';
    const note = dev.emulator
      ? '模拟器跑不了 arm64 JVM，真机冒烟会被跳过'
      : '还没有跑过真机冒烟';
    box.innerHTML = `<div class="device-card">
      <div class="device-phone"></div>
      <div>
        <div class="device-name">${esc(dev.model ?? dev.serial ?? '设备')}</div>
        <div class="device-meta">${esc(dev.serial ?? '')}<br>${note}</div>
      </div>
    </div>`;
    return;
  }

  hint.textContent = '';
  box.innerHTML = `<div class="device-idle">
    <div class="device-phone"></div>
    <div>
      <div class="device-title">没有连设备</div>
      <div class="hint">真机冒烟需要 adb 连着手机；emulator 跑不了 arm64 JVM，会被跳过。</div>
    </div>
  </div>`;
}

// ---- 日志与环境 -------------------------------------------------------------

function renderLog(s) {
  const el = $('log');
  const text = s.running ? s.log : s.latest ? s.lastLog ?? s.log ?? '' : '';
  if (s.running) {
    $('logHint').textContent = '正在跑，实时输出';
    el.textContent = s.log.slice(-8000) || '（等第一行…）';
    el.scrollTop = el.scrollHeight;
    return;
  }
  if (s.log) {
    $('logHint').textContent = '最近一次运行的完整输出';
    el.textContent = s.log.slice(-8000);
    return;
  }
  $('logHint').textContent = '最近一次运行的完整输出';
  el.textContent = '（还没有跑过）';
}

function renderEnv(s) {
  const env = s.env ?? {};
  $('envNode').textContent = `node ${env.node ?? '—'}`;
  $('envGradle').textContent = `gradle ${env.gradle ?? '—'}`;
  $('envApk').textContent = `APK ${env.apk ? fmtSize(env.apk.bytes) : '—'}`;
  $('envDevice').textContent = env.device?.connected
    ? `adb ${env.device.emulator ? '模拟器 ' : ''}${env.device.model ?? env.device.serial}`
    : 'adb 未连接';
  $('brandSub').textContent = env.apk
    ? `Mineport 启动器 · APK ${fmtSize(env.apk.bytes)}`
    : 'Mineport 启动器';
}

// ---- 轮询 -------------------------------------------------------------------

async function refresh() {
  let s;
  try {
    const r = await fetch('/api/state', { cache: 'no-store' });
    s = await r.json();
  } catch {
    $('hero').dataset.state = 'fail';
    $('heroBadgeText').textContent = '连不上';
    $('heroTitle').textContent = '后台没响应';
    $('heroSub').textContent = 'server.mjs 可能已经退出了，重新 node scripts/test/server.mjs 试试。';
    return;
  }

  // 只在「新一次结果」时重绘套件区，避免每秒把用户展开的输出收回去
  const key = s.running ? 'running' : (s.latest?.at ?? 'none');
  if (key !== lastKey) {
    lastKey = key;
    if (!s.running) renderSuites(s);
  }

  renderHero(s);
  renderBars(s);
  renderDevice(s);
  renderLog(s);
  renderEnv(s);

  for (const id of ['btnStatic', 'btnBuild', 'btnAll']) {
    $(id).disabled = !!s.running;
    $(id).classList.toggle('busy', !!s.running && s.mode === (id === 'btnStatic' ? 'static' : id === 'btnBuild' ? 'build' : 'all'));
  }

  clearTimeout(pollTimer);
  pollTimer = setTimeout(refresh, s.running ? 700 : 2000);
}

// ---- 按钮 -------------------------------------------------------------------

async function run(mode) {
  for (const id of ['btnStatic', 'btnBuild', 'btnAll']) $(id).disabled = true;
  try {
    const r = await fetch(`/api/run?mode=${mode}`, { method: 'POST' });
    if (!r.ok) {
      const body = await r.json().catch(() => ({}));
      alert(body.error ?? '起不来');
    }
  } catch {
    alert('请求失败，后台还在吗？');
  }
  refresh();
}

$('btnStatic').addEventListener('click', () => run('static'));
$('btnBuild').addEventListener('click', () => run('build'));
$('btnAll').addEventListener('click', () => run('all'));
$('btnRefresh').addEventListener('click', () => {
  lastKey = '';
  expanded.clear();
  refresh();
});

refresh();
