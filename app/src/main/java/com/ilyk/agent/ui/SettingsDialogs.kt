package com.ilyk.agent.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ilyk.agent.AgentViewModel
import com.ilyk.agent.ModelSelection
import com.ilyk.agent.ProviderItem
import com.ilyk.agent.RoleItem
import kotlinx.coroutines.launch
import java.util.UUID

// ---------------- Providers Manager & Editor ----------------
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProvidersDialog(vm: AgentViewModel, onDismiss: () -> Unit) {
    val palette = LocalIlykPalette.current
    var editingProv by remember { mutableStateOf<ProviderItem?>(null) }
    var isNew by remember { mutableStateOf(false) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.fillMaxWidth().padding(14.dp).heightIn(max = 660.dp),
            shape = RoundedCornerShape(22.dp),
            color = palette.bg
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                DialogHeader("API / 模型管理", onDismiss)
                Text("支持 Anthropic、OpenAI 兼容、Google Gemini 与生图 API，全部直连本机保存。", fontSize = 12.sp, color = palette.textMuted)
                Spacer(Modifier.height(10.dp))

                LazyColumn(modifier = Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (vm.providers.isEmpty()) {
                        item {
                            Text("尚未配置任何 API，点击下方添加即可开始使用。", color = palette.textMuted, fontSize = 13.sp, modifier = Modifier.padding(vertical = 20.dp))
                        }
                    }
                    items(vm.providers, key = { it.id }) { p ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(palette.surface)
                                .border(1.dp, palette.border, RoundedCornerShape(14.dp))
                                .padding(12.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(p.name, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = palette.textPrimary)
                                    Text("${p.format} · ${p.baseUrl}", fontSize = 11.5.sp, color = palette.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                IconButton(onClick = { editingProv = p; isNew = false }, modifier = Modifier.size(32.dp)) {
                                    Icon(Icons.Rounded.Edit, "编辑", tint = palette.accent, modifier = Modifier.size(18.dp))
                                }
                                IconButton(onClick = { vm.deleteProvider(p.id) }, modifier = Modifier.size(32.dp)) {
                                    Icon(Icons.Rounded.DeleteOutline, "删除", tint = palette.textMuted, modifier = Modifier.size(18.dp))
                                }
                            }
                            if (p.models.isNotEmpty()) {
                                Spacer(Modifier.height(6.dp))
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    p.models.take(8).forEach { m ->
                                        Text(
                                            m, fontSize = 11.sp, color = palette.textSecondary,
                                            modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(palette.bg).padding(horizontal = 7.dp, vertical = 2.dp)
                                        )
                                    }
                                    if (p.models.size > 8) Text("+${p.models.size - 8}", fontSize = 11.sp, color = palette.textMuted)
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = { editingProv = ProviderItem(); isNew = true },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("添加 API (Anthropic / OpenAI / Google)")
                }
            }
        }
    }

    editingProv?.let { initial ->
        ProviderEditDialog(
            initial = initial,
            isNew = isNew,
            vm = vm,
            onSave = { item -> vm.saveProvider(item); editingProv = null },
            onDismiss = { editingProv = null }
        )
    }
}

@Composable
private fun ProviderEditDialog(
    initial: ProviderItem,
    isNew: Boolean,
    vm: AgentViewModel,
    onSave: (ProviderItem) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalIlykPalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var name by remember { mutableStateOf(initial.name) }
    var format by remember { mutableStateOf(initial.format) }
    var baseUrl by remember { mutableStateOf(initial.baseUrl) }
    var apiKey by remember { mutableStateOf(initial.apiKey) }
    var modelsText by remember { mutableStateOf(initial.models.joinToString("\n")) }
    var showKey by remember { mutableStateOf(false) }
    var fetching by remember { mutableStateOf(false) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.fillMaxWidth().padding(14.dp).heightIn(max = 700.dp),
            shape = RoundedCornerShape(22.dp),
            color = palette.bg
        ) {
            Column(modifier = Modifier.padding(16.dp).verticalScroll(rememberScrollState())) {
                DialogHeader(if (isNew) "添加 API" else "编辑 API", onDismiss)

                Text("一键填充常用模板", fontSize = 12.sp, color = palette.textMuted)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    PresetPill("Anthropic", Modifier.weight(1f)) {
                        name = "Anthropic Claude"; format = "anthropic"; baseUrl = "https://api.anthropic.com/v1"
                        modelsText = "claude-sonnet-4-20250514\nclaude-3-7-sonnet-20250219\nclaude-3-5-haiku-20241022"
                    }
                    PresetPill("OpenAI", Modifier.weight(1f)) {
                        name = "OpenAI"; format = "openai"; baseUrl = "https://api.openai.com/v1"
                        modelsText = "gpt-4o\ngpt-4.1\no4-mini"
                    }
                    PresetPill("DeepSeek", Modifier.weight(1f)) {
                        name = "DeepSeek"; format = "openai"; baseUrl = "https://api.deepseek.com/v1"
                        modelsText = "deepseek-chat\ndeepseek-reasoner"
                    }
                    PresetPill("Gemini", Modifier.weight(1f)) {
                        name = "Google Gemini"; format = "google"; baseUrl = "https://generativelanguage.googleapis.com"
                        modelsText = "gemini-2.5-pro\ngemini-2.5-flash"
                    }
                }

                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text("名称") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))

                Text("接口协议格式", fontSize = 12.sp, color = palette.textMuted)
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf("openai" to "OpenAI", "anthropic" to "Anthropic", "google" to "Gemini", "image" to "生图").forEach { (k, lbl) ->
                        val sel = format == k
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (sel) palette.accent else palette.surface)
                                .border(1.dp, if (sel) palette.accent else palette.border, RoundedCornerShape(10.dp))
                                .clickable { format = k }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(lbl, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (sel) Color.White else palette.textSecondary)
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = baseUrl, onValueChange = { baseUrl = it },
                    label = { Text("Base URL (不含 /chat/completions 或 /messages)") },
                    placeholder = { Text("https://api.openai.com/v1") },
                    singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = apiKey, onValueChange = { apiKey = it },
                    label = { Text("API Key") },
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showKey = !showKey }) {
                            Icon(if (showKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, null)
                        }
                    },
                    singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("模型列表 (每行一个)", fontSize = 12.5.sp, color = palette.textMuted)
                    OutlinedButton(
                        onClick = {
                            if (baseUrl.isBlank()) { Toast.makeText(ctx, "请先填写 Base URL", Toast.LENGTH_SHORT).show(); return@OutlinedButton }
                            fetching = true
                            scope.launch {
                                val res = vm.fetchModelsForProvider(
                                    ProviderItem(id = initial.id, name = name, format = format, baseUrl = baseUrl.trim().trimEnd('/'), apiKey = apiKey.trim())
                                )
                                fetching = false
                                res.onSuccess { list ->
                                    modelsText = list.joinToString("\n")
                                    Toast.makeText(ctx, "已自动拉取 ${list.size} 个模型", Toast.LENGTH_SHORT).show()
                                }.onFailure { err ->
                                    Toast.makeText(ctx, "拉取失败: ${err.message}", Toast.LENGTH_LONG).show()
                                }
                            }
                        },
                        enabled = !fetching,
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        if (fetching) CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                        else Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("自动拉取", fontSize = 12.sp)
                    }
                }
                Spacer(Modifier.height(4.dp))
                OutlinedTextField(
                    value = modelsText,
                    onValueChange = { modelsText = it },
                    minLines = 3, maxLines = 6,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = {
                        if (name.isBlank() || baseUrl.isBlank()) {
                            Toast.makeText(ctx, "请填写名称和 Base URL", Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        val models = modelsText.lines().map { it.trim() }.filter { it.isNotEmpty() }
                        onSave(
                            initial.copy(
                                id = if (isNew) UUID.randomUUID().toString() else initial.id,
                                name = name.trim(),
                                format = format,
                                baseUrl = baseUrl.trim().trimEnd('/'),
                                apiKey = apiKey.trim(),
                                models = models
                            )
                        )
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("保存配置") }
            }
        }
    }
}

