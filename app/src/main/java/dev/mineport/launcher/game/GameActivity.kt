package dev.mineport.launcher.game

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.ViewGroup
import android.view.WindowManager
import android.graphics.Color
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import dev.mineport.launcher.MineportApplication
import dev.mineport.launcher.crash.DiagnosticsExporter
import dev.mineport.launcher.data.GameInstance
import dev.mineport.launcher.data.RenderBackend
import dev.mineport.launcher.input.ActionPad
import dev.mineport.launcher.input.ActionSlot
import dev.mineport.launcher.input.ActionType
import dev.mineport.launcher.input.ActionOverlay
import dev.mineport.launcher.input.PadMode
import dev.mineport.launcher.input.PadPrefs
import dev.mineport.launcher.mod.ModCompat
import dev.mineport.launcher.jvm.JvmLaunchSpec
import dev.mineport.launcher.jvm.JvmLauncher
import dev.mineport.launcher.jvm.JvmStartResult
import dev.mineport.launcher.jvm.RuntimeStager
import dev.mineport.launcher.jvm.StartupTrace
import dev.mineport.launcher.performance.GameOptions
import dev.mineport.launcher.performance.PerfProfile
import dev.mineport.launcher.performance.PerfSampler
import dev.mineport.launcher.performance.PerfTier
import dev.mineport.launcher.render.ShaderOutcome
import dev.mineport.launcher.render.ShaderPolicy
import dev.mineport.launcher.ui.game.BindPickerDialog
import dev.mineport.launcher.ui.theme.MineportTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 游戏窗口。
 *
 * 视图层级：GameHostLayout（根，按矩形分流触摸）
 *            ├── GameSurfaceView（全屏，GL 由 JVM 侧 LWJGL 接管）
 *            └── ComposeView（左下角 220dp 动作轮盘）
 *
 * 触摸只走一条路径：GameHostLayout.dispatchTouchEvent → TouchInjector → nativeSendPointer
 * → critical_send_cursor_pos/mouse_button（FCL 正统输入队列）。反射 enn/eno 仅作兜底。
 */
/** GLFW 的 Esc；MC 的暂停菜单就是它。 */
private const val GLFW_KEY_ESCAPE = 256

class GameActivity : ComponentActivity() {

