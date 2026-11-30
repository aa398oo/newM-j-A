#!/usr/bin/env node
// 测试后台统一入口。
//
// 干什么：把散在 scripts/ 下的检查串成一套「跑一次、看一个结果」的东西，
// 每次结果落盘成 JSON + HTML，能翻历史、能看趋势。
//
// 用法（在 X:\android 下）：
//   node scripts/test/run.mjs                 # 只跑静态检查（秒级，手机上没手机也能跑）
//   node scripts/test/run.mjs --build         # 额外编译一次 debug APK（约 2 分钟）
//   node scripts/test/run.mjs --device        # 额外跑真机冒烟（需要 adb 连上设备）
//   node scripts/test/run.mjs --all           # 静态 + 编译 + 真机
//   node scripts/test/run.mjs --open          # 跑完打开 HTML 报告
//
// 退出码：0 全绿；1 有失败（可直接给 CI / pre-commit 用）。

import { spawnSync } from 'node:child_process';
import { existsSync, mkdirSync, readFileSync, writeFileSync, appendFileSync } from 'node:fs';
import { dirname, join, relative } from 'node:path';
import { fileURLToPath } from 'node:url';

const HERE = dirname(fileURLToPath(import.meta.url));
const REPO = join(HERE, '..', '..');
const OUT_DIR = join(REPO, 'build', 'test');
const NODE = process.execPath;

const args = new Set(process.argv.slice(2));
const wantBuild = args.has('--build') || args.has('--all');
const wantDevice = args.has('--device') || args.has('--all');
const wantOpen = args.has('--open');

// ---- 套件定义 ---------------------------------------------------------------

const STATIC_SUITES = [
  { id: 'sources', name: '源码括号配平', script: join(REPO, 'scripts', 'check-sources.mjs') },
  { id: 'ui', name: 'UI 契约', script: join(REPO, 'scripts', 'check-ui.mjs') },
  { id: 'touch', name: '触控与输入契约', script: join(REPO, 'scripts', 'check-touch.mjs') },
];

// ---- 工具 -------------------------------------------------------------------