@Composable
private fun PresetPill(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val palette = LocalIlykPalette.current
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(palette.surface)
            .border(1.dp, palette.border, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = palette.accent, maxLines = 1)
    }
}

// ---------------- Quick Model Picker ----------------
@Composable
fun ModelPickerDialog(vm: AgentViewModel, onOpenProviders: () -> Unit, onDismiss: () -> Unit) {
    val palette = LocalIlykPalette.current
    var q by remember { mutableStateOf("") }
    val items = remember(vm.providers, q) {
        buildList {
            vm.providers.filter { it.format != "image" }.forEach { p ->
                p.models.forEach { m ->
                    if (q.isBlank() || m.contains(q, true) || p.name.contains(q, true)) add(p to m)
                }
            }
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.fillMaxWidth().padding(16.dp).heightIn(max = 580.dp),
            shape = RoundedCornerShape(22.dp),
            color = palette.bg
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                DialogHeader("快速选择模型", onDismiss)
                OutlinedTextField(
                    value = q, onValueChange = { q = it },
                    placeholder = { Text("输入关键词筛选模型...") }, singleLine = true,
                    shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                LazyColumn(modifier = Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(items) { (p, m) ->
                        val sel = vm.modelSel?.providerId == p.id && vm.modelSel?.model == m
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (sel) palette.accentSoft else palette.surface)
                                .border(1.dp, if (sel) palette.accent else palette.border, RoundedCornerShape(12.dp))
                                .clickable { vm.selectModel(p.id, m); onDismiss() }
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(m, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = palette.textPrimary)
                                Text("${p.name} · ${p.format}", fontSize = 11.5.sp, color = palette.textMuted)
                            }
                            if (sel) Icon(Icons.Rounded.Check, null, tint = palette.accent)
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = { onDismiss(); onOpenProviders() },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("+ 管理 / 添加 API") }
            }
        }
    }
}

