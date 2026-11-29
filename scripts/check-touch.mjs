#!/usr/bin/env node
/**
 * 触控链路静态自检。
 *
 * 无手机时用它对「事件从手指到 MC」这条链上的关键契约做断言，
 * 防止后续重构悄悄退回旧语义（DOWN 不按、UP 才补发、尺寸双真源等）。
 *
 * 用法：node scripts/check-touch.mjs
 */
import { readFileSync, readdirSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const read = (rel) => {
  try {
    return readFileSync(join(root, rel), 'utf8');
  } catch {
    return null;
  }
};

// 只留代码行（剥掉整行注释），避免把「历史做法」的注释当成实现命中。
const codeOnly = (src) => (src ?? '').split('\n').filter((l) => !l.trim().startsWith('//')).join('\n');

const checks = [];
const add = (name, ok, detail = '') => checks.push({ name, ok, detail });
const must = (name, src, pattern, why) =>
  add(name, src !== null && pattern.test(src), src === null ? '文件缺失' : why);

const host = read('app/src/main/java/dev/mineport/launcher/game/GameHost.kt');
const activity = read('app/src/main/java/dev/mineport/launcher/game/GameActivity.kt');
const jni = read('app/src/main/cpp/jni_bridge.cpp');
const render = read('app/src/main/cpp/render_bridge.cpp');
const surface = read('app/src/main/java/dev/mineport/launcher/game/GameSurfaceView.kt');
const renderer = read('app/src/main/java/dev/mineport/launcher/game/NativeRenderer.kt');
const actionPad = read('app/src/main/java/dev/mineport/launcher/input/ActionPad.kt');
const bindPicker = read('app/src/main/java/dev/mineport/launcher/ui/game/BindPickerDialog.kt');

// B1：DOWN 必须立即 press，且按下坐标取 DOWN 点（多点触控改造后入口是 pointerDown）。
must('B1 DOWN 立即 press', host, /fun pointerDown\([\s\S]{0,900}?inject\(x, y, ACTION_PRESS\)/,
  'TouchInjector.pointerDown 里调用 inject(x, y, ACTION_PRESS)');
must('B1 自动 release 33ms', host, /CLICK_RELEASE_MS\s*=\s*33L/, 'CLICK_RELEASE_MS = 33L');
must('B1 长按 300ms', host, /LONG_PRESS_MS\s*=\s*300L/, 'LONG_PRESS_MS = 300L');
must('B1 长按取消自动松开', host, /longHeld\s*=\s*true/, 'longPressArm 把 longHeld 置 true');
must('B1 clickRelease 尊重 longHeld', host, /clickRelease[\s\S]{0,200}?held\s*&&\s*!longHeld/,
  'clickRelease 只在 held 且非长按时 release');

// B3：CANCEL 必须复位 FCL 输入状态（多点触控后收敛到 cancelAll）。
add('B3 CANCEL 走 cancelAll', /ACTION_CANCEL[\s\S]{0,400}?cancelAll\(\)/.test(codeOnly(host)),
  'ACTION_CANCEL -> injector.cancelAll()');
add('B3 cancelAll 复位输入态', /fun cancelAll\(\)[\s\S]{0,900}?nativeResetInputState\(\)/.test(codeOnly(host)),
  'cancelAll() 内调用 nativeResetInputState()');

// 单一路径：不能有真的监听器/回调实现（注释里提到历史做法不算）。
add('无重复触摸路径',
  !/fun onTouchEvent\(/.test(codeOnly(surface)) && !/setOnTouchListener\s*[({]/.test(codeOnly(activity)),
  'GameSurfaceView 无 onTouchEvent 实现，GameActivity 无 setOnTouchListener 调用');

// B2：Surface 尺寸是唯一真源（onCreate 允许一次 displayMetrics 兜底，jvm-ready 后不许再覆盖）。
must('B2 bridgeOnSurfaceSize 定义', jni, /extern\s+"C"\s+void\s+bridgeOnSurfaceSize\(int\s+width,\s*int\s+height\)/,
  'jni_bridge.cpp 导出 bridgeOnSurfaceSize');
must('B2 nativeResize 调用它', render, /bridgeOnSurfaceSize\(width,\s*height\)/,
  'render_bridge.cpp nativeResize 末尾调用');
// B2 修订：尺寸写入点必须在 game/ 目录里全局唯一（之前只扫 GameActivity，漏掉
// GameSurfaceView.surfaceChanged 的第二处写入，给了假绿灯）。
const gameDir = 'app/src/main/java/dev/mineport/launcher/game';
const gameFiles = readdirSync(join(root, gameDir))
  .filter((f) => f.endsWith('.kt'))
  .map((f) => ({ name: f, text: read(gameDir + '/' + f) }));
// NativeRenderer.kt 里是 external 声明本身，不算调用站点。
const metricsSites = gameFiles
  .filter((f) => f.name !== 'NativeRenderer.kt')
  .filter((f) => /nativeSetScreenSize\s*\(/.test(codeOnly(f.text)))
  .map((f) => f.name);
add('B2 nativeSetScreenSize 调用站点仅 GameActivity 一处', metricsSites.length <= 1 && (metricsSites[0] ?? 'GameActivity.kt') === 'GameActivity.kt',
  '调用站点 = ' + (metricsSites.join(',') || 'none'));

// 键盘口径：按下必须传 KEY_PRESS(1)、松手传 KEY_RELEASE(0)。
must('KEY_PRESS/KEY_RELEASE 常量已定义', renderer, /const\s+val\s+KEY_PRESS\s*=\s*1[\s\S]*const\s+val\s+KEY_RELEASE\s*=\s*0|const\s+val\s+KEY_RELEASE\s*=\s*0[\s\S]*const\s+val\s+KEY_PRESS\s*=\s*1/,
  'NativeRenderer 定义常量');
const wheelPress = (codeOnly(activity).match(/nativeSendKey\([^)]*KEY_PRESS\)/g) ?? []).length;
const wheelRelease = (codeOnly(activity).match(/nativeSendKey\([^)]*KEY_RELEASE\)/g) ?? []).length;
add('轮盘按下传 KEY_PRESS、松手传 KEY_RELEASE', wheelPress === 1 && wheelRelease === 1,
  'KEY_PRESS 站点 ' + wheelPress + ' / KEY_RELEASE 站点 ' + wheelRelease);

// 多点触控（十指）：归属必须按 pointerId 记，不能用整条手势的单一 owner。
add('多指归属按 pointerId 记账', /SparseIntArray/.test(codeOnly(host)) && /owners\.put\(/.test(codeOnly(host)),
  'GameHostLayout 用 SparseIntArray 记 pointerId -> owner');
add('注入器有 pointerDown/Move/Up 三入口',
  /fun pointerDown\(/.test(codeOnly(host)) && /fun pointerMove\(/.test(codeOnly(host))
  && /fun pointerUp\(/.test(codeOnly(host)),
  'TouchInjector 暴露 pointerDown/pointerMove/pointerUp');
add('轮盘命中在宿主里手动算（不依赖 Compose 触摸）',
  /private fun pickWheelIndex\(/.test(codeOnly(host)) && /private fun inWheelCircle\(/.test(codeOnly(host)),
  'GameHostLayout 自己算扇区，Compose 只负责画');
add('ActionWheel 不再接收触摸', !/pointerInput/.test(codeOnly(read('app/src/main/java/dev/mineport/launcher/input/ActionWheel.kt'))),
  'ActionWheel 已去掉 pointerInput，改为 active 参数驱动');
add('不再使用 PopupWindow 装轮盘', !/PopupWindow\s*\(/.test(codeOnly(activity)),
  'GameActivity 不再 new PopupWindow');

// 输入通道：critical_* 优先，反射兜底。
must('critical 通道已解析', jni, /critical_send_cursor_pos/, 'dlsym 了 critical_send_cursor_pos');
must('critical 队列开启', jni, /SetStackqueue\(1\)/, '启动时调用 critical_set_stackqueue(1)');
must('反射兜底保留', jni, /ensureMcInput\(/, '仍保留 ensureMcInput 反射路径');

// 观测：touch.log 落在 filesDir（run-as 可读）。
must('touch.log 可读路径', host, /filesDir,\s*"touch\.log"/, 'trace 写 files/touch.log');

// ── UX-21 局内按键：收起/展开、死区、鼠标键通道 ────────────────────────────
const pad = read('app/src/main/java/dev/mineport/launcher/input/ActionPad.kt');
// 全屏 overlay 重构后：收起/展开由 ActionOverlay 内部按 pad.expanded 分支画，
// GameActivity 只负责把圆心喂进去，不再自己切两个组件。
add('UX-21 收起画小球 / 展开画轮盘',
  /ActionOverlay\([\s\S]{0,160}?pad = actionPad/.test(codeOnly(activity))
  && /if \(!pad\.expanded\)[\s\S]{0,600}?drawCircle\(Color\(0xCC1E5EFF\)/.test(
    codeOnly(read('app/src/main/java/dev/mineport/launcher/input/ActionOverlay.kt'))),
  'GameActivity 按 actionPad.expanded 在 ActionWheel / ActionPadOverlay 间切换');
add('UX-21 收起态小球命中 56dp',
  /ballHitPx[\s\S]{0,60}?28f \* density/.test(codeOnly(host)),
  '收起态只让 28dp 半径（56dp 直径）吃触摸，其余交给摇杆/游戏');
add('UX-21 中心死区 32dp 绝对值',
  /centerPx[\s\S]{0,60}?32f \* density/.test(codeOnly(host)),
  '中心死区与收起热区都用 32dp 绝对值，不用半径比例');
add('UX-21 不再写死 24f 内径',
  !/innerPx\s*=\s*24f/.test(codeOnly(host)),
  'innerPx 由 centerPx（dp 换算）传入，不再写裸像素');
add('UX-21 点球只展开不双切换',
  /if \(!pad\.expanded\) \{[\s\S]{0,400}?owners\.put\(id, OWNER_BALL\)[\s\S]{0,80}?return true/.test(codeOnly(host)),
  'claimWheel 收起态命中小球后交给 OWNER_BALL 并立刻 return，不再落到「点中心收起」分支');
add('UX-21 收起态不参与扇区命中',
  /!pad\.expanded\)\s*return -1/.test(codeOnly(host)),
  'pickWheelIndex 在收起态返回 -1');
add('UX-21 收起前先松键',
  /fun collapse\(\)\s*\{\s*up\(\)/.test(codeOnly(pad)),
  'ActionPad.collapse() 先 up()，避免收起来时按键卡在按下态');
add('UX-21 手指搭在轮盘上不自动收起',
  /pointersDown\s*>\s*0/.test(codeOnly(pad)),
  'autoCollapseIfIdle 检查 pointersDown，4 秒内有手指就保持展开');

must('UX-21 鼠标键 JNI 入口', jni,
  /Java_dev_mineport_launcher_game_NativeRenderer_nativeSendMouseButton/,
  'jni_bridge.cpp 导出 nativeSendMouseButton');
must('UX-21 鼠标键走 critical_send_mouse_button', jni,
  /g_criticalMouseButton\(button,\s*action == 0 \? 0 : 1, 0\)/,
  'nativeSendMouseButton 调 critical_send_mouse_button');
must('UX-21 NativeRenderer 声明鼠标键', renderer,
  /external fun nativeSendMouseButton\(button: Int, action: Int\)/,
  'Kotlin 侧 external fun nativeSendMouseButton');
add('UX-21 攻/副两槽接通 native',
  (codeOnly(activity).match(/nativeSendMouseButton\(/g) ?? []).length >= 4,
  '按下/松开各两处（左键+右键）');
add('UX-21 鼠标键不再只记日志', !/鼠标键暂未接通/.test(activity),
  'GameActivity 不再对 MOUSE_* 只 Log.w');

// ── UX-21 收尾：Prefs 持久化 + 编辑模式 ─────────────────────────────────────
const padPrefs = read('app/src/main/java/dev/mineport/launcher/input/PadPrefs.kt');
const wheel = read('app/src/main/java/dev/mineport/launcher/input/ActionWheel.kt');
const padOverlay = read('app/src/main/java/dev/mineport/launcher/ui/game/MovePadOverlay.kt');

add('UX-21 绑定落盘 action-pad.json', /action-pad\.json/.test(codeOnly(padPrefs)),
  'PadPrefs 把 8 槽绑定写 filesDir/action-pad.json');
add('UX-21 坏数据回退默认', /defaultSlots\(\)/.test(codeOnly(padPrefs)) && /SLOT_COUNT/.test(codeOnly(padPrefs)),
  'loadSlots 在文件缺失/JSON 损坏/数量不对时退回 defaultSlots');
add('UX-21 改绑立刻落盘', /onBindingsChange\s*=\s*\{\s*prefs\.saveSlots/.test(codeOnly(activity)),
  'GameActivity 把 onBindingsChange 接到 prefs.saveSlots');
add('UX-21 展开态落盘', /onExpandedChange\s*=\s*\{\s*prefs\.actionPadExpanded/.test(codeOnly(activity)),
  'GameActivity 把 onExpandedChange 接到 prefs.actionPadExpanded');
add('UX-21 编辑态优先级分支', /pad\.mode == PadMode\.EDIT/.test(codeOnly(host)),
  'claimWheel 先判编辑态（OWNER_EDIT），再判收起/展开');
add('UX-21 长按 1.5s 进编辑', /editLongPressMs\s*=\s*1500L/.test(codeOnly(host)),
  '长按小球 1500ms 进编辑模式');
add('UX-21 编辑槽位循环改绑', /fun cycleSlot\(/.test(codeOnly(pad)) && /REBIND_POOL/.test(codeOnly(pad)),
  'cycleSlot 在 REBIND_POOL 里切到下一个动作并 bind');
const hostCode = codeOnly(host);
// 注意：MOVE 分支里也有 `OWNER_EDIT -> {`，必须从 endPointer 函数体开始截，
// 否则会断言到 MOVE 那段（那里本来就没有 commitBindings）。
const endFn = hostCode.slice(hostCode.indexOf('private fun endPointer'));
add('UX-21 编辑态收尾落盘位置', /OWNER_EDIT -> \{[\s\S]{0,600}?commitBindings\(\)/.test(endFn),
  '拖完不落盘等于白拖');
add('UX-21 编辑态收尾不产生按键', !/OWNER_EDIT -> \{[\s\S]{0,600}?onWheelAction/.test(endFn),
  '编辑态只吞触摸，不能把改键动作当成游戏按键');
add('UX-21 展开/收起那一指不出动作', /WHEEL_IGNORE/.test(codeOnly(host)),
  'wheelIndex 用 -2 哨兵，点球/点中心那条手势全程不触发槽位');
add('UX-21 位置存归一化坐标', /fun setPadPosition\(/.test(codeOnly(host)) && /padNormX/.test(codeOnly(host))
  && /onSizeChanged/.test(codeOnly(host)),
  'setPadPosition 按 0..1 摆放，onSizeChanged 重新应用（不存绝对像素）');
add('UX-21 摇杆透明度可调', /alpha: Float = 1f/.test(codeOnly(padOverlay))
  && /prefs\.movePadAlpha/.test(codeOnly(activity)),
  'MovePadOverlay 接 alpha，GameActivity 传 prefs.movePadAlpha');
add('UX-21 自动收起可关', /if \(prefs\.actionPadAutoCollapse\)/.test(codeOnly(activity)),
  'idle tick 受 prefs.actionPadAutoCollapse 控制');
add('UX-21 轮盘透明度可调', /wheel\.alpha\s*=\s*prefs\.actionPadAlpha/.test(codeOnly(activity)),
  'GameActivity 把 prefs.actionPadAlpha 应用到整个轮盘外框');
add('UX-21 轮盘绘制编辑态', /editing: Boolean = false/.test(codeOnly(wheel))
  && /editing -> "完成"/.test(codeOnly(wheel)),
  'ActionWheel 编辑态中心显示「完成」，改过的槽位高亮');

// —— UX-21 收起球拖动吸附边缘 ——
add('UX-21 小球拖动独立 owner', /const val OWNER_BALL = 4/.test(codeOnly(host)),
  '收起态按住小球走 OWNER_BALL，不直接展开，才能区分点/拖/长按');
add('UX-21 起拖阈值大于长按容差', /dragSlopPx: Float get\(\) = 16f \* density/.test(codeOnly(host)),
  '16dp > 12dp：轻微手抖仍算点击，不会一碰就变拖动');
add('UX-21 拖动只改圆心', /padCenterX = x[\s\S]{0,80}?padCenterY = y/.test(codeOnly(host)),
  '全屏 overlay 按圆心画，拖动时不碰 LayoutParams 才不会掉帧');
add('UX-21 松手吸附左右边', /if \(ballDragX < width \/ 2f\) inset else width - inset/.test(codeOnly(host)),
  '离哪边近吸哪边，竖向位置保留');
add('UX-21 吸附落盘归一化', /onPadMoved\?\.invoke\(normX, normY\)/.test(codeOnly(host))
  && /host\.onPadMoved = \{ nx, ny ->/.test(codeOnly(activity)),
  '吸附后回调宿主写 PadPrefs.actionPadBallX/Y，下次进游戏还在原位');
add('UX-21 拖动不触发展开', /OWNER_BALL -> if \(cancelled\)/.test(codeOnly(host))
  && /else if \(pad\.mode != PadMode\.EDIT\) \{[\s\S]{0,120}?pad\.expand\(\)/.test(codeOnly(host)),
  '只有「没拖动且没进编辑」才展开');
add('UX-21 取消手势不展开', /OWNER_BALL -> if \(cancelled\) clearBallDrag\(\) else settleBall\(\)/.test(codeOnly(host)),
  'CANCEL 是手势作废：抹掉临时位移，既不展开也不吸附');

add('Forge processor 可在同一 JVM 连跑', /int g_launchedCount = 0/.test(codeOnly(jni)),
  'Forge 安装要跑 6 个 processor，全局一次性会让第 2 个就失败');
add('main 调用次数有上限', /g_launchedCount >= kMaxMainLaunches/.test(codeOnly(jni)),
  'installertools 的 ConsoleTool 要跑 3 次，按类名去重会误杀；只限总次数防失控');
add('不再有全局一次性开关', !/g_mainConsumed/.test(codeOnly(jni)),
  '旧的 atomic<bool> 与按类名去重都已撤掉');

add('启动失败信息上屏', /private fun showBanner\(text: String\)/.test(codeOnly(activity)),
  '没接 adb 的用户看不到 logcat，失败必须画到屏幕上');
add('失败覆盖层用 TextView', /errorBanner \?: TextView\(this\)/.test(codeOnly(activity))
  && /root\.addView\(view, lp\)/.test(codeOnly(activity)),
  'Compose/GL 在失败态可能不可用，最简单的 View 最可靠');
add('三个失败分支都上屏', (codeOnly(activity).match(/showBanner\(why\)/g) || []).length >= 3,
  '只提示一处等于另外两处仍然黑屏');
add('编辑态拖动带吸附', /fun dragSlotWithSnap\(/.test(codeOnly(read('app/src/main/java/dev/mineport/launcher/input/ActionPad.kt'))),
  'FCL 编辑器同款：中线/贴边/相邻键中线，10dp 内吸附');
add('吸附候选含屏幕中线', /candX.add\(screenW \/ 2f\)/.test(codeOnly(read('app/src/main/java/dev/mineport/launcher/input/ActionPad.kt'))),
  '中线是最常用的对齐基准');
add('吸附时画参考线', /snapGuideX\?\.let \{ gx ->[\s\S]{0,80}?drawLine\(/.test(codeOnly(read('app/src/main/java/dev/mineport/launcher/input/ActionOverlay.kt'))),
  '吸到哪条线要让用户看见，否则手感像"粘住"');
add('摇杆双击中心切潜行', /private fun maybeToggleSneak\(\)/.test(codeOnly(read('app/src/main/java/dev/mineport/launcher/input/MovePad.kt'))),
  'FCL 的 sneak 双击：死区内抬手两次切换潜行');
add('潜行用左 Shift 键码', /KEY_LEFT_SHIFT = 340/.test(codeOnly(read('app/src/main/java/dev/mineport/launcher/input/MovePad.kt'))),
  'GLFW 的 LEFT_SHIFT 是 340');
add('双击窗口 350ms', /CENTER_TAP_MS = 350L/.test(codeOnly(read('app/src/main/java/dev/mineport/launcher/input/MovePad.kt'))),
  '比系统双击阈值宽松一点，中心圆很小');
add('潜行不参与 WASD 差量', !/sneakHeld[\s\S]{0,400}?held = next/.test(codeOnly(read('app/src/main/java/dev/mineport/launcher/input/MovePad.kt'))),
  '否则摇杆一动就把 Shift 松开，潜行形同虚设');
add('抬手清参考线', /pad\?\.clearSnapGuides\(\)/.test(codeOnly(host)),
  '线只在拖动期间存在');
add('失败给出可操作建议', /一个进程只能建一次 JVM/.test(codeOnly(activity)),
  '只说「失败了」等于没说');

// ---- 自由布局（FCL 式：按键可拖到任意位置） ----
must('槽位存归一化位置', actionPad, /val nx: Float = Float\.NaN,[\s\S]{0,80}val ny: Float = Float\.NaN/, '存像素换手机/改大小就要迁移，归一化才稳');
must('默认仍是环形排布', actionPad, /const val RING_RATIO = 0\.72f/, '老存档没有 nx/ny，必须退回环形外观');
must('命中按按钮圆心', actionPad, /fun hitButton\([\s\S]{0,900}?hypot\(x - sx, y - sy\)/, '扇形角度判定拖过的键就点不到了');
must('拖动写屏幕千分比并吸附', host, /pad\.dragSlotWithSnap\(/, '拖动按屏幕千分比落盘，带 10dp 吸附');
must('拖动阈值区分点与拖', host, /editDragging = true[\s\S]{0,400}?dragSlot/, '不区分就一点就弹面板，拖不动');
must('抬手才落盘位置', host, /editDragging\) \{[\s\S]{0,80}?pad\.commitBindings\(\)/, '拖动过程每帧写盘会卡');
must('位置进 json', read('app/src/main/java/dev/mineport/launcher/input/PadPrefs.kt'), /put\("nx", slot\.nx\.toDouble\(\)\)/, '不落盘等于每次进游戏都回到环形');
must('老存档缺字段给 NaN', read('app/src/main/java/dev/mineport/launcher/input/PadPrefs.kt'), /has\("nx"\)\) obj\.optDouble\("nx", Double\.NaN\)/, '旧 json 没有 nx，不能当 0 处理（会全挤到中心）');
must('绘制按归一化定位', read('app/src/main/java/dev/mineport/launcher/input/ActionWheel.kt'), /center\.x \+ action\.nx \* radius/, '画的位置必须和命中判定同一套公式');


// ---- 自定义按键（改键面板 / 键池 / 每帧日志限流） ----
must('键池覆盖移动与界面', actionPad, /"前进"[\s\S]{0,600}"玩家列表"/, '只有 8 个默认槽的循环切换不够用');
must('键池包含快捷栏十键', actionPad, /49, "1"[\s\S]{0,700}48, "0"/, '数字键是换物品栏最常用的');
must('改键面板列全部候选', bindPicker, /items\(ActionPad\.REBIND_POOL\)/, '网格一次看全，不用点十几次');
must('改键面板给高度上界', bindPicker, /heightIn\(max = 320\.dp\)/, 'AlertDialog 的 text 槽是 wrap 高度，没上界滚不动');
must('编辑态点槽走回调', host, /val handler = onSlotEdit[\s\S]{0,120}handler\(editPressSlot\) else pad\.cycleSlot\(editPressSlot\)/, '没有订阅者要能退回循环切换');
must('点槽弹出面板', activity, /host\.onSlotEdit = \{ index -> pickSlot = index \}/, '编辑模式的出口');
must('选完立刻落盘', activity, /actionPad\.bind\(pickSlot, picked\)/, 'bind 内部会回调 onBindingsChange');
must('触摸日志默认关闭', host, /const val TRACE_ENABLED = false/, '每 MOVE 一次 appendText 等于 UI 线程做磁盘 I/O，表现为视角抽动');
must('指针日志限流', jni, /ptrLogCount\.fetch_add\(1\) % 120/, '每帧一条 LOGI 会把 logcat 打爆');
must('pending 诊断限流', jni, /pendLogCount\.fetch_add\(1\) % 240/, '同上');

// ---- FCL 借鉴第二轮：尺寸手柄 + 选中后再点才改键 ----
const overlay = read('app/src/main/java/dev/mineport/launcher/input/ActionOverlay.kt');
must('尺寸手柄挂在选中键上', overlay,
  /editing && index == pad\.editSlot[\s\S]{0,400}?handleCenterOnScreen/,
  '八个键都挂手柄会挤成一团，也分不清在拖哪个');
must('手柄里有方向斜线', overlay, /drawLine\([\s\S]{0,400}?strokeWidth = strokePx \* 1\.4f/,
  '没有斜线用户不知道拖它是放大');
must('手柄命中独立判定', pad, /fun hitHandle\(/,
  '手柄落在键的判定圈内，不先判就会被当成拖键');
must('手柄优先于按键命中', host,
  /if \(pad\.hitHandle\([\s\S]{0,300}?editResizing = true[\s\S]{0,400}?else \{[\s\S]{0,200}?hitOnScreen/,
  '先判键再判手柄，就永远拖不到手柄');
must('拖动改直径用起点+总位移', host, /\(x - editPressX\) \+ \(y - editPressY\)[\s\S]{0,200}?editResizeStartDiameter/,
  '每帧累加会让手指抖动滚雪球');
must('千分比换算夹在上下限内', pad, /shortSide \* MIN_SIZE_PERMILLE \/ 1000f[\s\S]{0,120}?shortSide \* MAX_SIZE_PERMILLE \/ 1000f/,
  '不夹会让键变成 0 或盖住整屏');
must('点第二次才弹改键面板', host, /editPressBefore == editPressSlot/,
  '第一次点只选中，四次手势（选中/拖动/改键/缩放）才不会互相抢');
must('选中态立即生效', pad, /fun selectSlot\(index: Int\)/,
  '选中不生效就看不到手柄');
must('布局可一键重置', pad, /fun resetLayout\(\)/,
  '拖乱了要能回到环形默认');
must('长按中心重置布局', host, /postDelayed\(resetLayoutRunnable, editLongPressMs\)/,
  '没有入口的话 resetLayout 就是死代码');
must('短按中心仍是退出编辑', host, /if \(editCenterReset\)[\s\S]{0,200}?pad\?\.exitEdit\(\)/,
  '长按和短按要能区分开');
must('滑开中心撤掉长按', host, /hypot\(x - padCenterX, y - padCenterY\) > centerPx \* 1\.6f/,
  '按中心后滑动不该触发重置');

// 必须在这里算：断言是边执行边 push 的，提前算会漏掉后加的项（表现为「显示 FAIL 却报全过」）。
const failed = checks.filter((c) => !c.ok);

for (const c of checks) {
  console.log((c.ok ? '  OK   ' : ' FAIL  ') + c.name + '  —  ' + c.detail);
}
console.log('');
if (failed.length === 0) {
  console.log('[check-touch] ' + checks.length + ' 项全部通过');
  process.exit(0);
}
console.log('[check-touch] ' + failed.length + '/' + checks.length + ' 项失败');
process.exit(1);
