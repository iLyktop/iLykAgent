package com.ilyk.agent.ui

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ilyk.agent.AgentViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LinuxDialog(
    vm: AgentViewModel,
    onDismiss: () -> Unit
) {
    val palette = LocalIlykPalette.current
    var selectedTab by remember { mutableIntStateOf(0) } // 0=Env, 1=Terminal
    var cmdInput by remember { mutableStateOf("") }
    val installScroll = rememberScrollState()
    val termScroll = rememberScrollState()

    LaunchedEffect(Unit) { vm.refreshLinuxStatus() }
    LaunchedEffect(vm.linuxStatus.installLogs) { installScroll.animateScrollTo(installScroll.maxValue) }
    LaunchedEffect(vm.terminalLog) { termScroll.animateScrollTo(termScroll.maxValue) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize().padding(12.dp),
            shape = RoundedCornerShape(22.dp),
            color = palette.bg
        ) {
            Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Terminal, null, tint = palette.accent, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Linux 虚拟环境 & 终端", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary, modifier = Modifier.weight(1f))
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = palette.textSecondary)
                    }
                }

                // Segmented Tabs
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.surface)
                        .border(1.dp, palette.border, RoundedCornerShape(12.dp))
                        .padding(4.dp)
                ) {
                    TabPill("环境与一键装包", selectedTab == 0, Modifier.weight(1f)) { selectedTab = 0 }
                    TabPill("交互式终端", selectedTab == 1, Modifier.weight(1f)) { selectedTab = 1 }
                }

                Spacer(Modifier.height(12.dp))

                if (selectedTab == 0) {
                    Column(
                        modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Status & Installed Tools Card
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(palette.surface)
                                .border(1.dp, palette.border, RoundedCornerShape(14.dp))
                                .padding(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Alpine Linux 3.21 (PRoot)", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = palette.textPrimary)
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(99.dp))
                                        .background(if (vm.linuxStatus.alpineReady) palette.okSoft else palette.accentSoft)
                                        .padding(horizontal = 9.dp, vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (vm.linuxStatus.alpineReady) {
                                        Icon(Icons.Rounded.CheckCircle, null, tint = palette.ok, modifier = Modifier.size(13.dp))
                                        Spacer(Modifier.width(4.dp))
                                    }
                                    Text(
                                        if (vm.linuxStatus.alpineReady) "已就绪" else "初始化中",
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (vm.linuxStatus.alpineReady) palette.ok else palette.accent
                                    )
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text("当前项目自动挂载为 /workspace，无需 Root 即可自由 apk/pip/npm 装包。", fontSize = 12.sp, color = palette.textMuted)
                            Spacer(Modifier.height(8.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                vm.linuxStatus.tools.forEach { (tool, installed) ->
                                    Text(
                                        text = if (installed) "✓ $tool" else tool,
                                        fontSize = 11.5.sp,
                                        fontWeight = if (installed) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (installed) palette.ok else palette.textMuted,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(99.dp))
                                            .background(if (installed) palette.okSoft else palette.bg)
                                            .border(1.dp, if (installed) palette.ok.copy(alpha = 0.4f) else palette.border, RoundedCornerShape(99.dp))
                                            .padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }

                        // Mirror Selector
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(palette.surface)
                                .border(1.dp, palette.border, RoundedCornerShape(14.dp))
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("镜像源", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                            Spacer(Modifier.width(10.dp))
                            Row(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf("aliyun" to "阿里云", "tuna" to "清华源", "official" to "官方源").forEach { (id, label) ->
                                    val sel = vm.linuxStatus.mirror == id
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (sel) palette.accent else palette.bg)
                                            .clickable { vm.setLinuxMirror(id) }
                                            .padding(vertical = 6.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(label, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = if (sel) Color.White else palette.textSecondary)
                                    }
                                }
                            }
                        }

                        // 1-Tap Full Arsenal Install
                        Button(
                            onClick = { vm.installLinuxPreset("full") },
                            enabled = !vm.linuxStatus.installing,
                            colors = ButtonDefaults.buttonColors(containerColor = palette.ok),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            if (vm.linuxStatus.installing) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                                Spacer(Modifier.width(8.dp))
                                Text(vm.linuxStatus.installStep.ifBlank { "安装中..." }, color = Color.White, fontWeight = FontWeight.Bold)
                            } else {
                                Icon(Icons.Rounded.RocketLaunch, null, tint = Color.White, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("一键全副武装（基础 CLI + Python3 + Node.js）", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                            }
                        }

                        // Modular Presets (2x2)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { vm.installLinuxPreset("base") },
                                enabled = !vm.linuxStatus.installing,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            ) { Text("基础 CLI (git/curl/jq)", fontSize = 12.sp, maxLines = 1) }
                            OutlinedButton(
                                onClick = { vm.installLinuxPreset("python") },
                                enabled = !vm.linuxStatus.installing,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            ) { Text("Python3 + pip", fontSize = 12.sp, maxLines = 1) }
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { vm.installLinuxPreset("node") },
                                enabled = !vm.linuxStatus.installing,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            ) { Text("Node.js + npm", fontSize = 12.sp, maxLines = 1) }
                            OutlinedButton(
                                onClick = { vm.installLinuxPreset("build") },
                                enabled = !vm.linuxStatus.installing,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            ) { Text("C/C++ 编译套件", fontSize = 12.sp, maxLines = 1) }
                        }

                        // Live Install Console
                        Text("安装日志", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.textMuted)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(180.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(palette.codeBg)
                                .verticalScroll(installScroll)
                                .padding(12.dp)
                        ) {
                            Text(
                                text = vm.linuxStatus.installLogs.ifBlank { "点击上方按钮一键安装常用开发工具；安装过程中可随时查看实时进度。" },
                                color = Color(0xFFD2F4D8),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.5.sp,
                                lineHeight = 16.sp
                            )
                        }
                    }
                } else {
                    // Interactive Terminal Tab
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(palette.codeBg)
                            .verticalScroll(termScroll)
                            .padding(12.dp)
                    ) {
                        Text(
                            text = vm.terminalLog,
                            color = Color(0xFFD2F4D8),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            lineHeight = 17.sp
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        QuickTermChip("ls -la") { vm.runTerminalCommand("ls -la /workspace") }
                        QuickTermChip("系统信息") { vm.runTerminalCommand("cat /etc/os-release && uname -a") }
                        QuickTermChip("查版本") { vm.runTerminalCommand("python3 --version; node -v; git --version") }
                        QuickTermChip("清屏") { vm.terminalLog = "" }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = cmdInput,
                            onValueChange = { cmdInput = it },
                            placeholder = { Text("输入 Linux 命令 (/workspace)...", fontSize = 13.sp) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = {
                                val c = cmdInput; cmdInput = ""; vm.runTerminalCommand(c)
                            }),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = { val c = cmdInput; cmdInput = ""; vm.runTerminalCommand(c) },
                            enabled = !vm.terminalRunning,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.height(52.dp)
                        ) {
                            if (vm.terminalRunning) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                            } else {
                                Icon(Icons.Rounded.PlayArrow, null)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TabPill(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val palette = LocalIlykPalette.current
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(9.dp))
            .background(if (selected) palette.accent else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (selected) Color.White else palette.textSecondary
        )
    }
}

@Composable
private fun QuickTermChip(label: String, onClick: () -> Unit) {
    val palette = LocalIlykPalette.current
    Text(
        text = label,
        fontSize = 11.5.sp,
        color = palette.textSecondary,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(palette.surface)
            .border(1.dp, palette.border, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 5.dp)
    )
}