// ---------------- Agent Toolbox Config ----------------
@Composable
fun AgentConfigDialog(vm: AgentViewModel, onDismiss: () -> Unit) {
    val palette = LocalIlykPalette.current
    var cfg by remember { mutableStateOf(vm.agentCfg) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            shape = RoundedCornerShape(22.dp),
            color = palette.bg
        ) {
            Column(modifier = Modifier.padding(16.dp).verticalScroll(rememberScrollState())) {
                DialogHeader("Agent 工具箱与安全策略", onDismiss)
                SettingToggleRow("启用 Agent 工具调用", "关闭后将退回纯大模型对话模式", cfg.enabled) { cfg = cfg.copy(enabled = it) }
                SettingToggleRow("Linux 虚拟环境工具", "bash / run_python / install_package", cfg.linux) { cfg = cfg.copy(linux = it) }
                SettingToggleRow("虚拟项目文件工具", "list / read / write / edit / delete / search / find", cfg.files) { cfg = cfg.copy(files = it) }
                SettingToggleRow("内置无头 Chromium 浏览器", "open / click / type / scroll / eval / extract / screenshot", cfg.browser) { cfg = cfg.copy(browser = it) }
                SettingToggleRow("联网搜索与 HTTP 工具", "web_search / http_request", cfg.web) { cfg = cfg.copy(web = it) }
                SettingToggleRow("任务规划清单", "todo_write（多步任务实时追踪）", cfg.todo) { cfg = cfg.copy(todo = it) }
                SettingToggleRow("高危命令人工确认", "遇到 rm -rf 等高危命令时先暂停弹窗询问", cfg.confirmDanger) { cfg = cfg.copy(confirmDanger = it) }
                SettingToggleRow("不限制工具调用步数", "持续执行直到任务完成或手动点击停止（注意控制 Token 消耗）", cfg.unlimitedSteps) { cfg = cfg.copy(unlimitedSteps = it) }

                Spacer(Modifier.height(8.dp))
                if (cfg.unlimitedSteps) {
                    Text("单次任务最大步数：不限制（∞，可随时点停止键中断）", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.accent)
                    Spacer(Modifier.height(8.dp))
                } else {
                    Text("单次任务最大连续工具调用步数：${cfg.maxSteps} 步", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.accent)
                    Slider(
                        value = cfg.maxSteps.toFloat(),
                        onValueChange = { cfg = cfg.copy(maxSteps = it.toInt()) },
                        valueRange = 3f..100f
                    )
                }
                Button(
                    onClick = { vm.saveAgentConfig(cfg); onDismiss() },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("保存配置") }
            }
        }
    }
}

