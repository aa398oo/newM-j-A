#!/usr/bin/env node
// 测试后台（本地 Web 界面）。
//
// 起法：node scripts/test/server.mjs [--port 7788]
// 打开：http://127.0.0.1:7788
//
// 它只做四件事：
//   1. 页面上点按钮，后台起 `run.mjs` 子进程跑检查（静态 / +编译 / +真机）
//   2. 结果实时回传（前端每秒轮询 /api/state）
//   3. 历史趋势、真机截图、环境信息直接看
//   4. 静态文件服务（index.html / app.css / app.js）
//
// 零依赖：只用 node:http / node:child_process。不监听 0.0.0.0，只给本机用。

import { createServer } from 'node:http';
import { spawn, spawnSync } from 'node:child_process';
import { existsSync, readFileSync, statSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const HERE = dirname(fileURLToPath(import.meta.url));
const REPO = resolve(join(HERE, '..', '..'));
const OUT = join(REPO, 'build', 'test');
const RUNNER = join(HERE, 'run.mjs');
const STATIC = {
  '/': ['index.html', 'text/html; charset=utf-8'],
  '/index.html': ['index.html', 'text/html; charset=utf-8'],
  '/app.css': ['app.css', 'text/css; charset=utf-8'],
  '/app.js': ['app.js', 'text/javascript; charset=utf-8'],
};
const NODE = process.execPath;

const argv = process.argv.slice(2);
const portArg = argv.indexOf('--port');
const PORT = portArg >= 0 ? Number(argv[portArg + 1]) : 7788;

const ADB = process.env.ADB || 'X:\\android\\.toolchain\\sdk\\platform-tools\\adb.exe';
const GRADLE_HOME = process.env.GRADLE_HOME || 'X:\\android\\.toolchain\\gradle-extract\\gradle-8.9';
const APK = join(REPO, 'app', 'build', 'outputs', 'apk', 'debug', 'app-debug.apk');
const JAVA_HOME = process.env.JAVA_HOME || 'X:\\android\\.toolchain\\jdk\\jdk-17.0.21+9';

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

// ---- 环境信息（缓存 15 秒，别每次刷新都去戳 adb）-----------------------------

let envCache = { at: 0, value: null };

function envInfo() {
  const now = Date.now();
  if (envCache.value && now - envCache.at < 15_000) return envCache.value;

  let apk = null;
  try {
    const st = statSync(APK);
    apk = { bytes: st.size, at: st.mtime.toISOString() };
  } catch {
    /* 没编译过 */
  }

  let device = { connected: false, serial: null, model: null };
  try {
    const out = spawnSync(ADB, ['devices', '-l'], { encoding: 'utf8', timeout: 4000 });
    const lines = (out.stdout || '').split(/\r?\n/).filter((l) => /^\S+\s+device\b/.test(l));
    // 有真机优先真机：emulator 跑不了 arm64 JVM，不能当成「可测设备」
    const line = lines.find((l) => !l.startsWith('emulator-')) ?? lines[0] ?? null;
    if (line) {
      const m = line.match(/^(\S+)\s+device/);
      const model = line.match(/model:(\S+)/);
      device = {
        connected: true,
        emulator: line.startsWith('emulator-'),
        serial: m ? m[1] : null,
        model: model ? model[1] : null,
      };
    }
  } catch {
    /* adb 不在或没权限，就当没连 */
  }

  const value = {
    node: process.version,
    platform: process.platform,
    java: existsSync(JAVA_HOME) ? '17' : null,
    gradle: existsSync(GRADLE_HOME) ? '8.9' : null,
    apk,
    device,
  };
  envCache = { at: now, value };
  return value;
}

// ---- 跑测试 -----------------------------------------------------------------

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
  res.writeHead(code, {
    'content-type': 'application/json; charset=utf-8',
    'cache-control': 'no-store',
  });
  res.end(JSON.stringify(body));
};

const server = createServer((req, res) => {
  const url = new URL(req.url, `http://127.0.0.1:${PORT}`);

  if (url.pathname === '/api/state') {
    const elapsed = state.startedAt
      ? (state.finishedAt ? Date.parse(state.finishedAt) : Date.now()) - Date.parse(state.startedAt)
      : null;
    return json(res, 200, {
      ...state,
      elapsedMs: elapsed,
      latest: readLatest(),
      history: readHistory(),
      env: envInfo(),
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
    const name = url.pathname.slice('/shots/'.length);
    const file = join(OUT, name);
    // 只放行 OUT 目录内的文件，别让 ../ 跑出去
    if (!file.startsWith(OUT) || !existsSync(file)) {
      res.writeHead(404).end('not found');
      return;
    }
    res.writeHead(200, { 'content-type': 'image/png', 'cache-control': 'no-store' });
    return res.end(readFileSync(file));
  }

  const hit = STATIC[url.pathname];
  if (hit) {
    const file = join(HERE, hit[0]);
    if (!existsSync(file)) {
      res.writeHead(500).end(`${hit[0]} 不见了`);
      return;
    }
    res.writeHead(200, { 'content-type': hit[1], 'cache-control': 'no-store' });
    return res.end(readFileSync(file));
  }

  res.writeHead(404).end('not found');
});

server.listen(PORT, '127.0.0.1', () => {
  console.log(`测试后台已启动：http://127.0.0.1:${PORT}`);
  console.log('按 Ctrl+C 退出.');
});
