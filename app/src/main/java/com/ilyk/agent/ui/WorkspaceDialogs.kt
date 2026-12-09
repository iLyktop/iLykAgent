package com.ilyk.agent.ui

import android.annotation.SuppressLint
import android.util.Base64
import android.webkit.WebView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.NoteAdd
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ilyk.agent.AgentViewModel
import com.ilyk.agent.FileUtils
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun WorkspaceDialog(
    vm: AgentViewModel,
    onImportFiles: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalIlykPalette.current
    var tab by remember { mutableIntStateOf(0) } // 0=Files, 1=Projects
    var showNewFile by remember { mutableStateOf(false) }
    var showNewFolder by remember { mutableStateOf(false) }
    var promptText by remember { mutableStateOf("") }
    var newProjName by remember { mutableStateOf("") }
    var newProjDesc by remember { mutableStateOf("") }

    LaunchedEffect(Unit) { vm.refreshProjects(); vm.refreshFiles() }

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
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.FolderOpen, null, tint = palette.accent, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("项目空间 & 虚拟文件", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary, modifier = Modifier.weight(1f))
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, "关闭", tint = palette.textSecondary)
                    }
                }

                // Tabs
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.surface)
                        .border(1.dp, palette.border, RoundedCornerShape(12.dp))
                        .padding(4.dp)
                ) {
                    WsTab("当前项目文件", tab == 0, Modifier.weight(1f)) { tab = 0 }
                    WsTab("切换 / 新建项目 (${vm.projects.size})", tab == 1, Modifier.weight(1f)) { tab = 1 }
                }

                Spacer(Modifier.height(10.dp))

                if (tab == 0) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "[${vm.currentProject().name}] /workspace/${vm.browsePath}",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { vm.refreshFiles() }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Rounded.Refresh, "刷新", tint = palette.textSecondary, modifier = Modifier.size(18.dp))
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        OutlinedButton(
                            onClick = { promptText = ""; showNewFile = true },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.NoteAdd, null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("新文件", fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = { promptText = ""; showNewFolder = true },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.CreateNewFolder, null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("新目录", fontSize = 12.sp)
                        }
                        Button(
                            onClick = onImportFiles,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.UploadFile, null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("导入", fontSize = 12.sp)
                        }
                    }

                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(palette.surface)
                            .border(1.dp, palette.border, RoundedCornerShape(14.dp))
                    ) {
                        if (vm.browsePath.isNotEmpty()) {
                            item {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            val parent = vm.browsePath.substringBeforeLast('/', "")
                                            vm.refreshFiles(parent)
                                        }
                                        .padding(horizontal = 12.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Rounded.ArrowUpward, null, tint = palette.accent, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(10.dp))
                                    Text(".. (返回上级目录)", fontSize = 13.5.sp, color = palette.accent)
                                }
                                HorizontalDivider(color = palette.border)
                            }
                        }
                        if (vm.fileEntries.isEmpty()) {
                            item {
                                Text(
                                    "当前目录为空",
                                    color = palette.textMuted,
                                    fontSize = 13.sp,
                                    modifier = Modifier.padding(24.dp)
                                )
                            }
                        }
                        items(vm.fileEntries, key = { it.path }) { entry ->
                            val isImg = Regex("\\.(png|jpe?g|gif|webp)$", RegexOption.IGNORE_CASE).containsMatchIn(entry.name)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        if (entry.isDir) vm.refreshFiles(entry.path)
                                        else vm.openProjectFile(entry.path)
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = when {
                                        entry.isDir -> Icons.Rounded.Folder
                                        isImg -> Icons.Rounded.Image
                                        else -> Icons.Rounded.Description
                                    },
                                    contentDescription = null,
                                    tint = if (entry.isDir) palette.warn else palette.accent,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(entry.name, fontSize = 13.5.sp, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (!entry.isDir) {
                                        Text(FileUtils.formatSize(entry.size), fontSize = 11.sp, color = palette.textMuted)
                                    }
                                }
                                if (!entry.isDir) {
                                    IconButton(onClick = { vm.exportProjectFile(entry.path, entry.name) }, modifier = Modifier.size(32.dp)) {
                                        Icon(Icons.Rounded.Download, "导出", tint = palette.textSecondary, modifier = Modifier.size(18.dp))
                                    }
                                }
                                IconButton(onClick = { vm.deleteProjectFile(entry.path) }, modifier = Modifier.size(32.dp)) {
                                    Icon(Icons.Rounded.DeleteOutline, "删除", tint = palette.textMuted, modifier = Modifier.size(18.dp))
                                }
                            }
                            HorizontalDivider(color = palette.border)
                        }
                    }
                } else {
                    // Projects list + Create new project
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(vm.projects, key = { it.id }) { proj ->
                            val active = proj.id == vm.projectId
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (active) palette.accentSoft else palette.surface)
                                    .border(1.dp, if (active) palette.accent else palette.border, RoundedCornerShape(14.dp))
                                    .clickable { vm.selectProject(proj.id); tab = 0 }
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.Folder, null, tint = palette.accent, modifier = Modifier.size(22.dp))
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        proj.name + if (active) " (当前)" else "",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp,
                                        color = palette.textPrimary
                                    )
                                    Text(proj.description.ifBlank { "/workspace · ${proj.id}" }, fontSize = 12.sp, color = palette.textMuted)
                                }
                                if (proj.id != "default") {
                                    IconButton(onClick = { vm.deleteProject(proj.id) }) {
                                        Icon(Icons.Rounded.DeleteOutline, "删除", tint = palette.danger)
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(palette.surface)
                            .border(1.dp, palette.border, RoundedCornerShape(14.dp))
                            .padding(12.dp)
                    ) {
                        Text("新建虚拟项目", fontWeight = FontWeight.Bold, fontSize = 13.5.sp, color = palette.textPrimary)
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(
                            value = newProjName,
                            onValueChange = { newProjName = it },
                            placeholder = { Text("项目名称（如：爬虫脚本 / 个人网站）", fontSize = 13.sp) },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(
                            value = newProjDesc,
                            onValueChange = { newProjDesc = it },
                            placeholder = { Text("项目说明（可选）", fontSize = 13.sp) },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = {
                                if (newProjName.isNotBlank()) {
                                    vm.createProject(newProjName.trim(), newProjDesc.trim())
                                    newProjName = ""; newProjDesc = ""; tab = 0
                                }
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("+ 创建并切换到该项目") }
                    }
                }
            }
        }
    }

    if (showNewFile) {
        AlertDialog(
            onDismissRequest = { showNewFile = false },
            title = { Text("新建文件") },
            text = {
                OutlinedTextField(
                    value = promptText,
                    onValueChange = { promptText = it },
                    placeholder = { Text("例如 main.py 或 src/app.html") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (promptText.isNotBlank()) vm.createNewFile(promptText)
                    showNewFile = false
                }) { Text("创建") }
            },
            dismissButton = { TextButton(onClick = { showNewFile = false }) { Text("取消") } }
        )
    }
    if (showNewFolder) {
        AlertDialog(
            onDismissRequest = { showNewFolder = false },
            title = { Text("新建文件夹") },
            text = {
                OutlinedTextField(
                    value = promptText,
                    onValueChange = { promptText = it },
                    placeholder = { Text("文件夹名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (promptText.isNotBlank()) vm.createNewFolder(promptText)
                    showNewFolder = false
                }) { Text("创建") }
            },
            dismissButton = { TextButton(onClick = { showNewFolder = false }) { Text("取消") } }
        )
    }
}