// ---------------- Think Depth Dialog ----------------
@Composable
fun ThinkDepthDialog(vm: AgentViewModel, onDismiss: () -> Unit) {
    val palette = LocalIlykPalette.current
    val labels = listOf("关闭", "自动", "低", "中等", "高", "超高")
    var sliderVal by remember { mutableFloatStateOf(vm.thinkLevel.toFloat()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("模型思考深度") },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(labels[sliderVal.toInt().coerceIn(0, 5)], fontSize = 20.sp, fontWeight = FontWeight.Bold, color = palette.accent)
                Spacer(Modifier.height(6.dp))
                Slider(
                    value = sliderVal,
                    onValueChange = { sliderVal = it; vm.thinkLevel = it.toInt() },
                    valueRange = 0f..5f,
                    steps = 4
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    labels.forEach { Text(it, fontSize = 11.sp, color = palette.textMuted) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("确定") } }
    )
}

// ---------------- Role Picker & Manager ----------------
@Composable
fun RolePickerDialog(vm: AgentViewModel, onDismiss: () -> Unit) {
    val palette = LocalIlykPalette.current
    var editingRole by remember { mutableStateOf<RoleItem?>(null) }
    var isNew by remember { mutableStateOf(false) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.fillMaxWidth().padding(16.dp).heightIn(max = 580.dp),
            shape = RoundedCornerShape(22.dp),
            color = palette.bg
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                DialogHeader("角色 / 系统提示词", onDismiss)
                LazyColumn(modifier = Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (vm.roleId == null) palette.accentSoft else palette.surface)
                                .border(1.dp, if (vm.roleId == null) palette.accent else palette.border, RoundedCornerShape(12.dp))
                                .clickable { vm.roleId = null; onDismiss() }
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("默认助手", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = palette.textPrimary)
                                Text("标准 Agent / 对话提示词", fontSize = 12.sp, color = palette.textMuted)
                            }
                            if (vm.roleId == null) Icon(Icons.Rounded.Check, null, tint = palette.accent)
                        }
                    }
                    items(vm.roles, key = { it.id }) { role ->
                        val sel = vm.roleId == role.id
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (sel) palette.accentSoft else palette.surface)
                                .border(1.dp, if (sel) palette.accent else palette.border, RoundedCornerShape(12.dp))
                                .clickable { vm.roleId = role.id; onDismiss() }
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(role.name, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = palette.textPrimary)
                                Text(role.prompt, fontSize = 12.sp, color = palette.textMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            IconButton(onClick = { editingRole = role; isNew = false }, modifier = Modifier.size(30.dp)) {
                                Icon(Icons.Rounded.Edit, null, tint = palette.accent, modifier = Modifier.size(16.dp))
                            }
                            IconButton(onClick = { vm.deleteRole(role.id) }, modifier = Modifier.size(30.dp)) {
                                Icon(Icons.Rounded.DeleteOutline, null, tint = palette.textMuted, modifier = Modifier.size(17.dp))
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = { editingRole = RoleItem(); isNew = true },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("+ 新建角色") }
            }
        }
    }

    editingRole?.let { r ->
        var rName by remember { mutableStateOf(r.name) }
        var rPrompt by remember { mutableStateOf(r.prompt) }
        AlertDialog(
            onDismissRequest = { editingRole = null },
            title = { Text(if (isNew) "新建角色" else "编辑角色") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = rName, onValueChange = { rName = it }, label = { Text("角色名称") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = rPrompt, onValueChange = { rPrompt = it }, label = { Text("系统提示词") }, minLines = 4, maxLines = 8, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (rName.isNotBlank()) vm.saveRole(r.copy(name = rName.trim(), prompt = rPrompt))
                    editingRole = null
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { editingRole = null }) { Text("取消") } }
        )
    }
}

