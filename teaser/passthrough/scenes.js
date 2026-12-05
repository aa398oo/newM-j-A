(function () {
  window.__timelines = window.__timelines || {};

  var tl = gsap.timeline({ paused: true });
  var T = { A: 0, B: 2.6, C: 7.0, D: 9.0, E: 17.5, F: 22.5, END: 26 };

  /* ============ HUD ============ */
  var chapters = ['直通层', '问题', '直通', '结果', '片尾'];
  var idxs = ['01', '02', '03', '04', '05'];
  var chapWrap = document.getElementById('hud-chapter');
  var idxWrap = document.getElementById('hud-idx');
  chapWrap.textContent = '';
  chapters.forEach(function (t) {
    var s = document.createElement('span');
    s.textContent = t;
    chapWrap.appendChild(s);
  });
  idxWrap.textContent = '';
  idxs.forEach(function (t) {
    var s = document.createElement('span');
    s.textContent = t;
    idxWrap.appendChild(s);
  });
  var chaps = chapWrap.querySelectorAll('span');
  var nums = idxWrap.querySelectorAll('span');

  var hud = document.getElementById('hud');
  tl.fromTo(hud, { opacity: 0 }, { opacity: 1, duration: 0.9, ease: 'power2.out' }, 0.35);
  tl.to('#hud-fill', { width: '100%', duration: T.END, ease: 'none' }, 0);

  var cuts = [0, 2.6, 7.0, 17.5, 22.5];
  for (var c = 0; c < cuts.length; c++) {
    (function (i, at) {
      tl.set(chaps, { opacity: 0 }, at);
      tl.set(nums, { opacity: 0 }, at);
      tl.set(chaps[i], { opacity: 1 }, at + 0.01);
      tl.set(nums[i], { opacity: 1 }, at + 0.01);
    })(c, cuts[c]);
  }

  /* ============ A · 开场 ============ */
  var titleEl = document.getElementById('a-title');
  var rawTitle = titleEl.textContent.trim();
  titleEl.textContent = '';
  rawTitle.split('').forEach(function (ch) {
    var s = document.createElement('span');
    s.className = 'ch';
    s.textContent = ch;
    titleEl.appendChild(s);
  });

  tl.fromTo('#veil-a', { opacity: 1 }, { opacity: 0, duration: 0.5, ease: 'power1.out' }, 0);
  tl.fromTo('#rings', { scale: 1.22, opacity: 0 }, { scale: 1, opacity: 1, duration: 2.6, ease: 'power2.out' }, 0);
  tl.to('#sc-a .ring-core', { scale: 1.12, duration: 2.4, ease: 'sine.inOut', repeat: 0 }, 0.3);

  tl.fromTo('#a-eyebrow', { opacity: 0, y: 14 }, { opacity: 1, y: 0, duration: 0.7, ease: 'power3.out' }, 0.35);

  var titleChars = Array.prototype.slice.call(document.querySelectorAll('#a-title .ch'));
  tl.fromTo(titleChars, { yPercent: 118, opacity: 0 }, { yPercent: 0, opacity: 1, duration: 0.95, ease: 'power4.out', stagger: 0.075 }, 0.55);
  tl.fromTo('#a-rule', { scaleX: 0 }, { scaleX: 1, duration: 0.7, ease: 'power3.inOut' }, 1.25);
  tl.fromTo('#a-sub', { opacity: 0, y: 12 }, { opacity: 1, y: 0, duration: 0.7, ease: 'power3.out' }, 1.4);

  /* ============ B · 问题 ============ */
  tl.fromTo('#veil-b', { opacity: 1 }, { opacity: 0, duration: 0.4 }, T.B);
  tl.fromTo('#b-head', { opacity: 0, x: -12 }, { opacity: 1, x: 0, duration: 0.6, ease: 'power3.out' }, T.B + 0.1);
  tl.fromTo('#b-title', { opacity: 0, y: 26 }, { opacity: 1, y: 0, duration: 0.8, ease: 'power3.out' }, T.B + 0.2);
  tl.fromTo('#b-stage', { x: 26 }, { x: -26, duration: 4.4, ease: 'none' }, T.B);

  var pipeEls = document.querySelectorAll('.pipe-line, .pipe-center');
  pipeEls.forEach(function (p) {
    var len = p.getTotalLength();
    gsap.set(p, { strokeDasharray: len, strokeDashoffset: len });
  });
  tl.to('.pipe-line', { strokeDashoffset: 0, duration: 1.3, ease: 'power2.inOut', stagger: 0.08 }, T.B + 0.45);
  tl.to('.pipe-center', { strokeDashoffset: 0, duration: 1.0, ease: 'power1.out' }, T.B + 0.8);
  tl.fromTo('.pipe-fade', { opacity: 0 }, { opacity: 1, duration: 0.8 }, T.B + 1.1);
  tl.fromTo('.pipe-gate', { opacity: 0 }, { opacity: 1, duration: 0.5 }, T.B + 1.0);

  tl.fromTo('#b-c1', { opacity: 0, x: -10 }, { opacity: 1, x: 0, duration: 0.6 }, T.B + 0.9);
  tl.fromTo('#b-c2', { opacity: 0, x: -10 }, { opacity: 1, x: 0, duration: 0.6 }, T.B + 1.15);
  tl.fromTo('#b-c3', { opacity: 0, x: -10 }, { opacity: 1, x: 0, duration: 0.6 }, T.B + 1.4);
  tl.fromTo('#b-c4', { opacity: 0, x: -10 }, { opacity: 1, x: 0, duration: 0.6 }, T.B + 1.55);

  tl.fromTo('#b-notes span', { opacity: 0, y: 12 }, { opacity: 1, y: 0, duration: 0.5, stagger: 0.12 }, T.B + 1.5);

  var blocks = document.getElementById('blocks');
  var N = 12;
  for (var i = 0; i < N; i++) {
    var b = document.createElement('div');
    b.className = 'blk';
    blocks.appendChild(b);
    var t0 = T.B + 0.35 + i * 0.3;
    tl.set(b, { x: 1470, opacity: 0, scaleY: 1 }, 0);
    tl.to(b, { opacity: 1, duration: 0.16 }, t0);
    tl.to(b, { x: 940, duration: 0.85, ease: 'none' }, t0);
    tl.to(b, { scaleY: 0.34, backgroundColor: 'rgba(255,122,89,0.10)', borderColor: 'rgba(255,122,89,0.72)', duration: 0.17, ease: 'power2.in' }, t0 + 0.85);
    tl.to(b, { x: 120, duration: 0.95, ease: 'none', opacity: 0.3 }, t0 + 1.0);
  }

  /* ============ C · 转折 ============ */
  tl.fromTo('#veil-c', { opacity: 1 }, { opacity: 0, duration: 0.16 }, T.C);
  tl.fromTo(['#c-beam', '#c-beam-top', '#c-beam-bot'], { scaleX: 0 }, { scaleX: 1, duration: 0.42, ease: 'power3.out' }, T.C + 0.05);
  tl.to('#c-beam-top', { y: -96, duration: 0.7, ease: 'power2.inOut' }, T.C + 0.3);
  tl.to('#c-beam-bot', { y: 96, duration: 0.7, ease: 'power2.inOut' }, T.C + 0.3);
  tl.to('#c-beam', { opacity: 0.3, duration: 0.5 }, T.C + 0.55);
  tl.to('#c-haze', { opacity: 1, duration: 0.8, ease: 'power2.out' }, T.C + 0.35);
  tl.fromTo('#c-big', { opacity: 0, y: 30, filter: 'blur(18px)', scale: 1.05 }, { opacity: 1, y: 0, filter: 'blur(0px)', scale: 1, duration: 0.9, ease: 'power3.out' }, T.C + 0.5);
  tl.fromTo('#c-sub', { opacity: 0, y: 14 }, { opacity: 1, y: 0, duration: 0.7, ease: 'power3.out' }, T.C + 1.0);

  /* ============ D · 直通 ============ */
  tl.fromTo('#veil-d', { opacity: 1 }, { opacity: 0, duration: 0.35 }, T.D);
  tl.fromTo('#d-head', { opacity: 0, x: -12 }, { opacity: 1, x: 0, duration: 0.6 }, T.D + 0.1);

  /* --- d1 --- */
  tl.set('#d1', { opacity: 1 }, T.D);
  tl.set('#d2', { opacity: 0 }, T.D);
  tl.set('#d3', { opacity: 0 }, T.D);
  tl.fromTo('#d1 .d-copy > *', { opacity: 0, y: 24 }, { opacity: 1, y: 0, duration: 0.6, stagger: 0.1, ease: 'power3.out' }, T.D + 0.15);
  tl.fromTo('.d-tracks', { x: 34 }, { x: 0, duration: 2.8, ease: 'power2.out' }, T.D);
  tl.fromTo('#d1 .track-line', { scaleX: 0 }, { scaleX: 1, duration: 0.8, ease: 'power3.inOut', stagger: 0.1 }, T.D + 0.3);
  tl.fromTo('#d1 .track-tag', { opacity: 0 }, { opacity: 1, duration: 0.5, stagger: 0.1 }, T.D + 0.45);

  var linksWrap = document.getElementById('tr-links');
  for (var k = 0; k < 5; k++) {
    var lk = document.createElement('div');
    lk.className = 'link';
    lk.style.left = (110 + k * 175) + 'px';
    linksWrap.appendChild(lk);
  }
  tl.fromTo('#d1 .link', { opacity: 0, scaleY: 0.2, transformOrigin: 'center center' }, { opacity: 1, scaleY: 1, duration: 0.45, stagger: 0.08 }, T.D + 0.55);

  tl.fromTo('#pulse1', { opacity: 0, x: 0 }, { opacity: 1, duration: 0.2 }, T.D + 0.6);
  tl.fromTo('#pulse2', { opacity: 0, x: 0 }, { opacity: 1, duration: 0.2 }, T.D + 0.6);
  tl.to('#pulse1', { x: 880, duration: 1.9, ease: 'none' }, T.D + 0.6);
  tl.to('#pulse2', { x: 880, duration: 1.9, ease: 'none' }, T.D + 0.6);
  tl.to('#pulse1', { opacity: 0, duration: 0.25 }, T.D + 2.5);
  tl.to('#pulse2', { opacity: 0, duration: 0.25 }, T.D + 2.5);
  tl.to('#d1', { opacity: 0, duration: 0.22 }, T.D + 2.55);

  /* --- d2 --- */
  var stack = document.getElementById('stack');
  var layers = stack.querySelectorAll('.layer');
  layers.forEach(function (l, i) {
    gsap.set(l, { y: -i * 50, scale: 1 - i * 0.045, rotate: -7, opacity: 0 });
  });
  tl.set('#d2', { opacity: 1 }, T.D + 2.75);
  tl.fromTo('#d2 .d-copy > *', { opacity: 0, y: 24 }, { opacity: 1, y: 0, duration: 0.6, stagger: 0.1, ease: 'power3.out' }, T.D + 2.85);
  tl.fromTo(stack, { y: 46, opacity: 0 }, { y: 0, opacity: 1, duration: 1.3, ease: 'power3.out' }, T.D + 2.85);
  layers.forEach(function (l, i) {
    tl.to(l, { opacity: 1, duration: 0.55, ease: 'power2.out' }, T.D + 2.95 + i * 0.13);
  });
  tl.to('#d2', { opacity: 0, duration: 0.22 }, T.D + 5.45);

  /* --- d3 --- */
  tl.set('#d3', { opacity: 1 }, T.D + 5.62);
  tl.fromTo('#d3 .d-copy > *', { opacity: 0, y: 24 }, { opacity: 1, y: 0, duration: 0.6, stagger: 0.1, ease: 'power3.out' }, T.D + 5.7);

  var tiles = document.querySelectorAll('#terrain .tile');
  var scatter = [
    [-170, -120, 12], [-80, 130, -8], [40, -150, 6],
    [150, 110, -10], [260, -100, 14], [330, 140, -6]
  ];
  var gridPos = [];
  tiles.forEach(function (t, i) {
    var col = i % 3, row = Math.floor(i / 3);
    var gx = 110 + col * 224, gy = 60 + row * 154;
    gridPos.push([gx, gy]);
    gsap.set(t, { x: gx + scatter[i][0], y: gy + scatter[i][1], rotate: scatter[i][2], opacity: 0 });
  });
  tiles.forEach(function (t, i) {
    tl.to(t, { opacity: 1, duration: 0.3 }, T.D + 5.85 + i * 0.05);
    tl.to(t, { x: gridPos[i][0], y: gridPos[i][1], rotate: 0, duration: 0.95, ease: 'power3.inOut' }, T.D + 6.0 + i * 0.07);
  });
  tl.fromTo('.terrain-tag', { opacity: 0 }, { opacity: 1, duration: 0.5 }, T.D + 7.0);
  tl.to('#sc-d', { keyframes: [{ x: -9 }, { x: 6 }, { x: -3 }, { x: 0 }], duration: 0.24, ease: 'none' }, T.D + 7.0);
  tl.to('#d3', { opacity: 0, duration: 0.22 }, T.D + 8.1);

  /* ---------- E · 结果 ---------- */
  tl.fromTo('#veil-e', { opacity: 1 }, { opacity: 0, duration: 0.35 }, T.E);
  tl.fromTo('#e-head', { opacity: 0, x: -12 }, { opacity: 1, x: 0, duration: 0.6 }, T.E + 0.1);
  tl.fromTo('#e-copy > *', { opacity: 0, y: 26 }, { opacity: 1, y: 0, duration: 0.7, stagger: 0.12, ease: 'power3.out' }, T.E + 0.2);
  tl.fromTo('#phone', { y: 240, rotateY: 16, transformPerspective: 1800, opacity: 0 }, { y: 0, rotateY: 0, opacity: 1, duration: 1.1, ease: 'power3.out' }, T.E + 0.15);
  tl.to('#phone', { y: -16, duration: 3.2, ease: 'sine.inOut' }, T.E + 1.3);

  var particles = document.getElementById('ps-particles');
  var pCoords = [
    [60, 300], [120, 360], [200, 320], [260, 420], [330, 350], [90, 470],
    [180, 500], [280, 540], [340, 600], [60, 620], [140, 660], [220, 700],
    [300, 740], [40, 780], [110, 760], [250, 800], [330, 700], [170, 580]
  ];
  pCoords.forEach(function (p, i) {
    var d = document.createElement('i');
    d.style.left = p[0] + 'px';
    d.style.top = p[1] + 'px';
    d.style.opacity = 0.25 + (i % 4) * 0.18;
    particles.appendChild(d);
  });
  tl.to('#ps-particles i', { y: -46, duration: 3.4, ease: 'none', stagger: 0.05 }, T.E + 1.0);
  tl.to('#ps-bar-fill', { width: '100%', duration: 2.2, ease: 'power1.inOut' }, T.E + 1.3);
  tl.fromTo('.ps-toast', { opacity: 0, y: 24 }, { opacity: 1, y: 0, duration: 0.6 }, T.E + 1.1);
  tl.fromTo('.ps-fps', { opacity: 0 }, { opacity: 1, duration: 0.5 }, T.E + 2.6);

  /* ---------- F · 收尾 ---------- */
  tl.fromTo('#veil-f', { opacity: 1 }, { opacity: 0, duration: 0.5 }, T.F);
  tl.fromTo('#f-logo', { scale: 0.84, opacity: 0 }, { scale: 1, opacity: 1, duration: 0.9, ease: 'power3.out' }, T.F + 0.15);
  tl.fromTo('#f-sheen', { x: -160 }, { x: 320, duration: 1.3, ease: 'power2.inOut' }, T.F + 0.7);
  tl.fromTo('#f-name', { opacity: 0, y: 26 }, { opacity: 1, y: 0, duration: 0.8, ease: 'power3.out' }, T.F + 0.45);
  tl.fromTo('#f-tag', { opacity: 0, y: 18 }, { opacity: 1, y: 0, duration: 0.7, ease: 'power3.out' }, T.F + 0.65);
  tl.fromTo('#f-link', { opacity: 0, y: 14 }, { opacity: 1, y: 0, duration: 0.7, ease: 'power3.out' }, T.F + 0.85);
  tl.fromTo('#f-note', { opacity: 0 }, { opacity: 1, duration: 0.7 }, T.F + 1.05);

  window.__timelines['main'] = tl;
  tl.seek(0);
})();