function nowIso() {
  // 带时区偏移的本地时间，比 UTC 好读
  const d = new Date();
  const pad = (n) => String(Math.abs(n)).padStart(2, '0');
  const off = -d.getTimezoneOffset();
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}${off >= 0 ? '+' : '-'}${pad(Math.floor(off / 60))}:${pad(off % 60)}`;
}

function git(cmdArgs) {
  const r = spawnSync('git', cmdArgs, { cwd: REPO, encoding: 'utf8' });
  return r.status === 0 ? r.stdout.trim() : '';
}

function sleep(ms) {
  Atomics.wait(new Int32Array(new SharedArrayBuffer(4)), 0, 0, ms);
}

function lastLine(text) {
  const lines = (text || '').split(/\r?\n/).filter((l) => l.trim().length > 0);
  return lines.length ? lines[lines.length - 1].trim() : '';
}

/** 跑一个子进程套件，返回 {ok, summary, output, ms, exit} */
function runScript(id, name, script) {
  const started = Date.now();
  const r = spawnSync(NODE, [script], { cwd: REPO, encoding: 'utf8', maxBuffer: 64 * 1024 * 1024 });
  const ms = Date.now() - started;
  const out = `${r.stdout || ''}${r.stderr || ''}`;
  const ok = r.status === 0;
  return {
    id,
    name,
    ok,
    exit: r.status,
    ms,
    summary: lastLine(out),
    output: out,
  };
}

/** 编译 debug APK。gradle 的失败信息在 stdout 里，exit code 才是判据。 */
function runBuild() {
  const started = Date.now();
  const isWin = process.platform === 'win32';
  const gradle = isWin
    ? join(REPO, '.toolchain', 'gradle-extract', 'gradle-8.9', 'bin', 'gradle.bat')
    : join(REPO, '.toolchain', 'gradle-extract', 'gradle-8.9', 'bin', 'gradle');
  if (!existsSync(gradle)) {
    return { id: 'build', name: '编译 debug APK', ok: false, exit: -1, ms: 0, summary: '找不到 gradle：' + gradle, output: '' };
  }
  const env = {
    ...process.env,
    TEMP: join(REPO, '.toolchain', 'tmp'),
    TMP: join(REPO, '.toolchain', 'tmp'),
    JAVA_HOME: join(REPO, '.toolchain', 'jdk', 'jdk-17.0.21+9'),
    GRADLE_USER_HOME: join(REPO, '.toolchain', 'gradle-home'),
  };
  // 不截断 gradle 输出：Select-Object -First 之类会让 gradle 被 SIGPIPE 杀掉，这里全程读完。
  const r = spawnSync(gradle, ['-p', REPO, 'assembleDebug', '--console=plain'], {
    cwd: REPO,
    shell: process.platform === 'win32', // .bat 不能直接 exec
    env,
    encoding: 'utf8',
    maxBuffer: 128 * 1024 * 1024,
  });
  const ms = Date.now() - started;
  const out = `${r.stdout || ''}${r.stderr || ''}`;
  const ok = r.status === 0;
  const m = out.match(/BUILD (SUCCESSFUL|FAILED)[^\r\n]*/);
  const apk = join(REPO, 'app', 'build', 'outputs', 'apk', 'debug', 'app-debug.apk');
  const apkSize = existsSync(apk) ? readFileSync(apk).length : 0;
  return {
    id: 'build',
    name: '编译 debug APK',
    ok,
    exit: r.status,
    ms,
    summary: ok ? `${m ? m[0] : 'BUILD SUCCESSFUL'} · APK ${(apkSize / 1048576).toFixed(1)} MB` : m ? m[0] : 'BUILD FAILED',
    output: out,
  };
}

/** 真机冒烟。手机连上才跑，逐项给出「看得见的判据」。 */
function runDevice() {
  const started = Date.now();
  const adb = join(REPO, '.toolchain', 'sdk', 'platform-tools', process.platform === 'win32' ? 'adb.exe' : 'adb');
  if (!existsSync(adb)) {
    return { id: 'device', name: '真机冒烟', ok: false, exit: -1, ms: 0, summary: '找不到 adb：' + adb, output: '', items: [] };
  }
  const sh = (a) => spawnSync(adb, a, { encoding: 'utf8', maxBuffer: 32 * 1024 * 1024 });
  const devices = sh(['devices']);
  const serial = (devices.stdout || '')
    .split(/\r?\n/)
    .map((l) => l.trim().split(/\s+/))
    .filter((p) => p.length >= 2 && p[1] === 'device')
    .map((p) => p[0])
    .find((s) => !s.startsWith('emulator-'));
  if (!serial) {
    return { id: 'device', name: '真机冒烟', ok: false, exit: -1, ms: 0, summary: '没有可用的真机（emulator 不算）', output: '', items: [] };
  }

  const items = [];
  const step = (name, ok, detail) => items.push({ name, ok, detail });

  const apk = join(REPO, 'app', 'build', 'outputs', 'apk', 'debug', 'app-debug.apk');
  const ins = spawnSync(adb, ['-s', serial, 'install', '-r', apk], { encoding: 'utf8', maxBuffer: 32 * 1024 * 1024 });
  step('安装 APK', ins.status === 0, lastLine(`${ins.stdout}${ins.stderr}`));

  const pkg = 'dev.mineport.launcher';
  sh(['-s', serial, 'shell', 'am', 'force-stop', pkg]);
  sh(['-s', serial, 'logcat', '-c']);
  const start = spawnSync(adb, ['-s', serial, 'shell', 'am', 'start', '-n', `${pkg}/.MainActivity`], { encoding: 'utf8' });
  step('启动主界面', start.status === 0, lastLine(`${start.stdout}${start.stderr}`));

  // 给 Comfy 一点时间完成首帧
  sleep(6000); // 等首帧
  const focus = sh(['-s', serial, 'shell', 'dumpsys', 'activity', 'activities']);
  const resumed = (focus.stdout || '').match(/topResumedActivity=.*?(dev\.mineport\.launcher\/[^\s}]+)/);
  step('主界面在前台', Boolean(resumed), resumed ? resumed[1] : '没拿到 topResumedActivity');

  const crash = sh(['-s', serial, 'logcat', '-d', '-s', 'AndroidRuntime:E']);
  const crashed = /FATAL EXCEPTION/.test(crash.stdout || '');
  step('没有崩溃', !crashed, crashed ? 'logcat 里有 FATAL EXCEPTION' : 'AndroidRuntime 无 FATAL');

  const shot = join(OUT_DIR, 'device-home.png');
  const cap = spawnSync(adb, ['-s', serial, 'shell', 'screencap', '-p', '/sdcard/mineport-test.png'], { encoding: 'utf8' });
  if (cap.status === 0) {
    spawnSync(adb, ['-s', serial, 'pull', '/sdcard/mineport-test.png', shot], { encoding: 'utf8' });
  }
  step('截图落盘', existsSync(shot), shot);

  const ok = items.every((i) => i.ok);
  const ms = Date.now() - started;
  return {
    id: 'device',
    name: '真机冒烟',
    ok,
    exit: ok ? 0 : 1,
    ms,
    summary: `${items.filter((i) => i.ok).length}/${items.length} 项通过 · ${serial}`,
    output: items.map((i) => `${i.ok ? 'PASS' : 'FAIL'}  ${i.name}  ${i.detail}`).join('\n'),
    items,
    serial,
  };
}

// ---- 执行 -------------------------------------------------------------------

const startedAt = nowIso();
const suites = [];

console.log('测试后台 · 开始\n');
for (const s of STATIC_SUITES) {
  process.stdout.write(`  ${s.name} … `);
  const r = runScript(s.id, s.name, s.script);
  console.log(`${r.ok ? '通过' : '失败'}  (${r.ms} ms)  ${r.summary}`);
  suites.push(r);
}
if (wantBuild) {
  process.stdout.write('  编译 debug APK … ');
  const r = runBuild();
  console.log(`${r.ok ? '通过' : '失败'}  (${(r.ms / 1000).toFixed(0)} s)  ${r.summary}`);
  suites.push(r);
}
if (wantDevice) {
  process.stdout.write('  真机冒烟 … ');
  const r = runDevice();
  console.log(`${r.ok ? '通过' : '失败'}  ${r.summary}`);
  suites.push(r);
}

const ok = suites.every((s) => s.ok);
const report = {
  at: startedAt,
  commit: git(['rev-parse', '--short', 'HEAD']),
  branch: git(['rev-parse', '--abbrev-ref', 'HEAD']),
  dirty: git(['status', '--porcelain']).length > 0,
  ok,
  suites,
};

mkdirSync(OUT_DIR, { recursive: true });
writeFileSync(join(OUT_DIR, 'latest.json'), JSON.stringify(report, null, 2), 'utf8');
appendFileSync(
  join(OUT_DIR, 'history.jsonl'),
  JSON.stringify({ at: report.at, commit: report.commit, ok, suites: suites.map((s) => ({ id: s.id, ok: s.ok, ms: s.ms, summary: s.summary })) }) + '\n',
  'utf8',
);

// ---- HTML（单文件，内联样式，双击就能看）--------------------------------------

const esc = (s) => String(s ?? '').replace(/[&<>"]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]));
const rows = suites
  .map(
    (s) => `<tr class="${s.ok ? 'ok' : 'bad'}">
      <td>${s.ok ? '✅' : '❌'}</td>
      <td>${esc(s.name)}</td>
      <td>${esc(s.summary)}</td>
      <td class="num">${s.ms >= 1000 ? (s.ms / 1000).toFixed(1) + ' s' : s.ms + ' ms'}</td>
    </tr>
    <tr class="detail"><td></td><td colspan="3"><pre>${esc((s.output || '').slice(-4000))}</pre></td></tr>`,
  )
  .join('\n');

let historyRows = '';
try {
  const hist = readFileSync(join(OUT_DIR, 'history.jsonl'), 'utf8')
    .split(/\r?\n/)
    .filter(Boolean)
    .slice(-30)
    .reverse();
  historyRows = hist
    .map((line) => {
      try {
        const h = JSON.parse(line);
        const cells = h.suites.map((s) => `<td class="${s.ok ? 'ok' : 'bad'}">${s.ok ? '✓' : '✗'} ${esc(s.id)}</td>`).join('');
        return `<tr><td>${esc(h.at)}</td><td>${esc(h.commit)}</td>${cells}</tr>`;
      } catch {
        return '';
      }
    })
    .join('\n');
} catch {
  historyRows = '<tr><td colspan="6">还没有历史</td></tr>';
}

const html = `<!doctype html><html lang="zh"><meta charset="utf-8">
<title>测试报告 ${esc(startedAt)}</title>
<style>
  :root { color-scheme: light dark; }
  body { font: 14px/1.5 system-ui, "Microsoft YaHei", sans-serif; margin: 24px; max-width: 1100px; }
  h1 { font-size: 20px; margin: 0 0 4px; }
  .meta { color: #666; margin-bottom: 16px; }
  table { border-collapse: collapse; width: 100%; margin-bottom: 24px; }
  th, td { border-bottom: 1px solid #ddd; padding: 8px 10px; text-align: left; vertical-align: top; }
  th { background: #f5f5f5; font-weight: 600; }
  tr.ok td:first-child { color: #16a34a; }
  tr.bad td:first-child { color: #dc2626; }
  tr.detail td { border-bottom: 1px solid #eee; padding-top: 0; }
  pre { margin: 0; max-height: 220px; overflow: auto; font-size: 12px; background: #fafafa; padding: 8px; }
  .num { text-align: right; white-space: nowrap; color: #666; }
  .banner { padding: 10px 14px; border-radius: 8px; margin-bottom: 16px; font-weight: 600; }
  .banner.ok { background: #dcfce7; color: #166534; }
  .banner.bad { background: #fee2e2; color: #991b1b; }
</style>
<h1>测试报告</h1>
<div class="meta">${esc(startedAt)} · ${esc(report.branch)} @ ${esc(report.commit)}${report.dirty ? ' · 工作树有未提交改动' : ''}</div>
<div class="banner ${ok ? 'ok' : 'bad'}">${ok ? '全部通过' : '有失败项'}</div>
<table>
  <tr><th>结果</th><th>套件</th><th>摘要</th><th class="num">耗时</th></tr>
  ${rows}
</table>
<h2 style="font-size:16px">最近 30 次</h2>
<table><tr><th>时间</th><th>提交</th><th colspan="3">套件</th></tr>${historyRows}</table>
</html>`;
writeFileSync(join(OUT_DIR, 'latest.html'), html, 'utf8');

console.log(`\n${ok ? '全部通过' : '有失败项'} · 报告 build/test/latest.html · 历史 build/test/history.jsonl`);
if (wantOpen) {
  const url = 'file:///' + join(OUT_DIR, 'latest.html').replace(/\\/g, '/');
  const cmd = process.platform === 'win32' ? ['cmd', ['/c', 'start', '', url]] : ['open', [url]];
  spawnSync(cmd[0], cmd[1], { stdio: 'ignore' });
}
process.exit(ok ? 0 : 1);