    companion object {
        private const val EXTRA_INSTANCE_ID = "instance_id"
        private const val TAG = "MineportGame"

        fun intent(context: Context, instanceId: String): Intent =
            Intent(context, GameActivity::class.java).putExtra(EXTRA_INSTANCE_ID, instanceId)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var glView: GameSurfaceView? = null
    private lateinit var instance: GameInstance
    private lateinit var root: GameHostLayout

    /** 自动收起的 1s ticker；onDestroy 必须停掉。 */
    private var idleHandler: android.os.Handler? = null

    private var errorBanner: TextView? = null

    /** 失败横幅的容器：文字 + 「导出诊断包」按钮。 */
    private var errorPanel: android.widget.LinearLayout? = null

    /** 启动阶段的提示层：解包 180MB 运行时 + 建 JVM 要几十秒，这段没有任何字会像卡死。 */
    private var splash: TextView? = null

    /** 角落的 FPS 小字；null 表示还没挂上（或用户没开）。 */
    private var fpsView: TextView? = null

    /** JVM 起来了、画面交给游戏之后才允许把返回键转发成 Esc。 */
    private var gameReady = false

    /**
     * 把失败原因直接画在屏幕上。
     *
     * 真机上用户不会连 adb，`status()` 只写 logcat，等于没提示——黑屏 + 没有任何字，
     * 用户只能以为「坏了」。这里用最简单的 TextView 覆盖层：不依赖 Compose，
     * 也不受 Surface/GL 线程影响。
     */
    /**
     * 右上角 FPS 小字。
     *
     * 数据来自 native 侧对 `eglSwapBuffers` 的符号拦截；拦截没成功时
     * （加载顺序不对）显示「FPS 未统计」而不是假的 0——宁可说不知道。
     */
    private fun startFpsOverlay() {
        if (fpsView != null) return
        val tag = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 11f
            setBackgroundColor(0x99000000.toInt())
            setPadding(16, 6, 16, 6)
            text = "FPS …"
        }
        val lp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.END
        ).apply {
            topMargin = 12
            rightMargin = 12
        }
        (window.decorView as? FrameLayout)?.addView(tag, lp)
        fpsView = tag
        scope.launch {
            while (isActive) {
                val counting = NativeRenderer.nativeIsFpsCounting()
                val fps = NativeRenderer.nativeGetFps()
                tag.text = when {
                    !counting -> "FPS 未统计"
                    fps <= 0 -> "FPS …"
                    else -> "FPS " + fps
                }
                kotlinx.coroutines.delay(1000L)
            }
        }
    }

    private fun showBanner(text: String) {
        runOnUiThread {
            hideSplash()
            val panel = errorPanel ?: android.widget.LinearLayout(this).apply {
                orientation = android.widget.LinearLayout.VERTICAL
                gravity = android.view.Gravity.CENTER
                setBackgroundColor(0xE6000000.toInt())
                setPadding(56, 36, 56, 20)
            }.also { view ->
                val lp = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT
                ).apply { gravity = android.view.Gravity.CENTER }
                root.addView(view, lp)
                errorPanel = view
            }
            val tv = errorBanner ?: TextView(this).apply {
                setTextColor(0xFFFFFFFF.toInt())
                textSize = 15f
                gravity = android.view.Gravity.CENTER
                setTextIsSelectable(true)
                panel.addView(this)
                errorBanner = this
            }
            // 失败时最需要的是「把现场发出去」。设置页那条路要先退回去，进不去游戏的用户
            // 根本走不到；这里直接给按钮，导出 + 系统分享，一步到位。
            if (panel.childCount == 1) {
                panel.addView(android.widget.Button(this).apply {
                    // 显式 this：外层 showBanner(text) 的参数同名，隐式 receiver 会先被参数挡住。
                    this.text = "导出诊断包"
                    setOnClickListener {
                        scope.launch {
                            DiagnosticsExporter.export(this@GameActivity)
                                .onSuccess { file ->
                                    DiagnosticsExporter.share(this@GameActivity, file)
                                    Toast.makeText(this@GameActivity, "已生成：" + file.name, Toast.LENGTH_SHORT).show()
                                }
                                .onFailure { error ->
                                    Toast.makeText(
                                        this@GameActivity,
                                        "导出失败：" + (error.message ?: error),
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                        }
                    }
                })
            }
            tv.text = text
            panel.visibility = android.view.View.VISIBLE
        }
    }

    /** 失败时给一句可操作的下一步，别只丢异常信息。 */
    private fun hintsFor(text: String): String = text + "\n\n" +
        "如果反复失败：把本应用从最近任务里划掉再重开（一个进程只能建一次 JVM）；" +
        "仍然不行就把这段文字连同 files/logs 里的日志发给开发者。"

    /**
     * 启动进度：既要写 logcat，也要让屏幕上有字。
     *
     * 首次启动要解包 assets/runtime（182 MB）再起 JVM，真机上动辄 30–60 秒。
     * 这段时间 Surface 已经占满屏幕但还没人画，用户看到的就是纯黑。
     */
    private fun showSplash(text: String) {
        runOnUiThread {
            val tv = splash ?: TextView(this).apply {
                setTextColor(0xFFFFFFFF.toInt())
                textSize = 16f
                setPadding(64, 40, 64, 40)
                setBackgroundColor(0xFF0E1116.toInt())
                gravity = android.view.Gravity.CENTER
            }.also { view ->
                root.addView(
                    view,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    )
                )
                splash = view
            }
            tv.text = text
            tv.visibility = android.view.View.VISIBLE
        }
    }

    private fun hideSplash() {
        runOnUiThread {
            splash?.let { view ->
                (view.parent as? android.view.ViewGroup)?.removeView(view)
            }
            splash = null
        }
    }

    private fun status(text: String) {
        Log.i(TAG, text)
        showSplash(text)
    }

    /** 轮盘按下过、还没抬起的动作，避免重复 press/release。 */
    private val heldWheel = HashSet<ActionSlot>()

    /** 轮盘当前高亮的扇区；触摸命中由 GameHostLayout 按 pointer 手动判定后回调这里。 */
    private var wheelActive by mutableStateOf<ActionSlot?>(null)

    /**
     * 轮盘动作下发。
     *
     * KEY 走 `nativeSendKey`（critical_send_key）；
     * MOUSE_LEFT/ MOUSE_RIGHT 走 `nativeSendMouseButton`（critical_send_mouse_button，
     * 只发按键不动光标——光标已经被视角触摸挪到该在的位置）。
     */
    private fun handleWheel(slot: ActionSlot, down: Boolean) {
        if (down) {
            if (!heldWheel.add(slot)) return
            when (slot.type) {
                ActionType.KEY -> NativeRenderer.nativeSendKey(slot.code, NativeRenderer.KEY_PRESS)
                ActionType.MOUSE_LEFT ->
                    NativeRenderer.nativeSendMouseButton(NativeRenderer.MOUSE_LEFT, NativeRenderer.KEY_PRESS)
                ActionType.MOUSE_RIGHT ->
                    NativeRenderer.nativeSendMouseButton(NativeRenderer.MOUSE_RIGHT, NativeRenderer.KEY_PRESS)
            }
            Log.i(TAG, "wheel press " + slot.label)
        } else if (heldWheel.remove(slot)) {
            when (slot.type) {
                ActionType.KEY -> NativeRenderer.nativeSendKey(slot.code, NativeRenderer.KEY_RELEASE)
                ActionType.MOUSE_LEFT ->
                    NativeRenderer.nativeSendMouseButton(NativeRenderer.MOUSE_LEFT, NativeRenderer.KEY_RELEASE)
                ActionType.MOUSE_RIGHT ->
                    NativeRenderer.nativeSendMouseButton(NativeRenderer.MOUSE_RIGHT, NativeRenderer.KEY_RELEASE)
            }
            Log.i(TAG, "wheel release " + slot.label)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        val app = application as MineportApplication
        val id = intent.getStringExtra(EXTRA_INSTANCE_ID)
        val found = app.container.instanceStore.instances.value.firstOrNull { it.id == id }
        Log.i(
            TAG,
            "launch request: id=" + id + " -> " + (found?.name ?: "<未找到>") +
                " loader=" + (found?.loaderVersion ?: "-") +
                " version=" + (found?.minecraftVersion ?: "-") +
                " 现有实例=" + app.container.instanceStore.instances.value.joinToString(",") { it.name }
        )
        if (found == null) {
            finish()
            return
        }
        instance = found

        // 根容器按矩形分流：轮盘区交给 Compose，其余全部给游戏。
        // 之前用 root.setOnTouchListener 的做法会被兄弟 View / Compose 覆盖层抢先消费者，
        // 真手指事件因此到不了 JNI（adb 注入路径不同，所以会误判成可用）。
        val host = GameHostLayout(this)
        root = host
        val shaderPlan = ShaderPolicy.plan(app.container.deviceProfile, instance.wantShaders)
        val surface = GameSurfaceView(this, if (shaderPlan.outcome == ShaderOutcome.ZINK) 3 else 2)
        glView = surface
        host.gameView = surface
        host.addView(
            surface,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        // 输入偏好：轮盘位置/展开态/8 槽绑定都落盘（SharedPreferences + filesDir/action-pad.json）。
        val prefs = PadPrefs(this)

        // 动作轮盘逻辑：8 槽来自 Prefs（首次运行是默认绑定）；命中由 host 按 pointer 计算
        // （带角度滞回），按下/抬起经 handleWheel 转到 nativeSendKey / nativeSendMouseButton。
        // 必须在绘制层之前建好——收起态/展开态画哪个由 actionPad.expanded 决定。
        val actionPad = ActionPad(
            slots = prefs.loadSlots(),
            onSlot = { slot, down -> handleWheel(slot, down) },
            initiallyExpanded = prefs.actionPadExpanded,
        )
        // 编辑模式改绑 / 展开收起都立刻落盘，下次进游戏原样恢复。
        actionPad.onBindingsChange = { prefs.saveSlots(it) }
        actionPad.onExpandedChange = { prefs.actionPadExpanded = it }
        host.actionPad = actionPad

        // 编辑态点某个扇区 -> 弹改键面板（31 个候选，比循环切换直观）。
        var pickSlot by mutableStateOf(-1)
        host.onSlotEdit = { index -> pickSlot = index }

        // 动作按键层：**全屏** ComposeView，纯展示不消费触摸。触摸命中由 host 按 pointer
        // 手动判定（见 GameHostLayout），这样「一指转视角、一指按按键」能同时成立。
        // 借鉴 FCL 之后按键位置改存屏幕千分比，一个 220dp 的容器装不下「拖到屏幕角落」，
        // 所以这里铺满全屏；收起态的小球也画在里面，圆心由 host 算好回调过来。
        val density = resources.displayMetrics.density
        val padCenter = mutableStateOf(androidx.compose.ui.geometry.Offset.Zero)
        val wheel = ComposeView(this).apply {
            setContent {
                MineportTheme {
                    val c = padCenter.value
                    if (c != androidx.compose.ui.geometry.Offset.Zero) {
                        ActionOverlay(
                            pad = actionPad,
                            ballX = c.x,
                            ballY = c.y,
                        )
                    }
                    if (pickSlot in actionPad.slots.indices) {
                        BindPickerDialog(
                            slotIndex = pickSlot,
                            current = actionPad.slots[pickSlot],
                            onPick = { picked ->
                                actionPad.bind(pickSlot, picked)
                                pickSlot = -1
                            },
                            onDismiss = { pickSlot = -1 }
                        )
                    }
                }
            }
        }
        host.onWheelAction = { action, down ->
            handleWheel(action, down)
            wheelActive = if (down) action else null
        }
        host.addView(
            wheel,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )
        host.wheelView = wheel
        // 按键层整体透明度跟 Prefs 走（和摇杆各自独立）。
        wheel.alpha = prefs.actionPadAlpha
        host.onPadCenterChanged = { x, y ->
            padCenter.value = androidx.compose.ui.geometry.Offset(x, y)
        }
        // 个性化页的「轮盘大小」控制展开范围（环形半径），单个按键直径固定 66dp；
        // 编辑态拖过位置的按键各自带 sizePermille，会覆盖这个默认值。
        actionPad.ringRadiusPx = prefs.actionPadSizeDp * density * 0.5f
        actionPad.defaultButtonPx = 66f * density
        // 位置存归一化坐标（默认左下角）；圆心由 host 在 onSizeChanged 里按可用区域算，
        // 换分辨率/旋转/分屏都不会跑到屏幕外。
        host.setPadPosition(prefs.actionPadBallX, prefs.actionPadBallY)
        // 收起态把小球拖到边上松手 -> 吸附左右边并写回 Prefs，下次进游戏还在那儿。
        host.onPadMoved = { nx, ny -> prefs.actionPadBallX = nx; prefs.actionPadBallY = ny }

        // 左侧浮动摇杆（UX-21）：左半屏任意位置按下出现基座，拖动控向，松手消失。
        // 半径来自 Prefs（默认 140dp，96–220dp），死区由 MovePad 内部按 15% 处理。
        val moveRadius = prefs.movePadSizeDp * density
        val movePad = dev.mineport.launcher.input.MovePad(moveRadius) { key, pressed ->
            NativeRenderer.nativeSendKey(
                key,
                if (pressed) NativeRenderer.KEY_PRESS else NativeRenderer.KEY_RELEASE,
            )
        }
        host.movePad = movePad

        // 4 秒无操作自动收起（按住槽位/手指还搭在轮盘上时不收，见 ActionPad.autoCollapseIfIdle）。
        // 玩家在个性化里关掉 autoCollapse 后这里就不跑了。
        idleHandler = android.os.Handler(android.os.Looper.getMainLooper())
        val idleTick = object : Runnable {
            override fun run() {
                if (prefs.actionPadAutoCollapse) actionPad.autoCollapseIfIdle()
                idleHandler?.postDelayed(this, 1000L)
            }
        }
        idleHandler?.postDelayed(idleTick, 1000L)

        // 摇杆绘制层：铺满全屏的透明 ComposeView，只画基座与摇杆头，不消费触摸。
        val padOverlay = ComposeView(this).apply {
            setContent {
                dev.mineport.launcher.ui.game.MovePadOverlay(
                    pad = movePad,
                    baseRadiusPx = moveRadius,
                    alpha = prefs.movePadAlpha,
                )
            }
        }
        host.addView(
            padOverlay,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )
        setContentView(host)
        // 返回键不能直接 finish：MC 的退出流程要写世界存档，杀进程会丢进度。
        // 游戏跑起来之后把返回键转成 Esc，让它自己弹暂停菜单。
        onBackPressedDispatcher.addCallback(this) {
            if (gameReady) {
                NativeRenderer.nativeSendKey(GLFW_KEY_ESCAPE, NativeRenderer.KEY_PRESS)
                NativeRenderer.nativeSendKey(GLFW_KEY_ESCAPE, NativeRenderer.KEY_RELEASE)
                Toast.makeText(this@GameActivity, "已按 Esc，游戏里选「保存并退出」才会真正退出", Toast.LENGTH_SHORT).show()
            } else {
                finish()
            }
        }

        // 先把窗口像素尺寸同步给 GLFW/CallbackBridge：Android 上 Surface 尺寸就是
        // 窗口尺寸，但 libpojavexec 的窗口字段默认是 0，主菜单会因此点不动。
        val metrics = resources.displayMetrics
        NativeRenderer.nativeSetScreenSize(metrics.widthPixels, metrics.heightPixels)

        scope.launch {
            app.container.instanceStore.markPlayed(instance.id)
            StartupTrace.begin(this@GameActivity)
            startJvm(app)
        }
    }

    private suspend fun startJvm(app: MineportApplication) {
        // 性能基线：游戏进程同时采 Java/native 堆、线程数、CPU 占用，写 files/perf-game.log。
        PerfSampler.start(this, "game")
        val runtimeRoot = File(filesDir, "runtime")
        status("准备运行时…")
        StartupTrace.mark(this, "runtime-staging")

        val staged = withContext(Dispatchers.IO) { RuntimeStager.ensure(this@GameActivity, runtimeRoot) }
        StartupTrace.mark(this, "runtime-staged:" + staged.copied)
        val runtimeState = RuntimeStager.inspect(runtimeRoot)
        status(
            if (staged.skipped) "运行时已就绪（跳过解包）"
            else "运行时已解包 " + staged.copied + " 个文件（" + staged.bytes / (1024 * 1024) + " MB）"
        )

        if (!runtimeState.libjvmPresent && JvmLauncher.resolveLibjvm(this, runtimeRoot) == null) {
            StartupTrace.mark(this, "missing-libjvm")
            status("缺少 JVM：未找到 libjvm.so（" + runtimeRoot.absolutePath + "）")
            return
        }
        if (!runtimeState.modulePresent) {
            StartupTrace.mark(this, "missing-modules")
            status("运行时缺少 lib/modules：JVM 能创建但找不到 java.base。")
            return
        }

        status("准备启动参数…")
        StartupTrace.mark(this, "plan-start")
        val profile = app.container.deviceProfile
        val gameDir = File(filesDir, "instances/" + instance.gameDirName).apply { mkdirs() }
        val assetsDir = File(filesDir, "assets").apply { mkdirs() }

        // 装了加载器就用加载器 profile 当 versionId（Fabric 自包含版本只有 profile id）。
        val launchVersionId = instance.loaderVersion
            ?.takeIf { instance.loader != dev.mineport.launcher.data.Loader.VANILLA }
            ?: instance.minecraftVersion
        val versionId = launchVersionId
        val planResult = MinecraftLauncher.prepare(
            rootDir = filesDir,
            versionId = versionId,
            playerName = instance.playerName,
            gameDir = gameDir,
            assetsDir = assetsDir,
            nativesDir = File(runtimeRoot, "natives"),
            account = app.container.accountStore.current
        )
        val plan = planResult.getOrNull()
        if (plan == null) {
            StartupTrace.mark(this, "plan-missing")
            val why = hintsFor(
                "未安装 " + versionId + "，或版本文件不完整：" +
                    (planResult.exceptionOrNull()?.message ?: "")
            )
            status(why)
            showBanner(why)
            return
        }

        val classPath = buildList {
            addAll(plan.classPath)
            // FCLCore 由 CI 构建后放进 assets/runtime，RuntimeStager 会解到 filesDir/runtime。
            listOf(
                File(filesDir, "FCLCore.jar"),
                File(runtimeRoot, "FCLCore.jar")
            ).firstOrNull { it.isFile }?.let { add(it) }
        }

        // Fabric 的 classpath 缺库时 JVM 只会报「找不到主类 KnotClient」，黑屏而且没线索。
        // 起 JVM 之前先扫一遍关键 entry，缺什么直接在错误页写清楚。
        if (instance.loader == dev.mineport.launcher.data.Loader.FABRIC) {
            val fabricProblem = withContext(Dispatchers.IO) {
                MinecraftLauncher.checkFabricClasspath(classPath)?.also { problem ->
                    // 缺库清单也落盘：没有 adb 的用户靠「导出诊断包」就能把现场发出来。
                    runCatching { File(filesDir, "last-fabric-check.txt").writeText(problem) }
                }
            }
            if (fabricProblem != null) {
                StartupTrace.mark(this, "fabric-classpath-missing")
                val why = hintsFor(fabricProblem)
                status(why)
                showBanner(why)
                return
            }
            withContext(Dispatchers.IO) {
                runCatching { File(filesDir, "last-fabric-check.txt").delete() }
            }
            Log.i(TAG, "Fabric classpath 体检通过：KnotClient / intermediary / sponge-mixin / ASM 都在")
        }

        val shaderPlan = ShaderPolicy.plan(profile, instance.wantShaders)

        // 性能档位：user 在实例设置里选过就照它，否则按设备画像推。
        // 这里只写 options.txt 的九个键，不碰按键绑定 / 资源包列表 / 光影设置。
        val explicitTier = PerfTier.entries.firstOrNull { it.name.equals(instance.perfTier, ignoreCase = true) }
        val perf = if (explicitTier == null) {
            PerfProfile.recommend(profile, instance.wantShaders)
        } else {
            PerfProfile.of(explicitTier, profile)
        }
        runCatching {
            val optionsFile = File(gameDir, "options.txt")
            val existing = if (optionsFile.isFile) optionsFile.readText() else null
            optionsFile.writeText(GameOptions.merge(existing, perf.optionMap()))
            Log.i(TAG, "options.txt: tier=" + perf.tier.label + " renderDistance=" + perf.renderDistance +
                " maxFps=" + perf.maxFps + " gc=" + perf.gc)
        }.onFailure { Log.w(TAG, "写 options.txt 失败", it) }

        val backend = when {
            instance.renderBackend == RenderBackend.GL33 -> "gl33"
            shaderPlan.outcome == ShaderOutcome.ZINK -> "zink"
            else -> "gl4es"
        }
        // Sodium / Iris 这一类要 GL 3.3 core，GL4ES 只到 2.1：真进去了就是黑屏，
        // 用户只会以为「启动器坏了」。启动前扫一遍 mods/，命中就直接停下把名字列出来，
        // 这是 M2「失败时提示该模组需要 GL 3.3 而不是黑屏」的落地。直通层/ zink 不拦。
        // 原版不加载 mods/，扫了只会误报，所以只看带加载器的实例。
        val modded = instance.loader != dev.mineport.launcher.data.Loader.VANILLA
        if (modded && backend == "gl4es") {
            val gl33 = withContext(Dispatchers.IO) { ModCompat.gl33Mods(File(gameDir, "mods")) }
            if (gl33.isNotEmpty()) {
                StartupTrace.mark(this, "gl33-mod-blocked:" + gl33.size)
                val text = "检测到需要 OpenGL 3.3 的模组：" + gl33.joinToString("、") +
                    "\n\n当前渲染后端 " + backend + " 只提供 GL 2.1，带着它启动会黑屏或进世界崩溃。" +
                    "请先在「版本 → 模组」里移除，或在实例设置里把渲染后端切到直通层（GL 3.3）再试。"
                status(text.replace("\n", " "))
                showBanner(text)
                return
            }
        }

        // 分辨率：用户手动设了就用他的；否则按档位缩放（SMOOTH 0.75，像素数 -44%）。
        // 取偶数：部分驱动对奇数宽高的 framebuffer 会报 GL_INVALID_VALUE。
        val scale = perf.resolutionScale
        val width = if (instance.resolutionWidth > 0) {
            instance.resolutionWidth
        } else {
            ((1280 * scale).toInt()) and -2
        }
        val height = if (instance.resolutionHeight > 0) {
            instance.resolutionHeight
        } else {
            ((720 * scale).toInt()) and -2
        }

        val spec = JvmLaunchSpec(
            instanceId = instance.id,
            gameDir = gameDir,
            assetsDir = assetsDir,
            version = launchVersionId,
            width = width,
            height = height,
            username = instance.playerName,
            backend = backend,
            shaders = instance.wantShaders,
            memoryMB = instance.memoryMB,
            codeCacheMB = 256,
            runtimeRoot = runtimeRoot,
            classPath = classPath,
            useCacio = instance.useCacio,
            // Forge 的 module path / add-opens 只能在这时候给：JVM 一旦创建就改不了。
            extraJvmArgs = plan.jvmArgs,
            gc = perf.gc
        )
        StartupTrace.mark(this, "plan-ok:" + plan.classPath.size + " jars")
        StartupTrace.mark(this, "jvm-creating")

        val result = withContext(Dispatchers.IO) { JvmLauncher.start(this@GameActivity, spec) }
        when (result) {
            is JvmStartResult.Ready -> {
                // 画面交给游戏之前把提示层撤掉；先留 2.5 秒，避免 Nexus 一生效就闪一下黑屏。
                scope.launch {
                    kotlinx.coroutines.delay(2500L)
                    hideSplash()
                }
                StartupTrace.mark(this, "jvm-ready:" + result.javaVersion)
                gameReady = true
                startFpsOverlay()
                // JVM 创建后 FCL 的窗口桥才在本进程里可用，补一次 Surface 挂载。
                BridgeWindow.attach(glView?.holder?.surface)
                // 尺寸不再用 displayMetrics 覆盖：Surface 的 surfaceChanged 已经在
                // GameSurfaceView 里调 nativeResize，native 侧会把真实尺寸同步给
                // GLFW/CallbackBridge（之前两条路各写一份，横竖屏切换后点击会偏移）。
                withContext(Dispatchers.IO) {
                    val libDir = applicationInfo.nativeLibraryDir ?: ""
                    // 注意：这里**不能**再调 JvmLauncher.runMainClass 跑任何探针类。
                    // nativeRunMainClass 只允许消费一次 main（g_mainConsumed 原子门），
                    // 早先这里跑 dev.mineport.probe.Boot 会把这次机会用光，
                    // 导致真正的 MC main 直接返回 -4、黑屏。
                    if (JvmLauncher.nativeInitializeHooks(libDir, File(filesDir, "runtime/lib").absolutePath)) {
                        status("FCL hooks 已初始化")
                    } else {
                        status("initializeHooks 失败：" + JvmLauncher.lastError())
                    }
                }
                // 诊断探针：在 MC main 之前把 GLFW 初始化结果写到 filesDir/probe.txt。
                // 默认**不跑**——探针自己会调 glfwInit，FCL 的 glfwInit 有「已初始化就返回」
                // 的短路，先跑探针会让 MC 复用一个还没绑 Surface 的窗口。真机要诊断时：
                //   adb shell run-as dev.mineport.launcher touch files/enable-probe
                val probeOut = File(filesDir, "probe.txt")
                val probeEnabled = File(filesDir, "enable-probe").exists()
                val dm = resources.displayMetrics
                if (probeEnabled) {
                    withContext(Dispatchers.IO) {
                        runCatching {
                            JvmLauncher.runMainClass(
                                "dev.mineport.probe.GlfwProbe",
                                arrayOf(
                                    probeOut.absolutePath,
                                    dm.widthPixels.toString(),
                                    dm.heightPixels.toString()
                                )
                            )
                        }.onFailure { status("探针执行失败：" + it.message) }
                    }
                }
                status("JVM 已创建：OpenJDK " + result.javaVersion + "，启动 " + plan.mainClass)
                StartupTrace.mark(this, "main-invoking:" + plan.mainClass)
                val errorFile = File(filesDir, "last-main-error.txt")
                val exit = withContext(Dispatchers.IO) {
                    JvmLauncher.runMainClass(
                        plan.mainClass,
                        plan.gameArgs.toTypedArray(),
                        errorFile.absolutePath
                    )
                }
                StartupTrace.mark(this, "main-exit=" + exit)
                if (exit == -4) {
                    // -4 有两种来源：main 调用次数超限，或 main 自己抛了异常。
                    // 后者最常见（缺 --add-opens、缺库），必须把 lastError 带出来，
                    // 否则用户只会看到「JVM 不能复用」这种误导文案。
                    val detail = JvmLauncher.lastError().ifBlank { "main 抛出异常（详情见 logcat 的 MineportJNI）" }
                    val why = hintsFor("游戏启动失败：" + detail)
                    status(why)
                    showBanner(why)
                } else if (exit != 0) {
                    val why = hintsFor("游戏启动失败（code=" + exit + "）：" + JvmLauncher.lastError())
                    status(why)
                    showBanner(why)
                } else {
                    status("游戏已退出")
                }
            }
            is JvmStartResult.Failed -> {
                StartupTrace.mark(this, "jvm-failed:" + result.message)
                val why = hintsFor("启动失败：" + result.message)
                status(why)
                showBanner(why)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        glView?.onResume()
    }

    override fun onPause() {
        glView?.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        // 自动收起的 1s ticker 必须停：它会一直持有 Activity 与 ActionPad。
        idleHandler?.removeCallbacksAndMessages(null)
        idleHandler = null
        scope.cancel()
        PerfSampler.stop()
        JvmLauncher.stop()
        glView?.onDestroy()
        super.onDestroy()
    }
}
