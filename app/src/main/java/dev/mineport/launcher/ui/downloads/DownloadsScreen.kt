package dev.mineport.launcher.ui.downloads

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import dev.mineport.launcher.ui.motion.pressScale
import dev.mineport.launcher.ui.motion.Motion
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mineport.launcher.AppContainer
import dev.mineport.launcher.data.GameInstance
import dev.mineport.launcher.download.VersionEntry
import dev.mineport.launcher.download.VersionManifest
import dev.mineport.launcher.download.VersionManifestClient
import dev.mineport.launcher.mod.ProjectType
import dev.mineport.launcher.ui.components.EmptyState
import dev.mineport.launcher.ui.components.VersionGlyph
import dev.mineport.launcher.ui.motion.PixelDotsLoading
import java.io.File

/**
 * 下载页的分类。
 *
 * 「版本」走 Mojang 版本清单（装的是游戏本体），其余四类走 Modrinth（装的是内容）。
 * 地图在 Modrinth 没有独立类型，用 mod + worldgen 近似，落点仍是 mods/。
 */
enum class DownloadTab(val label: String, val type: ProjectType?) {
    VERSION("版本", null),
    MOD("模组", ProjectType.MOD),
    SHADER("光影", ProjectType.SHADER),
    RESOURCE_PACK("材质", ProjectType.RESOURCE_PACK),
    MAP("地图", ProjectType.MAP)
}

/** 头部完全收起的滚动距离（px）：手指上滑这么多，顶部大字与分类行就收完。 */
private const val HEADER_COLLAPSE_PX = 520f

/**
 * 下载页：版本清单 + 模组 / 光影 / 材质 / 地图。
 *
 * 分类栏与标题固定在顶部（切分类不该先滚回顶），列表自己滚。
 */
