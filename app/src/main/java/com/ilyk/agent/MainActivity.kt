package com.ilyk.agent

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Color
import android.os.Bundle
import android.os.IBinder
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.ComposeView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.ilyk.agent.ui.AgentConfigDialog
import com.ilyk.agent.ui.ChatScreen
import com.ilyk.agent.ui.DrawerContent
import com.ilyk.agent.ui.FileEditorDialog
import com.ilyk.agent.ui.HtmlPreviewDialog
import com.ilyk.agent.ui.ImageLightboxDialog
import com.ilyk.agent.ui.IlykAgentTheme
import com.ilyk.agent.ui.LinuxDialog
import com.ilyk.agent.ui.LocalIlykPalette
import com.ilyk.agent.ui.ModelPickerDialog
import com.ilyk.agent.ui.MoreSettingsDialog
import com.ilyk.agent.ui.ProvidersDialog
import com.ilyk.agent.ui.RolePickerDialog
import com.ilyk.agent.ui.ThinkDepthDialog
import com.ilyk.agent.ui.WebSearchDialog
import com.ilyk.agent.ui.WorkspaceDialog
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private val vm: AgentViewModel by viewModels()

    private lateinit var rootLayout: FrameLayout
    private lateinit var composeView: ComposeView
    private lateinit var headlessOverlay: LinearLayout
    private lateinit var headlessWebView: WebView
    private lateinit var headlessUrlLabel: TextView

    private var service: AgentForegroundService? = null
    private var isBound = false

    private val chatAttachLauncher = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) vm.addAttachmentUris(uris)
    }

    private val projectImportLauncher = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) vm.importFilesIntoProject(uris)
    }

    private val importConfigLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) vm.importAllConfig(uri)
    }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            val svc = (binder as AgentForegroundService.LocalBinder).getService()
            service = svc
            isBound = true
            svc.browserEngine.attachWebView(headlessWebView)
            svc.browserEngine.setOnUrlChangedListener { url, title ->
                runOnUiThread {
                    headlessUrlLabel.text = if (title.isNotBlank()) "$title\n$url" else url
                }
            }
            vm.attachService(applicationContext, svc)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            isBound = false
            service = null
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        rootLayout = FrameLayout(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        // 1. Headless Chromium Overlay (attached behind Compose UI so Chromium renders JS & screenshots natively)
        headlessOverlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#111012"))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            visibility = View.INVISIBLE
        }
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#1B191D"))
            setPadding(24, 48, 24, 18)
        }
        headlessUrlLabel = TextView(this).apply {
            text = "内置无头浏览器实时预览 (about:blank)"
            setTextColor(Color.WHITE)
            textSize = 12f
            maxLines = 2
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val backBtn = Button(this).apply {
            text = "←"
            setOnClickListener { if (headlessWebView.canGoBack()) headlessWebView.goBack() }
        }
        val reloadBtn = Button(this).apply {
            text = "刷新"
            setOnClickListener { headlessWebView.reload() }
        }
        val closeBtn = Button(this).apply {
            text = "返回"
            setBackgroundColor(Color.parseColor("#B83B4E"))
            setTextColor(Color.WHITE)
            setOnClickListener { hideHeadlessBrowser() }
        }
        topBar.addView(headlessUrlLabel)
        topBar.addView(backBtn)
        topBar.addView(reloadBtn)
        topBar.addView(closeBtn)

        headlessWebView = WebView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        headlessOverlay.addView(topBar)
        headlessOverlay.addView(headlessWebView)

        // 2. Pure Native Jetpack Compose UI
        composeView = ComposeView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            setContent {
                IlykAgentRoot(
                    vm = vm,
                    onOpenBrowserOverlay = { showHeadlessBrowser() },
                    onPickAttachments = { chatAttachLauncher.launch(arrayOf("*/*")) },
                    onImportProjectFiles = { projectImportLauncher.launch(arrayOf("*/*")) },
                    onImportConfig = { importConfigLauncher.launch(arrayOf("application/json", "*/*")) },
                    onSyncStatusBar = { bgArgb, isLight ->
                        window.statusBarColor = bgArgb
                        WindowInsetsControllerCompat(window, window.decorView).isAppearanceLightStatusBars = isLight
                    }
                )
            }
        }

        rootLayout.addView(headlessOverlay)
        rootLayout.addView(composeView)
        setContentView(rootLayout)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (headlessOverlay.visibility == View.VISIBLE) {
                    hideHeadlessBrowser()
                } else {
                    moveTaskToBack(true)
                }
            }
        })

        val svcIntent = Intent(this, AgentForegroundService::class.java)
        ContextCompat.startForegroundService(this, svcIntent)
        bindService(svcIntent, serviceConnection, Context.BIND_AUTO_CREATE)
    }

    private fun showHeadlessBrowser() {
        runOnUiThread {
            headlessOverlay.visibility = View.VISIBLE
            headlessOverlay.bringToFront()
        }
    }

    private fun hideHeadlessBrowser() {
        runOnUiThread {
            headlessOverlay.visibility = View.INVISIBLE
            composeView.bringToFront()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isBound) {
            unbindService(serviceConnection)
            isBound = false
        }
    }
}