// ---------------- Web Search Settings ----------------
@Composable
fun WebSearchDialog(vm: AgentViewModel, onDismiss: () -> Unit) {
    val palette = LocalIlykPalette.current
    var enabled by remember { mutableStateOf(vm.webSearchOn) }
    var engine by remember { mutableStateOf(vm.webSearchCfg.engine) }
    var customUrl by remember { mutableStateOf(vm.webSearchCfg.customUrl) }
    var deepFetch by remember { mutableStateOf(vm.webSearchCfg.deepFetch) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            shape = RoundedCornerShape(22.dp),
            color = palette.bg
        ) {
            Column(modifier = Modifier.padding(16.dp).verticalScroll(rememberScrollState())) {
                DialogHeader("联网搜索设置", onDismiss)
                SettingToggleRow("发消息前自动预搜索", "Agent 模式下 AI 也可随时主动调用 web_search 工具", enabled) { enabled = it }
                Spacer(Modifier.height(8.dp))
                Text("搜索引擎", fontSize = 12.5.sp, color = palette.textMuted)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf("bing" to "Bing", "duckduckgo" to "DuckDuckGo", "custom" to "SearXNG").forEach { (k, lbl) ->
                        val sel = engine == k
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (sel) palette.accent else palette.surface)
                                .border(1.dp, if (sel) palette.accent else palette.border, RoundedCornerShape(10.dp))
                                .clickable { engine = k }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(lbl, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (sel) Color.White else palette.textSecondary)
                        }
                    }
                }
                if (engine == "custom") {
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = customUrl, onValueChange = { customUrl = it },
                        label = { Text("SearXNG JSON 接口地址") }, singleLine = true, modifier = Modifier.fillMaxWidth()
                    )
                }
                Spacer(Modifier.height(8.dp))
                SettingToggleRow("深度抓取前 2 条网页正文", "更准确但耗时稍长", deepFetch) { deepFetch = it }
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = {
                        vm.saveWebSearchConfig(vm.webSearchCfg.copy(engine = engine, customUrl = customUrl.trim(), deepFetch = deepFetch), enabled)
                        onDismiss()
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("保存") }
            }
        }
    }
}

// ---------------- More Settings Menu (Theme, Vision Proxy, Title Summary, Roles) ----------------
@Composable
fun MoreSettingsDialog(
    vm: AgentViewModel,
    onOpenProviders: () -> Unit,
    onOpenRoles: () -> Unit,
    onOpenAgentCfg: () -> Unit,
    onOpenWebSearch: () -> Unit,
    onImportConfig: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalIlykPalette.current
    var showVision by remember { mutableStateOf(false) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            shape = RoundedCornerShape(22.dp),
            color = palette.bg
        ) {
            Column(modifier = Modifier.padding(16.dp).verticalScroll(rememberScrollState())) {
                DialogHeader("系统设置", onDismiss)

                // Theme Switcher
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.surface)
                        .border(1.dp, palette.border, RoundedCornerShape(12.dp))
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("界面主题", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                    Spacer(Modifier.width(12.dp))
                    Row(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("light" to "浅色", "dark" to "深色", "auto" to "自动").forEach { (m, l) ->
                            val sel = vm.themeMode == m
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (sel) palette.accent else palette.bg)
                                    .clickable { vm.setTheme(m) }
                                    .padding(vertical = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(l, fontSize = 12.sp, color = if (sel) Color.White else palette.textSecondary)
                            }
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))
                SettingToggleRow("首轮对话后自动总结标题", "自动过滤思考标签，生成简短标题", vm.autoTitle) {
                    vm.saveTitleSettings(vm.titleModel, it)
                }

                HorizontalDivider(color = palette.border, modifier = Modifier.padding(vertical = 8.dp))
                SettingsMenuRow("管理 API / 模型") { onDismiss(); onOpenProviders() }
                SettingsMenuRow("角色 / 系统提示词") { onDismiss(); onOpenRoles() }
                SettingsMenuRow("Agent 工具箱与安全策略") { onDismiss(); onOpenAgentCfg() }
                SettingsMenuRow("联网搜索设置") { onDismiss(); onOpenWebSearch() }
                SettingsMenuRow("视觉 (识图) 代理设置") { showVision = true }

                HorizontalDivider(color = palette.border, modifier = Modifier.padding(vertical = 10.dp))
                Text("配置一键备份与恢复", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = palette.accent)
                Text("导出所有 API Key、模型、角色、项目及软件设置到 Download/ilykAgent/", fontSize = 11.5.sp, color = palette.textMuted)
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { vm.exportAllConfig(includeConversations = false) },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("一键导出当前全部配置 (JSON)") }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { vm.exportAllConfig(includeConversations = true) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) { Text("完整备份(含对话)", fontSize = 12.sp, maxLines = 1) }
                    OutlinedButton(
                        onClick = { onDismiss(); onImportConfig() },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) { Text("导入恢复配置", fontSize = 12.sp, maxLines = 1) }
                }

                HorizontalDivider(color = palette.border, modifier = Modifier.padding(vertical = 10.dp))
                val ctx = LocalContext.current
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.surface)
                        .border(1.dp, palette.border, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("关于 iLykAgent", fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                    Text("开源安卓本地 AI Agent 工作站 (v2.1.0)", fontSize = 11.5.sp, color = palette.textMuted)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                try { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://www.iLyk.top"))) } catch (_: Exception) {}
                            }
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("个人网站", fontSize = 12.5.sp, color = palette.textSecondary)
                        Text("https://www.iLyk.top", fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = palette.accent)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                try { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://github.com/iLyktop"))) } catch (_: Exception) {}
                            }
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("GitHub", fontSize = 12.5.sp, color = palette.textSecondary)
                        Text("@iLyktop", fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = palette.accent)
                    }
                }
            }
        }
    }

    if (showVision) {
        VisionSettingsDialog(vm) { showVision = false }
    }
}

