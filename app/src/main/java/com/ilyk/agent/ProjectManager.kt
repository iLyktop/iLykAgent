package com.ilyk.agent

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.charset.StandardCharsets

class ProjectManager(private val context: Context, private val db: LocalDatabase) {

    private val projectsRoot = File(context.filesDir, "projects").apply { mkdirs() }

    init {
        ensureProjectDir("default")
    }

    fun ensureProjectDir(projectId: String): File {
        val safeId = sanitizeId(projectId)
        val dir = File(projectsRoot, safeId)
        if (!dir.exists()) {
            dir.mkdirs()
            File(dir, "uploads").mkdirs()
            val readme = File(dir, "README.md")
            if (!readme.exists()) {
                readme.writeText(
                    "# ilykAgent Project ($safeId)\n\n" +
                        "这是本地 Linux 虚拟工作区，在 Linux 环境中映射为 `/workspace`。\n" +
                        "AI Agent 可以直接在这里创建、编辑、运行代码，并将截图和生成的文件保存在此处。\n"
                )
            }
        }
        return dir
    }

    fun deleteProjectDir(projectId: String) {
        val safeId = sanitizeId(projectId)
        if (safeId == "default") return
        File(projectsRoot, safeId).deleteRecursively()
    }

    private fun sanitizeId(id: String): String {
        val clean = id.trim().replace(Regex("[^a-zA-Z0-9_-]"), "_")
        return clean.ifBlank { "default" }
    }

    fun resolveSafe(projectId: String, relativePath: String?): File {
        val root = ensureProjectDir(projectId).canonicalFile
        var rel = (relativePath ?: "").trim()
        // Allow agent to pass /workspace/... paths naturally
        if (rel == "/workspace" || rel == "/workspace/") rel = ""
        else if (rel.startsWith("/workspace/")) rel = rel.removePrefix("/workspace/")
        else if (rel.startsWith("/")) rel = rel.trimStart('/')
        if (rel == "." || rel == "./") rel = ""

        val target = if (rel.isEmpty()) root else File(root, rel).canonicalFile
        val rootPath = root.path
        val targetPath = target.path
        if (targetPath != rootPath && !targetPath.startsWith("$rootPath/")) {
            throw SecurityException("禁止访问项目工作区外部路径: $relativePath")
        }
        return target
    }

    fun getRelativePath(projectId: String, file: File): String {
        val rootPath = ensureProjectDir(projectId).canonicalPath
        val filePath = file.canonicalPath
        return if (filePath == rootPath) "" else filePath.removePrefix("$rootPath/")
    }

    fun listDir(projectId: String, relativePath: String?, recursive: Boolean = false, maxDepth: Int = 3): JSONObject {
        val target = resolveSafe(projectId, relativePath)
        if (!target.exists()) throw IllegalArgumentException("目录不存在: $relativePath")
        if (!target.isDirectory) throw IllegalArgumentException("不是目录: $relativePath")

        val entries = JSONArray()
        fun walk(dir: File, depth: Int) {
            val children = dir.listFiles()?.sortedWith(
                compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() }
            ) ?: return
            for (f in children) {
                if (f.name == ".git" || f.name == "node_modules" || f.name == "__pycache__") {
                    entries.put(JSONObject().apply {
                        put("name", f.name)
                        put("path", getRelativePath(projectId, f))
                        put("isDir", f.isDirectory)
                        put("size", 0)
                        put("mtime", f.lastModified())
                    })
                    continue
                }
                entries.put(JSONObject().apply {
                    put("name", f.name)
                    put("path", getRelativePath(projectId, f))
                    put("isDir", f.isDirectory)
                    put("size", if (f.isDirectory) 0 else f.length())
                    put("mtime", f.lastModified())
                })
                if (recursive && f.isDirectory && depth < maxDepth && entries.length() < 400) {
                    walk(f, depth + 1)
                }
            }
        }
        walk(target, 1)