@Composable
private fun WsTab(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val palette = LocalIlykPalette.current
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(9.dp))
            .background(if (selected) palette.accent else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = if (selected) Color.White else palette.textSecondary)
    }
}

@Composable
fun FileEditorDialog(vm: AgentViewModel) {
    val path = vm.editingFilePath ?: return
    val palette = LocalIlykPalette.current
    val isHtml = path.endsWith(".html", true) || path.endsWith(".htm", true) || path.endsWith(".svg", true)

    Dialog(
        onDismissRequest = { vm.editingFilePath = null },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize().padding(10.dp),
            shape = RoundedCornerShape(20.dp),
            color = palette.bg
        ) {
            Column(modifier = Modifier.fillMaxSize().padding(14.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "/workspace/$path",
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (isHtml) {
                        IconButton(onClick = { vm.htmlPreviewCode = vm.editingFileContent }) {
                            Icon(Icons.Rounded.Visibility, "预览", tint = palette.accent)
                        }
                    }
                    IconButton(onClick = { vm.saveEditingFile() }) {
                        Icon(Icons.Rounded.Save, "保存", tint = palette.ok)
                    }
                    IconButton(onClick = { vm.editingFilePath = null }) {
                        Icon(Icons.Rounded.Close, "关闭", tint = palette.textSecondary)
                    }
                }
                OutlinedTextField(
                    value = vm.editingFileContent,
                    onValueChange = { vm.editingFileContent = it },
                    textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.5.sp, lineHeight = 18.sp),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f).fillMaxWidth()
                )
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun HtmlPreviewDialog(code: String, onDismiss: () -> Unit) {
    val palette = LocalIlykPalette.current
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize().padding(10.dp),
            shape = RoundedCornerShape(20.dp),
            color = palette.surface
        ) {
            Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("HTML 实时沙盒预览", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = palette.textPrimary, modifier = Modifier.weight(1f))
                    IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, "关闭") }
                }
                AndroidView(
                    factory = { ctx ->
                        WebView(ctx).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            loadDataWithBaseURL("https://preview.local/", code, "text/html", "UTF-8", null)
                        }
                    },
                    modifier = Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(12.dp))
                )
            }
        }
    }
}

@Composable
fun ImageLightboxDialog(src: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.92f))
                .clickable(onClick = onDismiss)
                .padding(16.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                AsyncChatImage(
                    src = src,
                    contentDescription = "图片预览",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.weight(1f).fillMaxWidth()
                )
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = {
                        scope.launch {
                            val bytes = com.ilyk.agent.ImageLoader.loadBytes(src)
                            if (bytes != null) {
                                FileUtils.saveBytesToDownloads(context, "ilyk_img_${System.currentTimeMillis()}.png", bytes, "image/png")
                            } else {
                                android.widget.Toast.makeText(context, "图片数据读取失败", android.widget.Toast.LENGTH_SHORT).show()
                            }
                        }
                    }) {
                        Icon(Icons.Rounded.Download, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("保存到手机")
                    }
                    OutlinedButton(onClick = onDismiss) {
                        Text("关闭", color = Color.White)
                    }
                }
            }
        }
    }
}
