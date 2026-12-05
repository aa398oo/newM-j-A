package dev.mineport.launcher.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/**
 * 版本列表左侧的小方块图标（PCL 那种「草方块 / 石头」）。
 *
 * 不引图片资源：一个等距立方体三块面 + 几粒像素噪点就够识别，
 * 也不用为 929 个版本准备图标。
 *
 * @param snapshot 快照版用石头色，正式版用草方块色——列表里一眼能分出两类。
 */
@Composable
fun VersionGlyph(
    modifier: Modifier = Modifier,
    size: Dp = 26.dp,
    snapshot: Boolean = false
) {
    Canvas(modifier = modifier.size(size)) {
        drawBlockFace(snapshot)
    }
}

private fun DrawScope.drawBlockFace(snapshot: Boolean) {
    val w = size.width
    val h = size.height
    val cx = w / 2f
    val half = w * 0.46f
    val left = cx - half
    val right = cx + half
    val top = h * 0.06f
    val midY = h * 0.44f
    val bottom = h * 0.94f
    val shoulder = top + (midY - top) * 0.55f
    val drop = bottom - midY

    val grassTop = if (snapshot) Color(0xFFB7BCC2) else Color(0xFF7CC576)
    val grassLeft = if (snapshot) Color(0xFF8D929A) else Color(0xFF5D9E58)
    val dirtRight = if (snapshot) Color(0xFF6F747B) else Color(0xFF7A5138)
    val dirtFront = if (snapshot) Color(0xFF82878F) else Color(0xFF96684A)

    // 顶面：菱形
    val topFace = Path().apply {
        moveTo(cx, top)
        lineTo(right, shoulder)
        lineTo(cx, midY)
        lineTo(left, shoulder)
        close()
    }
    drawPath(topFace, grassTop)

    // 左面（正视的那块，草皮 + 泥土）
    val leftFace = Path().apply {
        moveTo(left, shoulder)
        lineTo(cx, midY)
        lineTo(cx, bottom)
        lineTo(left, shoulder + drop)
        close()
    }
    drawPath(leftFace, dirtFront)

    // 右面
    val rightFace = Path().apply {
        moveTo(right, shoulder)
        lineTo(cx, midY)
        lineTo(cx, bottom)
        lineTo(right, shoulder + drop)
        close()
    }
    drawPath(rightFace, dirtRight)

    // 草皮边缘：左面上沿压一条深色，颜色分界才不糊成一块
    val rim = Path().apply {
        moveTo(left, shoulder)
        lineTo(cx, midY)
        lineTo(cx, midY + drop * 0.22f)
        lineTo(left, shoulder + drop * 0.22f)
        close()
    }
    drawPath(rim, grassLeft)

    // 像素噪点：两三粒就够，多了在 26dp 下反而脏
    val dot = w * 0.045f
    val dotColor = Color(0x33000000)
    drawRect(dotColor, topLeft = Offset(cx - w * 0.10f, top + (midY - top) * 0.45f), size = androidx.compose.ui.geometry.Size(dot, dot))
    drawRect(dotColor, topLeft = Offset(cx + w * 0.12f, top + (midY - top) * 0.60f), size = androidx.compose.ui.geometry.Size(dot, dot))
    drawRect(dotColor, topLeft = Offset(left + w * 0.10f, shoulder + drop * 0.55f), size = androidx.compose.ui.geometry.Size(dot, dot))
    if (abs(w - h) < 0.01f) {
        // 正方形下三个点足够对称；保留判断方便以后换非正方形尺寸时微调
    }
}