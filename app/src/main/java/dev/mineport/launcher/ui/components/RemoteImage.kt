package dev.mineport.launcher.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.mineport.launcher.download.Http
import dev.mineport.launcher.ui.motion.LocalAnimationsEnabled
import dev.mineport.launcher.ui.motion.Motion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/**
 * 远程图片缓存（Modrinth 的图标/截图）。
 *
 * 项目只有 Compose 标准栈，没有图片库，所以这里自己做三层：
 * 1. 内存 [LruCache]，按像素字节数计费（不是按张数——一张 720p 截图顶几百个图标）；
 * 2. 磁盘缓存放在 cacheDir/images，重启后仍在，省流量；
 * 3. 网络走 [Http.getBytes]，失败静默返回 null 由调用方画占位。
 *
 * 解码时按请求宽度做 inSampleSize：列表里 24dp 的图标不解 1024px 的原图，
 * 否则滚动 20 张就把堆吃出 OOM。
 */
object RemoteImages {

    private const val DISK_DIR = "images"

    private val memory: LruCache<String, Bitmap> = object : LruCache<String, Bitmap>(maxBytes()) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    private fun maxBytes(): Int {
        // 1/8 堆上限、最多 32MB：再多会把游戏启动需要的堆挤掉（切换回游戏时 OOM 很难归因）。
        val budget = Runtime.getRuntime().maxMemory() / 8
        return budget.coerceAtMost(32L * 1024 * 1024).toInt().coerceAtLeast(4 * 1024 * 1024)
    }

    private fun key(url: String, width: Int): String = width.toString() + "|" + url

    /** 同步命中（首帧直接画出来，不闪一下占位色）。 */
    fun peek(url: String?, width: Int): Bitmap? {
        if (url.isNullOrBlank()) return null
        return memory.get(key(url, width))
    }

    suspend fun load(context: Context, url: String, width: Int): Bitmap? {
        if (url.isBlank()) return null
        memory.get(key(url, width))?.let { return it }
        return withContext(Dispatchers.IO) {
            val disk = diskFile(context, url, width)
            val bytes = if (disk.isFile) {
                runCatching { disk.readBytes() }.getOrNull()
            } else {
                Http.getBytes(url)?.also { raw ->
                    runCatching {
                        disk.parentFile?.mkdirs()
                        disk.writeBytes(raw)
                    }
                }
            } ?: return@withContext null
            val bitmap = decode(bytes, width) ?: return@withContext null
            memory.put(key(url, width), bitmap)
            bitmap
        }
    }

    private fun decode(bytes: ByteArray, width: Int): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        // 只缩不放：原图比目标还小就按原图解。
        while (bounds.outWidth > 0 && bounds.outWidth / (sample * 2) >= width) sample *= 2
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }.getOrNull()

    private fun diskFile(context: Context, url: String, width: Int): File {
        val dir = File(context.cacheDir, DISK_DIR)
        return File(dir, width.toString() + "-" + sha1(url).take(24) + ".img")
    }

    private fun sha1(text: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(text.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }

    /** 占位色：同一张图每次都是同一个色，列表不会「花」成随机噪声。 */
    fun softTint(url: String?): Color {
        if (url.isNullOrBlank()) return Color(0xFFE8EEF8)
        val hue = (url.hashCode() and 0x7FFFFFFF) % 360
        return Color.hsl(hue.toFloat(), 0.32f, 0.93f)
    }
}

/**
 * 远程图片。[widthHint] 是解码目标宽度（px），不是控件宽度——它决定采样率，
 * 图标传 96，卡片封面传 640，详情页大图传 1080。
 */
@Composable
fun RemoteImage(
    url: String?,
    modifier: Modifier = Modifier,
    widthHint: Int = 512,
    contentScale: ContentScale = ContentScale.Crop,
    placeholderColor: Color = RemoteImages.softTint(url),
    fallback: (@Composable () -> Unit)? = null
) {
    val context = LocalContext.current
    val animations = LocalAnimationsEnabled.current
    var bitmap by remember(url, widthHint) { mutableStateOf(RemoteImages.peek(url, widthHint)) }
    var failed by remember(url, widthHint) { mutableStateOf(false) }

    LaunchedEffect(url, widthHint) {
        if (bitmap != null) return@LaunchedEffect
        if (url.isNullOrBlank()) {
            failed = true
            return@LaunchedEffect
        }
        val loaded = RemoteImages.load(context, url, widthHint)
        if (loaded != null) bitmap = loaded else failed = true
    }

    val alpha by animateFloatAsState(
        targetValue = if (bitmap != null) 1f else 0f,
        animationSpec = if (animations) Motion.Small else tween(0),
        label = "imageFade"
    )

    Box(
        modifier = modifier.background(placeholderColor),
        contentAlignment = Alignment.Center
    ) {
        val shown = bitmap
        if (shown != null) {
            Image(
                bitmap = shown.asImageBitmap(),
                contentDescription = null,
                contentScale = contentScale,
                modifier = Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha }
            )
        } else if (failed && fallback != null) {
            fallback()
        }
    }
}

/** 圆角小图标：常与 [RemoteImage] 搭配（列表卡片左侧 40–56dp）。 */
@Composable
fun RemoteIcon(
    url: String?,
    size: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier,
    corner: androidx.compose.ui.unit.Dp = 12.dp
) {
    RemoteImage(
        url = url,
        modifier = modifier
            .size(size)
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(corner)),
        widthHint = 128,
        fallback = {
            Box(
                Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                androidx.compose.material3.Text(
                    text = "?",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.titleSmall
                )
            }
        }
    )
}