package dev.mineport.launcher.input

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

/**
 * 游戏内按键层：**全屏 Canvas**，只画不吃触摸。
 *
 * 为什么是全屏而不是原来那个 220dp 的容器：借鉴 FCL 的控件布局后，按键位置存的是
 * **屏幕千分比**（[ActionSlot.permilleX]），一个 220dp 的容器装不下「拖到屏幕左上角」
 * 这种位置。触摸仍由 [dev.mineport.launcher.game.GameHostLayout] 按 pointer 分发，
 * 这里只负责把状态画出来。
 *
 * 收起态画小球、展开态画 8 个按键 + 中心「完成」；拖动小球时 [ballX]/[ballY] 由宿主的
 * 实时坐标传入，所以拖动看起来是跟手的。
 */
@Composable
fun ActionOverlay(
    pad: ActionPad,
    ballX: Float,
    ballY: Float,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val ballRadius = with(density) { 24.dp.toPx() }
    val handleRadius = with(density) { 11.dp.toPx() }

    Canvas(modifier.fillMaxSize()) {
        val center = Offset(ballX, ballY)
        if (!pad.expanded) {
            // 收起态：48dp 半透明圆球 + 白描边 + 剑形，和 UX-21 §21.3 一致
            drawCircle(Color(0xCC1E5EFF), ballRadius, center)
            drawCircle(Color(0x99FFFFFF), ballRadius, center, style = Stroke(width = 1.5.dp.toPx()))
            drawSwordGlyph(ballRadius)
            return@Canvas
        }

        val editing = pad.mode == PadMode.EDIT
        val shortSide = minOf(size.width, size.height)
        // 背景压暗：编辑态更深，压住游戏画面
        drawCircle(
            if (editing) Color(0x88000000) else Color(0x4D000000),
            shortSide * 0.42f,
            center
        )

        val w = size.width.toInt()
        val h = size.height.toInt()
        val strokePx = 1.5.dp.toPx()

        // 吸附参考线（FCL 编辑器同款）：拖动的键贴近中线/贴边/其它键中线时，
        // 画一条贯穿屏幕的细绿线，告诉用户「吸到了哪一条」。
        if (editing) {
            val guide = Color(0x9922D3A6)
            val guideStroke = 1.dp.toPx()
            pad.snapGuideX?.let { gx ->
                drawLine(guide, Offset(gx, 0f), Offset(gx, size.height), guideStroke)
            }
            pad.snapGuideY?.let { gy ->
                drawLine(guide, Offset(0f, gy), Offset(size.width, gy), guideStroke)
            }
        }

        pad.slots.forEachIndexed { index, slot ->
            val (sx, sy) = pad.slotCenterOnScreen(w, h, center.x, center.y, index)
            val radius = pad.slotSizePx(w, h, index) / 2f
            val pos = Offset(sx, sy)
            val selected = slot == pad.activeSlot || (editing && index == pad.editSlot)
            val r = if (selected) radius * 1.12f else radius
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
            // 编辑态选中的那个键：右下角挂一个尺寸手柄（拖它改直径）。
            // 只给选中的键画，八个都挂手柄会挤成一团、也分不清在拖哪个。
            if (editing && index == pad.editSlot) {
                val (hx, hy) = pad.handleCenterOnScreen(w, h, center.x, center.y, index)
                val handle = Offset(hx, hy)
                drawCircle(Color(0xFFFFFFFF), handleRadius, handle)
                drawCircle(Color(0xFF22D3A6), handleRadius, handle, style = Stroke(width = strokePx))
                // 手柄里画一条 45° 的短斜线，暗示「往这个方向拖是放大」。
                val d = handleRadius * 0.42f
                drawLine(
                    Color(0xFF0E1116),
                    Offset(hx - d * 0.5f, hy + d * 0.5f),
                    Offset(hx + d * 0.5f, hy - d * 0.5f),
                    strokeWidth = strokePx * 1.4f
                )
            }
        }

        // 中心圆：点它收起；编辑态文字变「完成」
        drawCircle(Color(0xDD0E1116), with(density) { 30.dp.toPx() }, center)
        drawIntoCanvas { canvas ->
            val paint = Paint().apply {
                isAntiAlias = true
                textAlign = Paint.Align.CENTER
            }
            pad.slots.forEachIndexed { index, slot ->
                val (sx, sy) = pad.slotCenterOnScreen(w, h, center.x, center.y, index)
                paint.color = if (slot == pad.activeSlot) 0xFF0E1116.toInt() else 0xFFE6EDF3.toInt()
                paint.textSize = with(density) { 12.dp.toPx() }
                canvas.nativeCanvas.drawText(slot.label, sx, sy + paint.textSize / 3f, paint)
            }
            paint.color = 0xFF22D3A6.toInt()
            paint.textSize = with(density) { 13.dp.toPx() }
            val centerText = if (editing) "完成" else (pad.activeSlot?.label ?: "动作")
            canvas.nativeCanvas.drawText(centerText, center.x, center.y + paint.textSize / 3f, paint)
        }
    }
}

/** 小球里的剑形（保持 UX-21 的图形语言：一个朝右上的剑）。 */
private fun DrawScope.drawSwordGlyph(radius: Float) {
    val blade = Path().apply {
        moveTo(radius * 0.55f, -radius * 0.62f)
        lineTo(radius * 0.05f, radius * 0.30f)
        lineTo(radius * 0.26f, radius * 0.52f)
        lineTo(radius * 0.72f, -radius * 0.30f)
        close()
    }
    drawPath(blade, Color.White, style = Stroke(width = radius * 0.14f))
    drawLine(
        Color.White,
        Offset(-radius * 0.34f, radius * 0.20f),
        Offset(radius * 0.10f, radius * 0.60f),
        strokeWidth = radius * 0.14f
    )
}
