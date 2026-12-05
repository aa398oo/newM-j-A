package dev.mineport.launcher.crash

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.FileProvider
import dev.mineport.launcher.jvm.JvmLauncher
import dev.mineport.launcher.jvm.StartupTrace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 诊断包：把设备信息、上次启动进度、上次 Java 崩溃与 JVM 版本打成一个文本文件，
 * 经 FileProvider 分享出去。没有 USB / adb 的用户也能把现场发给开发者。
 */
object DiagnosticsExporter {

    suspend fun export(context: Context): Result<File> = withContext(Dispatchers.IO) {
        try {
            val dir = File(context.cacheDir, "diagnostics").apply { mkdirs() }
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
            val file = File(dir, "newM-j-A-diagnostics-$stamp.txt")
            val versionName = runCatching {
                context.packageManager.getPackageInfo(context.packageName, 0).versionName
            }.getOrNull() ?: "?"
            val pageSize = runCatching { JvmLauncher.nativeAbiInfo() }.getOrNull()
            val jvm = runCatching { JvmLauncher.nativeRuntimeVersion() }.getOrNull().orEmpty()

            file.writeText(
                buildString {
                    appendLine("newM-j-A 诊断包")
                    appendLine("时间: " + SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date()))
                    appendLine("包名: " + context.packageName + " / 版本: " + versionName)
                    appendLine(
                        "设备: " + Build.MANUFACTURER + " " + Build.MODEL +
                            " / Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")"
                    )
                    appendLine("ABI: " + Build.SUPPORTED_ABIS.joinToString())
                    appendLine("ABI/页大小: " + (pageSize ?: "?"))
                    appendLine("JVM: " + jvm.ifBlank { "未创建" })
                    appendLine()
                    appendLine("===== 上次启动进度 (startup.txt) =====")
                    appendLine(StartupTrace.read(context) ?: "（无记录）")
                    appendLine()
                    appendLine("===== 上次 Java 崩溃 (last-crash.txt) =====")
                    appendLine(CrashRecorder.read(context) ?: "（无记录）")
                    // 启动计划与主类错误只写在 logcat 里时，没接 adb 的用户拿不到；
                    // 这两段是「为什么没起来」最直接的证据，必须进诊断包。
                    appendLine()
                    appendLine("===== 启动计划 (last-plan.txt) =====")
                    appendLine(readSection(File(context.filesDir, "last-plan.txt"), 6000, keepTail = false))
                    appendLine()
                    appendLine("===== 主类错误 (last-main-error.txt) =====")
                    appendLine(readSection(File(context.filesDir, "last-main-error.txt"), 6000, keepTail = true))
                    appendLine()
                    appendLine("===== Fabric classpath 体检 (last-fabric-check.txt) =====")
                    appendLine(readSection(File(context.filesDir, "last-fabric-check.txt"), 3000, keepTail = false))
                    // 游戏自己写的 latest.log（D173 之后才落得下盘）比我们抓的 stdout 更全：
                    // 它带 log4j 的格式化与 Fabric 的 mod 加载明细。
                    appendLine()
                    appendLine("===== 游戏日志 (latest.log 尾部) =====")
                    appendLine(readNewestGameLog(context))
                }
            )
            Result.success(file)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * 取最近写过的实例日志 files/instances/<dir>/logs/latest.log 的尾部。
     *
     * 按修改时间挑：用户刚启动失败的那个实例的日志最新，正好是现场。
     */
    private fun readNewestGameLog(context: Context): String {
        val newest = File(context.filesDir, "instances")
            .listFiles()
            ?.mapNotNull { dir -> File(dir, "logs/latest.log").takeIf { it.isFile } }
            ?.maxByOrNull { it.lastModified() }
            ?: return "（无记录）"
        return readSection(newest, 20000, keepTail = true)
    }

    /**
     * 读一个小文本文件并限长；读不到时返回占位文字，不让整包失败。
     *
     * [keepTail] 为 true 时保留文件末尾：异常栈的关键信息（Caused by）在最后。
     */
    private fun readSection(file: File, maxChars: Int, keepTail: Boolean): String {
        if (!file.isFile) return "（无记录）"
        val text = runCatching { file.readText() }.getOrNull() ?: return "（读取失败）"
        if (text.length <= maxChars) return text
        val cut = text.length - maxChars
        return if (keepTail) {
            "…（前 " + cut + " 字符已截断）\n" + text.takeLast(maxChars)
        } else {
            text.take(maxChars) + "\n…（后 " + cut + " 字符已截断）"
        }
    }

    /** 用系统分享面板把诊断包发出去。 */
    fun share(context: Context, file: File): Boolean = runCatching {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "newM-j-A 诊断包")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "分享诊断包").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }.getOrDefault(false)
}
