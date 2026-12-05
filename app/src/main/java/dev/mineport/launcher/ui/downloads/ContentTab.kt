package dev.mineport.launcher.ui.downloads

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.interaction.MutableInteractionSource
import dev.mineport.launcher.ui.motion.pressScale
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mineport.launcher.data.GameInstance
import dev.mineport.launcher.data.Loader
import dev.mineport.launcher.mod.ContentInstaller
import dev.mineport.launcher.mod.ModCompat
import dev.mineport.launcher.mod.ModrinthHit
import dev.mineport.launcher.mod.ModrinthClient
import dev.mineport.launcher.mod.ModrinthFormat
import dev.mineport.launcher.mod.ProjectType
import dev.mineport.launcher.ui.components.EmptyState
import dev.mineport.launcher.ui.components.RemoteIcon
import dev.mineport.launcher.ui.components.RemoteImage
import dev.mineport.launcher.ui.motion.Motion
import dev.mineport.launcher.ui.motion.PixelDotsLoading
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** 每页条数：与 Modrinth 默认 limit 一致，太大会拖慢首屏。 */
private const val PAGE_SIZE = 20

/** 头部完全收起的滚动距离（px）：手指上滑这么多，顶部大字与分类行就收完。 */
private const val HEADER_COLLAPSE_PX = 520f

/**
 * 下载页的「附属内容」分栏：模组 / 光影 / 材质 / 地图。
 *
 * 目标是「选中一个已装版本，把内容装进它的目录」：
 * - 模组、地图 → `<实例>/mods`，按实例的加载器 + 游戏版本过滤
 * - 光影 → `<实例>/shaderpacks`
 * - 材质 → `<实例>/resourcepacks`
 *
 * 没实例时不做「假装能装」：直接给入口回版本页。
 */
