package dev.mineport.launcher.ui.more

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import dev.mineport.launcher.AppContainer
import dev.mineport.launcher.BuildConfig
import dev.mineport.launcher.device.DeviceProfile
import dev.mineport.launcher.ui.components.PageHeader
import dev.mineport.launcher.ui.motion.EnterFromBottom
import dev.mineport.launcher.ui.motion.pressScale
import dev.mineport.launcher.ui.theme.MonoFontFamily

/**
 * 更多页（UX-14 第五项）。
 *
 * 这一页是**功能地图**，不是垃圾桶：把散在各处的入口按「内容 / 游戏内 / 外观 / 诊断」
 * 分组摆出来，每行都写清楚「点进去能做什么」。游戏内按键这种只能在游戏里操作的，
 * 不做成假入口，改成点了弹「怎么做」的说明。
 *
 * 高频动作（启动 / 下载 / 设置 / 个性化）仍然留在 rail 上，这里只做低频入口与解释。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoreScreen(
    container: AppContainer,
    onOpenInstances: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenDownloads: () -> Unit = {},
    onOpenPersonalize: () -> Unit = {}
) {
    // 三个「只能解释、不能跳转」的入口用同一个对话框承载
    var help by remember { mutableStateOf<HelpTopic?>(null) }

    Scaffold { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            PageHeader("更多", subtitle = "入口与说明")
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                EnterFromBottom(0) {
                    GroupCard("内容") {
                        MoreRow(
                            icon = Icons.Filled.Apps,
                            title = "版本管理",
                            subtitle = "导入、导出、删除本地版本，看完整性",
                            onClick = onOpenInstances
                        )
                        Divider()
                        MoreRow(
                            icon = Icons.Filled.Extension,
                            title = "模组与前置",
                            subtitle = "在下载页搜模组、装前置、启用或禁用",
                            onClick = onOpenDownloads
                        )
                        Divider()
                        MoreRow(
                            icon = Icons.Filled.WbSunny,
                            title = "光影与材质",
                            subtitle = "下载光影包与资源包，装进当前版本",
                            onClick = onOpenDownloads
                        )
                    }
                }

                EnterFromBottom(1) {
                    GroupCard("游戏内") {
                        MoreRow(
                            icon = Icons.Filled.SportsEsports,
                            title = "按键布局",
                            subtitle = "改键、挪位置、调大小 —— 进游戏后操作",
                            onClick = { help = HelpTopic.Keys }
                        )
                        Divider()
                        MoreRow(
                            icon = Icons.Filled.Tune,
                            title = "性能档位与内存",
                            subtitle = "流畅 / 均衡 / 画质，以及内存与渲染后端",
                            onClick = onOpenSettings
                        )
                    }
                }

                EnterFromBottom(2) {
                    GroupCard("外观") {
                        MoreRow(
                            icon = Icons.Filled.Palette,
                            title = "主题与配色",
                            subtitle = "五个主色、深浅模式、主题包导入导出",
                            onClick = onOpenPersonalize
                        )
                    }
                }

                EnterFromBottom(3) {
                    GroupCard("实验") {
                        MoreRow(
                            icon = Icons.Filled.Science,
                            title = "GL 3.3 直通层",
                            subtitle = "自研 GL 3.3 → GLES 3.2：Sodium 已能跑，实验性",
                            onClick = { help = HelpTopic.Gl33 }
                        )
                    }
                }

                EnterFromBottom(4) {
                    GroupCard("诊断") {
                        MoreRow(
                            icon = Icons.Filled.BugReport,
                            title = "诊断与日志",
                            subtitle = "启动日志、崩溃记录、导出诊断包",
                            onClick = onOpenSettings
                        )
                    }
                }

                EnterFromBottom(5) { AboutCard(container.deviceProfile) }
            }
        }
    }

    val topic = help
    if (topic != null) {
        HelpDialog(topic = topic, onDismiss = { help = null })
    }
}

private enum class HelpTopic { Keys, Gl33 }

/** 分组标题 + 白卡片。分组标题用小号大写，和卡片拉开层次。 */
@Composable
private fun GroupCard(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp)
        )
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column { content() }
        }
    }
}

@Composable
private fun Divider() {
    HorizontalDivider(
        color = MaterialTheme.colorScheme.outline,
        modifier = Modifier.padding(start = 48.dp)
    )
}

