package dev.mineport.launcher.input

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

/**
 * 动作轮盘：**纯展示**，不接收触摸。
 *
 * 命中判定在 [dev.mineport.launcher.game.GameHostLayout] 里按 pointer 手动做，
 * 这样「一根手指转视角、另一根手指按轮盘」才能同时成立——Compose 的触摸系统
 * 一次只能把整条手势交给一个 View，做不到按手指分流。
 *
 * 回调语义是「按住 / 松开」而不是「点一下」：前后左右是持续输入，松手必须 release。
 *
 * 布局是 **8 个独立圆按钮**（不是扇形）：位置来自 [ActionSlot.nx]/[ActionSlot.ny]，
 * 没摆过的按默认环形排。这样编辑态能把任意一个键拖到别处，而不必重排整个轮盘
 * ——参照 FCL 的按键方案，但保留「一个中心圆收起」的交互。
 */
@Composable
fun ActionWheel(
    active: ActionSlot?,
    modifier: Modifier = Modifier,
    actions: List<ActionSlot> = ActionPad.defaultSlots(),
    /** 编辑态：按钮可以拖、中心变成「完成」。 */
    editing: Boolean = false,
    /** 编辑态刚改过的槽位下标（-1 表示没有）。 */
    editSlot: Int = -1,
) {
    if (actions.isEmpty()) return
    val density = LocalDensity.current

    Canvas(modifier = modifier.fillMaxSize()) {
        val radius = minOf(size.width, size.height) * 0.42f
        val center = Offset(size.width / 2f, size.height / 2f)
        val buttonR = radius * ActionPad.BUTTON_RATIO
        val strokePx = with(density) { 1.5.dp.toPx() }

        // 背景压暗：编辑态再深一点，压住游戏画面、突出按钮
        drawCircle(if (editing) Color(0x88000000) else Color(0x4D000000), radius * 1.12f, center)

        actions.forEachIndexed { index, action ->
            val pos = if (!action.nx.isNaN() && !action.ny.isNaN()) {
                Offset(center.x + action.nx * radius, center.y + action.ny * radius)
            } else {
                val step = 360.0 / actions.size
                val rad = Math.toRadians(index * step - 90.0)
                val ring = radius * ActionPad.RING_RATIO
                Offset(center.x + (cos(rad) * ring).toFloat(), center.y + (sin(rad) * ring).toFloat())
            }
            val selected = action == active || (editing && index == editSlot)
            // 选中外扩 12%：形成「被按下去又弹起」的层次，而不是只换颜色
            val r = if (selected) buttonR * 1.12f else buttonR
            drawCircle(
                if (selected) Color(0xCC22D3A6) else Color(0x33FFFFFF),
                r,
                pos
            )
            drawCircle(
                if (selected) Color(0xFF4ADE80) else Color(0x55FFFFFF),
                r,
                pos,
                style = Stroke(width = strokePx)
            )
        }

        // 中心圆：显示当前动作 / 编辑态「完成」
        drawCircle(Color(0xDD0E1116), radius * 0.30f, center)
        drawIntoCanvas { canvas ->
            val paint = Paint().apply {
                isAntiAlias = true
                textAlign = Paint.Align.CENTER
                textSize = with(density) { 12.dp.toPx() }
            }
            actions.forEachIndexed { index, action ->
                val pos = if (!action.nx.isNaN() && !action.ny.isNaN()) {
                    Offset(center.x + action.nx * radius, center.y + action.ny * radius)
                } else {
                    val step = 360.0 / actions.size
                    val rad = Math.toRadians(index * step - 90.0)
                    val ring = radius * ActionPad.RING_RATIO
                    Offset(center.x + (cos(rad) * ring).toFloat(), center.y + (sin(rad) * ring).toFloat())
                }
                paint.color = if (action == active) 0xFF0E1116.toInt() else 0xFFE6EDF3.toInt()
                canvas.nativeCanvas.drawText(action.label, pos.x, pos.y + paint.textSize / 3f, paint)
            }
            paint.color = 0xFF22D3A6.toInt()
            paint.textSize = with(density) { 13.dp.toPx() }
            val centerText = when {
                editing -> "完成"
                else -> active?.label ?: "动作"
            }
            canvas.nativeCanvas.drawText(centerText, center.x, center.y + paint.textSize / 3f, paint)
        }
    }
}
