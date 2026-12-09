package com.ilyk.agent.ui

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ilyk.agent.AgentViewModel
import com.ilyk.agent.AttachmentItem
import com.ilyk.agent.ChatMessage
import com.ilyk.agent.FileUtils
import com.ilyk.agent.PendingDangerConfirm
import com.ilyk.agent.TodoEntry
import com.ilyk.agent.ToolRegistry
import com.ilyk.agent.ToolStepItem
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun ChatScreen(
    vm: AgentViewModel,
    onOpenDrawer: () -> Unit,
    onOpenProviders: () -> Unit,
    onOpenModelPicker: () -> Unit,
    onOpenRolePicker: () -> Unit,
    onOpenWorkspace: () -> Unit,
    onOpenLinux: () -> Unit,
    onOpenBrowser: () -> Unit,
    onOpenAgentCfg: () -> Unit,
    onOpenThink: () -> Unit,
    onOpenWebSearch: () -> Unit,
    onPickAttachments: () -> Unit,
    onRenameTitle: () -> Unit
) {
    val palette = LocalIlykPalette.current
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val enabledCount = ToolRegistry.enabledTools(vm.agentCfg).size

    val showScrollDown by remember {
        derivedStateOf {
            val total = listState.layoutInfo.totalItemsCount
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            total > 1 && last < total - 1
        }
    }

    // Auto scroll when new messages or streaming updates arrive near bottom
    LaunchedEffect(vm.messages.size, vm.messages.lastOrNull()?.text?.length, vm.messages.lastOrNull()?.toolSteps?.size) {
        if (vm.messages.isNotEmpty()) {
            val total = listState.layoutInfo.totalItemsCount
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            if (total == 0 || last >= total - 2) {
                listState.scrollToItem(vm.messages.size - 1)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.bg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        // 1. Sleek Top App Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.surface)
                .padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onOpenDrawer) {
                Icon(Icons.Rounded.Menu, contentDescription = "菜单", tint = palette.textPrimary)
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { if (vm.convId != null) onRenameTitle() else onOpenModelPicker() }
                    .padding(horizontal = 4.dp, vertical = 2.dp)
            ) {
                Text(
                    text = vm.convTitle,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val prov = vm.currentProvider()
                val roleName = vm.currentRole()?.name ?: "默认助手"
                val sub = if (vm.modelSel != null) "$roleName · ${vm.modelSel!!.model}${prov?.let { " (${it.name})" } ?: ""}"
                else "点击配置 Anthropic / OpenAI API"
                Text(
                    text = sub,
                    fontSize = 11.5.sp,
                    color = if (vm.modelSel != null) palette.textMuted else palette.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable { onOpenModelPicker() }
                )
            }
            IconButton(onClick = onOpenWorkspace) {
                Icon(Icons.Rounded.FolderOpen, contentDescription = "项目文件", tint = palette.textSecondary)
            }
            IconButton(onClick = onOpenLinux) {
                Box {
                    Icon(Icons.Rounded.Terminal, contentDescription = "Linux 环境", tint = palette.textSecondary)
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .align(Alignment.TopEnd)
                            .clip(CircleShape)
                            .background(if (vm.linuxStatus.alpineReady) palette.ok else palette.warn)
                            .border(1.5.dp, palette.surface, CircleShape)
                    )
                }
            }
            IconButton(onClick = onOpenBrowser) {
                Icon(Icons.Rounded.Language, contentDescription = "无头浏览器", tint = palette.textSecondary)
            }
            IconButton(onClick = { vm.newChat() }) {
                Icon(Icons.Rounded.Add, contentDescription = "新建对话", tint = palette.textPrimary)
            }
        }
        HorizontalDivider(color = palette.border, thickness = 0.8.dp)

        // 2. Compact Studio Status Strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.bg)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StatusPill(
                icon = Icons.Rounded.SmartToy,
                label = if (vm.agentCfg.enabled) "Agent 开 ($enabledCount)" else "纯对话模式",
                active = vm.agentCfg.enabled,
                onClick = { vm.toggleAgentMode() }
            )
            StatusPill(
                icon = Icons.Rounded.FolderOpen,
                label = vm.currentProject().name,
                active = false,
                onClick = onOpenWorkspace
            )
            val instPreview = vm.linuxStatus.installedList.filter { it != "sh" && it != "apk" }.take(3).joinToString("/")
            StatusPill(
                icon = Icons.Rounded.Terminal,
                label = when {
                    vm.linuxStatus.installing -> "Linux 安装中..."
                    vm.linuxStatus.alpineReady && instPreview.isNotEmpty() -> "Alpine ($instPreview)"
                    vm.linuxStatus.alpineReady -> "Alpine 就绪 (点此装工具)"
                    else -> "Linux 初始化中..."
                },
                active = false,
                okStyle = vm.linuxStatus.alpineReady,
                onClick = onOpenLinux
            )
            StatusPill(
                icon = Icons.Rounded.Build,
                label = "工具箱",
                active = false,
                onClick = onOpenAgentCfg
            )
        }

        // 3. Messages Area + Floating Scroll-to-Bottom Button (cleanly above composer!)
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (vm.messages.isEmpty()) {
                WelcomeEmptyView(
                    vm = vm,
                    onOpenProviders = onOpenProviders,
                    onOpenLinux = onOpenLinux,
                    onPickPrompt = { vm.inputText = it }
                )
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    itemsIndexed(vm.messages, key = { _, m -> m.id }) { index, msg ->
                        MessageItemView(
                            msg = msg,
                            index = index,
                            vm = vm
                        )
                    }
                    vm.pendingDanger?.let { danger ->
                        item(key = "danger_confirm") {
                            DangerConfirmCard(
                                danger = danger,
                                onAllow = { vm.resolveDangerConfirm(true) },
                                onDeny = { vm.resolveDangerConfirm(false) }
                            )
                        }
                    }
                }
            }

            if (showScrollDown) {
                SmallFloatingActionButton(
                    onClick = {
                        scope.launch {
                            if (vm.messages.isNotEmpty()) listState.animateScrollToItem(vm.messages.size - 1)
                        }
                    },
                    containerColor = palette.surface,
                    contentColor = palette.accent,
                    shape = CircleShape,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 14.dp, bottom = 10.dp)
                        .border(1.dp, palette.border, CircleShape)
                ) {
                    Icon(Icons.Rounded.ArrowDownward, contentDescription = "回到底部", modifier = Modifier.size(18.dp))
                }
            }
        }

        // 4. Elevated Native Composer
        ComposerBar(
            vm = vm,
            onOpenProviders = onOpenProviders,
            onOpenRolePicker = onOpenRolePicker,
            onOpenThink = onOpenThink,
            onOpenWebSearch = onOpenWebSearch,
            onPickAttachments = onPickAttachments
        )
    }
}

