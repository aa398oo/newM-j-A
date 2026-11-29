package dev.mineport.launcher.input

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** 动作轮盘的模式：游戏态 / 编辑态。两者互斥。 */
enum class PadMode { PLAY, EDIT }

/** 动作槽的动作类型：键盘键 / 鼠标左键 / 鼠标右键。 */
enum class ActionType { KEY, MOUSE_LEFT, MOUSE_RIGHT }

/**
 * 动作轮盘的一个槽位。
 *
 * [code] 在 [ActionType.KEY] 时是 GLFW 键码（如 Space=32）；
 * 在 [ActionType.MOUSE_LEFT] / [ActionType.MOUSE_RIGHT] 时是鼠标键号（0=左、1=右），
 * 由 `nativeSendMouseButton` 原样下传。
 */
data class ActionSlot(
    val index: Int,
    val type: ActionType,
    val code: Int,
    val label: String,
    /**
     * 归一化位置（相对轮盘半径，-1..1）。`NaN` = 还没摆过，用默认环形位置。
     *
     * 这是**旧字段**，只在「按键还挂在轮盘上」时使用；新布局用 [permilleX]/[permilleY]
     * （屏幕千分比，0–1000，参照 FCL 的 BaseInfoData）。
     */
    val nx: Float = Float.NaN,
    val ny: Float = Float.NaN,
    /**
     * 屏幕千分比位置（0–1000，即 x = permilleX/1000 * 屏宽）。
     *
     * 借鉴 FCL 的做法：位置相对**屏幕**而不是轮盘，这样按键能拖到屏幕任意角落，
     * 不再被 220dp 的轮盘容器限制。`-1` = 还没摆过（用旧 nx/ny 或环形默认）。
     */
    val permilleX: Int = -1,
    val permilleY: Int = -1,
    /**
     * 按键直径千分比（0–1000，相对屏幕短边）。`0` = 用默认 [DEFAULT_SIZE_PERMILLE]。
     *
     * FCL 的 sizeType 有 PERCENTAGE / ABSOLUTE 两种，我们只做百分比：横屏下屏幕尺寸
     * 差异不大，绝对 dp 反而在平板上显得过小。
     */
    val sizePermille: Int = 0,
)

/**
 * 动作轮盘（UX-21 的右半边）。
 *
 * 它只做三件事：记录展开/收起状态、把触摸点换算成槽位、把槽位按下/抬起上报给 [onSlot]。
 * 具体是「发包给 nativeSendKey 还是 nativeSendMouseButton」由调用方按 [ActionSlot.type] 决定。
 *
 * 收起形态是一个 48dp 小球；点球展开、点中心收起；自动收起由调用方用计时器驱动 [collapse]，
 * 这里不持有计时器——保持纯函数式，方便测试。
 */