@Composable
fun DownloadsScreen(
    container: AppContainer,
    onOpenInstances: () -> Unit = {}
) {
    val instances by container.instanceStore.instances.collectAsState()
    var tab by remember { mutableStateOf(DownloadTab.VERSION) }
    var targetId by remember { mutableStateOf<String?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    val appContext = LocalContext.current
    // 非空时内容区让给安装页（返回后回到列表，列表状态还在）。
    var installFor by remember { mutableStateOf<VersionEntry?>(null) }
    // 装完/返回后要重算「已装」标记：目录刚建出来，不重算列表里还是「未装」。
    var versionsTick by remember { mutableStateOf(0) }
    val installedVersionIds: Set<String> = remember(versionsTick) {
        val dir = File(appContext.filesDir, "versions")
        dir.listFiles()
            ?.filter { it.isDirectory && File(it, it.name + ".json").isFile }
            ?.mapTo(HashSet()) { it.name }
            ?: emptySet()
    }

    // 默认装到最近玩的版本；版本被删了就退回第一个。
    LaunchedEffect(instances) {
        if (instances.isNotEmpty() && instances.none { it.id == targetId }) {
            targetId = (instances.maxByOrNull { it.lastPlayedEpochMs } ?: instances.first()).id
        }
    }
    val target = instances.firstOrNull { it.id == targetId }

    // 版本清单状态放在这一层：「最新 26.3 · 927 个版本」要显示在标题行里，
    // 把状态藏进列表内部会让顶部多出一整行统计，横屏下这 40dp 就是一条版本。

    var manifestState by remember { mutableStateOf<ManifestUiState>(ManifestUiState.Loading) }
    var manifestReload by remember { mutableStateOf(0) }
    LaunchedEffect(manifestReload) {
        manifestState = ManifestUiState.Loading
        val cache = File(appContext.filesDir, "cache/version_manifest_v2.json")
        manifestState = when (val outcome = VersionManifestClient.load(cache)) {
            is VersionManifestClient.Result.Ok ->
                ManifestUiState.Ready(outcome.manifest, outcome.fromCache)
            is VersionManifestClient.Result.Fail ->
                ManifestUiState.Error(outcome.message)
        }
    }
    val readyManifest = manifestState as? ManifestUiState.Ready
    val manifestSummary = readyManifest?.let {
        "最新 " + it.manifest.latest.release + " · " + it.manifest.versions.size +
            " 个版本 · " + (if (it.fromCache) "离线缓存" else "在线")
    }

    // 顶部「下载」标题与分类行跟着列表收起：横屏纵向空间本来就紧，滚动时把这 64dp 还给列表。
    val headerCollapse = remember { mutableFloatStateOf(0f) }

    // 安装页独占整个内容区（rail 之外）：它有自己的返回，不该再被「下载 + 分类」顶栏挤高度。
    // 进出给一层横向推入：一直「啪」地换整页，点版本和点返回都像闪屏。
    val pending = installFor
    AnimatedContent(
        targetState = pending,
        transitionSpec = {
            val forward = targetState != null
            val shift = if (forward) 1 else -1
            (fadeIn(tween(Motion.MediumMs, easing = Motion.Ease)) +
                slideInHorizontally(tween(Motion.MediumMs, easing = Motion.Ease)) { shift * it / 10 })
                .togetherWith(fadeOut(tween(Motion.ExitMs, easing = Motion.Ease)))
        },
        label = "installPage"
    ) { shown ->
        if (shown != null) {
            VersionInstallScreen(
                container = container,
                version = shown,
                onBack = { installFor = null; versionsTick++ },
                onDone = { created ->
                    installFor = null
                    versionsTick++
                    Toast.makeText(appContext, "已创建版本 $created", Toast.LENGTH_LONG).show()
                }
            )
            return@AnimatedContent
        }
        DownloadContent(
            container = container,
            tab = tab,
            // 换分类就是另一份列表，列表回到顶部，头部也得跟着展开：否则在上一类滑到底再
            // 切过来，分类 chips 一直是收起的，看不见也点不到。
            onTab = { next -> if (next != tab) headerCollapse.floatValue = 0f; tab = next },
            manifestState = manifestState,
            manifestSummary = manifestSummary,
            onReload = { manifestReload++ },
            instances = instances,
            target = target,
            menuOpen = menuOpen,
            onMenuOpen = { menuOpen = it },
            onPickTarget = { picked ->
                if (picked != targetId) headerCollapse.floatValue = 0f
                targetId = picked
                menuOpen = false
            },
            installedVersionIds = installedVersionIds,
            installFor = installFor,
            onInstallFor = { installFor = it },
            onOpenInstances = onOpenInstances,
            collapse = headerCollapse.floatValue,
            onCollapse = { headerCollapse.floatValue = it }
        )
    }
}

@Composable
private fun DownloadContent(
    container: AppContainer,
    tab: DownloadTab,
    onTab: (DownloadTab) -> Unit,
    manifestState: ManifestUiState,
    manifestSummary: String?,
    onReload: () -> Unit,
    instances: List<GameInstance>,
    target: GameInstance?,
    menuOpen: Boolean,
    onMenuOpen: (Boolean) -> Unit,
    onPickTarget: (String) -> Unit,
    installedVersionIds: Set<String>,
    installFor: VersionEntry?,
    onInstallFor: (VersionEntry) -> Unit,
    onOpenInstances: () -> Unit,
    collapse: Float,
    onCollapse: (Float) -> Unit
) {
    // 分类页与版本页共用同一个折叠量：切 tab 时头部不会闪一下再收。
    Column(modifier = Modifier.fillMaxSize()) {
        DownloadTopBar(
            tab = tab,
            summary = manifestSummary,
            onReload = onReload,
            target = target,
            instances = instances,
            menuOpen = menuOpen,
            onMenuOpen = onMenuOpen,
            onTab = onTab,
            onPickTarget = onPickTarget,
            collapse = collapse
        )

        Box(modifier = Modifier.weight(1f)) {
            // 分类切换给一层 260ms 的淡入 + 12dp 上移：横屏点 chip 时内容整块换掉，
            // 没有过渡会「闪一下」。AnimatedContent 只做视觉，state 归各自的 key 子树管。
            AnimatedContent(
                targetState = tab to target?.id,
                transitionSpec = {
                    (fadeIn(tween(Motion.MediumMs, easing = Motion.Ease)) +
                        slideInVertically(tween(Motion.MediumMs, easing = Motion.Ease)) { it / 28 })
                        .togetherWith(fadeOut(tween(Motion.ExitMs, easing = Motion.Ease)))
                },
                label = "downloadTab"
            ) { (currentTab, _) ->
                val kind = currentTab.type
                if (kind == null) {
                    VersionTab(
                        state = manifestState,
                        installed = installedVersionIds,
                        onReload = onReload,
                        onSelect = onInstallFor,
                        collapse = collapse,
                        onCollapse = onCollapse
                    )
                } else {
                    // key(kind)：切分类时整棵子树重建，滚动位置/关键词/结果都不串台。
                    key(kind, target?.id) {
                        ContentTab(
                            kind = kind,
                            instance = target,
                            onOpenInstances = onOpenInstances,
                            collapse = collapse,
                            onCollapse = onCollapse
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadTopBar(
    tab: DownloadTab,
    summary: String?,
    onReload: () -> Unit,
    target: GameInstance?,
    instances: List<GameInstance>,
    menuOpen: Boolean,
    onMenuOpen: (Boolean) -> Unit,
    onTab: (DownloadTab) -> Unit,
    onPickTarget: (String) -> Unit,
    collapse: Float
) {
    val cs = MaterialTheme.colorScheme
    val density = LocalDensity.current
    // 展开时量一次真实高度，收起时按比例压掉：只淡出不改高度的话，列表上方的空白会一直留着。
    var fullHeightPx by remember { mutableIntStateOf(0) }
    val shown = (1f - collapse).coerceIn(0f, 1f)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            // 只在第一次量到的高度当基准：压缩过程中再量会把基准越量越小，最后连标题行都裁掉。
            .onSizeChanged { if (fullHeightPx == 0 && it.height > 0) fullHeightPx = it.height }
            .then(
                if (fullHeightPx > 0) {
                    Modifier.height(with(density) { (fullHeightPx * shown).toDp() })
                } else {
                    Modifier
                }
            )
            .clipToBounds()
            .graphicsLayer { alpha = shown }
            .padding(start = 20.dp, end = 16.dp, top = 12.dp, bottom = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "下载",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                // 这里是自绘顶栏，不在 Surface 里，默认 LocalContentColor 是黑的；
                // 深色主题下必须显式取 onSurface。
                color = cs.onSurface
            )
            Spacer(Modifier.width(12.dp))
            if (tab.type == null) {
                Text(
                    summary ?: "正在拉取版本清单…",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 1
                )
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onReload) { Text("刷新") }
            } else {
                Box {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable { onMenuOpen(true) }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            target?.let { it.minecraftVersion + " · " + it.loader.displayName } ?: "选择目标版本",
                            style = MaterialTheme.typography.labelLarge,
                            color = cs.primary
                        )
                        Text(" ▾", style = MaterialTheme.typography.labelLarge, color = cs.primary)
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { onMenuOpen(false) }) {
                        if (instances.isEmpty()) {
                            DropdownMenuItem(
                                text = { Text("还没有版本，先去创建一个") },
                                onClick = { onMenuOpen(false) }
                            )
                        }
                        instances.forEach { inst ->
                            DropdownMenuItem(
                                text = { Text(inst.name + "  ·  " + inst.subtitle) },
                                onClick = { onPickTarget(inst.id) }
                            )
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
            }
        }

        Spacer(Modifier.height(10.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DownloadTab.entries.forEach { candidate ->
                TabChip(
                    label = candidate.label,
                    selected = candidate == tab,
                    onClick = { onTab(candidate) }
                )
            }
        }
    }
}

@Composable
private fun TabChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    // 底色/字色走 180ms tween，选中缩放走弹跳 spring：切换分类时 chip 像被「按」下去一点。
    val background by animateColorAsState(
        targetValue = if (selected) cs.primary else cs.surfaceContainerHigh,
        animationSpec = tween(Motion.SmallMs, easing = Motion.Ease),
        label = "tabChipBg"
    )
    val foreground by animateColorAsState(
        targetValue = if (selected) cs.onPrimary else cs.onSurfaceVariant,
        animationSpec = tween(Motion.SmallMs, easing = Motion.Ease),
        label = "tabChipFg"
    )
    val scale by animateFloatAsState(
        targetValue = if (selected) 1.03f else 0.98f,
        animationSpec = Motion.BouncySpring,
        label = "tabChipScale"
    )
    val source = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(50))
            .background(background)
            .pressScale(source, scaleWhenPressed = 0.98f)
            .clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 7.dp)
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = foreground
        )
    }
}

// ---------------------------------------------------------------------------
// 版本（Mojang 清单）
// ---------------------------------------------------------------------------

private sealed interface ManifestUiState {
    data object Loading : ManifestUiState
    data class Error(val message: String) : ManifestUiState
    data class Ready(val manifest: VersionManifest, val fromCache: Boolean) : ManifestUiState
}

@Composable
private fun VersionTab(
    state: ManifestUiState,
    installed: Set<String>,
    onReload: () -> Unit,
    onSelect: (VersionEntry) -> Unit,
    collapse: Float = 0f,
    onCollapse: (Float) -> Unit = {}
) {
    Column(modifier = Modifier.fillMaxSize()) {
        // 三态之间交叉淡入：清单加载完直接「啪」地换成列表太生硬。
        AnimatedContent(
            targetState = state,
            transitionSpec = {
                (fadeIn(tween(Motion.SmallMs, easing = Motion.Ease)) +
                    slideInVertically(tween(Motion.SmallMs, easing = Motion.Ease)) { it / 40 })
                    .togetherWith(fadeOut(tween(Motion.MicroMs, easing = Motion.Ease)))
            },
            label = "manifestState"
        ) { snapshot ->
            when (snapshot) {
                is ManifestUiState.Loading -> LoadingBlock()
                is ManifestUiState.Error -> ErrorBlock(snapshot.message, onReload)
                is ManifestUiState.Ready -> VersionList(
                    state = snapshot,
                    installed = installed,
                    onSelect = onSelect,
                    collapse = collapse,
                    onCollapse = onCollapse
                )
            }
        }
    }
}

@Composable
private fun LoadingBlock() {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(48.dp))
        PixelDotsLoading(color = MaterialTheme.colorScheme.primary)
        Text("正在拉取版本清单…", style = MaterialTheme.typography.bodyMedium)
        Text(
            "BMCLAPI 镜像 → Mojang 官方 → 本地缓存",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ErrorBlock(message: String, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Spacer(Modifier.height(24.dp))
        Text("清单加载失败", style = MaterialTheme.typography.titleMedium)
        Text(message, style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = onRetry) { Text("重试") }
    }
}

@Composable
private fun VersionList(
    state: ManifestUiState.Ready,
    installed: Set<String>,
    onSelect: (VersionEntry) -> Unit,
    collapse: Float = 0f,
    onCollapse: (Float) -> Unit = {}
) {
    val manifest = state.manifest
    var query by remember { mutableStateOf("") }
    val shown = remember(manifest, query) {
        val q = normalizeVersionQuery(query)
        // 中文输入法里 "." 是选中英标点才有的键，很多人只会打「1201」。
        // 去掉分隔符再比一次，「1201」也能命中「1.20.1」。
        val loose = q.filter { it.isLetterOrDigit() }
        if (q.isEmpty()) manifest.versions
        else manifest.versions.filter { version ->
            version.id.contains(q, ignoreCase = true) ||
                (loose.isNotEmpty() && version.id.filter { it.isLetterOrDigit() }.contains(loose, ignoreCase = true))
        }
    }
    val listState = rememberLazyListState()
    val density = LocalDensity.current
    // 除了搜索框淡出，还要把进度上报给外层收起「下载」标题（同一个滚动，两个用途）。
    // 按实际滚动量累积，不用 firstVisibleItemScrollOffset：清单从缓存换成网络结果时
    // Compose 会给一个非零 offset，头部还没滑就被收掉。
    val collapseNow = rememberUpdatedState(collapse)
    val headerScroll = remember {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                val dy = consumed.y + available.y
                if (dy != 0f) {
                    onCollapse((collapseNow.value - dy / HEADER_COLLAPSE_PX).coerceIn(0f, 1f))
                }
                return Offset.Zero
            }
        }
    }
    LaunchedEffect(listState) {
        snapshotFlow { listState.canScrollBackward }.collect { if (!it) onCollapse(0f) }
    }
    // 头部只剩搜索框（约 64dp）；滚过这段距离就完全淡出。
    val headerFadePx = with(density) { 64.dp.toPx() }
    val headerLiftPx = with(density) { 18.dp.toPx() }
    val headerAlpha = remember(listState, headerFadePx) {
        derivedStateOf {
            if (listState.firstVisibleItemIndex > 0) 0f
            else (1f - listState.firstVisibleItemScrollOffset / headerFadePx).coerceIn(0f, 1f)
        }
    }

    // 整页是一个 LazyColumn：搜索框是第 0 项，跟着滚；滚动时按距离淡出并轻微上移。
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().nestedScroll(headerScroll),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 20.dp)
    ) {
        item(key = "__header__") {
            Column(
                modifier = Modifier.graphicsLayer {
                    alpha = headerAlpha.value
                    translationY = -headerLiftPx * (1f - headerAlpha.value)
                }
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("搜版本号，如 1.20.1 或 1201") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium,
                    shape = MaterialTheme.shapes.medium,
                    colors = OutlinedTextFieldDefaults.colors(
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                        unfocusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        unfocusedLeadingIconColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
            }
        }

        if (shown.isEmpty()) {
            item {
                EmptyState(
                    icon = Icons.Filled.Search,
                    title = "没有匹配的版本",
                    hint = "试着输入完整版本号，例如 1.20.1；或清空搜索框看全部版本。"
                )
            }
        }
        items(shown, key = { it.id }) { version ->
            // 按下 0.97 缩一下再弹回：列表行没有 ripple 之外的手感，横屏点按面积大，这点反馈很值。
            val pressSource = remember { MutableInteractionSource() }
            Card(
                modifier = Modifier.fillMaxWidth().pressScale(pressSource),
                onClick = { onSelect(version) },
                interactionSource = pressSource
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // 版本号前面的方块图标：正式版是草方块，快照是石头（见 VersionGlyph）。
                    VersionGlyph(
                        size = 32.dp,
                        snapshot = version.type != "release",
                        modifier = Modifier.padding(end = 2.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                version.id,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (version.id in installed) {
                                Spacer(Modifier.width(7.dp))
                                // 「已装」比「进去看看再装一次」重要：列表里一眼能认出来。
                                Text(
                                    "已装",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(MaterialTheme.colorScheme.primaryContainer)
                                        .padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(
                            typeLabel(version.type) + " · " + releaseDate(version.releaseTime),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(
                        "›",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

/** 「2026-09-15T19:23:00+08:00」→「2026/09/15 19:23」。 */
private fun releaseDate(raw: String): String {
    if (raw.length < 16) return raw
    return raw.take(10).replace('-', '/') + " " + raw.substring(11, 16)
}

private fun typeLabel(type: String): String = when (type) {
    "release" -> "正式版"
    "snapshot" -> "快照"
    "old_beta" -> "旧测试版"
    "old_alpha" -> "旧 Alpha"
    else -> type
}

/**
 * 版本号搜索的输入容错。
 *
 * 中文输入法会把 "." 打成全角 "。"（小米搜狗默认如此），还有 "．" 与全角数字混入，
 * 直接 contains 会一条都搜不到。这里统一转半角，顺带去掉首尾空白。
 */
private fun normalizeVersionQuery(raw: String): String {
    val sb = StringBuilder(raw.length)
    for (ch in raw.trim()) {
        when (ch) {
            '。', '．', '｡' -> sb.append('.')
            '－', '—' -> sb.append('-')
            in '０'..'９' -> sb.append('0' + (ch - '０'))
            '　' -> sb.append(' ')
            else -> sb.append(ch)
        }
    }
    return sb.toString().trim()
}