@Composable
private fun StatusPill(
    icon: ImageVector,
    label: String,
    active: Boolean,
    okStyle: Boolean = false,
    onClick: () -> Unit
) {
    val palette = LocalIlykPalette.current
    val bg = when {
        active -> palette.accentSoft
        okStyle -> palette.okSoft
        else -> palette.surface
    }
    val borderColor = when {
        active -> palette.accent.copy(alpha = 0.55f)
        okStyle -> palette.ok.copy(alpha = 0.4f)
        else -> palette.border
    }
    val tint = when {
        active -> palette.accent
        okStyle -> palette.ok
        else -> palette.textSecondary
    }
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(99.dp))
            .background(bg)
            .border(1.dp, borderColor, RoundedCornerShape(99.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(5.dp))
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = if (active || okStyle) FontWeight.SemiBold else FontWeight.Medium,
            color = tint,
            maxLines = 1
        )
    }
}

@Composable
private fun WelcomeEmptyView(
    vm: AgentViewModel,
    onOpenProviders: () -> Unit,
    onOpenLinux: () -> Unit,
    onPickPrompt: (String) -> Unit
) {
    val palette = LocalIlykPalette.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(palette.accent),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.Terminal, null, tint = Color.White, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.height(10.dp))
        Text("iLykAgent Studio", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
        Spacer(Modifier.height(4.dp))
        Text(
            "纯原生安卓本地 AI Agent 工作站 · 内置 Alpine Linux 3.21、无头 Chromium 浏览器与 21 项工具",
            fontSize = 12.5.sp,
            color = palette.textMuted,
            lineHeight = 18.sp,
            modifier = Modifier.padding(horizontal = 6.dp)
        )
        Spacer(Modifier.height(14.dp))

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            WelcomeCard(
                icon = Icons.Rounded.Key,
                title = if (vm.providers.isEmpty()) "1. 添加模型 API" else "管理 API (${vm.providers.size})",
                desc = "直连 Anthropic / OpenAI / DeepSeek / 中转站",
                highlight = vm.providers.isEmpty(),
                modifier = Modifier.weight(1f),
                onClick = onOpenProviders
            )
            WelcomeCard(
                icon = Icons.Rounded.Terminal,
                title = if (vm.linuxStatus.installedList.size > 3) "Linux 已就绪" else "2. 一键装 Linux 工具",
                desc = "Alpine 3.21 一键安装 Python3 / Node / Git",
                highlight = vm.linuxStatus.installedList.size <= 3,
                modifier = Modifier.weight(1f),
                onClick = onOpenLinux
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            WelcomeCard(
                icon = Icons.Rounded.Language,
                title = "操控无头浏览器",
                desc = "打开动态网页、提取内容并实时 PNG 截图",
                modifier = Modifier.weight(1f),
                onClick = { onPickPrompt("用无头浏览器打开 https://news.ycombinator.com，提取前 5 条热门新闻翻译总结，并截图保存。") }
            )
            WelcomeCard(
                icon = Icons.Rounded.Code,
                title = "创建项目并运行",
                desc = "在 /workspace 写代码、用 Linux 执行验证",
                modifier = Modifier.weight(1f),
                onClick = { onPickPrompt("在当前项目写一个漂亮的番茄钟单页应用 index.html，写完后检查并告诉我怎么预览。") }
            )
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun WelcomeCard(
    icon: ImageVector,
    title: String,
    desc: String,
    highlight: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val palette = LocalIlykPalette.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(if (highlight) palette.accentSoft else palette.surface)
            .border(1.dp, if (highlight) palette.accent.copy(alpha = 0.45f) else palette.border, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(14.dp)
    ) {
        Icon(icon, null, tint = palette.accent, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(8.dp))
        Text(title, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
        Spacer(Modifier.height(4.dp))
        Text(desc, fontSize = 11.5.sp, color = palette.textMuted, lineHeight = 16.sp)
    }
}

@Composable
private fun MessageItemView(
    msg: ChatMessage,
    index: Int,
    vm: AgentViewModel
) {
    val palette = LocalIlykPalette.current
    val context = LocalContext.current

    if (msg.role == "user") {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.End
        ) {
            if (msg.attachments.isNotEmpty()) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    msg.attachments.forEach { att ->
                        AttachmentChipView(att) { src -> vm.lightboxSource = src }
                    }
                }
            }
            if (msg.text.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .widthIn(max = 310.dp)
                        .clip(RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp))
                        .background(palette.userBubble)
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Text(msg.text, color = palette.textPrimary, fontSize = 14.5.sp, lineHeight = 21.sp)
                }
            }
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MsgActionText("编辑", Icons.Rounded.Edit) { vm.startEditMessage(index) }
                MsgActionText("重发", Icons.Rounded.Refresh) { vm.resendMessage(index) }
                MsgActionText("复制", Icons.Rounded.ContentCopy) { FileUtils.copyToClipboard(context, msg.text) }
                MsgActionText("删除", Icons.Rounded.DeleteOutline) { vm.deleteMessage(index) }
            }
        }
    } else {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Model name header
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier.size(20.dp).clip(CircleShape).background(palette.accentSoft),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.AutoAwesome, null, tint = palette.accent, modifier = Modifier.size(12.dp))
                }
                Spacer(Modifier.width(6.dp))
                Text(
                    text = msg.model.ifBlank { "AI Agent" },
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.accent
                )
                if (msg.isStreaming && msg.statusHint.isNotEmpty()) {
                    Spacer(Modifier.width(8.dp))
                    CircularProgressIndicator(modifier = Modifier.size(11.dp), strokeWidth = 1.6.dp, color = palette.accent)
                    Spacer(Modifier.width(5.dp))
                    Text(msg.statusHint, fontSize = 11.5.sp, color = palette.textMuted)
                }
            }

            // Collapsible Search Result
            if (msg.searchSummary.isNotBlank()) {
                CollapsibleInfoCard(
                    icon = Icons.Rounded.Search,
                    title = "联网搜索结果 ${if (msg.searchMeta.isNotBlank()) "(${msg.searchMeta})" else ""}",
                    body = msg.searchSummary
                )
            }

            // Collapsible Vision Caption
            if (msg.visionCaption.isNotBlank()) {
                CollapsibleInfoCard(
                    icon = Icons.Rounded.Image,
                    title = "识图代理结果 ${if (msg.visionMeta.isNotBlank()) "(${msg.visionMeta})" else ""}",
                    body = msg.visionCaption
                )
            }

            // Collapsible Deep Thinking
            if (msg.reasoning.isNotBlank()) {
                CollapsibleInfoCard(
                    icon = Icons.Rounded.Psychology,
                    title = if (msg.isStreaming && msg.text.isEmpty()) "正在深度思考..."
                    else "已深度思考${if (msg.reasoningTime.isNotBlank()) " (${msg.reasoningTime}s)" else ""}",
                    body = msg.reasoning,
                    defaultExpanded = msg.isStreaming && msg.text.isEmpty()
                )
            }

            // Live Todo Progress Card
            if (msg.todos.isNotEmpty()) {
                TodoListCard(msg.todos)
            }

            // Agent Tool Execution Cards
            if (msg.toolSteps.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    msg.toolSteps.forEach { step ->
                        ToolStepCard(step) { absPath -> vm.lightboxSource = absPath }
                    }
                }
            }

            // Generated Images (supports https://, data:base64, and local files!)
            if (msg.generatedImages.isNotEmpty()) {
                msg.generatedImages.forEach { src ->
                    AsyncChatImage(
                        src = src,
                        contentDescription = "生成图片",
                        modifier = Modifier
                            .fillMaxWidth(0.9f)
                            .clip(RoundedCornerShape(14.dp))
                            .border(1.dp, palette.border, RoundedCornerShape(14.dp))
                            .clickable { vm.lightboxSource = src }
                    )
                }
            }

            // Assistant Text Bubble
            if (msg.text.isNotEmpty() || (msg.isStreaming && msg.toolSteps.isEmpty() && msg.reasoning.isEmpty())) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(4.dp, 18.dp, 18.dp, 18.dp))
                        .background(palette.assistantBubble)
                        .border(1.dp, palette.border, RoundedCornerShape(4.dp, 18.dp, 18.dp, 18.dp))
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    if (msg.text.isEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = palette.accent)
                            Spacer(Modifier.width(8.dp))
                            Text(msg.statusHint.ifBlank { "思考中..." }, fontSize = 13.5.sp, color = palette.textMuted)
                        }
                    } else if (msg.isStreaming) {
                        Text(
                            text = msg.text,
                            color = palette.textPrimary,
                            fontSize = 14.5.sp,
                            lineHeight = 22.sp
                        )
                    } else {
                        MarkdownTextView(
                            markdown = msg.text,
                            onPreviewHtml = { html -> vm.htmlPreviewCode = html },
                            onClickImage = { imgUrl -> vm.lightboxSource = imgUrl }
                        )
                    }
                }
            }

            if (!msg.isStreaming) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        MsgActionText("复制", Icons.Rounded.ContentCopy) { FileUtils.copyToClipboard(context, msg.text) }
                        MsgActionText("重新生成", Icons.Rounded.Refresh) { vm.regenerateMessage(index) }
                        MsgActionText("删除", Icons.Rounded.DeleteOutline) { vm.deleteMessage(index) }
                    }
                    if (msg.replyTime.isNotBlank()) {
                        Text(msg.replyTime.substringAfter(" "), fontSize = 11.sp, color = palette.textMuted)
                    }
                }
            }
        }
    }
}