@Composable
fun ContentTab(
    kind: ProjectType,
    instance: GameInstance?,
    onOpenInstances: () -> Unit,
    collapse: Float = 0f,
    onCollapse: (Float) -> Unit = {}
) {
    if (instance == null) {
        Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            EmptyState(
                icon = Icons.Filled.Search,
                title = "还没有版本",
                hint = "先去「版本」页创建一个版本，再回来装" + kind.displayName + "。"
            )
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                TextButton(onClick = onOpenInstances) { Text("去创建版本") }
            }
        }
        return
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val instanceDir = remember(instance.id) {
        ContentInstaller.instanceDir(context.filesDir, instance.gameDirName)
    }
    // 原版没有 loader：Modrinth 上没有 categories:vanilla，带上就一条都搜不到。
    // 所以原版照样能浏览（不过滤加载器），但安装前拦下来提示先装加载器。
    val loaderFilter: String? =
        if (instance.loader == Loader.VANILLA) null else instance.loader.name.lowercase()
    val loaderName = loaderFilter ?: "vanilla"

    var query by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<ModrinthHit>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var loadingMore by remember { mutableStateOf(false) }
    var hasMore by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableStateOf(0) }
    // 装完只刷新「已装」标记，不重搜列表（重搜会闪一次 loading，还把滚动位置顶回去）。
    var installedTick by remember { mutableStateOf(0) }
    // 「只看已装」：勾上后只在当前这一页结果里筛（不另发请求，Modrinth 没有 installed 维度）。
    var onlyInstalled by remember { mutableStateOf(false) }
    val installedHere = remember(hits, installedTick, kind, instanceDir) {
        hits.count { ContentInstaller.isInstalled(instanceDir, kind, it.slug) }
    }
    val shown = remember(hits, installedTick, onlyInstalled, kind, instanceDir) {
        if (!onlyInstalled) hits
        else hits.filter { ContentInstaller.isInstalled(instanceDir, kind, it.slug) }
    }
    var active by remember { mutableStateOf<ModrinthHit?>(null) }
    // 详情页：点卡片进入。用单独状态而不是导航路由——下载页本身就在 AnimatedContent 里，
    // 再进一层 NavHost 会让返回键行为变复杂（返回该回列表，不是回首页）。
    var detail by remember { mutableStateOf<ModrinthHit?>(null) }
    var lastDetail by remember { mutableStateOf<ModrinthHit?>(null) }
    LaunchedEffect(detail) { if (detail != null) lastDetail = detail }
    // 系统返回键先关详情页，而不是把整个下载页退掉（详情是覆盖层，不是导航路由）。
    androidx.activity.compose.BackHandler(enabled = detail != null) { detail = null }
    var message by remember { mutableStateOf<String?>(null) }
    // 待确认的「需要 GL 3.3」模组；非空时弹一次警告。
    var pendingGl by remember { mutableStateOf<ModrinthHit?>(null) }
    val progress = remember { MutableStateFlow("") }
    val progressText by progress.collectAsState()

    // 输入即搜：250ms 内的连续输入只发一次请求（Modrinth 限量 300 次/分钟）。
    // query 为空时不加关键词，等于按下载量取热门——省掉一套「推荐」接口。
    LaunchedEffect(kind, instance.id, query, reloadKey) {
        if (query.isNotBlank()) delay(250)
        loading = true
        failure = null
        hits = emptyList()
        ModrinthClient.searchProjects(
            query = query,
            type = kind,
            gameVersion = instance.minecraftVersion,
            loader = loaderFilter
        ).onSuccess {
            hits = it
            hasMore = it.size >= PAGE_SIZE
        }.onFailure { failure = it.message ?: "搜索失败" }
        loading = false
    }

    // 追加下一页：offset 用已拿到的条数，命中重复就按 project_id 去重（服务端排序可能抖动）。
    fun loadMore() {
        if (loadingMore || !hasMore) return
        loadingMore = true
        scope.launch {
            ModrinthClient.searchProjects(
                query = query,
                type = kind,
                gameVersion = instance.minecraftVersion,
                loader = loaderFilter,
                offset = hits.size
            ).onSuccess { page ->
                val known = hits.mapTo(HashSet()) { it.project_id }
                val fresh = page.filter { known.add(it.project_id) }
                hits = hits + fresh
                hasMore = page.size >= PAGE_SIZE
            }.onFailure { message = "加载更多失败：" + (it.message ?: "未知错误") }
            loadingMore = false
        }
    }

    fun install(hit: ModrinthHit) {
        if (active != null) return
        // 已知需要 GL 3.3 的模组：先问一次，用户坚持再装。不拦死是为了兼容
        // 0.4.x 这类还能在 GL 2.1 上跑的老版本。
        if (ModCompat.needsGl33(hit.slug, hit.title) && pendingGl == null) {
            pendingGl = hit
            return
        }
        if (kind.needsLoader && instance.loader == Loader.VANILLA) {
            message = "这个版本是原版，没有加载器。先去「版本」页给它装 Fabric / Forge，" +
                "或者新建一个带加载器的版本再装" + kind.displayName + "。"
            return
        }
        active = hit
        progress.value = "准备…"
        scope.launch {
            ContentInstaller.install(
                projectId = hit.project_id,
                type = kind,
                gameVersion = instance.minecraftVersion,
                loader = loaderName,
                instanceDir = instanceDir,
                onStage = { stage -> progress.value = stage }
            ).onSuccess { message = it }
                .onFailure { message = "安装失败：" + (it.message ?: "未知错误") }
            active = null
            installedTick++
        }
    }

    fun uninstall(hit: ModrinthHit) {
        if (active != null) return
        val ok = ContentInstaller.uninstall(instanceDir, kind, hit.slug)
        installedTick += 1
        message = if (ok) "已删除 " + hit.title else "没找到可删的文件（可能已经被删过）"
    }

    val needsLoaderWarning = kind.needsLoader && instance.loader == Loader.VANILLA
    // 横屏内容区只有 ~424x300dp，头部每多一行就等于少一条结果。
    // 目标 / 警告 / 条数 / 已装全挤进一行；有警告时整行转 error 色。
    val headerSummary = buildString {
        append("目标 ")
        append(instance.minecraftVersion)
        append(" · ")
        append(instance.loader.displayName)
        append(
            when {
                needsLoaderWarning -> "（mods 不生效）"
                !kind.needsLoader -> ""
                loaderFilter == null -> "（不过滤加载器）"
                else -> "（按 " + instance.loader.displayName + " 过滤）"
            }
        )
        append(" · 共 ")
        append(hits.size)
        append(" 条")
        if (installedHere > 0) {
            append(" · 已装 ")
            append(installedHere)
        }
    }
    // 滚动进度上报给外层：下载页顶部那颗「下载」大字与分类行跟着收起（0=展开，1=收完）。
    // 不能用 firstVisibleItemScrollOffset 换算：列表从「加载中」换成结果时 Compose 会
    // 自己给一个非零 offset（真机量到 119px），头部还没滑就被收掉了。改成按实际滚动量累积。
    val listState = rememberLazyListState()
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
    // 滑回顶部就完全展开，避免回弹/换数据后头部停在半收状态。
    LaunchedEffect(listState) {
        snapshotFlow { listState.canScrollBackward }.collect { if (!it) onCollapse(0f) }
    }

    Box(Modifier.fillMaxSize()) {
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().nestedScroll(headerScroll),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 20.dp)
    ) {
        item(key = "__search__") {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("搜" + kind.displayName + "，如 " + sampleQuery(kind)) },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium,
                    shape = MaterialTheme.shapes.medium,
                    // 不给颜色时未聚焦态的占位文字与边框几乎和背景同色（真机上整条搜索框像空的）。
                    colors = OutlinedTextFieldDefaults.colors(
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                        unfocusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        unfocusedLeadingIconColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 3.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        headerSummary,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (needsLoaderWarning) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (installedHere > 0) {
                        Spacer(Modifier.width(8.dp))
                        val on = onlyInstalled
                        Text(
                            text = if (on) "只看已装 ✓" else "只看已装",
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(
                                    if (on) MaterialTheme.colorScheme.primaryContainer
                                    else MaterialTheme.colorScheme.surfaceContainerHigh
                                )
                                .clickable { onlyInstalled = !on }
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (on) MaterialTheme.colorScheme.onPrimaryContainer
                            else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }

        when {
            loading -> item {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 36.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    PixelDotsLoading(color = MaterialTheme.colorScheme.primary)
                    Text("正在搜索" + kind.displayName + "…", style = MaterialTheme.typography.bodySmall)
                }
            }

            failure != null -> item {
                Column(Modifier.padding(vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("搜索失败", style = MaterialTheme.typography.titleSmall)
                    Text(failure ?: "", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { reloadKey++ }) { Text("重试") }
                }
            }

            hits.isEmpty() -> item {
                EmptyState(
                    icon = Icons.Filled.Search,
                    title = "没有找到" + kind.displayName,
                    hint = "换个关键词，或者确认这个版本（" + instance.minecraftVersion + "）有对应的内容。"
                )
            }

            else -> {
                if (shown.isEmpty()) {
                    item {
                        EmptyState(
                            icon = Icons.Filled.Search,
                            title = "这一页里还没有已装的内容",
                            hint = "关掉「只看已装」，或者滑到底加载下一页再筛。"
                        )
                    }
                } else {
                    items(shown, key = { it.project_id }) { hit ->
                        val installed = remember(hit.project_id, kind, installedTick) {
                            ContentInstaller.isInstalled(instanceDir, kind, hit.slug)
                        }
                        ContentRow(
                            hit = hit,
                            installed = installed,
                            kind = kind,
                            onClick = { detail = hit },
                            onInstall = { install(hit) },
                            onUninstall = if (installed) ({ uninstall(hit) }) else null
                        )
                    }
                }
                // 一页 20 条，滑到底再决定要不要下一页：手机流量与 Modrinth 限额都要省着用。
                item(key = "__more__") {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        when {
                            loadingMore -> Text(
                                "正在加载…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            hasMore -> TextButton(onClick = { loadMore() }) {
                                Text("加载更多（已有 " + hits.size + " 条）")
                            }

                            else -> Text(
                                "共 " + hits.size + " 条，到底了",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }

        AnimatedVisibility(
            visible = detail != null,
            enter = fadeIn(tween(Motion.SmallMs)) +
                slideInHorizontally(tween(Motion.MediumMs)) { it / 6 },
            exit = fadeOut(tween(Motion.ExitMs)) +
                slideOutHorizontally(tween(Motion.ExitMs)) { it / 10 }
        ) {
            val shown = lastDetail
            if (shown != null) {
                val detailInstalled = remember(shown.project_id, installedTick, kind, instanceDir) {
                    ContentInstaller.isInstalled(instanceDir, kind, shown.slug)
                }
                ContentDetailScreen(
                    hit = shown,
                    kind = kind,
                    gameVersion = instance.minecraftVersion,
                    loader = loaderName,
                    installed = detailInstalled,
                    busy = active != null,
                    stage = progressText,
                    onBack = { detail = null },
                    onInstall = { install(shown) },
                    onUninstall = { uninstall(shown) }
                )
            }
        }
    }

    active?.let { hit ->
        AlertDialog(
            onDismissRequest = { },
            title = { Text("正在安装 " + hit.title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(kind.displayName + " → " + instance.name, style = MaterialTheme.typography.bodySmall)
                    Text(progressText.ifBlank { "准备…" }, style = MaterialTheme.typography.bodyMedium)
                }
            },
            confirmButton = { }
        )
    }

    pendingGl?.let { hit ->
        AlertDialog(
            onDismissRequest = { pendingGl = null },
            title = { Text("这个模组要 GL 3.3") },
            text = { Text(ModCompat.warningText(hit.title)) },
            confirmButton = {
                TextButton(onClick = {
                    pendingGl = null
                    install(hit)
                }) { Text("仍然安装") }
            },
            dismissButton = { TextButton(onClick = { pendingGl = null }) { Text("取消") } }
        )
    }

    message?.let { text ->
        AlertDialog(
            onDismissRequest = { message = null },
            title = { Text("完成") },
            text = { Text(text) },
            confirmButton = { TextButton(onClick = { message = null }) { Text("好") } }
        )
    }
}

@Composable
private fun ContentRow(
    hit: ModrinthHit,
    installed: Boolean,
    kind: ProjectType,
    onClick: () -> Unit,
    onInstall: () -> Unit,
    onUninstall: (() -> Unit)? = null
) {
    val cs = MaterialTheme.colorScheme
    val pressSource = remember { MutableInteractionSource() }
    // 地图用第一张截图当封面：地图列表里一张地形图比项目图标更好认。
    val cover = if (kind == ProjectType.MAP) hit.gallery.firstOrNull() else null
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().pressScale(pressSource),
        interactionSource = pressSource
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (cover != null) {
                RemoteImage(
                    url = cover,
                    modifier = Modifier.size(width = 124.dp, height = 70.dp).clip(RoundedCornerShape(11.dp)),
                    widthHint = 420,
                    contentScale = ContentScale.Crop
                )
            } else {
                RemoteIcon(url = hit.icon_url, size = 58.dp, corner = 15.dp)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        hit.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (installed) {
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "已装",
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.primary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(cs.primaryContainer.copy(alpha = 0.7f))
                                .padding(horizontal = 6.dp, vertical = 1.dp)
                        )
                    }
                }
                if (hit.author.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "by " + hit.author,
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    hit.description.ifBlank { "（无简介）" },
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MetaText("↓ " + ModrinthFormat.downloads(hit.downloads))
                    MetaDot()
                    MetaText(ModrinthFormat.relative(hit.date_modified))
                    val tags = hit.display_categories.filter { it != "fabric" && it != "forge" && it != "quilt" && it != "neoforge" }
                        .take(2)
                    tags.forEach { category ->
                        MetaDot()
                        MetaText(ModrinthFormat.category(category))
                    }
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    if (installed) "重装" else "安装",
                    style = MaterialTheme.typography.labelLarge,
                    color = cs.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable(onClick = onInstall)
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
                if (installed && onUninstall != null) {
                    Text(
                        "卸载",
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.error,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable(onClick = onUninstall)
                            .padding(horizontal = 12.dp, vertical = 3.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun MetaText(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1
    )
}

@Composable
private fun MetaDot() {
    Text(
        "·",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.outline,
        modifier = Modifier.padding(horizontal = 4.dp)
    )
}

private fun sampleQuery(kind: ProjectType): String = when (kind) {
    ProjectType.MOD -> "sodium"
    ProjectType.SHADER -> "bsl"
    ProjectType.RESOURCE_PACK -> "faithful"
    ProjectType.MAP -> "terralith"
}

/** 12345 → 12.3k；1_234_567 → 1.2M。 */
private fun formatDownloads(n: Long): String = when {
    n >= 1_000_000 -> String.format("%.1fM", n / 1_000_000.0)
    n >= 1_000 -> String.format("%.1fk", n / 1_000.0)
    else -> n.toString()
}