@Composable
private fun VisionSettingsDialog(vm: AgentViewModel, onDismiss: () -> Unit) {
    val palette = LocalIlykPalette.current
    var checkedSet by remember {
        mutableStateOf(
            buildSet {
                vm.providers.filter { it.format != "image" }.forEach { p ->
                    p.models.forEach { m -> if (vm.isVisionSupported(p.id, m)) add("${p.id}|||$m") }
                }
            }
        )
    }
    var proxySel by remember { mutableStateOf(vm.visionProxy) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.fillMaxWidth().padding(16.dp).heightIn(max = 580.dp),
            shape = RoundedCornerShape(22.dp),
            color = palette.bg
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                DialogHeader("视觉 (识图) 代理设置", onDismiss)
                Text("勾选原生支持识图的模型；未勾选模型收到图片时会自动用下方识图代理模型转文字。", fontSize = 12.sp, color = palette.textMuted)
                Spacer(Modifier.height(8.dp))
                LazyColumn(modifier = Modifier.weight(1f, fill = false)) {
                    vm.providers.filter { it.format != "image" }.forEach { p ->
                        items(p.models) { m ->
                            val key = "${p.id}|||$m"
                            val isVis = key in checkedSet
                            val isProxy = proxySel?.key() == key
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = isVis,
                                    onCheckedChange = { c -> checkedSet = if (c) checkedSet + key else checkedSet - key }
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(m, fontSize = 13.5.sp, color = palette.textPrimary)
                                    Text(p.name, fontSize = 11.sp, color = palette.textMuted)
                                }
                                TextButton(onClick = { proxySel = if (isProxy) null else ModelSelection(p.id, m) }) {
                                    Text(if (isProxy) "✓ 识图代理" else "设为代理", fontSize = 12.sp, color = if (isProxy) palette.ok else palette.accent)
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = { vm.saveVisionSettings(checkedSet, proxySel); onDismiss() },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("保存") }
            }
        }
    }
}

@Composable
private fun DialogHeader(title: String, onDismiss: () -> Unit) {
    val palette = LocalIlykPalette.current
    Row(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary, modifier = Modifier.weight(1f))
        IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, "关闭", tint = palette.textSecondary) }
    }
}

@Composable
private fun SettingToggleRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val palette = LocalIlykPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(palette.surface)
            .border(1.dp, palette.border, RoundedCornerShape(12.dp))
            .clickable { onChange(!checked) }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
            Text(subtitle, fontSize = 11.5.sp, color = palette.textMuted)
        }
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun SettingsMenuRow(label: String, onClick: () -> Unit) {
    val palette = LocalIlykPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(palette.surface)
            .border(1.dp, palette.border, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = palette.textPrimary, modifier = Modifier.weight(1f))
        Text("›", fontSize = 18.sp, color = palette.textMuted)
    }
}
