(function () {
  'use strict';
  if (typeof gsap === 'undefined') return;

  // ---------- 磁贴清单与确定性散布 ----------
  var TILES = ['#r0','#r1','#r2','#r3','#r4','#t-title','#h1','#h2','#h3','#b1','#b2','#c1','#c2','#c3','#l1','#l2','#v1','#v2','#v3','#v4','#plus'];
  var SCATTER = [
    {x:-250,y:330,s:0.55,r:-14},{x:-210,y:390,s:0.50,r:10},{x:-170,y:450,s:0.58,r:-8},{x:-130,y:400,s:0.52,r:15},{x:-230,y:470,s:0.56,r:-12},
    {x:-300,y:340,s:0.55,r:8},{x:-260,y:430,s:0.50,r:-10},{x:300,y:360,s:0.56,r:12},{x:360,y:420,s:0.52,r:-14},{x:270,y:300,s:0.55,r:9},
    {x:340,y:380,s:0.50,r:-11},{x:290,y:440,s:0.57,r:13},{x:350,y:330,s:0.53,r:-9},{x:320,y:460,s:0.50,r:10},{x:-40,y:520,s:0.56,r:-7},
    {x:50,y:560,s:0.52,r:8},{x:-90,y:500,s:0.55,r:-12},{x:110,y:540,s:0.50,r:11},{x:-60,y:570,s:0.57,r:-9},{x:80,y:510,s:0.53,r:12},
    {x:20,y:590,s:0.50,r:-10}
  ];
  var MAIN = ['#t-title','#h1','#h2','#h3','#b1','#b2','#c1','#c2','#c3','#l1','#l2','#v1','#v2','#v3','#v4','#plus'];
  var RAIL = ['#r0','#r1','#r2','#r3','#r4'];
  var PA = ['#sa1','#sa2','#sa3','#sa4','#sa5','#sa6','#sa7','#sa8'];
  var PB = ['#sb1','#sb2','#sb3','#sb4','#sb5'];
  var PC = ['#sc1','#sc2','#sc3','#sc4'];

  var TILE_BRIGHT = 'inset 0 0 30px rgba(96,214,194,0.16), 0 0 34px rgba(80,195,178,0.24), 0 12px 34px rgba(0,0,0,0.5)';

  // ---------- 初始态 ----------
  gsap.set('#outro', { autoAlpha: 0 });
  gsap.set('#o-logo', { y: 44, scale: 0.94, autoAlpha: 0 });
  gsap.set('#o-t1', { y: 16, autoAlpha: 0 });
  gsap.set('#o-t2', { y: 14, autoAlpha: 0 });
  gsap.set('#dot', { x: 1730, y: 1005, autoAlpha: 0 });
  gsap.set('#ring', { scale: 0, autoAlpha: 0 });
  gsap.set(['#ui', '#pages'], { autoAlpha: 1 });
  gsap.set(PA.concat(PB, PC), { x: 320, autoAlpha: 0 });
  TILES.forEach(function (sel, i) {
    var sc = SCATTER[i];
    gsap.set(sel, { x: sc.x, y: sc.y, scale: sc.s, rotation: sc.r, autoAlpha: 0 });
  });
  gsap.set('#camera', { y: 60 });

  // ---------- 时间轴 ----------
  var tl = gsap.timeline({ defaults: { ease: 'power2.inOut' } });

  // 0–2.5 空白虚空，镜头缓下移
  tl.to('#camera', { y: 112, duration: 2.5, ease: 'power1.inOut' }, 0);

  // 2.5–6 磁贴浮现、错峰漂浮；镜头继续下压揭示
  tl.to(TILES, {
    autoAlpha: 0.95, scale: 0.88, y: '-=170', duration: 1.1,
    stagger: { each: 0.115, from: 0 }, ease: 'power1.out'
  }, 2.5);
  tl.to('#camera', { y: 0, duration: 3.5, ease: 'power1.inOut' }, 2.5);

  // 漂浮（独立循环，6.05 杀）
  var floatTweens = TILES.map(function (sel, i) {
    return gsap.to(sel, { y: '-=9', duration: 1.05 + i * 0.05, repeat: -1, yoyo: true, ease: 'sine.inOut', delay: 3.7 });
  });

  // 6–9 聚拢、磁吸回弹咬合
  tl.call(function () { floatTweens.forEach(function (tw) { tw.kill(); }); }, [], 6.05);
  tl.to(TILES, {
    x: 0, y: 0, rotation: 0, scale: 1, autoAlpha: 0.92, duration: 1.15,
    stagger: { each: 0.055, from: 0 }, ease: 'back.out(1.55)'
  }, 6.0);

  // 7.3 点亮（边光增强）+ 8.0 起呼吸律动（11.5 杀）
  tl.to(TILES, { boxShadow: TILE_BRIGHT, duration: 0.55, stagger: { each: 0.04, from: 0 }, ease: 'power1.out' }, 7.3);
  var breathTweens = TILES.map(function (sel, i) {
    return gsap.to(sel, { y: '-=4.5', duration: 1.5 + (i % 5) * 0.13, repeat: -1, yoyo: true, ease: 'sine.inOut', delay: 7.95 });
  });

  // 涟漪工具
  function ringAt(t, x, y) {
    tl.set('#ring', { x: x, y: y, autoAlpha: 1, scale: 0 }, t);
    tl.to('#ring', { scale: 2.5, autoAlpha: 0, duration: 0.5, ease: 'power1.out' }, t);
  }

  // 9.0 圆点滑入 → 第一点：下载页展开
  tl.to('#dot', { autoAlpha: 1, duration: 0.25 }, 8.95);
  tl.to('#dot', { x: 460, y: 354, duration: 0.3, ease: 'power2.inOut' }, 9.0);
  ringAt(9.3, 465, 359);
  tl.set('#r1', { className: '+=active' }, 9.3);
  tl.to(MAIN, { x: -440, autoAlpha: 0, duration: 0.4, ease: 'power1.in', stagger: 0.018 }, 9.42);
  tl.to(PA, { x: 0, autoAlpha: 0.9, duration: 0.5, stagger: 0.035, ease: 'back.out(1.4)' }, 9.46);

  // 10.0 第二点：设置页，背景下沉虚化
  tl.to('#dot', { x: 460, y: 484, duration: 0.2, ease: 'power2.inOut' }, 10.0);
  ringAt(10.2, 465, 489);
  tl.set('#r1', { className: '-=active' }, 10.2);
  tl.set('#r2', { className: '+=active' }, 10.2);
  tl.to(PA, { x: -240, autoAlpha: 0, duration: 0.32, ease: 'power1.in', stagger: 0.02 }, 10.3);
  tl.to('#ui', { y: 26, filter: 'blur(7px)', opacity: 0.62, duration: 0.5, ease: 'power1.inOut' }, 10.3);
  tl.to(PB, { x: 0, autoAlpha: 0.9, duration: 0.5, stagger: 0.035, ease: 'back.out(1.3)' }, 10.36);

  // 10.95 第三点：个性化页，克制展开
  tl.to('#dot', { x: 460, y: 614, duration: 0.18, ease: 'power2.inOut' }, 10.95);
  ringAt(11.12, 465, 619);
  tl.set('#r2', { className: '-=active' }, 11.12);
  tl.set('#r3', { className: '+=active' }, 11.12);
  tl.to(PB, { x: -180, autoAlpha: 0, duration: 0.28, ease: 'power1.in', stagger: 0.02 }, 11.2);
  tl.to(PC, { x: 0, autoAlpha: 0.85, duration: 0.34, stagger: 0.045, ease: 'power2.out' }, 11.24);

  // 11.5 戛然而止：呼吸全停、可见元素静止，整体沉入虚空
  tl.call(function () {
    breathTweens.forEach(function (tw) { tw.kill(); });
    gsap.killTweensOf(RAIL, 'y');
    gsap.set(RAIL.concat(PC, ['#dot']), { y: 0 });
    gsap.set('#ui', { filter: 'blur(7px)', opacity: 0.62 });
  }, [], 11.5);
  tl.to('#camera', { y: 130, autoAlpha: 0, duration: 0.5, ease: 'power1.in' }, 11.5);

  // 12–13.2 Logo 浮出，13.2 / 13.56 两行字依次淡入
  tl.set('#outro', { autoAlpha: 1 }, 11.95);
  tl.to('#o-logo', { y: 0, scale: 1, autoAlpha: 1, duration: 1.15, ease: 'power2.out' }, 12.0);
  tl.to('#o-t1', { autoAlpha: 1, y: 0, duration: 0.42, ease: 'power1.out' }, 13.2);
  tl.to('#o-t2', { autoAlpha: 1, y: 0, duration: 0.42, ease: 'power1.out' }, 13.56);

  tl.set({}, {}, 14.0);

  // 注册时间线（StaticGuard 要求）
  window.__timelines = window.__timelines || {};
  window.__timelines['main'] = tl;
})();