@Composable
private fun MoreRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    val source = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .pressScale(source)
            .clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** 「怎么做」对话框：游戏内按键没有页面入口，与其藏个别扭的按钮，不如把步骤说清楚。 */
@Composable
private fun HelpDialog(topic: HelpTopic, onDismiss: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val title = if (topic == HelpTopic.Keys) "进游戏后怎么改键" else "GL 3.3 直通层"
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("知道了") } },
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when (topic) {
                    HelpTopic.Keys -> {
                        HelpStep(1, "启动任意版本，进入游戏画面。")
                        HelpStep(2, "左下角有一个蓝色小球，**长按 1.5 秒**进入编辑（轮盘会压暗）。")
                        HelpStep(3, "点一下按键 = 选中，右下角出现绿色手柄；拖它改大小，拖按键本身挪位置，会自动吸附屏幕中线与其它键。")
                        HelpStep(4, "再点一次同一个按键 = 弹改键面板，从 31 个动作里选。")
                        HelpStep(5, "长按中心圆 1.5 秒 = 恢复默认布局；点中心 = 退出编辑。")
                        Text(
                            "平时收起状态可以拖着小球吸到屏幕左右边；展开后 4 秒没操作会自动收起。",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant
                        )
                    }
                    HelpTopic.Gl33 -> {
                        Text(
                            "自研的 GL 3.3 → GLES 3.2 直通层，目标是不靠 GL4ES 也能让 Sodium 这类要 GL 3.1+ 的模组跑起来。",
                            style = MaterialTheme.typography.bodySmall
                        )
                        HelpStep(1, "已完成：180 个 GL 入口（纯转发）、对 LWJGL 谎报 3.3 版本、引擎 shader 的 150 → 320 es 改写。")
                        HelpStep(2, "还没做：FBO / UBO / instancing / 纹理数组（Sodium 真正用的那批）、以及 GL 与 GLES 的语义差异。")
                        HelpStep(3, "现在选它启动会失败或黑屏——在「版本 → 齿轮 → 渲染后端」里能选到，选了会有红字警告。")
                        Text(
                            "入口在版本设置的「渲染后端」，接线已经通了；等入口补齐后不改 UI 就能直接用。",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant
                        )
                    }
                }
            }
        }
    )
}

@Composable
private fun HelpStep(index: Int, text: String) {
    val cs = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.Top) {
        Text(
            index.toString(),
            style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily),
            color = cs.primary,
            modifier = Modifier
                .background(cs.primaryContainer, RoundedCornerShape(6.dp))
                .padding(horizontal = 6.dp, vertical = 1.dp)
        )
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.bodySmall)
    }
}

/** 关于：版本号 + 设备画像。等宽数字，位数变化不抖。 */
@Composable
private fun AboutCard(profile: DeviceProfile) {
    val cs = MaterialTheme.colorScheme
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = cs.surface),
        border = BorderStroke(1.dp, cs.outline)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Info, contentDescription = null, tint = cs.primary)
                Spacer(Modifier.width(10.dp))
                Text("关于 Mineport", style = MaterialTheme.typography.titleMedium)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(cs.surfaceVariant, RoundedCornerShape(10.dp))
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "v${BuildConfig.VERSION_NAME}-alpha",
                    style = MaterialTheme.typography.titleMedium.copy(fontFamily = MonoFontFamily),
                    color = cs.primary
                )
                Spacer(Modifier.weight(1f))
                Text(
                    if (BuildConfig.DEBUG) "debug" else "release",
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily),
                    color = cs.onSurfaceVariant
                )
            }
            InfoLine("设备", "${profile.manufacturer} ${profile.model}")
            InfoLine("SoC", "${profile.socModel} · ${profile.coreCount} 核")
            InfoLine("内存", "${profile.totalRamMB} MB" + if (profile.isLowRamDevice) " · 低内存" else "")
            InfoLine("图形", "${profile.glEsVersion} · Vulkan " + if (profile.vulkanSupported) "✓" else "✗")
            InfoLine("系统", "Android ${profile.androidRelease} (API ${profile.sdkInt}) · ${profile.abi}")
            Spacer(Modifier.height(2.dp))
            Text(
                "为 Android 定制的 Minecraft 启动器。本版本只支持 arm64 与 1.20.1 起的版本。",
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(56.dp)
        )
        Text(
            value,
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}