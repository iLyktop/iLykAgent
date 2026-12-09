package com.ilyk.agent

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Binder
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat

class AgentForegroundService : Service() {

    companion object {
        private const val CHANNEL_ID = "ilyk_agent_channel"
        private const val NOTIF_ID = 1001
    }

    inner class LocalBinder : Binder() {
        fun getService(): AgentForegroundService = this@AgentForegroundService
    }

    private val binder = LocalBinder()

    lateinit var db: LocalDatabase
        private set
    lateinit var projectManager: ProjectManager
        private set
    lateinit var linuxRuntime: LinuxRuntime
        private set
    lateinit var browserEngine: HeadlessBrowserEngine
        private set
    lateinit var searchEngine: WebSearchEngine
        private set
    lateinit var toolExecutor: ToolExecutor
        private set

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(NOTIF_ID, buildNotification("本地 Agent 引擎运行中 (Alpine Linux + 无头浏览器已就绪)"))

        db = LocalDatabase(this)
        projectManager = ProjectManager(this, db)
        linuxRuntime = LinuxRuntime(this)
        browserEngine = HeadlessBrowserEngine()
        searchEngine = WebSearchEngine()
        toolExecutor = ToolExecutor(projectManager, linuxRuntime, browserEngine, searchEngine)

        // Silently unpack bundled Alpine Linux 3.21 rootfs on first launch (~1-2s)
        Thread({
            if (!linuxRuntime.isAlpineReady()) {
                linuxRuntime.ensureAlpineInitialized()
            }
        }, "ilyk-alpine-init").start()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onBind(intent: Intent?): IBinder = binder

    fun updateNotification(statusText: String) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIF_ID, buildNotification(statusText))
    }

    override fun onDestroy() {
        super.onDestroy()
        try { db.close() } catch (_: Exception) {}
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "ilykAgent 本地执行引擎",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "保持本地 AI Agent、Alpine Linux 环境与无头浏览器在后台持续运行"
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
    }

    private fun buildNotification(text: String): Notification {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            this, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("iLykAgent Studio")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
    }
}
