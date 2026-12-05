package dev.mineport.launcher.ui.downloads

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mineport.launcher.mod.ModrinthClient
import dev.mineport.launcher.mod.ModrinthFormat
import dev.mineport.launcher.mod.ModrinthHit
import dev.mineport.launcher.mod.ModrinthProject
import dev.mineport.launcher.mod.ModrinthVersion
import dev.mineport.launcher.mod.ProjectType
import dev.mineport.launcher.ui.motion.PixelDotsLoading
import dev.mineport.launcher.ui.components.RemoteImage
import dev.mineport.launcher.ui.components.RemoteIcon
import dev.mineport.launcher.ui.components.VersionGlyph

/**
 * 下载页的详情页。
 *
 * 三块信息：**这个项目是什么**（图标、作者、标签、正文、截图）、
 * **有哪些版本**（按当前实例的游戏版本/加载器过滤）、**装/卸**。
 *
 * 数据只请求一次 `/v2/project/{id}` + 版本列表；作者名再补一个 team 接口。
 * 列表里带过来的 [hit] 先顶上，详情到货后再替换——这样点进来不会先空一屏。
 */
@Composable
fun ContentDetailScreen(
    hit: ModrinthHit,
    kind: ProjectType,
    gameVersion: String,
    loader: String,
    installed: Boolean,
    busy: Boolean,
    stage: String,
    onBack: () -> Unit,
    onInstall: () -> Unit,
    onUninstall: () -> Unit
) {
    var project by remember(hit.project_id) { mutableStateOf<ModrinthProject?>(null) }
    var members by remember(hit.project_id) { mutableStateOf<List<String>>(emptyList()) }
    var versions by remember(hit.project_id) { mutableStateOf<List<ModrinthVersion>>(emptyList()) }
    var versionsLoaded by remember(hit.project_id) { mutableStateOf(false) }
    var failed by remember(hit.project_id) { mutableStateOf(false) }
    var reloadKey by remember(hit.project_id) { mutableStateOf(0) }

    LaunchedEffect(hit.project_id, reloadKey) {
        failed = false
        val result = ModrinthClient.project(hit.project_id)
        project = result.getOrNull()
        failed = result.isFailure
        val loaded = project
        if (loaded != null && loaded.team.isNotBlank()) {
            members = ModrinthClient.teamMembers(loaded.team)
        }
        versions = ModrinthClient.allVersions(hit.project_id)
        versionsLoaded = true
    }

    val usableVersions = remember(versions, gameVersion, loader) {
        versions.filter { version ->
            (gameVersion.isBlank() || version.game_versions.contains(gameVersion)) &&
                (!kind.needsLoader || loader.isBlank() || version.loaders.contains(loader))
        }
    }
    val author = members.firstOrNull()?.takeIf { it.isNotBlank() } ?: hit.author

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        DetailTopBar(
            hit = hit,
            installed = installed,
            busy = busy,
            onBack = onBack,
            onInstall = onInstall,
            onUninstall = onUninstall
        )
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 20.dp, end = 20.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Column(
                modifier = Modifier
                    .weight(0.62f)
                    .verticalScroll(rememberScrollState())
            ) {
                DetailHeader(hit = hit, project = project, author = author)
                if (busy) {
                    Text(
                        stage.ifBlank { "安装中…" },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                if (failed) {
                    TextButton(onClick = { reloadKey++ }) { Text("详情加载失败，点这里重试") }
                }
                val gallery = project?.gallery?.map { it.url }.orEmpty().ifEmpty { hit.gallery }
                if (gallery.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(gallery) { url ->
                            RemoteImage(
                                url = url,
                                modifier = Modifier
                                    .width(186.dp)
                                    .height(105.dp)
                                    .clip(RoundedCornerShape(10.dp)),
                                widthHint = 640,
                                contentScale = ContentScale.Crop
                            )
                        }
                    }
                }
                val body = project?.body.orEmpty()
                if (body.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = ModrinthFormat.plainBody(body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = MaterialTheme.typography.bodyMedium.lineHeight
                    )
                }
                Spacer(Modifier.height(16.dp))
            }

            Column(modifier = Modifier.weight(0.38f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "可用版本",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (versionsLoaded) usableVersions.size.toString() else "…",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.weight(1f))
                    if (versionsLoaded && usableVersions.isEmpty()) {
                        Text(
                            "没有匹配 " + gameVersion + " 的版本",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                when {
                    !versionsLoaded -> Box(
                        Modifier.fillMaxWidth().padding(top = 18.dp),
                        contentAlignment = Alignment.Center
                    ) { PixelDotsLoading(color = MaterialTheme.colorScheme.primary) }

                    else -> LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        contentPadding = PaddingValues(bottom = 12.dp)
                    ) {
                        items(usableVersions, key = { it.id }) { version ->
                            VersionRow(version = version, latest = version === usableVersions.firstOrNull())
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailTopBar(
    hit: ModrinthHit,
    installed: Boolean,
    busy: Boolean,
    onBack: () -> Unit,
    onInstall: () -> Unit,
    onUninstall: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 16.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回列表")
        }
        Text(
            text = hit.title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (installed) {
            OutlinedButton(onClick = onUninstall, enabled = !busy) { Text("卸载") }
            Spacer(Modifier.width(8.dp))
        }
        Button(onClick = onInstall, enabled = !busy) {
            if (busy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary
                )
            } else {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
            }
            Spacer(Modifier.width(6.dp))
            Text(if (installed) "重新安装" else "安装")
        }
    }
}

@Composable
private fun DetailHeader(hit: ModrinthHit, project: ModrinthProject?, author: String) {
    val cs = MaterialTheme.colorScheme
    Row(modifier = Modifier.fillMaxWidth()) {
        RemoteIcon(url = hit.icon_url, size = 78.dp, corner = 18.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                hit.title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "by " + (author.ifBlank { "未知作者" }) +
                    if (project?.license?.name != null) " · " + project.license.name else "",
                style = MaterialTheme.typography.labelMedium,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(6.dp))
            val chips = (project?.categories ?: hit.display_categories.ifEmpty { hit.categories }).take(5)
            if (chips.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    chips.forEach { category ->
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(cs.secondaryContainer)
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                ModrinthFormat.category(category),
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSecondaryContainer
                            )
                        }
                    }
                }
            }
        }
    }
    Spacer(Modifier.height(10.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
        Stat("下载量", ModrinthFormat.downloads(project?.downloads ?: hit.downloads))
        Stat("关注", ModrinthFormat.downloads(project?.followers ?: hit.follows))
        Stat("更新", ModrinthFormat.relative(project?.updated ?: hit.date_modified))
        Stat("平台", "Modrinth")
    }
    Spacer(Modifier.height(6.dp))
    Text(
        hit.description,
        style = MaterialTheme.typography.bodySmall,
        color = cs.onSurfaceVariant,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
private fun Stat(label: String, value: String) {
    Column {
        Text(
            value,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun VersionRow(version: ModrinthVersion, latest: Boolean) {
    val cs = MaterialTheme.colorScheme
    val file = version.files.firstOrNull { it.primary } ?: version.files.firstOrNull()
    val snapshot = Regex("(?i)(snapshot|pre|rc|beta|alpha)").containsMatchIn(version.version_number)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (latest) cs.primaryContainer.copy(alpha = 0.45f) else Color.Transparent)
            .padding(horizontal = 6.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        VersionGlyph(size = 22.dp, snapshot = snapshot)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    version.version_number,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (latest) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "最新",
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.primary
                    )
                }
            }
            Text(
                ModrinthFormat.dateTime(version.date_published) +
                    if (file != null && file.filename.isNotBlank()) " · " + file.filename else "",
                style = MaterialTheme.typography.labelSmall,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}