class ActionPad(
    /** 8 个槽位的初始绑定。编辑模式改绑后整体替换，绘制与命中都读这里。 */
    slots: List<ActionSlot>,
    private val onSlot: (slot: ActionSlot, pressed: Boolean) -> Unit,
    /** 进游戏时是否直接展开；默认收起成小球（UX-21 §21.3）。 */
    initiallyExpanded: Boolean = false,
) {
    /** 当前槽位绑定。改绑走 [bind] / [cycleSlot]，保证回调与状态一起更新。 */
    var slots: List<ActionSlot> = slots
        private set

    /** 是否展开成 8 槽轮盘。 */
    var expanded by mutableStateOf(initiallyExpanded)
        private set

    /** 展开/收起变化回调：宿主持久化 actionPadExpanded 用。 */
    var onExpandedChange: ((Boolean) -> Unit)? = null

    /** 槽位绑定变化回调：宿主持久化 action-pad.json 用。 */
    var onBindingsChange: ((List<ActionSlot>) -> Unit)? = null

    /**
     * 环形半径（px）。0 = 用屏幕短边的 [RING_SCREEN_RATIO]。
     *
     * 宿主按个性化页的「轮盘大小」（200/220/260dp）换算后传进来——改的是**展开范围**，
     * 不是单个按键的大小（那是 [defaultButtonPx]）。
     */
    var ringRadiusPx: Float = 0f

    /** 单个按键直径（px）。0 = 用屏幕短边的 [DEFAULT_SIZE_PERMILLE]。 */
    var defaultButtonPx: Float = 0f

    /** 编辑态当前选中的槽位（-1 表示还没点过）。 */
    var editSlot by mutableStateOf(-1)
        private set

    /** 吸附参考线（屏幕坐标；null = 当前没有吸附）。由 ActionOverlay 画绿线。 */
    var snapGuideX by mutableStateOf<Float?>(null)
        private set
    var snapGuideY by mutableStateOf<Float?>(null)
        private set

    /**
     * 当前模式。编辑态与游戏态**互斥**：进入编辑一定先 `up()`（松开所有按住的键），
     * 避免「正在按住攻击时点编辑」导致按键卡死。编辑态本身不进持久化模型——
     * 它只存在于当前进程内存里，重进游戏永远回到 PLAY。
     */
    var mode by mutableStateOf(PadMode.PLAY)
        private set

    /** 进入编辑模式：先松开所有按住的槽，再强制展开（编辑必须看得见全部槽位）。 */
    fun enterEdit() {
        up()
        // 走 expand() 而不是直接改 expanded：这样 onExpandedChange 会落盘，重进游戏仍是展开态。
        expand()
        editSlot = -1
        mode = PadMode.EDIT
    }

    /** 退出编辑模式。 */
    fun exitEdit() {
        up()
        editSlot = -1
        mode = PadMode.PLAY
        markTouch()
    }

    /** 最近一次触摸轮盘的时间（uptimeMillis）。用于「4 秒无操作自动收起」。 */
    private var lastTouchAt = 0L

    /** 当前有几根手指按在轮盘上（宿主记账）。>0 时禁止自动收起。 */
    private var pointersDown = 0

    /** 记录一次触摸；由宿主在 WHEEL 指针的 DOWN/MOVE 时调用。 */
    fun markTouch() {
        lastTouchAt = android.os.SystemClock.uptimeMillis()
    }

    /** 宿主把一根手指判给轮盘时调用（含收起态点球展开那一指）。 */
    fun pointerDown() {
        pointersDown++
        markTouch()
    }

    /** 与 [pointerDown] 配对；宿主漏调也不会让计数变负。 */
    fun pointerUp() {
        if (pointersDown > 0) pointersDown--
        markTouch()
    }

    /**
     * 空闲超过 [timeoutMs] 就自动收起成小球。
     *
     * 只在**展开、非编辑态、没有按住任何槽、也没有手指搭在轮盘上**时收——
     * 否则会出现「按着攻击键突然缩成球」或者「手指还按着就被收走」的诡异手感。
     * @return 是否真的收起了
     */
    fun autoCollapseIfIdle(
        timeoutMs: Long = 4000L,
        now: Long = android.os.SystemClock.uptimeMillis(),
    ): Boolean {
        if (!expanded) return false
        if (mode != PadMode.PLAY) return false
        if (activeSlot != null) return false
        if (pointersDown > 0) return false
        if (now - lastTouchAt < timeoutMs) return false
        collapse()
        return true
    }

    /** 当前按住的槽位（null 表示没有）。 */
    var activeSlot by mutableStateOf<ActionSlot?>(null)
        private set

    fun expand() {
        if (!expanded) {
            expanded = true
            onExpandedChange?.invoke(true)
        }
        markTouch()
    }

    /**
     * 收起成小球。**先松开正在按的槽**：否则「按着攻击键时自动收起」会把鼠标左键卡在按下态。
     */
    fun collapse() {
        up()
        editSlot = -1
        if (expanded) {
            expanded = false
            onExpandedChange?.invoke(false)
        }
    }

    fun toggle() {
        if (expanded) collapse() else expand()
    }

    /**
     * 改绑一个槽位。绑定变了以后，如果这个槽正被按住，先松开——否则松手时会释放到「新动作」上，
     * 旧动作永远停在按下态。
     */
    fun bind(index: Int, slot: ActionSlot) {
        if (index !in slots.indices) return
        if (activeSlot?.index == index) up()
        val next = slots.toMutableList()
        next[index] = slot.copy(index = index)
        slots = next
        onBindingsChange?.invoke(slots)
    }

    /**
     * 编辑态点一下槽位：切到候选池 [REBIND_POOL] 里的下一个动作。
     *
     * 为什么是「循环切换」而不是弹面板：面板要自己抢触摸（本工程的触摸全由宿主按 pointer 分发），
     * 弹出来反而会挡住轮盘、还要处理面板内外的手势竞争。循环切换零额外触摸层，
     * 点 18 次最多，也足够改出任何常用组合。
     */
    fun cycleSlot(index: Int) {
        val current = slots.getOrNull(index) ?: return
        val at = REBIND_POOL.indexOfFirst { it.type == current.type && it.code == current.code }
        val next = REBIND_POOL[(at + 1).mod(REBIND_POOL.size)]
        bind(index, next)
        editSlot = index
        markTouch()
    }

    /**
     * 某个槽位在屏幕上的圆心（px）。
     *
     * 摆过位置（[ActionSlot.nx]/[ActionSlot.ny] 不是 NaN）就用归一化坐标，
     * 否则退回默认环形排布——这样老存档（没有 nx/ny）看起来跟以前一模一样。
     */
    fun slotCenter(cx: Float, cy: Float, radius: Float, index: Int): Pair<Float, Float> {
        val slot = slots.getOrNull(index) ?: return cx to cy
        if (!slot.nx.isNaN() && !slot.ny.isNaN()) {
            return (cx + slot.nx * radius) to (cy + slot.ny * radius)
        }
        val step = 360.0 / slots.size
        val rad = Math.toRadians(index * step - 90.0)
        val r = radius * RING_RATIO
        return (cx + cos(rad).toFloat() * r) to (cy + sin(rad).toFloat() * r)
    }

    /** 按键直径（px），按屏幕短边换算；没设过就用默认值。 */
    fun slotSizePx(screenW: Int, screenH: Int, index: Int): Float {
        val slot = slots.getOrNull(index) ?: return 0f
        if (slot.sizePermille > 0) {
            return minOf(screenW, screenH) * slot.sizePermille / 1000f
        }
        if (defaultButtonPx > 0f) return defaultButtonPx
        return minOf(screenW, screenH) * DEFAULT_SIZE_PERMILLE / 1000f
    }

    /**
     * 某个槽位在**屏幕**上的圆心（px）。优先级：千分比 > 旧归一化 > 环形默认。
     *
     * 环形默认以屏幕中心为圆心、短边的 [RING_SCREEN_RATIO] 为半径——这样没摆过的
     * 老布局在新引擎下仍然落在右半屏中间，跟原来轮盘位置基本一致。
     */
    fun slotCenterOnScreen(
        screenW: Int,
        screenH: Int,
        centerX: Float,
        centerY: Float,
        index: Int,
    ): Pair<Float, Float> {
        val slot = slots.getOrNull(index) ?: return centerX to centerY
        if (slot.permilleX >= 0 && slot.permilleY >= 0) {
            return (screenW * slot.permilleX / 1000f) to (screenH * slot.permilleY / 1000f)
        }
        val ringR = if (ringRadiusPx > 0f) ringRadiusPx else minOf(screenW, screenH) * RING_SCREEN_RATIO
        if (!slot.nx.isNaN() && !slot.ny.isNaN()) {
            return (centerX + slot.nx * ringR) to (centerY + slot.ny * ringR)
        }
        val step = 360.0 / slots.size
        val rad = Math.toRadians(index * step - 90.0)
        return (centerX + (cos(rad) * ringR).toFloat()) to (centerY + (sin(rad) * ringR).toFloat())
    }

    /** 屏幕坐标下按「按钮圆心 + 半径」命中。 */
    fun hitOnScreen(
        screenW: Int,
        screenH: Int,
        centerX: Float,
        centerY: Float,
        x: Float,
        y: Float,
        lastIndex: Int = -1,
    ): Int {
        if (lastIndex in slots.indices) {
            val (sx, sy) = slotCenterOnScreen(screenW, screenH, centerX, centerY, lastIndex)
            val r = slotSizePx(screenW, screenH, lastIndex) * 0.62f
            if (hypot(x - sx, y - sy) <= r) return lastIndex
        }
        var best = -1
        var bestDist = Float.MAX_VALUE
        slots.indices.forEach { i ->
            val (sx, sy) = slotCenterOnScreen(screenW, screenH, centerX, centerY, i)
            val r = slotSizePx(screenW, screenH, i) * 0.55f
            val d = hypot(x - sx, y - sy)
            if (d <= r && d < bestDist) {
                bestDist = d
                best = i
            }
        }
        return best
    }

    /** 拖动到屏幕千分比位置（编辑态用）。 */
    fun dragSlotToScreen(index: Int, screenW: Int, screenH: Int, x: Float, y: Float) {
        if (index !in slots.indices) return
        val px = (x / screenW * 1000f).roundToInt().coerceIn(0, 1000)
        val py = (y / screenH * 1000f).roundToInt().coerceIn(0, 1000)
        val next = slots.toMutableList()
        next[index] = next[index].copy(permilleX = px, permilleY = py)
        slots = next
        markTouch()
    }

    /**
     * 编辑态拖动 + 吸附。
     *
     * 候选线有三类：屏幕水平/垂直中线、贴边（留半个键宽）、其它按键的中心线。
     * 距离小于 tolPx 就吸过去，并把命中的线记到 [snapGuideX]/[snapGuideY] 让画布画参考线——
     * 这是 FCL 编辑器「绿色参考线」的做法，手摆一排键时不用靠眼估间距。
     */
    fun dragSlotWithSnap(
        index: Int,
        screenW: Int,
        screenH: Int,
        x: Float,
        y: Float,
        tolPx: Float
    ) {
        if (index !in slots.indices || screenW <= 0 || screenH <= 0) return
        val half = slotSizePx(screenW, screenH, index) / 2f
        val candX = ArrayList<Float>(slots.size + 3)
        candX.add(screenW / 2f)
        candX.add(half)
        candX.add(screenW - half)
        val candY = ArrayList<Float>(slots.size + 3)
        candY.add(screenH / 2f)
        candY.add(half)
        candY.add(screenH - half)
        for (i in slots.indices) {
            if (i == index) continue
            val p = slotCenterOnScreen(screenW, screenH, screenW / 2f, screenH / 2f, i)
            candX.add(p.first)
            candY.add(p.second)
        }
        var bestX: Float? = null
        var bestDx = tolPx
        for (c in candX) {
            val d = kotlin.math.abs(x - c)
            if (d <= bestDx) {
                bestDx = d
                bestX = c
            }
        }
        var bestY: Float? = null
        var bestDy = tolPx
        for (c in candY) {
            val d = kotlin.math.abs(y - c)
            if (d <= bestDy) {
                bestDy = d
                bestY = c
            }
        }
        snapGuideX = bestX
        snapGuideY = bestY
        dragSlotToScreen(index, screenW, screenH, bestX ?: x, bestY ?: y)
    }

    /** 清掉吸附参考线（抬手/退出编辑时调用）。 */
    fun clearSnapGuides() {
        snapGuideX = null
        snapGuideY = null
    }

    /** 调整按键大小（千分比）。 */
    fun resizeSlot(index: Int, sizePermille: Int) {
        if (index !in slots.indices) return
        val next = slots.toMutableList()
        next[index] = next[index].copy(sizePermille = sizePermille.coerceIn(MIN_SIZE_PERMILLE, MAX_SIZE_PERMILLE))
        slots = next
        markTouch()
    }

    /** 拖动一个槽位到归一化位置（编辑态用）。范围夹在 ±1，避免拖到屏幕外找不回来。 */
    fun dragSlot(index: Int, nx: Float, ny: Float) {
        if (index !in slots.indices) return
        val next = slots.toMutableList()
        next[index] = next[index].copy(nx = nx.coerceIn(-1f, 1f), ny = ny.coerceIn(-1f, 1f))
        slots = next
        markTouch()
    }

    /** 拖完位置、抬手时调用，触发持久化（拖动过程中不写盘，避免高频 IO）。 */
    fun commitBindings() {
        onBindingsChange?.invoke(slots)
    }

    /**
     * 编辑态选中某个槽位（高亮 + 露出尺寸手柄）。
     *
     * 交互从「点一下直接弹改键面板」改成「点一下选中、再点一下弹面板」——借鉴 FCL：
     * 选中之后才谈得上「拖动它」「拉手柄改大小」，一步到底会让这三个动作抢同一个手势。
     */
    fun selectSlot(index: Int) {
        editSlot = if (index in slots.indices) index else -1
        markTouch()
    }

    /** 选中槽位右下角那个尺寸手柄的圆心（45° 方向，半径外 6dp 处）。 */
    fun handleCenterOnScreen(
        screenW: Int,
        screenH: Int,
        centerX: Float,
        centerY: Float,
        index: Int,
    ): Pair<Float, Float> {
        val (sx, sy) = slotCenterOnScreen(screenW, screenH, centerX, centerY, index)
        val r = slotSizePx(screenW, screenH, index) / 2f
        val k = r * 0.7071f + r * 0.18f
        return (sx + k) to (sy + k)
    }

    /** 点是否落在尺寸手柄上。手柄比键小得多，给它额外的 slop 才好按。 */
    fun hitHandle(
        screenW: Int,
        screenH: Int,
        centerX: Float,
        centerY: Float,
        x: Float,
        y: Float,
        index: Int,
        slopPx: Float,
    ): Boolean {
        if (index !in slots.indices) return false
        val (hx, hy) = handleCenterOnScreen(screenW, screenH, centerX, centerY, index)
        val dx = x - hx
        val dy = y - hy
        return dx * dx + dy * dy <= slopPx * slopPx
    }

    /**
     * 按「直径变化量（px）」调某个键的大小，内部换算成千分比。
     *
     * 用直径增量而不是绝对尺寸：手柄被按住后手指移动多少，直径就变多少的 [factor] 倍，
     * 手感是「跟着手指走」而不是「瞬间跳到手指位置」。
     */
    fun resizeSlotByPx(
        index: Int,
        startDiameterPx: Float,
        deltaPx: Float,
        screenW: Int,
        screenH: Int,
    ) {
        if (index !in slots.indices) return
        val shortSide = minOf(screenW, screenH).toFloat()
        if (shortSide <= 0f) return
        val target = (startDiameterPx + deltaPx).coerceIn(
            shortSide * MIN_SIZE_PERMILLE / 1000f,
            shortSide * MAX_SIZE_PERMILLE / 1000f,
        )
        resizeSlot(index, (target / shortSide * 1000f).roundToInt())
    }

    /** 把所有键的位置与大小恢复默认（环形 + 默认直径），用于「布局拖乱了」的兜底。 */
    fun resetLayout() {
        val next = slots.map {
            it.copy(nx = Float.NaN, ny = Float.NaN, permilleX = -1, permilleY = -1, sizePermille = 0)
        }
        slots = next
        editSlot = -1
        markTouch()
        onBindingsChange?.invoke(next)
    }

    /** 把槽位位置恢复成默认环形。 */
    fun resetSlotPosition(index: Int) {
        if (index !in slots.indices) return
        val next = slots.toMutableList()
        next[index] = next[index].copy(nx = Float.NaN, ny = Float.NaN)
        slots = next
        onBindingsChange?.invoke(slots)
    }

    /**
     * 按「按钮圆心 + 半径」命中（自由布局用）。
     *
     * 跟老的扇形 [hit] 的区别：不再按角度分区，每个槽是一个独立圆，谁近算谁。
     * 这样槽位被拖动后照样能命中，也支持「两个槽离得很近」。
     */
    fun hitButton(
        cx: Float,
        cy: Float,
        radius: Float,
        x: Float,
        y: Float,
        lastIndex: Int = -1,
    ): Int {
        val touchR = radius * BUTTON_RATIO
        if (lastIndex in slots.indices) {
            val (sx, sy) = slotCenter(cx, cy, radius, lastIndex)
            if (hypot(x - sx, y - sy) <= touchR * 1.25f) return lastIndex
        }
        var best = -1
        var bestDist = touchR
        slots.indices.forEach { i ->
            val (sx, sy) = slotCenter(cx, cy, radius, i)
            val d = hypot(x - sx, y - sy)
            if (d <= bestDist) {
                bestDist = d
                best = i
            }
        }
        return best
    }

    /**
     * 计算命中槽位。
     *
     * 按豆包评审建议：命中用**像素**而不是 dp/百分比，径向用**带**判定，角度加**滞回**。
     * - 径向内带：`dist < innerPx` 视为中心圆（留给「收起」按钮），不触发
     * - 径向外带：`dist > radius - outerMarginPx`（即超出外缘）不触发
     * - 角度滞回：手指停在两个扇区交界附近时，只要还落在 [lastIndex] 的 ±[HYSTERESIS_DEG] 内就保持不动，
     *   避免手指轻微抖动导致「W→W+D→W」的键位闪跳
     *
     * @param cx/cy 轮盘圆心（px）
     * @param radius 轮盘半径（px）
     * @param innerPx 中心圆半径（px）
     * @param lastIndex 上一次命中的槽位；-1 表示没有
     * @return 槽位下标；-1 表示落在中心圆或圆外
     */
    fun hit(
        cx: Float,
        cy: Float,
        x: Float,
        y: Float,
        radius: Float,
        innerPx: Float = radius * CENTER_RATIO,
        lastIndex: Int = -1,
    ): Int {
        val dx = x - cx
        val dy = y - cy
        val dist = sqrt(dx * dx + dy * dy)
        if (dist < innerPx) return -1
        if (dist > radius * OUTER_RATIO) return -1

        val step = 360.0 / slots.size
        val deg = (Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())) + 90.0 + 360.0) % 360.0

        // 角度滞回：仍在上一次槽位的角度带里就保持
        if (lastIndex in slots.indices) {
            val centerDeg = lastIndex * step
            val delta = kotlin.math.abs(((deg - centerDeg + 540.0) % 360.0) - 180.0)
            if (delta < HYSTERESIS_DEG) return lastIndex
        }
        return (((deg + step / 2.0) % 360.0) / step).toInt() % slots.size
    }

    /** 手指按下：命中则上报 press。 */
    fun down(cx: Float, cy: Float, x: Float, y: Float, radius: Float) {
        val idx = hitButton(cx, cy, radius, x, y)
        if (idx < 0) return
        val slot = slots[idx]
        if (slot == activeSlot) return
        activeSlot?.let { onSlot(it, false) }
        activeSlot = slot
        onSlot(slot, true)
    }

    /** 手指拖动：滑到别的槽就换键（先松旧、再按新）。 */
    fun move(cx: Float, cy: Float, x: Float, y: Float, radius: Float) {
        if (activeSlot == null) return
        val idx = hitButton(cx, cy, radius, x, y, activeSlot?.index ?: -1)
        if (idx < 0) {
            // 拖到中心/圆外 → 松开当前槽，但不选新的
            activeSlot?.let { onSlot(it, false) }
            activeSlot = null
            return
        }
        val slot = slots[idx]
        if (slot == activeSlot) return
        activeSlot?.let { onSlot(it, false) }
        activeSlot = slot
        onSlot(slot, true)
    }

    /** 手指抬起（或手势取消）：松开当前槽。 */
    fun up() {
        activeSlot?.let { onSlot(it, false) }
        activeSlot = null
    }

    companion object {
        /** 中心圆占半径的比例（点这里收起）。 */
        const val CENTER_RATIO = 0.32f

        /** 角度滞回宽度（度）：手指在扇区交界 ±3° 内不切换。 */
        const val HYSTERESIS_DEG = 6.0

        /** 外缘判定比例（超过就不触发）。 */
        const val OUTER_RATIO = 1.15f

        /** 默认环形排布的半径比例（相对轮盘半径）：0.72 留出中心圆与边距。 */
        const val RING_RATIO = 0.72f

        /** 单个按钮的命中半径比例（相对轮盘半径）。 */
        const val BUTTON_RATIO = 0.26f

        /** 默认环形布局在**屏幕**上的半径比例（相对短边）。 */
        const val RING_SCREEN_RATIO = 0.155f

        /** 按键默认直径（千分比，相对屏幕短边）：约 30% 短边，720 短边时 216px ≈ 66dp。 */
        const val DEFAULT_SIZE_PERMILLE = 300

        const val MIN_SIZE_PERMILLE = 150
        const val MAX_SIZE_PERMILLE = 600

        /** 默认 8 槽：跳跃 / 使用 / 攻击 / 丢弃 / 潜行 / 副手 / 视角切换 / 菜单。 */
        fun defaultSlots(): List<ActionSlot> = listOf(
            ActionSlot(0, ActionType.KEY, 32, "跳"),
            ActionSlot(1, ActionType.MOUSE_RIGHT, 1, "用"),
            ActionSlot(2, ActionType.MOUSE_LEFT, 0, "攻"),
            ActionSlot(3, ActionType.KEY, 81, "丢"),
            ActionSlot(4, ActionType.KEY, 340, "潜"),
            ActionSlot(5, ActionType.KEY, 116, "副"),
            ActionSlot(6, ActionType.KEY, 294, "视"),
            ActionSlot(7, ActionType.KEY, 256, "菜单"),
        )

        /**
         * 编辑态可循环切换的动作池：只放 MC 常用动作，避免翻几十次才轮到。
         *
         * 键码是 GLFW 口径（Space=32、Shift=340、E=69、Q=81、F=116、F5=294、Esc=256、
         * T=84、Tab=258、1/2/3=49/50/51、W/A/S/D=87/65/83/68）。
         * 里面每个 slot 的 index 都是占位 0，[ActionPad.bind] 会改成真实下标。
         */
        val REBIND_POOL: List<ActionSlot> = listOf(
            // 鼠标
            ActionSlot(0, ActionType.MOUSE_LEFT, 0, "左键"),
            ActionSlot(0, ActionType.MOUSE_RIGHT, 1, "右键"),
            // 移动
            ActionSlot(0, ActionType.KEY, 32, "跳"),
            ActionSlot(0, ActionType.KEY, 340, "潜行"),
            ActionSlot(0, ActionType.KEY, 341, "疾跑"),
            ActionSlot(0, ActionType.KEY, 87, "前进"),
            ActionSlot(0, ActionType.KEY, 83, "后退"),
            ActionSlot(0, ActionType.KEY, 65, "左移"),
            ActionSlot(0, ActionType.KEY, 68, "右移"),
            // 交互
            ActionSlot(0, ActionType.KEY, 69, "背包"),
            ActionSlot(0, ActionType.KEY, 81, "丢弃"),
            ActionSlot(0, ActionType.KEY, 116, "副手"),
            // 界面
            ActionSlot(0, ActionType.KEY, 84, "聊天"),
            ActionSlot(0, ActionType.KEY, 47, "命令"),
            ActionSlot(0, ActionType.KEY, 258, "玩家列表"),
            ActionSlot(0, ActionType.KEY, 256, "菜单"),
            ActionSlot(0, ActionType.KEY, 294, "切换视角"),
            // 快捷栏
            ActionSlot(0, ActionType.KEY, 49, "1"),
            ActionSlot(0, ActionType.KEY, 50, "2"),
            ActionSlot(0, ActionType.KEY, 51, "3"),
            ActionSlot(0, ActionType.KEY, 52, "4"),
            ActionSlot(0, ActionType.KEY, 53, "5"),
            ActionSlot(0, ActionType.KEY, 54, "6"),
            ActionSlot(0, ActionType.KEY, 55, "7"),
            ActionSlot(0, ActionType.KEY, 56, "8"),
            ActionSlot(0, ActionType.KEY, 57, "9"),
            ActionSlot(0, ActionType.KEY, 48, "0"),
            // 功能键
            ActionSlot(0, ActionType.KEY, 290, "隐藏 HUD"),
            ActionSlot(0, ActionType.KEY, 291, "截图"),
            ActionSlot(0, ActionType.KEY, 292, "调试屏"),
            ActionSlot(0, ActionType.KEY, 296, "全屏"),
        )
    }
}
