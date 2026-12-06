(function () {
  'use strict';
  var $ = function (s) { return document.querySelector(s); };
  var CX = 13, RX = 30; // 光标半宽、涟漪半宽
  function center(sel) { var r = $(sel).getBoundingClientRect(); return { x: r.left + r.width / 2, y: r.top + r.height / 2 }; }
  function railTop(id) { var el = $(id); return el.offsetTop - 18; }

  // ---------- 预填加载日志（一次性 DOM 写，避免 seek 重复） ----------
  var logs = [
    '[main] Loading Minecraft 1.20.1',
    '[main] Fabric loader 0.20.1',
    '[main] Loading 58 mods',
    '[main] Sodium: OpenGL 3.2 core',
    '[main] Renderer: passthrough layer',
    '[main] 启动完成'
  ];
  var logEl = $('#load-log');
  logs.forEach(function (t) { var d = document.createElement('div'); d.textContent = t; logEl.appendChild(d); });

  // ---------- 初始状态（脚本级，仅执行一次） ----------
  gsap.set('#device', { xPercent: -50, yPercent: -50 });
  gsap.set('#launcher', { autoAlpha: 0, scale: 0.86 });
  gsap.set('#load', { autoAlpha: 0 });
  gsap.set('#game', { autoAlpha: 0 });
  gsap.set('#outro', { autoAlpha: 0 });
  gsap.set('#cursor', { autoAlpha: 0, x: 0, y: 0 });
  gsap.set('#ripple', { autoAlpha: 0, scale: 0.3 });
  gsap.set('#flash', { autoAlpha: 0 });
  gsap.set('#page-dl', { autoAlpha: 0, scale: 0.98, y: 18 });
  gsap.set('#page-per', { autoAlpha: 0, scale: 0.98, y: 18 });
  gsap.set('#page-detail', { autoAlpha: 0, scale: 0.98, y: 18 });
  gsap.set('#load-fill', { width: '0%' });
  gsap.set('#dt-fill', { width: '0%' });
  gsap.set('#stick-knob', { xPercent: -50, yPercent: -50, x: 0, y: 0 });
  gsap.set('#world', { scale: 1.06, x: 0 });

  // 进入动画元素的 from 态（统一用 set + to，避免 from 闪回）
  gsap.set('#rail .rail-item', { autoAlpha: 0, y: 14 });
  gsap.set('#page-home .home-head', { autoAlpha: 0, y: 18 });
  gsap.set('#hero', { autoAlpha: 0, y: 20 });
  gsap.set('#btn-start', { autoAlpha: 0, y: 20 });
  gsap.set('#page-home .home-right', { autoAlpha: 0, y: 20 });
  gsap.set('#page-dl .dl-head, #page-dl .tabs, #page-dl .dl-meta', { autoAlpha: 0, y: 12 });
  gsap.set('#dl-list .mod', { autoAlpha: 0, y: 16 });
  gsap.set('#page-detail .dt-back, #page-detail .dt-head, #page-detail .dt-stats, #page-detail .dt-shots, #page-detail .dt-desc, #page-detail .dt-install', { autoAlpha: 0, y: 12 });
  gsap.set('#page-per .per-head, #page-per .per-card, #page-per .per-preview', { autoAlpha: 0, y: 14 });
  gsap.set('#o-logo', { autoAlpha: 0, y: 40, scale: 0.6 });
  gsap.set('#o-name', { autoAlpha: 0, y: 30 });
  gsap.set('#o-tag', { autoAlpha: 0, y: 24 });
  gsap.set('#o-note', { autoAlpha: 0, y: 20 });

  var tl = gsap.timeline();

  function moveTo(t, x, y, dur, ease) { tl.to('#cursor', { x: x - CX, y: y - CX, duration: dur, ease: ease || 'power2.inOut' }, t); }
  function move(t, sel, dur, ease) { var c = center(sel); moveTo(t, c.x, c.y, dur, ease); return c; }
  function tapAt(t, c) {
    tl.set('#ripple', { x: c.x - RX, y: c.y - RX, autoAlpha: 1, scale: 0.3 }, t);
    tl.to('#ripple', { scale: 1.6, autoAlpha: 0, duration: 0.5, ease: 'power2.out' }, t);
    tl.to('#cursor', { scale: 0.72, duration: 0.08 }, t);
    tl.to('#cursor', { scale: 1, duration: 0.14, ease: 'back.out(2.5)' }, t + 0.08);
  }
  function tap(t, sel) { tapAt(t, center(sel)); }

  // ============ 1. 桌面 → 启动器 ============
  tl.to('#cursor', { autoAlpha: 1, x: 900, y: 540, duration: 0.4, ease: 'power2.out' }, 0.4);
  move(0.9, '#app-mineport', 0.9);
  tap(1.9, '#app-mineport');
  tl.to('#app-mineport .app-icon', { scale: 0.9, duration: 0.12, ease: 'power2.in' }, 1.95);
  tl.to('#app-mineport .app-icon', { scale: 1, duration: 0.2, ease: 'back.out(2)' }, 2.1);
  tl.to('#flash', { autoAlpha: 1, duration: 0.12 }, 2.3);
  tl.to('#flash', { autoAlpha: 0, duration: 0.3 }, 2.45);
  tl.to('#launcher', { autoAlpha: 1, scale: 1, duration: 0.55, ease: 'power3.out' }, 2.5);
  tl.to('#rail .rail-item', { autoAlpha: 1, y: 0, duration: 0.4, stagger: 0.06, ease: 'power2.out' }, 2.6);
  tl.to('#page-home .home-head', { autoAlpha: 1, y: 0, duration: 0.4 }, 3.0);
  tl.to('#hero', { autoAlpha: 1, y: 0, duration: 0.4 }, 3.15);
  tl.to('#btn-start', { autoAlpha: 1, y: 0, duration: 0.4 }, 3.3);
  tl.to('#page-home .home-right', { autoAlpha: 1, y: 0, duration: 0.4 }, 3.45);

  // ============ 2. 点原版卡 ============
  move(4.4, '#ver-vanilla', 0.7);
  tap(5.2, '#ver-vanilla');
  tl.to('#ver-fabric', { borderColor: '#dde6e2', backgroundColor: '#ffffff', boxShadow: '0 0 0 0 rgba(0,0,0,0)', duration: 0.3 }, 5.25);
  tl.to('#ver-vanilla', { borderColor: '#1fbf94', backgroundColor: '#eefaf5', boxShadow: '0 0 0 1px #1fbf94 inset', duration: 0.3 }, 5.25);
  tl.set('#hero .tag', { textContent: '原版' }, 5.3);
  tl.set('#hero .hero-meta', { textContent: '1.20.1 · 原版（Vanilla）' }, 5.3);
  tl.set('#ver-fabric em', { textContent: '' }, 5.3);
  tl.set('#ver-vanilla em', { textContent: '当前' }, 5.3);

  // ============ 3. 点启动 → 加载 ============
  move(6.0, '#btn-start', 0.6);
  tap(6.7, '#btn-start');
  tl.to('#btn-start', { scale: 0.96, duration: 0.12 }, 6.72);
  tl.to('#btn-start', { scale: 1, duration: 0.2, ease: 'back.out(2)' }, 6.85);
  tl.set('#btn-start-label', { textContent: '正在启动…' }, 7.0);
  tl.to('#launcher', { autoAlpha: 0, duration: 0.35 }, 7.05);
  tl.to('#load', { autoAlpha: 1, duration: 0.35 }, 7.05);
  tl.to('#load-fill', { width: '100%', duration: 2.2, ease: 'power1.inOut' }, 7.4);
  var logDoms = $('#load-log').children;
  for (var i = 0; i < logs.length; i++) { tl.to(logDoms[i], { autoAlpha: 1, duration: 0.25 }, 7.4 + i * 0.42); }

  // ============ 4. 进游戏 ============
  tl.to('#load', { autoAlpha: 0, duration: 0.35 }, 10.0);
  tl.to('#game', { autoAlpha: 1, duration: 0.4 }, 10.15);
  tl.to('#world', { scale: 1, duration: 0.8, ease: 'power2.out' }, 10.2);
  tl.to('#cursor', { autoAlpha: 0, duration: 0.25 }, 10.6);
  tl.to('#stick-knob', { x: 44, y: -10, duration: 0.4, ease: 'power2.out' }, 11.0);
  tl.to('#world', { x: -150, duration: 3.6, ease: 'none' }, 11.2);
  tl.to('.hand', { y: -6, duration: 0.6, yoyo: true, repeat: 5, ease: 'sine.inOut' }, 11.2);
  tl.to('#stick-knob', { x: 0, y: 0, duration: 0.4, ease: 'power2.out' }, 15.0);
  tl.to('#world', { x: 0, duration: 0.6, ease: 'power2.out' }, 15.1);
  tl.to('#cursor', { autoAlpha: 1, duration: 0.2 }, 15.6);
  move(15.9, '#game-exit', 0.6);
  tap(16.6, '#game-exit');
  tl.to('#game', { autoAlpha: 0, duration: 0.35 }, 16.8);

  // ============ 5. 下载页 ============
  tl.to('#launcher', { autoAlpha: 1, duration: 0.35 }, 17.1);
  move(17.8, '#nav-dl', 0.6);
  tap(18.5, '#nav-dl');
  tl.to('#nav-home', { color: '#8a9a94', duration: 0.3 }, 18.5);
  tl.to('#nav-dl', { color: '#1fbf94', duration: 0.3 }, 18.5);
  tl.to('#rail-ind', { y: railTop('#nav-dl'), duration: 0.3, ease: 'power2.out' }, 18.5);
  tl.to('#page-home', { autoAlpha: 0, scale: 0.98, duration: 0.3 }, 18.8);
  tl.to('#page-dl', { autoAlpha: 1, scale: 1, y: 0, duration: 0.35, ease: 'power2.out' }, 18.9);
  tl.to('#page-dl .dl-head, #page-dl .tabs, #page-dl .dl-meta', { autoAlpha: 1, y: 0, duration: 0.3, stagger: 0.06 }, 19.2);
  tl.to('#dl-list .mod', { autoAlpha: 1, y: 0, duration: 0.35, stagger: 0.05 }, 19.5);

  // 滚动列表
  var listC = center('#dl-list');
  move(20.6, '#dl-list', 0.6);
  tl.to('#cursor', { scale: 0.72, duration: 0.1 }, 21.2);
  tl.set('#ripple', { x: listC.x - RX, y: listC.y - RX, autoAlpha: 1, scale: 0.3 }, 21.2);
  tl.to('#ripple', { scale: 1.5, autoAlpha: 0, duration: 0.4 }, 21.2);
  tl.to('#cursor', { y: listC.y - CX - 200, duration: 1.0, ease: 'power1.inOut' }, 21.3);
  tl.to('#dl-list .mod', { y: -200, duration: 1.0, ease: 'power1.inOut' }, 21.3);
  tl.to('#cursor', { scale: 1, duration: 0.15, ease: 'back.out(2)' }, 22.3);
  tl.to('#dl-list .mod', { y: -185, duration: 0.3, ease: 'power2.out' }, 22.3);

  // 点 Iris（滚动后位置）
  var irisC = center('#mod-iris');
  moveTo(23.0, irisC.x, irisC.y - 185, 0.5);
  tapAt(23.6, { x: irisC.x, y: irisC.y - 185 });
  tl.to('#page-dl', { autoAlpha: 0, scale: 0.98, duration: 0.3 }, 23.7);
  tl.to('#page-detail', { autoAlpha: 1, scale: 1, y: 0, duration: 0.35, ease: 'power2.out' }, 23.8);
  tl.to('#page-detail .dt-back, #page-detail .dt-head, #page-detail .dt-stats', { autoAlpha: 1, y: 0, duration: 0.3, stagger: 0.06 }, 24.1);
  tl.to('#page-detail .dt-shots, #page-detail .dt-desc, #page-detail .dt-install', { autoAlpha: 1, y: 0, duration: 0.3, stagger: 0.06 }, 24.4);

  // ============ 6. 安装 ============
  move(25.4, '#btn-install', 0.6);
  tap(26.1, '#btn-install');
  tl.set('#btn-install-label', { textContent: '安装中…' }, 26.2);
  tl.to('#dt-fill', { width: '100%', duration: 1.8, ease: 'power1.inOut' }, 26.3);
  tl.set('#btn-install-label', { textContent: '已安装 ✓' }, 28.2);
  tl.to('#dt-fill', { opacity: 0.5, duration: 0.3 }, 28.2);

  // 返回
  move(28.9, '#dt-back', 0.5);
  tap(29.5, '#dt-back');
  tl.to('#page-detail', { autoAlpha: 0, scale: 0.98, duration: 0.3 }, 29.6);
  tl.to('#page-dl', { autoAlpha: 1, scale: 1, duration: 0.35 }, 29.7);

  // ============ 7. 个性化 + 换色 ============
  move(30.3, '#nav-per', 0.6);
  tap(31.0, '#nav-per');
  tl.to('#nav-dl', { color: '#8a9a94', duration: 0.3 }, 31.0);
  tl.to('#nav-per', { color: '#1fbf94', duration: 0.3 }, 31.0);
  tl.to('#rail-ind', { y: railTop('#nav-per'), duration: 0.3, ease: 'power2.out' }, 31.0);
  tl.to('#page-dl', { autoAlpha: 0, scale: 0.98, duration: 0.3 }, 31.3);
  tl.to('#page-per', { autoAlpha: 1, scale: 1, y: 0, duration: 0.35 }, 31.4);
  tl.to('#page-per .per-head, #page-per .per-card, #page-per .per-preview', { autoAlpha: 1, y: 0, duration: 0.35, stagger: 0.08 }, 31.7);

  move(32.6, '#sw-blue', 0.6);
  tap(33.3, '#sw-blue');
  tl.to('.sw.active', { boxShadow: '0 0 0 0 rgba(0,0,0,0)', duration: 0.3 }, 33.3);
  tl.to('#sw-blue', { boxShadow: '0 0 0 4px #fff, 0 0 0 7px #3b82f6', duration: 0.3 }, 33.3);
  tl.to(':root', { '--accent': '#3b82f6', '--accent-d': '#2563eb', duration: 0.9, ease: 'power2.inOut' }, 33.4);
  tl.to('#nav-per', { color: '#3b82f6', duration: 0.9 }, 33.4);
  tl.to('#ver-vanilla', { borderColor: '#3b82f6', boxShadow: '0 0 0 1px #3b82f6 inset', duration: 0.9 }, 33.4);
  tl.set('#per-hint', { textContent: '已切换为蓝色强调色' }, 34.3);

  // ============ 8. 回首页 → 收尾 ============
  move(34.7, '#nav-home', 0.6);
  tap(35.4, '#nav-home');
  tl.to('#nav-per', { color: '#8a9a94', duration: 0.3 }, 35.4);
  tl.to('#nav-home', { color: '#3b82f6', duration: 0.3 }, 35.4);
  tl.to('#rail-ind', { y: railTop('#nav-home'), duration: 0.3, ease: 'power2.out' }, 35.4);
  tl.to('#page-per', { autoAlpha: 0, scale: 0.98, duration: 0.3 }, 35.7);
  tl.to('#page-home', { autoAlpha: 1, scale: 1, duration: 0.35 }, 35.8);

  tl.to('#launcher', { autoAlpha: 0, duration: 0.4 }, 36.4);
  tl.to('#device', { scale: 0.94, duration: 0.5, ease: 'power2.inOut' }, 36.4);
  tl.to('#device', { autoAlpha: 0, duration: 0.35 }, 36.7);
  tl.to('#cursor', { autoAlpha: 0, duration: 0.3 }, 36.6);
  tl.to('#outro', { autoAlpha: 1, duration: 0.4 }, 37.0);
  tl.to('#o-logo', { autoAlpha: 1, scale: 1, y: 0, duration: 0.5, ease: 'back.out(1.7)' }, 37.2);
  tl.to('#o-name', { autoAlpha: 1, y: 0, duration: 0.45, ease: 'power2.out' }, 37.6);
  tl.to('#o-tag', { autoAlpha: 1, y: 0, duration: 0.45, ease: 'power2.out' }, 38.1);
  tl.to('#o-note', { autoAlpha: 1, y: 0, duration: 0.45, ease: 'power2.out' }, 38.6);

  window.__timelines = window.__timelines || {};
  window.__timelines['main'] = tl;
})();