@Composable
private fun MsgActionText(label: String, icon: ImageVector, onClick: () -> Unit) {
    val palette = LocalIlykPalette.current
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = palette.textMuted, modifier = Modifier.size(13.dp))
        Spacer(Modifier.width(3.dp))
        Text(label, fontSize = 11.5.sp, color = palette.textMuted)
    }
}

@Composable
private fun CollapsibleInfoCard(
    icon: ImageVector,
    title: String,
    body: String,
    defaultExpanded: Boolean = false
) {
    val palette = LocalIlykPalette.current
    var expanded by remember { mutableStateOf(defaultExpanded) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(palette.thinkBg)
            .border(1.dp, palette.border, RoundedCornerShape(12.dp))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, null, tint = palette.accent, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(7.dp))
            Text(title, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = palette.accent, modifier = Modifier.weight(1f))
            Icon(
                if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                null, tint = palette.textMuted, modifier = Modifier.size(18.dp)
            )
        }
        AnimatedVisibility(visible = expanded) {
            Column {
                HorizontalDivider(color = palette.border)
                Text(
                    text = body,
                    fontSize = 12.5.sp,
                    color = palette.textSecondary,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }
    }
}

@Composable
private fun ToolStepCard(step: ToolStepItem, onOpenScreenshot: (String) -> Unit) {
    val palette = LocalIlykPalette.current
    var expanded by remember { mutableStateOf(false) }

    val toolIcon = when {
        step.name.startsWith("browser_") -> Icons.Rounded.Language
        step.name in setOf("bash", "run_python", "install_package") -> Icons.Rounded.Terminal
        step.name in setOf("web_search", "http_request") -> Icons.Rounded.Search
        else -> Icons.Rounded.Description
    }
    val borderColor = when (step.status) {
        "running" -> palette.accent
        "error" -> palette.danger
        else -> palette.border
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(palette.surface)
            .border(1.dp, borderColor, RoundedCornerShape(12.dp))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
                .padding(horizontal = 11.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(toolIcon, null, tint = palette.accent, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(7.dp))
            Text(step.name, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = palette.accent)
            Spacer(Modifier.width(8.dp))
            Text(
                text = step.summary,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                color = palette.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(6.dp))
            when (step.status) {
                "running" -> CircularProgressIndicator(modifier = Modifier.size(13.dp), strokeWidth = 1.8.dp, color = palette.accent)
                "error" -> Icon(Icons.Rounded.ErrorOutline, null, tint = palette.danger, modifier = Modifier.size(15.dp))
                else -> {
                    Icon(Icons.Rounded.CheckCircle, null, tint = palette.ok, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(3.dp))
                    Text("${step.durationSec}s", fontSize = 11.sp, color = palette.textMuted)
                }
            }
        }

        // Inline PNG screenshot thumbnail if browser_screenshot succeeded!
        step.screenshotAbsPath?.let { absPath ->
            val bmp = remember(absPath) { decodeImageSource(absPath) }
            if (bmp != null) {
                Image(
                    bitmap = bmp,
                    contentDescription = "浏览器截图",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .padding(start = 11.dp, end = 11.dp, bottom = 9.dp)
                        .height(150.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                        .clickable { onOpenScreenshot(absPath) }
                )
            }
        }

        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.thinkBg)
                    .padding(11.dp)
            ) {
                Text("参数", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = palette.textMuted)
                Text(
                    text = step.argsJson,
                    fontSize = 11.5.sp,
                    fontFamily = FontFamily.Monospace,
                    color = palette.textSecondary,
                    lineHeight = 16.sp
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = if (step.errorText != null) "错误" else "输出",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (step.errorText != null) palette.danger else palette.textMuted
                )
                Text(
                    text = step.errorText ?: step.resultText.ifBlank { "(执行中...)" },
                    fontSize = 11.5.sp,
                    fontFamily = FontFamily.Monospace,
                    color = if (step.errorText != null) palette.danger else palette.textPrimary,
                    lineHeight = 16.sp
                )
            }
        }
    }
}