        return JSONObject().apply {
            put("projectId", sanitizeId(projectId))
            put("path", getRelativePath(projectId, target))
            put("workspacePath", "/workspace/" + getRelativePath(projectId, target))
            put("entries", entries)
        }
    }

    fun readFile(projectId: String, relativePath: String, startLine: Int = 1, endLine: Int = -1): JSONObject {
        val target = resolveSafe(projectId, relativePath)
        if (!target.exists()) throw IllegalArgumentException("文件不存在: $relativePath")
        if (target.isDirectory) throw IllegalArgumentException("这是一个目录，请使用 list_dir: $relativePath")

        val size = target.length()
        if (size > 2 * 1024 * 1024) {
            throw IllegalArgumentException("文件过大 (${size / 1024} KB)，建议用 bash/python 分段处理")
        }

        val bytes = target.readBytes()
        val isBinary = bytes.take(4096).any { it == 0.toByte() }
        if (isBinary) {
            return JSONObject().apply {
                put("path", getRelativePath(projectId, target))
                put("isBinary", true)
                put("size", size)
                put("message", "二进制文件 ($size bytes)，可通过 bash/python 工具或下载查看")
            }
        }

        val fullText = String(bytes, StandardCharsets.UTF_8)
        val lines = fullText.split("\n")
        val totalLines = lines.size
        val from = startLine.coerceAtLeast(1)
        val to = if (endLine <= 0) totalLines else endLine.coerceAtMost(totalLines)
        val sliced = if (from <= to) lines.subList(from - 1, to) else emptyList()
        val numbered = buildString {
            sliced.forEachIndexed { idx, line ->
                append(from + idx).append(" | ").append(line)
                if (idx < sliced.size - 1) append("\n")
            }
        }

        return JSONObject().apply {
            put("path", getRelativePath(projectId, target))
            put("isBinary", false)
            put("size", size)
            put("totalLines", totalLines)
            put("startLine", from)
            put("endLine", to)
            put("content", fullText.take(60000))
            put("numberedContent", numbered.take(60000))
            put("truncated", numbered.length > 60000)
        }
    }

    fun writeFile(projectId: String, relativePath: String, content: String, append: Boolean = false): JSONObject {
        val target = resolveSafe(projectId, relativePath)
        target.parentFile?.mkdirs()
        if (append && target.exists()) {
            target.appendText(content, StandardCharsets.UTF_8)
        } else {
            target.writeText(content, StandardCharsets.UTF_8)
        }
        return JSONObject().apply {
            put("ok", true)
            put("path", getRelativePath(projectId, target))
            put("size", target.length())
        }
    }

    fun editFile(projectId: String, relativePath: String, oldText: String, newText: String, replaceAll: Boolean = false): JSONObject {
        val target = resolveSafe(projectId, relativePath)
        if (!target.exists() || target.isDirectory) {
            throw IllegalArgumentException("文件不存在: $relativePath")
        }
        val content = target.readText(StandardCharsets.UTF_8)
        if (oldText.isEmpty()) throw IllegalArgumentException("old_text 不能为空")
        val count = content.windowed(oldText.length, 1).count { it == oldText }
        if (count == 0) {
            throw IllegalArgumentException("未在文件中找到匹配的目标文本，请先用 read_file 检查准确内容")
        }
        if (count > 1 && !replaceAll) {
            throw IllegalArgumentException("找到 $count 处匹配，请提供更多上下文使其唯一，或设置 replace_all=true")
        }
        val updated = if (replaceAll) content.replace(oldText, newText) else content.replaceFirst(oldText, newText)
        target.writeText(updated, StandardCharsets.UTF_8)
        return JSONObject().apply {
            put("ok", true)
            put("path", getRelativePath(projectId, target))
            put("replacements", if (replaceAll) count else 1)
            put("size", target.length())
        }
    }

    fun mkdir(projectId: String, relativePath: String): JSONObject {
        val target = resolveSafe(projectId, relativePath)
        target.mkdirs()
        return JSONObject().apply {
            put("ok", true)
            put("path", getRelativePath(projectId, target))
        }
    }

    fun deleteFile(projectId: String, relativePath: String): JSONObject {
        val target = resolveSafe(projectId, relativePath)
        val root = ensureProjectDir(projectId).canonicalFile
        if (target.canonicalFile == root) throw IllegalArgumentException("不能删除项目根目录")
        if (!target.exists()) throw IllegalArgumentException("文件或目录不存在: $relativePath")
        val ok = target.deleteRecursively()
        return JSONObject().apply {
            put("ok", ok)
            put("path", relativePath)
        }
    }

    fun saveUploadedBase64(projectId: String, fileName: String, base64Data: String, subDir: String = "uploads"): JSONObject {
        val safeName = fileName.replace(Regex("[/\\\\:*?\"<>|]"), "_").ifBlank { "file_${System.currentTimeMillis()}" }
        val relPath = if (subDir.isBlank()) safeName else "$subDir/$safeName"
        val target = resolveSafe(projectId, relPath)
        target.parentFile?.mkdirs()
        val pureBase64 = if (base64Data.contains(",")) base64Data.substringAfter(",") else base64Data
        val bytes = Base64.decode(pureBase64, Base64.DEFAULT)
        target.writeBytes(bytes)
        return JSONObject().apply {
            put("ok", true)
            put("name", safeName)
            put("path", getRelativePath(projectId, target))
            put("workspacePath", "/workspace/" + getRelativePath(projectId, target))
            put("size", bytes.size)
        }
    }

    fun searchFiles(projectId: String, query: String, subPath: String? = null, isRegex: Boolean = false): JSONObject {
        val start = resolveSafe(projectId, subPath)
        if (!start.exists()) throw IllegalArgumentException("路径不存在: $subPath")
        val regex = if (isRegex) Regex(query, RegexOption.IGNORE_CASE) else null
        val matches = JSONArray()

        fun scan(file: File) {
            if (matches.length() >= 80) return
            if (file.isDirectory) {
                if (file.name in setOf(".git", "node_modules", "__pycache__", ".cache")) return
                file.listFiles()?.forEach { scan(it) }
                return
            }
            if (file.length() > 512 * 1024) return
            try {
                val bytes = file.readBytes()
                if (bytes.take(1024).any { it == 0.toByte() }) return
                val rel = getRelativePath(projectId, file)
                val lines = String(bytes, StandardCharsets.UTF_8).split("\n")
                for (i in lines.indices) {
                    if (matches.length() >= 80) break
                    val line = lines[i]
                    val hit = if (regex != null) regex.containsMatchIn(line) else line.contains(query, ignoreCase = true)
                    if (hit) {
                        matches.put(JSONObject().apply {
                            put("path", rel)
                            put("line", i + 1)
                            put("text", line.trim().take(220))
                        })
                    }
                }
            } catch (_: Exception) {}
        }
        scan(start)
        return JSONObject().apply {
            put("query", query)
            put("count", matches.length())
            put("matches", matches)
        }
    }

    fun findFiles(projectId: String, pattern: String, subPath: String? = null): JSONObject {
        val start = resolveSafe(projectId, subPath)
        if (!start.exists()) throw IllegalArgumentException("路径不存在: $subPath")
        val regexPattern = pattern
            .replace(".", "\\.")
            .replace("*", ".*")
            .replace("?", ".")
        val re = try { Regex(regexPattern, RegexOption.IGNORE_CASE) } catch (_: Exception) { null }
        val results = JSONArray()

        fun walk(f: File) {
            if (results.length() >= 150) return
            if (f.isDirectory) {
                if (f.name in setOf(".git", "node_modules", "__pycache__")) return
                f.listFiles()?.forEach { walk(it) }
                return
            }
            val rel = getRelativePath(projectId, f)
            val matched = if (re != null) {
                re.containsMatchIn(f.name) || re.containsMatchIn(rel)
            } else {
                rel.contains(pattern, ignoreCase = true)
            }
            if (matched) {
                results.put(JSONObject().apply {
                    put("path", rel)
                    put("size", f.length())
                })
            }
        }
        walk(start)
        return JSONObject().apply {
            put("pattern", pattern)
            put("count", results.length())
            put("files", results)
        }
    }
}
