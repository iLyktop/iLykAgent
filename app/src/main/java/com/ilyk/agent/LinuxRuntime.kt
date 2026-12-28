package com.ilyk.agent

import android.content.Context
import android.system.Os
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class LinuxRuntime(private val context: Context) {

    private val nativeLibDir = File(context.applicationInfo.nativeLibraryDir)
    private val linuxDir = File(context.filesDir, "linux").apply { mkdirs() }
    private val linuxBinDir = File(linuxDir, "bin").apply { mkdirs() }
    private val rootfsDir = File(linuxDir, "alpine-rootfs")
    private val prootTmpDir = File(linuxDir, "proot_tmp").apply { mkdirs() }
    private val compatLibDir = File(linuxDir, "compat_lib").apply { mkdirs() }
    private val readyMarker = File(rootfsDir, ".ilyk_alpine_ready")

    private val prootBin = File(nativeLibDir, "libproot.so")
    private val prootLoader = File(nativeLibDir, "libproot_loader.so")
    private val busyboxBin = File(nativeLibDir, "libbusybox.so")
    private val busyboxLink = File(linuxBinDir, "busybox")
    private val tallocLib = File(nativeLibDir, "libtalloc.so")

    private val isInstalling = AtomicBoolean(false)
    private val installLogBuffer = StringBuilder()
    @Volatile private var installStepLabel: String = ""
    @Volatile private var installLastSuccess: Boolean? = null
    @Volatile private var currentMirror: String = "aliyun"
    @Volatile private var useNoSeccomp: Boolean = true

    data class ExecResult(
        val exitCode: Int,
        val stdout: String,
        val stderr: String,
        val mode: String,
        val durationMs: Long
    ) {
        fun toJson(): JSONObject = JSONObject().apply {
            put("exitCode", exitCode)
            put("stdout", stdout)
            put("stderr", stderr)
            put("mode", mode)
            put("durationMs", durationMs)
        }
    }

    init {
        setupCompatSymlinks()
    }

    private fun recreateSymlink(target: File, link: File) {
        if (!target.exists()) return
        try { Os.remove(link.absolutePath) } catch (_: Exception) {}
        try {
            link.parentFile?.mkdirs()
            Os.symlink(target.absolutePath, link.absolutePath)
        } catch (_: Exception) {}
    }

    private fun setupCompatSymlinks() {
        // Refresh symlinks every startup because Android changes nativeLibraryDir hash on APK upgrade.
        // BusyBox inspects argv[0] ("busybox", "sh", "tar"), so invoking libbusybox.so directly fails with "applet not found".
        recreateSymlink(tallocLib, File(compatLibDir, "libtalloc.so.2"))
        recreateSymlink(busyboxBin, busyboxLink)
        recreateSymlink(busyboxBin, File(linuxBinDir, "sh"))
        recreateSymlink(busyboxBin, File(linuxBinDir, "tar"))
        recreateSymlink(busyboxBin, File(linuxBinDir, "gzip"))
        recreateSymlink(busyboxBin, File(linuxBinDir, "gunzip"))
    }

    fun isAlpineReady(): Boolean = readyMarker.exists() && File(rootfsDir, "bin/busybox").exists()

    @Synchronized
    fun ensureAlpineInitialized(): Pair<Boolean, String> {
        setupCompatSymlinks()
        if (isAlpineReady()) return Pair(true, "Alpine Linux 3.21 已就绪")
        val log = StringBuilder()
        try {
            rootfsDir.mkdirs()
            log.append("正在释放并解压内置 Alpine Linux 3.21 rootfs...\n")
            val stats = context.assets.open("linux/alpine-minirootfs-aarch64.tgz").use { rawIn ->
                java.util.zip.GZIPInputStream(rawIn).use { gzIn ->
                    extractTarStream(gzIn, rootfsDir)
                }
            }
            log.append("解压完成：${stats.dirs} 个目录，${stats.files} 个文件，${stats.symlinks} 个符号链接\n")

            // Create essential mount points & system config files
            listOf("dev", "proc", "sys", "tmp", "workspace", "root", "etc/apk").forEach {
                File(rootfsDir, it).mkdirs()
            }
            File(rootfsDir, "etc/resolv.conf").writeText(
                "nameserver 223.5.5.5\nnameserver 119.29.29.29\nnameserver 8.8.8.8\nnameserver 1.1.1.1\n"
            )
            File(rootfsDir, "etc/hosts").writeText("127.0.0.1 localhost\n::1 localhost\n")
            File(rootfsDir, "etc/profile").writeText(
                "export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin\n" +
                    "export HOME=/root\nexport LANG=C.UTF-8\nexport TERM=xterm-256color\n"
            )
            applyMirror(currentMirror)

            // Clean up legacy temp tar if left over from older versions
            val legacyTar = File(linuxDir, "alpine-minirootfs-aarch64.tar")
            if (legacyTar.exists()) legacyTar.delete()

            if (File(rootfsDir, "bin/busybox").exists()) {
                readyMarker.writeText("alpine-3.21\n")
                log.append("Alpine Linux 初始化完成！\n")
                return Pair(true, log.toString())
            }
            return Pair(false, "解压未生成 /bin/busybox：$log")
        } catch (e: Exception) {
            return Pair(false, "初始化异常: ${e.message}\n$log")
        }
    }

    private data class ExtractStats(val dirs: Int, val files: Int, val symlinks: Int)

    private fun readFully(input: java.io.InputStream, buffer: ByteArray, length: Int = buffer.size): Int {
        var total = 0
        while (total < length) {
            val n = input.read(buffer, total, length - total)
            if (n < 0) break
            total += n
        }
        return total
    }

    private fun skipFully(input: java.io.InputStream, count: Long) {
        var remaining = count
        val scratch = ByteArray(4096)
        while (remaining > 0) {
            val toRead = minOf(remaining, scratch.size.toLong()).toInt()
            val n = input.read(scratch, 0, toRead)
            if (n < 0) break
            remaining -= n
        }
    }

    private fun parseTarString(buf: ByteArray, offset: Int, length: Int): String {
        var end = offset
        val max = offset + length
        while (end < max && buf[end] != 0.toByte()) end++
        return String(buf, offset, end - offset, Charsets.UTF_8)
    }

    private fun parseTarOctal(buf: ByteArray, offset: Int, length: Int): Long {
        val raw = parseTarString(buf, offset, length).trim()
        if (raw.isEmpty()) return 0L
        return try {
            raw.toLong(8)
        } catch (_: NumberFormatException) {
            0L
        }
    }

    private fun extractTarStream(input: java.io.InputStream, destDir: File): ExtractStats {
        val header = ByteArray(512)
        val copyBuf = ByteArray(16 * 1024)
        val destCanonical = destDir.canonicalPath
        var pendingLongName: String? = null
        var pendingLongLink: String? = null
        var dirs = 0
        var files = 0
        var symlinks = 0

        while (true) {
            val read = readFully(input, header, 512)
            if (read < 512) break
            if (header.all { it == 0.toByte() }) break

            val rawName = parseTarString(header, 0, 100)
            val mode = parseTarOctal(header, 100, 8).toInt()
            val size = parseTarOctal(header, 124, 12)
            val typeFlag = header[156].toInt().toChar()
            val rawLinkName = parseTarString(header, 157, 100)
            val magic = parseTarString(header, 257, 6)
            val prefix = if (magic.startsWith("ustar")) parseTarString(header, 345, 155) else ""

            val padding = ((512L - (size % 512L)) % 512L)

            if (typeFlag == 'L' || typeFlag == 'K') {
                val data = ByteArray(size.toInt())
                readFully(input, data, data.size)
                skipFully(input, padding)
                val value = String(data, Charsets.UTF_8).trimEnd('\u0000')
                if (typeFlag == 'L') pendingLongName = value else pendingLongLink = value
                continue
            }

            if (typeFlag == 'x' || typeFlag == 'g') {
                skipFully(input, size + padding)
                continue
            }

            val fullName = pendingLongName ?: if (prefix.isNotEmpty()) "$prefix/$rawName" else rawName
            val linkName = pendingLongLink ?: rawLinkName
            pendingLongName = null
            pendingLongLink = null

            val cleanName = fullName.removePrefix("./").removePrefix("/")
            if (cleanName.isEmpty() || cleanName == ".") {
                skipFully(input, size + padding)
                continue
            }

            val outFile = File(destDir, cleanName)
            val outPath = outFile.canonicalPath
            if (outPath != destCanonical && !outPath.startsWith("$destCanonical${File.separator}")) {
                skipFully(input, size + padding)
                continue
            }

            when (typeFlag) {
                '5' -> {
                    outFile.mkdirs()
                    skipFully(input, size + padding)
                    dirs++
                }
                '0', '\u0000' -> {
                    outFile.parentFile?.mkdirs()
                    if (outFile.exists()) outFile.delete()
                    outFile.outputStream().use { out ->
                        var remaining = size
                        while (remaining > 0) {
                            val toRead = minOf(remaining, copyBuf.size.toLong()).toInt()
                            val n = input.read(copyBuf, 0, toRead)
                            if (n < 0) break
                            out.write(copyBuf, 0, n)
                            remaining -= n
                        }
                    }
                    skipFully(input, padding)
                    try {
                        Os.chmod(outFile.absolutePath, mode and 0b111_111_111)
                    } catch (_: Exception) {
                        if ((mode and 0b001_000_000) != 0) outFile.setExecutable(true, false)
                    }
                    files++
                }
                '2' -> {
                    outFile.parentFile?.mkdirs()
                    try { Os.remove(outFile.absolutePath) } catch (_: Exception) {}
                    Os.symlink(linkName, outFile.absolutePath)
                    skipFully(input, size + padding)
                    symlinks++
                }
                '1' -> {
                    val targetClean = linkName.removePrefix("./").removePrefix("/")
                    val targetFile = File(destDir, targetClean)
                    outFile.parentFile?.mkdirs()
                    try { Os.remove(outFile.absolutePath) } catch (_: Exception) {}
                    try {
                        Os.link(targetFile.absolutePath, outFile.absolutePath)
                    } catch (_: Exception) {
                        if (targetFile.exists()) targetFile.copyTo(outFile, overwrite = true)
                    }
                    skipFully(input, size + padding)
                    files++
                }
                else -> {
                    skipFully(input, size + padding)
                }
            }
        }
        return ExtractStats(dirs, files, symlinks)
    }

    fun applyMirror(mirror: String) {
        currentMirror = mirror
        val repoFile = File(rootfsDir, "etc/apk/repositories")
        repoFile.parentFile?.mkdirs()
        val content = when (mirror) {
            "tuna" -> "https://mirrors.tuna.tsinghua.edu.cn/alpine/v3.21/main\nhttps://mirrors.tuna.tsinghua.edu.cn/alpine/v3.21/community\n"
            "official" -> "https://dl-cdn.alpinelinux.org/alpine/v3.21/main\nhttps://dl-cdn.alpinelinux.org/alpine/v3.21/community\n"
            else -> "https://mirrors.aliyun.com/alpine/v3.21/main\nhttps://mirrors.aliyun.com/alpine/v3.21/community\n"
        }
        repoFile.writeText(content)
    }

    fun setNoSeccomp(enabled: Boolean) {
        useNoSeccomp = enabled
    }

    fun getStatus(): JSONObject {
        val alpineOk = isAlpineReady()
        val tools = JSONObject()
        val checkList = listOf(
            "sh" to "bin/sh",
            "apk" to "sbin/apk",
            "bash" to "bin/bash",
            "curl" to "usr/bin/curl",
            "wget" to "usr/bin/wget",
            "git" to "usr/bin/git",
            "jq" to "usr/bin/jq",
            "rg" to "usr/bin/rg",
            "python3" to "usr/bin/python3",
            "pip3" to "usr/bin/pip3",
            "node" to "usr/bin/node",
            "npm" to "usr/bin/npm",
            "sqlite3" to "usr/bin/sqlite3",
            "zip" to "usr/bin/zip",
            "gcc" to "usr/bin/gcc",
            "tree" to "usr/bin/tree"
        )
        val installedNames = JSONArray()
        for ((name, rel) in checkList) {
            val present = alpineOk && File(rootfsDir, rel).exists()
            tools.put(name, present)
            if (present) installedNames.put(name)
        }
        return JSONObject().apply {
            put("alpineReady", alpineOk)
            put("prootAvailable", prootBin.exists() && prootLoader.exists())
            put("busyboxAvailable", busyboxBin.exists())
            put("mirror", currentMirror)
            put("noSeccomp", useNoSeccomp)
            put("installing", isInstalling.get())
            put("installStep", installStepLabel)
            put("installSuccess", installLastSuccess ?: JSONObject.NULL)
            put("tools", tools)
            put("installedList", installedNames)
        }
    }

    fun exec(
        command: String,
        projectDir: File,
        timeoutSec: Int = 60,
        onLine: ((String) -> Unit)? = null
    ): ExecResult {
        val start = System.currentTimeMillis()
        projectDir.mkdirs()

        // Try Alpine + PRoot first if ready & available
        if (isAlpineReady() && prootBin.exists() && prootLoader.exists()) {
            val prootResult = runViaProot(command, projectDir, timeoutSec, onLine)
            // If PRoot failed at binary launch level (e.g. exit 126/127/139 with empty stdout and proot error),
            // let caller see exact stderr, or fallback only when proot itself couldn't start
            if (!(prootResult.exitCode == -99)) {
                return prootResult
            }
        }

        // Fallback: built-in BusyBox static shell directly in projectDir
        return runViaBusybox(command, projectDir, timeoutSec, start, onLine)
    }

    private fun runViaProot(
        command: String,
        projectDir: File,
        timeoutSec: Int,
        onLine: ((String) -> Unit)?
    ): ExecResult {
        val start = System.currentTimeMillis()
        prootTmpDir.mkdirs()
        val guestTmp = File(rootfsDir, "tmp").apply { mkdirs() }
        val shellPath = if (File(rootfsDir, "bin/bash").exists()) "/bin/bash" else "/bin/sh"

        val args = mutableListOf(
            prootBin.absolutePath,
            "--link2symlink",
            "-0",
            "-r", rootfsDir.absolutePath,
            "-b", "/dev",
            "-b", "/proc",
            "-b", "/sys",
            "-b", "${guestTmp.absolutePath}:/tmp",
            "-b", "${projectDir.absolutePath}:/workspace",
            "-w", "/workspace",
            shellPath, "-c", command
        )

        val pb = ProcessBuilder(args)
        pb.directory(projectDir)
        val env = pb.environment()
        env["LD_LIBRARY_PATH"] = "${nativeLibDir.absolutePath}:${compatLibDir.absolutePath}"
        env["PROOT_LOADER"] = prootLoader.absolutePath
        env["PROOT_TMP_DIR"] = prootTmpDir.absolutePath
        if (useNoSeccomp) {
            env["PROOT_NO_SECCOMP"] = "1"
        } else {
            env.remove("PROOT_NO_SECCOMP")
        }
        env["HOME"] = "/root"
        env["PATH"] = "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"
        env["TERM"] = "xterm-256color"
        env["LANG"] = "C.UTF-8"
        env["TMPDIR"] = "/tmp"
        env["SSL_CERT_FILE"] = "/etc/ssl/certs/ca-certificates.crt"
        env["PIP_BREAK_SYSTEM_PACKAGES"] = "1"

        return runProcess(pb, timeoutSec, "alpine-proot", start, onLine)
    }

    private fun runViaBusybox(
        command: String,
        projectDir: File,
        timeoutSec: Int,
        start: Long,
        onLine: ((String) -> Unit)?
    ): ExecResult {
        setupCompatSymlinks()
        val shell = if (busyboxLink.exists()) listOf(busyboxLink.absolutePath, "sh", "-c", command)
        else listOf("/system/bin/sh", "-c", command)
        val pb = ProcessBuilder(shell)
        pb.directory(projectDir)
        val env = pb.environment()
        env["HOME"] = projectDir.absolutePath
        env["WORKSPACE"] = projectDir.absolutePath
        env["PATH"] = "${linuxBinDir.absolutePath}:/system/bin:/system/xbin"
        return runProcess(pb, timeoutSec, "busybox-fallback", start, onLine)
    }

    private fun runProcess(
        pb: ProcessBuilder,
        timeoutSec: Int,
        mode: String,
        start: Long,
        onLine: ((String) -> Unit)?
    ): ExecResult {
        return try {
            val proc = pb.start()
            val stdoutBuf = StringBuilder()
            val stderrBuf = StringBuilder()

            val tOut = Thread {
                try {
                    BufferedReader(InputStreamReader(proc.inputStream)).use { br ->
                        var line: String?
                        while (br.readLine().also { line = it } != null) {
                            if (stdoutBuf.length < 120_000) {
                                stdoutBuf.append(line).append("\n")
                            }
                            onLine?.invoke(line!!)
                        }
                    }
                } catch (_: Exception) {}
            }
            val tErr = Thread {
                try {
                    BufferedReader(InputStreamReader(proc.errorStream)).use { br ->
                        var line: String?
                        while (br.readLine().also { line = it } != null) {
                            if (stderrBuf.length < 60_000) {
                                stderrBuf.append(line).append("\n")
                            }
                            onLine?.invoke("[err] ${line!!}")
                        }
                    }
                } catch (_: Exception) {}
            }
            tOut.start()
            tErr.start()

            val finished = proc.waitFor(timeoutSec.toLong().coerceIn(5, 600), TimeUnit.SECONDS)
            if (!finished) {
                proc.destroyForcibly()
                tOut.join(1000)
                tErr.join(1000)
                return ExecResult(
                    exitCode = 124,
                    stdout = stdoutBuf.toString().trimEnd(),
                    stderr = (stderrBuf.toString() + "\n[命令超时，已中止 (${timeoutSec}s)]").trim(),
                    mode = mode,
                    durationMs = System.currentTimeMillis() - start
                )
            }
            tOut.join(2000)
            tErr.join(2000)
            ExecResult(
                exitCode = proc.exitValue(),
                stdout = stdoutBuf.toString().trimEnd(),
                stderr = stderrBuf.toString().trimEnd(),
                mode = mode,
                durationMs = System.currentTimeMillis() - start
            )
        } catch (e: Exception) {
            ExecResult(
                exitCode = -99,
                stdout = "",
                stderr = "执行启动失败: ${e.message}",
                mode = mode,
                durationMs = System.currentTimeMillis() - start
            )
        }
    }

    fun startPresetInstall(preset: String, projectDir: File): JSONObject {
        if (!isInstalling.compareAndSet(false, true)) {
            return JSONObject().apply {
                put("started", false)
                put("error", "已有正在进行的安装任务，请等待完成")
            }
        }
        synchronized(installLogBuffer) { installLogBuffer.clear() }
        installLastSuccess = null
        installStepLabel = "准备安装 $preset..."

        Thread {
            try {
                appendLog("=== 开始配置 Linux 环境 ($preset) ===")
                if (!isAlpineReady()) {
                    installStepLabel = "正在初始化内置 Alpine Linux..."
                    val (ok, msg) = ensureAlpineInitialized()
                    appendLog(msg)
                    if (!ok) {
                        installLastSuccess = false
                        installStepLabel = "Alpine 初始化失败"
                        return@Thread
                    }
                }
                applyMirror(currentMirror)
                appendLog("当前镜像源: $currentMirror")

                val cmd = when (preset) {
                    "init" -> "cat /etc/os-release && uname -a"
                    "base" -> "apk update && apk add --no-cache bash coreutils curl wget git jq ripgrep sqlite zip unzip tree file diffutils patch ca-certificates"
                    "python" -> "apk update && apk add --no-cache python3 py3-pip py3-requests py3-beautifulsoup4 py3-lxml py3-pillow && python3 --version"
                    "node" -> "apk update && apk add --no-cache nodejs npm && node -v && npm -v"
                    "build" -> "apk update && apk add --no-cache build-base cmake make && gcc --version"
                    "full" -> "apk update && apk add --no-cache bash coreutils curl wget git jq ripgrep sqlite zip unzip tree file diffutils patch ca-certificates python3 py3-pip py3-requests py3-beautifulsoup4 nodejs npm && python3 --version && node -v && git --version"
                    else -> "apk update && apk add --no-cache $preset"
                }

                installStepLabel = "正在下载并安装软件包 ($preset)..."
                appendLog("$ $cmd")
                val res = exec(cmd, projectDir, timeoutSec = 360) { line ->
                    appendLog(line)
                }
                if (res.exitCode == 0) {
                    appendLog("=== 安装完成！(耗时 ${res.durationMs / 1000}s) ===")
                    installLastSuccess = true
                    installStepLabel = "安装成功"
                } else {
                    appendLog("=== 安装退出码: ${res.exitCode} ===")
                    installLastSuccess = false
                    installStepLabel = "安装失败 (exit=${res.exitCode})"
                }
            } catch (e: Exception) {
                appendLog("安装异常: ${e.message}")
                installLastSuccess = false
                installStepLabel = "安装异常"
            } finally {
                isInstalling.set(false)
            }
        }.start()

        return JSONObject().apply { put("started", true) }
    }

    private fun appendLog(line: String) {
        synchronized(installLogBuffer) {
            if (installLogBuffer.length > 80_000) {
                installLogBuffer.delete(0, 20_000)
            }
            installLogBuffer.append(line).append("\n")
        }
    }

    fun getInstallStatus(): JSONObject {
        val logs = synchronized(installLogBuffer) { installLogBuffer.toString() }
        return JSONObject().apply {
            put("installing", isInstalling.get())
            put("step", installStepLabel)
            put("success", installLastSuccess ?: JSONObject.NULL)
            put("logs", logs)
            put("status", getStatus())
        }
    }
}