@Composable
private fun TodoListCard(todos: List<TodoEntry>) {
    val palette = LocalIlykPalette.current
    val done = todos.count { it.status == "completed" }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(palette.surface)
            .border(1.dp, palette.border, RoundedCornerShape(12.dp))
            .padding(12.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Agent 任务规划", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = palette.accent)
            Text("$done / ${todos.size}", fontSize = 12.sp, color = palette.textMuted)
        }
        Spacer(Modifier.height(6.dp))
        todos.forEach { t ->
            val icon = when (t.status) {
                "completed" -> Icons.Rounded.CheckCircle
                "in_progress" -> Icons.Rounded.Schedule
                else -> Icons.Rounded.RadioButtonUnchecked
            }
            val tint = when (t.status) {
                "completed" -> palette.ok
                "in_progress" -> palette.accent
                else -> palette.textMuted
            }
            Row(modifier = Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = tint, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(7.dp))
                Text(
                    text = t.content,
                    fontSize = 13.sp,
                    color = if (t.status == "completed") palette.textMuted else palette.textPrimary,
                    textDecoration = if (t.status == "completed") TextDecoration.LineThrough else TextDecoration.None
                )
            }
        }
    }
}

@Composable
private fun DangerConfirmCard(
    danger: PendingDangerConfirm,
    onAllow: () -> Unit,
    onDeny: () -> Unit
) {
    val palette = LocalIlykPalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(palette.accentSoft)
            .border(1.5.dp, palette.accent, RoundedCornerShape(14.dp))
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.WarningAmber, null, tint = palette.accent, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            Text("高危命令安全确认 (${danger.toolName})", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = palette.accent)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = danger.commandPreview,
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            color = Color.White,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(palette.codeBg)
                .padding(10.dp)
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = onAllow,
                colors = ButtonDefaults.buttonColors(containerColor = palette.ok),
                modifier = Modifier.weight(1f)
            ) { Text("允许执行") }
            OutlinedButton(
                onClick = onDeny,
                modifier = Modifier.weight(1f)
            ) { Text("拒绝", color = palette.danger) }
        }
    }
}

