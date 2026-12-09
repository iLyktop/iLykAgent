package com.ilyk.agent.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ilyk.agent.AgentViewModel
import com.ilyk.agent.ConvSummary

@Composable
fun DrawerContent(
    vm: AgentViewModel,
    onClose: () -> Unit,
    onOpenProviders: () -> Unit,
    onOpenWorkspace: () -> Unit,
    onOpenLinux: () -> Unit,
    onOpenBrowser: () -> Unit,
    onOpenAgentCfg: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val palette = LocalIlykPalette.current
    var renamingConv by remember { mutableStateOf<ConvSummary?>(null) }
    var renameInput by remember { mutableStateOf("") }

    ModalDrawerSheet(
        drawerContainerColor = palette.surface,
        modifier = Modifier.width(300.dp).fillMaxHeight()
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 8.dp)
        ) {
            // Compact pinned Studio Header
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.accent),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.Terminal, contentDescription = null, tint = Color.White, modifier = Modifier.size(19.dp))
                }
                Spacer(Modifier.width(9.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("iLykAgent", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                    Text("Native Studio v2.1 · @iLyktop", fontSize = 11.sp, color = palette.textMuted)
                }
                IconButton(
                    onClick = {
                        val next = when (vm.themeMode) {
                            "auto" -> "light"
                            "light" -> "dark"
                            else -> "auto"
                        }
                        vm.setTheme(next)
                    },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = when (vm.themeMode) {
                            "dark" -> Icons.Rounded.DarkMode
                            "light" -> Icons.Rounded.LightMode
                            else -> Icons.Rounded.Tune
                        },
                        contentDescription = "切换主题",
                        tint = palette.accent,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            // Entire drawer body scrolls smoothly in ONE LazyColumn so history is NEVER squeezed out on small screens!
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                item(key = "new_chat_btn") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.accent)
                            .clickable { vm.newChat(); onClose() }
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, tint = Color.White, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("新建 Agent 对话", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                    }
                }

                // Compact 3x2 Studio Action Tiles (takes half the height of 2x3!)
                item(key = "quick_grid") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 2.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            DrawerCompactTile("API", Icons.Rounded.Key, Modifier.weight(1f)) { onClose(); onOpenProviders() }
                            DrawerCompactTile("文件", Icons.Rounded.FolderOpen, Modifier.weight(1f)) { onClose(); onOpenWorkspace() }
                            DrawerCompactTile(
                                label = "Linux",
                                icon = Icons.Rounded.Terminal,
                                modifier = Modifier.weight(1f),
                                dotColor = if (vm.linuxStatus.alpineReady) palette.ok else palette.warn
                            ) { onClose(); onOpenLinux() }
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            DrawerCompactTile("浏览器", Icons.Rounded.Language, Modifier.weight(1f)) { onClose(); onOpenBrowser() }
                            DrawerCompactTile("工具箱", Icons.Rounded.Build, Modifier.weight(1f)) { onClose(); onOpenAgentCfg() }
                            DrawerCompactTile("设置", Icons.Rounded.Settings, Modifier.weight(1f)) { onClose(); onOpenSettings() }
                        }
                    }
                }

                item(key = "export_md") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(9.dp))
                            .clickable { vm.exportCurrentMarkdown(); onClose() }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Download, null, tint = palette.textSecondary, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(7.dp))
                        Text("导出当前对话为 Markdown", fontSize = 12.5.sp, color = palette.textSecondary)
                    }
                }

                item(key = "history_header") {
                    Column {
                        HorizontalDivider(color = palette.border, modifier = Modifier.padding(bottom = 8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("历史对话", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = palette.textMuted)
                            Text("${vm.convTotal} 条", fontSize = 11.5.sp, color = palette.textMuted)
                        }
                        Spacer(Modifier.height(6.dp))
                        // Compact 38dp Search Box
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(palette.bg)
                                .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Search, null, tint = palette.textMuted, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            androidx.compose.foundation.text.BasicTextField(
                                value = vm.convSearchQuery,
                                onValueChange = { vm.refreshConversations(it) },
                                singleLine = true,
                                textStyle = androidx.compose.ui.text.TextStyle(color = palette.textPrimary, fontSize = 13.sp),
                                cursorBrush = androidx.compose.ui.graphics.SolidColor(palette.accent),
                                modifier = Modifier.weight(1f),
                                decorationBox = { inner ->
                                    if (vm.convSearchQuery.isEmpty()) Text("搜索对话标题...", fontSize = 12.5.sp, color = palette.textMuted)
                                    inner()
                                }
                            )
                            if (vm.convSearchQuery.isNotEmpty()) {
                                Icon(
                                    Icons.Rounded.Close, null, tint = palette.textMuted,
                                    modifier = Modifier.size(16.dp).clickable { vm.refreshConversations("") }
                                )
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                    }
                }

                if (vm.conversations.isEmpty()) {
                    item(key = "empty_hist") {
                        Text(
                            text = if (vm.convSearchQuery.isNotBlank()) "未找到匹配的对话" else "暂无历史对话",
                            color = palette.textMuted,
                            fontSize = 12.5.sp,
                            modifier = Modifier.padding(vertical = 12.dp, horizontal = 6.dp)
                        )
                    }
                }

                items(vm.conversations, key = { it.id }) { item ->
                    val active = item.id == vm.convId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (active) palette.accentSoft else Color.Transparent)
                            .clickable { vm.openConversation(item.id); onClose() }
                            .padding(horizontal = 10.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = item.title,
                            fontSize = 13.5.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (active) palette.accent else palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = { renamingConv = item; renameInput = item.title },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(Icons.Rounded.Edit, null, tint = palette.textMuted, modifier = Modifier.size(15.dp))
                        }
                        IconButton(
                            onClick = { vm.deleteConversation(item.id) },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(Icons.Rounded.DeleteOutline, null, tint = palette.textMuted, modifier = Modifier.size(16.dp))
                        }
                    }
                }

                item(key = "author_footer") {
                    val ctx = androidx.compose.ui.platform.LocalContext.current
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp, bottom = 14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        HorizontalDivider(color = palette.border, modifier = Modifier.padding(bottom = 8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = "www.iLyk.top",
                                fontSize = 11.5.sp,
                                color = palette.accent,
                                modifier = Modifier.clickable {
                                    try { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://www.iLyk.top"))) } catch (_: Exception) {}
                                }
                            )
                            Text("·", fontSize = 11.5.sp, color = palette.textMuted)
                            Text(
                                text = "GitHub @iLyktop",
                                fontSize = 11.5.sp,
                                color = palette.accent,
                                modifier = Modifier.clickable {
                                    try { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://github.com/iLyktop"))) } catch (_: Exception) {}
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    renamingConv?.let { target ->
        AlertDialog(
            onDismissRequest = { renamingConv = null },
            title = { Text("重命名对话") },
            text = {
                OutlinedTextField(
                    value = renameInput,
                    onValueChange = { renameInput = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.renameConversation(target.id, renameInput)
                    renamingConv = null
                }) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { renamingConv = null }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun DrawerCompactTile(
    label: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    dotColor: Color? = null,
    onClick: () -> Unit
) {
    val palette = LocalIlykPalette.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(palette.bg)
            .border(1.dp, palette.border, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box {
            Icon(icon, null, tint = palette.accent, modifier = Modifier.size(18.dp))
            if (dotColor != null) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .align(Alignment.TopEnd)
                        .clip(CircleShape)
                        .background(dotColor)
                )
            }
        }
        Spacer(Modifier.height(3.dp))
        Text(label, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = palette.textPrimary, maxLines = 1)
    }
}