@Composable
private fun IlykAgentRoot(
    vm: AgentViewModel,
    onOpenBrowserOverlay: () -> Unit,
    onPickAttachments: () -> Unit,
    onImportProjectFiles: () -> Unit,
    onImportConfig: () -> Unit,
    onSyncStatusBar: (Int, Boolean) -> Unit
) {
    IlykAgentTheme(themeMode = vm.themeMode) {
        val palette = LocalIlykPalette.current
        SideEffect {
            onSyncStatusBar(palette.surface.toArgb(), !palette.isDark)
        }

        val drawerState = rememberDrawerState(DrawerValue.Closed)
        val scope = rememberCoroutineScope()

        var showProviders by remember { mutableStateOf(false) }
        var showModelPicker by remember { mutableStateOf(false) }
        var showRolePicker by remember { mutableStateOf(false) }
        var showWorkspace by remember { mutableStateOf(false) }
        var showLinux by remember { mutableStateOf(false) }
        var showAgentCfg by remember { mutableStateOf(false) }
        var showThink by remember { mutableStateOf(false) }
        var showWebSearch by remember { mutableStateOf(false) }
        var showMoreSettings by remember { mutableStateOf(false) }
        var showRenameTitle by remember { mutableStateOf(false) }
        var renameDraft by remember { mutableStateOf("") }

        ModalNavigationDrawer(
            drawerState = drawerState,
            drawerContent = {
                DrawerContent(
                    vm = vm,
                    onClose = { scope.launch { drawerState.close() } },
                    onOpenProviders = { showProviders = true },
                    onOpenWorkspace = { showWorkspace = true },
                    onOpenLinux = { showLinux = true },
                    onOpenBrowser = onOpenBrowserOverlay,
                    onOpenAgentCfg = { showAgentCfg = true },
                    onOpenSettings = { showMoreSettings = true }
                )
            }
        ) {
            ChatScreen(
                vm = vm,
                onOpenDrawer = { scope.launch { drawerState.open() } },
                onOpenProviders = { showProviders = true },
                onOpenModelPicker = {
                    if (vm.providers.isEmpty()) showProviders = true else showModelPicker = true
                },
                onOpenRolePicker = { showRolePicker = true },
                onOpenWorkspace = { showWorkspace = true },
                onOpenLinux = { showLinux = true },
                onOpenBrowser = onOpenBrowserOverlay,
                onOpenAgentCfg = { showAgentCfg = true },
                onOpenThink = { showThink = true },
                onOpenWebSearch = { showWebSearch = true },
                onPickAttachments = onPickAttachments,
                onRenameTitle = { renameDraft = vm.convTitle; showRenameTitle = true }
            )
        }

        if (showProviders) ProvidersDialog(vm) { showProviders = false }
        if (showModelPicker) ModelPickerDialog(vm, onOpenProviders = { showProviders = true }) { showModelPicker = false }
        if (showRolePicker) RolePickerDialog(vm) { showRolePicker = false }
        if (showWorkspace) WorkspaceDialog(vm, onImportFiles = onImportProjectFiles) { showWorkspace = false }
        if (showLinux) LinuxDialog(vm) { showLinux = false }
        if (showAgentCfg) AgentConfigDialog(vm) { showAgentCfg = false }
        if (showThink) ThinkDepthDialog(vm) { showThink = false }
        if (showWebSearch) WebSearchDialog(vm) { showWebSearch = false }
        if (showMoreSettings) {
            MoreSettingsDialog(
                vm = vm,
                onOpenProviders = { showProviders = true },
                onOpenRoles = { showRolePicker = true },
                onOpenAgentCfg = { showAgentCfg = true },
                onOpenWebSearch = { showWebSearch = true },
                onImportConfig = onImportConfig,
                onDismiss = { showMoreSettings = false }
            )
        }

        FileEditorDialog(vm)
        vm.htmlPreviewCode?.let { code -> HtmlPreviewDialog(code) { vm.htmlPreviewCode = null } }
        vm.lightboxSource?.let { src -> ImageLightboxDialog(src) { vm.lightboxSource = null } }

        if (showRenameTitle) {
            AlertDialog(
                onDismissRequest = { showRenameTitle = false },
                title = { Text("修改对话标题") },
                text = {
                    OutlinedTextField(
                        value = renameDraft,
                        onValueChange = { renameDraft = it },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        vm.convId?.let { vm.renameConversation(it, renameDraft) }
                        showRenameTitle = false
                    }) { Text("保存") }
                },
                dismissButton = { TextButton(onClick = { showRenameTitle = false }) { Text("取消") } }
            )
        }
    }
}