@Composable
private fun AttachmentChipView(att: AttachmentItem, onClickImage: (String) -> Unit) {
    val palette = LocalIlykPalette.current
    if (att.kind == "image") {
        val src = att.localAbsPath ?: att.dataUrl
        val bmp = remember(src) { src?.let { decodeImageSource(it) } }
        if (bmp != null) {
            Image(
                bitmap = bmp,
                contentDescription = att.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                    .clickable { if (src != null) onClickImage(src) }
            )
            return
        }
    }
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(palette.surface)
            .border(1.dp, palette.border, RoundedCornerShape(10.dp))
            .padding(horizontal = 9.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Rounded.Description, null, tint = palette.accent, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(5.dp))
        Text(att.name, fontSize = 12.sp, color = palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 140.dp))
    }
}

@Composable
private fun ComposerBar(
    vm: AgentViewModel,
    onOpenProviders: () -> Unit,
    onOpenRolePicker: () -> Unit,
    onOpenThink: () -> Unit,
    onOpenWebSearch: () -> Unit,
    onPickAttachments: () -> Unit
) {
    val palette = LocalIlykPalette.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.surface)
            .border(0.8.dp, palette.border)
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        // Edit Banner
        if (vm.editMsgIndex != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.accentSoft)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("正在编辑历史消息，发送后将替换后续回复", fontSize = 12.sp, color = palette.accent)
                Text(
                    "取消",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.accent,
                    modifier = Modifier.clickable { vm.cancelEdit() }
                )
            }
        }

        // Model & Role Quick Chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(bottom = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            val roleName = vm.currentRole()?.name ?: "默认助手"
            ChipPill(text = roleName, selected = vm.roleId != null, onClick = onOpenRolePicker)
            val chatProviders = vm.providers.filter { it.format != "image" }
            if (chatProviders.isEmpty()) {
                ChipPill(text = "+ 添加模型 API Key", selected = true, onClick = onOpenProviders)
            } else {
                chatProviders.forEach { p ->
                    p.models.forEach { m ->
                        val isSel = vm.modelSel?.providerId == p.id && vm.modelSel?.model == m
                        ChipPill(text = m, selected = isSel, onClick = { vm.selectModel(p.id, m) })
                    }
                }
            }
        }

        // Pending Attachments Preview
        if (vm.pendingAttachments.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(bottom = 7.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                vm.pendingAttachments.forEachIndexed { idx, att ->
                    Box {
                        AttachmentChipView(att) { src -> vm.lightboxSource = src }
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .align(Alignment.TopEnd)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.72f))
                                .clickable { vm.removePendingAttachment(idx) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Close, null, tint = Color.White, modifier = Modifier.size(12.dp))
                        }
                    }
                }
            }
        }

        // Input Card
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = palette.bg,
            modifier = Modifier
                .fillMaxWidth()
                .border(1.2.dp, palette.border, RoundedCornerShape(20.dp))
        ) {
            Column(modifier = Modifier.padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 6.dp)) {
                BasicTextField(
                    value = vm.inputText,
                    onValueChange = { vm.inputText = it },
                    textStyle = TextStyle(color = palette.textPrimary, fontSize = 14.5.sp, lineHeight = 20.sp),
                    cursorBrush = SolidColor(palette.accent),
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth().padding(end = 6.dp),
                    decorationBox = { inner ->
                        if (vm.inputText.isEmpty()) {
                            Text(
                                text = when {
                                    vm.imgGenOn -> "描述你想要生成的图片..."
                                    vm.agentCfg.enabled -> "给 Agent 下达任务（写代码 / 跑 Linux / 操控无头浏览器）..."
                                    else -> "输入消息与 AI 对话..."
                                },
                                color = palette.textMuted,
                                fontSize = 14.sp
                            )
                        }
                        inner()
                    }
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ComposerToolIcon(Icons.Rounded.SmartToy, "Agent", vm.agentCfg.enabled) { vm.toggleAgentMode() }
                    ComposerToolIcon(Icons.Rounded.Search, "联网搜索", vm.webSearchOn) { onOpenWebSearch() }
                    ComposerToolIcon(Icons.Rounded.Image, "生图模式", vm.imgGenOn) { vm.imgGenOn = !vm.imgGenOn }
                    ComposerToolIcon(Icons.Rounded.Lightbulb, "思考深度", vm.thinkLevel >= 2) { onOpenThink() }
                    ComposerToolIcon(Icons.Rounded.AttachFile, "上传附件", false) { onPickAttachments() }
                    Spacer(Modifier.weight(1f))

                    // Send / Stop Button
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(if (vm.isStreaming) palette.danger else palette.accent)
                            .clickable {
                                if (vm.isStreaming) vm.stopGeneration() else vm.sendMessage()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (vm.isStreaming) Icons.Rounded.Stop else Icons.Rounded.ArrowUpward,
                            contentDescription = if (vm.isStreaming) "停止" else "发送",
                            tint = Color.White,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChipPill(text: String, selected: Boolean, onClick: () -> Unit) {
    val palette = LocalIlykPalette.current
    Text(
        text = text,
        fontSize = 12.sp,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        color = if (selected) Color.White else palette.textSecondary,
        modifier = Modifier
            .clip(RoundedCornerShape(99.dp))
            .background(if (selected) palette.accent else palette.bg)
            .border(1.dp, if (selected) palette.accent else palette.border, RoundedCornerShape(99.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 5.dp)
    )
}

@Composable
private fun ComposerToolIcon(
    icon: ImageVector,
    desc: String,
    active: Boolean,
    onClick: () -> Unit
) {
    val palette = LocalIlykPalette.current
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (active) palette.accentSoft else Color.Transparent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = desc, tint = if (active) palette.accent else palette.textMuted, modifier = Modifier.size(19.dp))
    }
}

@Composable
fun AsyncChatImage(
    src: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.FillWidth
) {
    val palette = LocalIlykPalette.current
    var bitmap by remember(src) {
        mutableStateOf(
            com.ilyk.agent.ImageLoader.getCachedSync(src)?.asImageBitmap()
                ?: if (!src.startsWith("http", true)) decodeImageSource(src) else null
        )
    }
    var loading by remember(src) { mutableStateOf(bitmap == null) }
    var failed by remember(src) { mutableStateOf(false) }

    LaunchedEffect(src) {
        if (bitmap == null) {
            loading = true
            failed = false
            val loaded = com.ilyk.agent.ImageLoader.loadBitmap(src)?.asImageBitmap()
            bitmap = loaded
            loading = false
            failed = loaded == null
        }
    }

    when {
        bitmap != null -> {
            Image(
                bitmap = bitmap!!,
                contentDescription = contentDescription,
                contentScale = contentScale,
                modifier = modifier
            )
        }
        loading -> {
            Box(
                modifier = modifier
                    .height(160.dp)
                    .background(palette.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = palette.accent)
                    Spacer(Modifier.width(8.dp))
                    Text("正在加载图片...", fontSize = 12.5.sp, color = palette.textMuted)
                }
            }
        }
        else -> {
            Box(
                modifier = modifier
                    .background(palette.surfaceVariant)
                    .padding(12.dp)
            ) {
                Text("图片加载失败（点击查看原链接）\n$src", fontSize = 12.sp, color = palette.accent)
            }
        }
    }
}

fun decodeImageSource(src: String): ImageBitmap? {
    return try {
        if (src.startsWith("data:")) {
            val b64 = src.substringAfter(",")
            val bytes = Base64.decode(b64, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
        } else if (src.startsWith("/")) {
            val f = File(src)
            if (f.exists()) BitmapFactory.decodeFile(f.absolutePath)?.asImageBitmap() else null
        } else {
            null
        }
    } catch (_: Exception) {
        null
    }
}
