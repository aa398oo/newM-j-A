package dev.mineport.launcher.ui.instances

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import dev.mineport.launcher.ui.components.EmptyState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.unit.dp
import dev.mineport.launcher.ui.components.PageHeader
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mineport.launcher.AppContainer
import dev.mineport.launcher.MineportApplication
import dev.mineport.launcher.data.GameInstance
import dev.mineport.launcher.data.InstanceHealth
import dev.mineport.launcher.data.Loader
import dev.mineport.launcher.performance.PerfTier
import dev.mineport.launcher.data.RenderBackend
import dev.mineport.launcher.data.javaMajorFor
import dev.mineport.launcher.game.GameActivity
import dev.mineport.launcher.install.FabricLoaderInstaller
import dev.mineport.launcher.install.QuiltLoaderInstaller
import dev.mineport.launcher.install.VersionImporter
import dev.mineport.launcher.install.ZipVersionImporter
import dev.mineport.launcher.share.ShareConfig
import dev.mineport.launcher.share.ShortCode
import dev.mineport.launcher.render.ShaderInstaller
import dev.mineport.launcher.ui.mods.ModsDialog
import dev.mineport.launcher.ui.motion.pressScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InstancesScreen(container: AppContainer, onBack: (() -> Unit)? = null) {
    val instances by container.instanceStore.instances.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var showCreate by remember { mutableStateOf(false) }
    var showImport by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<GameInstance?>(null) }
    var modsFor by remember { mutableStateOf<GameInstance?>(null) }
    var pendingDelete by remember { mutableStateOf<GameInstance?>(null) }
    // 启动前自检：缺文件时在卡片上挂一个红点，点开说明缺什么。
    // 只随实例列表变化算一次（5 项 stat，不做全量校验）。
    val healthById = remember(instances, context) {
        instances.associate { it.id to InstanceHealth.check(context.filesDir, it) }
    }
    var healthFor by remember { mutableStateOf<GameInstance?>(null) }
    // 「同时删游戏目录」跟着对话框走，取消/关闭都要复位，否则下次默认勾着。
    var deleteFiles by remember { mutableStateOf(false) }
    // 导入桌面端已装好的版本目录（Forge/NeoForge/整合包），复制进私有 versions/。
    val importVersionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    VersionImporter.import(context, uri, File(context.filesDir, "versions"))
                }
                result.onSuccess { id ->
                    container.instanceStore.upsert(
                        GameInstance(
                            name = "导入 " + id,
                            minecraftVersion = id,
                            javaVersion = javaMajorFor(id)
                        )
                    )
                    Toast.makeText(context, "已导入版本 $id", Toast.LENGTH_LONG).show()
                }.onFailure {
                    Toast.makeText(context, "导入失败：" + (it.message ?: "未知错误"), Toast.LENGTH_LONG).show()
                }
            }
        }
    }
    // 从标准整合包 zip（versions/<id>/<id>.json）导入版本目录。
    val importZipLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    ZipVersionImporter.import(
                        context,
                        uri,
                        File(context.filesDir, "versions"),
                        context.cacheDir
                    )
                }
                result.onSuccess { id ->
                    container.instanceStore.upsert(
                        GameInstance(
                            name = "导入 " + id,
                            minecraftVersion = id,
                            javaVersion = javaMajorFor(id)
                        )
                    )
                    Toast.makeText(context, "已导入版本 $id", Toast.LENGTH_LONG).show()
                }.onFailure {
                    Toast.makeText(context, "导入失败：" + (it.message ?: "未知错误"), Toast.LENGTH_LONG).show()
                }
            }
        }
    }
    val fabSource = remember { MutableInteractionSource() }

    Scaffold(
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showCreate = true },
                modifier = Modifier.pressScale(fabSource),
                interactionSource = fabSource
            ) {
                Icon(Icons.Filled.Add, contentDescription = "新建版本")
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            PageHeader(
                title = "版本",
                leading = if (onBack == null) {
                    null
                } else {
                    // 从首页/更多页进来的子页面，给一个明确的返回；作为 tab 时（onBack=null）不显示。
                    { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回") } }
                },
                actions = {
                    TextButton(onClick = { importVersionLauncher.launch(null) }) { Text("导入目录") }
                    TextButton(onClick = { importZipLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) }) {
                        Text("导入 zip")
                    }
                    TextButton(onClick = { showImport = true }) { Text("短码导入") }
                }
            )
            LazyColumn(
                modifier = Modifier.weight(1f).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
            if (instances.isEmpty()) {
                item {
                    EmptyState(
                        icon = Icons.Filled.Add,
                        title = "还没有版本",
                        hint = "每个版本是一份独立的游戏目录：版本、加载器、模组互不干扰。\n先在「下载」里装一个版本，或用右下角 + 手动新建。"
                    )
                }
            }
            items(instances, key = { it.id }) { instance ->
                // 每张卡一个 interactionSource：点任何位置（含齿轮/启动以外的区域）都有回弹，
                // 列表滚动时不会互相干扰。
                val cardSource = remember { MutableInteractionSource() }
                Card(
                    modifier = Modifier.fillMaxWidth().animateItem()
                        .pressScale(cardSource)
                        .clickable(interactionSource = cardSource, indication = null) { editing = instance }
                ) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 12.dp).fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            // 两行而不是三行：横屏一屏能多露一条，且「内存/Java/时间」
                            // 这类元信息并进第二行当后缀就够了。
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    instance.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                val problems: List<InstanceHealth.Item> =
                                    healthById[instance.id]?.filter { !it.ok }.orEmpty()
                                if (problems.isNotEmpty()) {
                                    Spacer(Modifier.width(6.dp))
                                    Icon(
                                        Icons.Filled.ErrorOutline,
                                        contentDescription = "缺少 " + problems.size + " 项文件",
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(15.dp).clickable { healthFor = instance }
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                // 玩过的才显示时间：从没玩过的版本写「未玩过」只是噪音。
                                if (instance.lastPlayedEpochMs > 0L) {
                                    Text(
                                        relativeTime(instance.lastPlayedEpochMs),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(
                                instance.subtitle + " · " + instance.renderBackend.displayName +
                                    " · " + instance.memoryMB + " MB",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        // 设置按钮做成显式入口：原来只有「点卡片中间」能开，
                        // 用户根本猜不到；齿轮是所有人都会试的地方。
                        IconButton(onClick = { editing = instance }) {
                            Icon(Icons.Filled.Settings, contentDescription = "设置 " + instance.name)
                        }
                        IconButton(onClick = { context.startActivity(GameActivity.intent(context, instance.id)) }) {
                            // 无障碍 + 自动化都要能区分「启动哪一个」：多了名字，uiautomator 就能按名字点。
                            Icon(Icons.Filled.PlayArrow, contentDescription = "启动 " + instance.name)
                        }
                        IconButton(onClick = { pendingDelete = instance }) {
                            Icon(Icons.Filled.Delete, contentDescription = "删除")
                        }
                    }
                }
            }
        }
        }
    }

    if (showCreate) {
        CreateInstanceDialog(
            suggestedMemory = container.deviceProfile.recommendedMemoryMB,
            onDismiss = { showCreate = false },
            onCreate = { instance ->
                scope.launch { container.instanceStore.upsert(instance) }
                showCreate = false
            }
        )
    }

    if (showImport) {
        ImportCodeDialog(
            lookup = { code -> container.shareStore.load(code) },
            onDismiss = { showImport = false },
            onImport = { code, config ->
                scope.launch {
                    container.instanceStore.upsert(
                        GameInstance(
                            name = "来自短码 " + code,
                            minecraftVersion = config.version,
                            loader = loaderOf(config.loader),
                            loaderVersion = config.loaderVersion,
                            javaVersion = javaMajorFor(config.version),
                            memoryMB = config.memoryMB,
                            renderBackend = backendOf(config.backend)
                        )
                    )
                }
                showImport = false
            }
        )
    }

    pendingDelete?.let { instance ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null; deleteFiles = false },
            title = { Text("删除版本") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("确定删除「" + instance.name + "」？")
                    Text(
                        "默认只删版本配置，游戏目录（" + instance.gameDirName + "）里的存档、模组、光影都会保留。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { deleteFiles = !deleteFiles }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked = deleteFiles, onCheckedChange = { deleteFiles = it })
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "同时删除游戏目录（存档也会没，不可恢复）",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (deleteFiles) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    scope.launch { container.instanceStore.delete(instance.id, deleteFiles) }
                    pendingDelete = null
                    deleteFiles = false
                }) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null; deleteFiles = false }) { Text("取消") }
            }
        )
    }

    healthFor?.let { instance ->
        AlertDialog(
            onDismissRequest = { healthFor = null },
            title = { Text("这个版本不完整") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "缺下面这些文件，启动会失败（或进去是紫黑方块）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    healthById[instance.id]?.filter { !it.ok }?.forEach { item ->
                        Text(
                            "· " + item.label + "：" + item.detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = { Button(onClick = { healthFor = null }) { Text("知道了") } }
        )
    }

    editing?.let { instance ->
        InstanceSettingsDialog(
            instance = instance,
            onDismiss = { editing = null },
            onSave = { updated ->
                scope.launch { container.instanceStore.upsert(updated) }
                editing = null
            },
            onOpenMods = { target ->
                editing = null
                modsFor = target
            },
            onGenerateShareCode = { loader, memory, backend ->
                container.shareStore.create(
                    ShareConfig(
                        version = instance.minecraftVersion,
                        loader = loader.name.lowercase(Locale.US),
                        loaderVersion = instance.loaderVersion,
                        memoryMB = memory,
                        backend = backend.name.lowercase(Locale.US)
                    )
                )
            }
        )
    }

    modsFor?.let { instance ->
        ModsDialog(
            instance = instance,
            onDismiss = { modsFor = null },
            onOpenSettings = {
                modsFor = null
                editing = instance
            }
        )
    }
}

/** 版本设置：渲染后端、内存、模组加载器；模组入口在加载器选好后可用。 */
@Composable
private fun InstanceSettingsDialog(
    instance: GameInstance,
    onDismiss: () -> Unit,
    onSave: (GameInstance) -> Unit,
    onOpenMods: (GameInstance) -> Unit,
    onGenerateShareCode: (Loader, Int, RenderBackend) -> String
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var backend by remember { mutableStateOf(instance.renderBackend) }
    var loader by remember { mutableStateOf(instance.loader) }
    var loaderVersion by remember { mutableStateOf(instance.loaderVersion) }
    var loaderBusy by remember { mutableStateOf(false) }
    var loaderMessage by remember { mutableStateOf<String?>(null) }
    var memory by remember { mutableFloatStateOf(instance.memoryMB.toFloat()) }
    // null = 自动（按设备画像推）。存字符串是为了旧实例 json 兼容。
    var perfTier by remember {
        mutableStateOf(PerfTier.entries.firstOrNull { it.name == instance.perfTier })
    }
    var wantShaders by remember { mutableStateOf(instance.wantShaders) }
    var shaderBusy by remember { mutableStateOf(false) }
    var shaderMsg by remember { mutableStateOf<String?>(null) }
    var useCacio by remember { mutableStateOf(instance.useCacio) }
    var shareCode by remember { mutableStateOf<String?>(null) }
    var copied by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(instance.name) },
        text = {
            // 横屏小机器（540dp 高）放不下这么多项：对话框正文必须能滚，
            // 否则「性能档位」和加载器段落会被裁在屏幕外。
            Column(
                // heightIn 必须写：AlertDialog 的 text 槽是 wrap 高度，没有上界时
                // verticalScroll 拿不到 maxHeight，滚不动（540dp 高的横屏机就会把
                // 「性能档位」裁在屏幕外）。
                Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("性能档位", style = MaterialTheme.typography.labelLarge)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = perfTier == null, onClick = { perfTier = null })
                    Text("自动（按设备推荐）", style = MaterialTheme.typography.bodyMedium)
                }
                PerfTier.entries.forEach { option ->
                    Row(
                        Modifier.fillMaxWidth().clickable { perfTier = option },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = perfTier == option, onClick = { perfTier = option })
                        Column(Modifier.weight(1f)) {
                            Text(option.label, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                option.blurb,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                Text(
                    "档位只改 options.txt 里的渲染距离/帧率上限/粒子等九项，不碰按键绑定与资源包；" +
                        "改完下次启动生效。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text("渲染后端", style = MaterialTheme.typography.labelLarge)
                RenderBackend.values().forEach { option ->
                    Row(
                        Modifier.fillMaxWidth().clickable { backend = option },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = backend == option, onClick = { backend = option })
                        Text(option.displayName, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                // 直通层还没到能用：选它的人必须知道会失败，否则会当成「启动器坏了」。
                if (backend == RenderBackend.GL33) {
                    Text(
                        "直通层现在只到 P0（GL 入口 180/200，FBO/UBO/instancing 还没补），" +
                            "选它启动大概率失败或停在黑屏。想正常玩请留在 GL4ES。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Text("模组加载器", style = MaterialTheme.typography.labelLarge)
                Loader.values().forEach { option ->
                    Row(
                        Modifier.fillMaxWidth().clickable { loader = option },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = loader == option, onClick = { loader = option })
                        Text(option.displayName, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                if (loader == Loader.FABRIC || loader == Loader.QUILT) {
                    val loaderName = if (loader == Loader.FABRIC) "Fabric" else "Quilt"
                    Text(
                        loaderVersion?.let { "已安装 $loaderName：$it" } ?: "尚未安装 $loaderName 加载器",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(
                        enabled = !loaderBusy,
                        onClick = {
                            val app = context.applicationContext as MineportApplication
                            loaderBusy = true
                            scope.launch {
                                val result = if (loader == Loader.FABRIC) {
                                    FabricLoaderInstaller.install(
                                        rootDir = app.filesDir,
                                        minecraftVersion = instance.minecraftVersion
                                    ) { stage -> loaderMessage = stage }
                                } else {
                                    QuiltLoaderInstaller.install(
                                        rootDir = app.filesDir,
                                        minecraftVersion = instance.minecraftVersion
                                    ) { stage -> loaderMessage = stage }
                                }
                                loaderBusy = false
                                result.onSuccess { id ->
                                    loaderVersion = id
                                    loaderMessage = "已安装：$id"
                                }.onFailure { error ->
                                    loaderMessage = "安装失败：" + (error.message ?: error)
                                }
                            }
                        }
                    ) { Text(if (loaderBusy) "安装中…" else "安装 $loaderName 加载器") }
                    loaderMessage?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else if (loader == Loader.FORGE || loader == Loader.NEOFORGE) {
                    Text(
                        "这个加载器暂未接入一键安装；可先用 Fabric/Quilt，或把官方 installer 打好的版本放到 versions/ 目录。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    "内存：" + memory.toInt() + " MB",
                    style = MaterialTheme.typography.labelLarge
                )
                Slider(
                    value = memory,
                    onValueChange = { memory = it },
                    valueRange = 512f..4096f,
                    steps = 13
                )
                Text(
                    "GL4ES 适用范围最广；Zink 需要设备能加载 Turnip 驱动，失败会自动回退。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    Modifier.fillMaxWidth().clickable { wantShaders = !wantShaders },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(checked = wantShaders, onCheckedChange = { wantShaders = it })
                    Column(Modifier.weight(1f)) {
                        Text("光影", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "光影要由 Iris（Fabric）接管渲染管线；这个开关只决定后端走 Zink 还是 GL4ES。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (wantShaders) {
                    val ctx = LocalContext.current
                    val instanceMods = remember(instance.gameDirName) {
                        ShaderInstaller.modsDir(ctx.filesDir, instance.gameDirName)
                    }
                    val irisThere = remember(instanceMods, shaderBusy, shaderMsg) {
                        ShaderInstaller.isIrisInstalled(instanceMods)
                    }
                    if (loader != Loader.FABRIC) {
                        Text(
                            "Iris 只能装在 Fabric 版本上：请先把上面的加载器切到 Fabric 并安装。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Button(
                                enabled = !shaderBusy,
                                onClick = {
                                    shaderBusy = true
                                    shaderMsg = null
                                    scope.launch {
                                        val r = ShaderInstaller.installIris(
                                            instance.minecraftVersion,
                                            instanceMods
                                        ) { label, done, total ->
                                            shaderMsg = "$done/$total $label"
                                        }
                                        shaderMsg = r.fold(
                                            { "已写入 $it 个文件（Iris + 必需依赖）" },
                                            { "失败：" + (it.message ?: it.toString()) }
                                        )
                                        shaderBusy = false
                                    }
                                }
                            ) { Text(if (irisThere) "重装 Iris" else "安装 Iris 光影加载器") }
                            if (shaderBusy) {
                                Text(
                                    "  下载中…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        shaderMsg?.let {
                            Text(
                                it,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        val packsDir = ShaderInstaller.shaderPacksDir(ctx.filesDir, instance.gameDirName)
                        var packMsg by remember { mutableStateOf<String?>(null) }
                        val installedPacks = remember(packsDir, packMsg) {
                            ShaderInstaller.installedPacks(packsDir)
                        }
                        Text("推荐光影包", style = MaterialTheme.typography.labelMedium)
                        ShaderInstaller.recommended.forEach { pack ->
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(pack.name, style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        pack.note,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                TextButton(
                                    enabled = !shaderBusy,
                                    onClick = {
                                        shaderBusy = true
                                        packMsg = null
                                        scope.launch {
                                            val r = ShaderInstaller.installPack(pack.slug, packsDir) { stage ->
                                                packMsg = stage
                                            }
                                            packMsg = r.fold(
                                                { "已下载 " + it },
                                                { "失败：" + (it.message ?: it.toString()) }
                                            )
                                            shaderBusy = false
                                        }
                                    }
                                ) { Text("下载") }
                            }
                        }
                        packMsg?.let {
                            Text(
                                it,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (installedPacks.isNotEmpty()) {
                            Text(
                                "已装 " + installedPacks.size + " 个：" + installedPacks.joinToString("、"),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            "目录：" + packsDir.absolutePath +
                                "（也可手动把 .zip 拖进来）",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Row(
                    Modifier.fillMaxWidth().clickable { useCacio = !useCacio },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(checked = useCacio, onCheckedChange = { useCacio = it })
                    Column(Modifier.weight(1f)) {
                        Text("AWT 桥（caciocavallo，实验）", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "给 JVM 提供 Android 的 AWT 窗口层，原版 GLFW 才有机会拿到画面；不确定时保持关闭。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                TextButton(
                    onClick = {
                        onOpenMods(
                            instance.copy(
                                renderBackend = backend,
                                loader = loader,
                                loaderVersion = loaderVersion,
                                memoryMB = memory.toInt(),
                                wantShaders = wantShaders,
                                useCacio = useCacio,
                                perfTier = perfTier?.name?.lowercase() ?: "auto"
                            )
                        )
                    }
                ) { Text("安装模组…") }
                Text("分享", style = MaterialTheme.typography.labelLarge)
                if (shareCode == null) {
                    TextButton(
                        onClick = { shareCode = onGenerateShareCode(loader, memory.toInt(), backend) }
                    ) { Text("生成 6 位分享码") }
                    Text(
                        "短码只包含版本、加载器与内存等引用信息，不含游戏文件。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            shareCode ?: "",
                            style = MaterialTheme.typography.headlineSmall,
                            fontFamily = FontFamily.Monospace
                        )
                        TextButton(
                            onClick = {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE)
                                    as ClipboardManager
                                clipboard.setPrimaryClip(
                                    ClipData.newPlainText("newM-j-A 分享码", shareCode)
                                )
                                copied = true
                            }
                        ) { Text(if (copied) "已复制" else "复制") }
                        // 系统分享是留给「跨设备传递」的路口：以后接上短码云服务，
                        // 这里换成一个 http 链接即可，不用改这个对话框的结构。
                        TextButton(
                            onClick = {
                                val send = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(
                                        Intent.EXTRA_TEXT,
                                        "用 Mineport 复刻这个版本：$shareCode\n" +
                                            "（对方在「版本 → 短码导入」里输入）"
                                    )
                                }
                                context.startActivity(
                                    Intent.createChooser(send, "分享短码")
                                )
                            }
                        ) { Text("分享") }
                    }
                    Text(
                        "对方在「版本 → 短码导入」里输入即可复刻配置。跨设备分享需要短码服务，本地码只在本机有效。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                onSave(
                    instance.copy(
                        renderBackend = backend,
                        loader = loader,
                        loaderVersion = loaderVersion,
                        memoryMB = memory.toInt(),
                        wantShaders = wantShaders,
                        useCacio = useCacio,
                        perfTier = perfTier?.name?.lowercase() ?: "auto"
                    )
                )
            }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

/** 从 6 位短码复刻版本配置。跨设备前先把 [lookup] 换成远端查询即可。 */
@Composable
private fun ImportCodeDialog(
    lookup: (String) -> ShareConfig?,
    onDismiss: () -> Unit,
    onImport: (String, ShareConfig) -> Unit
) {
    var code by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val normalized = ShortCode.normalize(code)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("短码导入") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = code,
                    onValueChange = {
                        code = it.uppercase(Locale.US).take(8)
                        error = null
                    },
                    label = { Text("6 位短码") },
                    placeholder = { Text("如 K7M2Q5") },
                    singleLine = true
                )
                error?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                Text(
                    "短码由对方在「版本设置 → 分享」里生成；只带版本与配置引用，不传游戏文件。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                enabled = normalized.isNotEmpty(),
                onClick = {
                    if (!ShortCode.isValid(normalized)) {
                        error = "短码校验未通过：请核对每一位，容易混淆的 O/I/L 可写成 0/1/1"
                        return@Button
                    }
                    val config = lookup(normalized)
                    if (config == null) {
                        error = "本机没有登记这个短码。跨设备分享需要短码服务，目前只支持本机导入。"
                        return@Button
                    }
                    onImport(normalized, config)
                }
            ) { Text("导入") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
private fun CreateInstanceDialog(
    suggestedMemory: Int,
    onDismiss: () -> Unit,
    onCreate: (GameInstance) -> Unit
) {
    var name by remember { mutableStateOf("新的版本") }
    var version by remember { mutableStateOf("1.20.1") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("新建版本") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("名称") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = version,
                    onValueChange = { version = it },
                    label = { Text("Minecraft 版本") },
                    singleLine = true
                )
                Text(
                    "内存默认 " + suggestedMemory + " MB，点版本卡片可调整内存与渲染后端。",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        },
        confirmButton = {
            Button(
                enabled = name.isNotBlank() && version.isNotBlank(),
                onClick = {
                    onCreate(
                        GameInstance(
                            name = name.trim(),
                            minecraftVersion = version.trim(),
                            javaVersion = javaMajorFor(version),
                            memoryMB = suggestedMemory
                        )
                    )
                }
            ) { Text("创建") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}


/** 版本列表里的「多久之前」。只到天，超过一周给日期。 */
private fun relativeTime(epochMs: Long): String {
    val diff = System.currentTimeMillis() - epochMs
    return when {
        diff < 0L -> "刚刚"
        diff < 60_000L -> "刚玩过"
        diff < 3_600_000L -> (diff / 60_000L).toString() + " 分钟前"
        diff < 86_400_000L -> (diff / 3_600_000L).toString() + " 小时前"
        diff < 7L * 86_400_000L -> (diff / 86_400_000L).toString() + " 天前"
        else -> java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault())
            .format(java.util.Date(epochMs))
    }
}

private fun loaderOf(id: String): Loader =
    Loader.entries.firstOrNull { it.name.equals(id, ignoreCase = true) } ?: Loader.VANILLA

private fun backendOf(id: String): RenderBackend =
    RenderBackend.entries.firstOrNull { it.name.equals(id, ignoreCase = true) } ?: RenderBackend.AUTO