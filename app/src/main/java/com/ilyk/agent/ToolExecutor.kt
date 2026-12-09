package com.ilyk.agent

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class ToolExecutor(
    private val projectManager: ProjectManager,
    private val linuxRuntime: LinuxRuntime,
    private val browserEngine: HeadlessBrowserEngine,
    private val searchEngine: WebSearchEngine
) {

    fun execute(toolName: String, args: JSONObject, projectId: String): JSONObject {
        val pid = projectId.ifBlank { "default" }
        val projectDir = projectManager.ensureProjectDir(pid)
        return try {
            val result: JSONObject = when (toolName) {
                // -------- Linux / Shell --------
                "bash" -> {
                    val cmd = args.optString("command").trim()
                    if (cmd.isEmpty()) throw IllegalArgumentException("command 不能为空")
                    val timeout = args.optInt("timeout", 60).coerceIn(5, 300)
                    linuxRuntime.exec(cmd, projectDir, timeout).toJson()
                }
                "run_python" -> {
                    val code = args.optString("code")
                    if (code.isBlank()) throw IllegalArgumentException("code 不能为空")
                    val scriptName = args.optString("filename").ifBlank { ".agent_run.py" }
                    val scriptFile = projectManager.resolveSafe(pid, scriptName)
                    scriptFile.parentFile?.mkdirs()
                    scriptFile.writeText(code)
                    val rel = projectManager.getRelativePath(pid, scriptFile)
                    val timeout = args.optInt("timeout", 60).coerceIn(5, 300)
                    linuxRuntime.exec("python3 \"/workspace/$rel\"", projectDir, timeout).toJson()
                }
                "install_package" -> {
                    val manager = args.optString("manager", "apk").lowercase()
                    val packages = args.optString("packages").trim()
                    if (packages.isEmpty()) throw IllegalArgumentException("packages 不能为空")
                    val safePkgs = packages.replace(Regex("[;&|`$<>\\n]"), " ")
                    val cmd = when (manager) {
                        "pip", "pip3" -> "pip3 install --break-system-packages $safePkgs"
                        "npm" -> "npm install $safePkgs"
                        else -> "apk update && apk add --no-cache $safePkgs"
                    }
                    linuxRuntime.exec(cmd, projectDir, 240).toJson()
                }

                // -------- Virtual Workspace Files --------
                "list_dir" -> {
                    projectManager.listDir(
                        pid,
                        args.optString("path", ""),
                        args.optBoolean("recursive", false),
                        args.optInt("max_depth", 3).coerceIn(1, 5)
                    )
                }
                "read_file" -> {
                    projectManager.readFile(
                        pid,
                        args.optString("path"),
                        args.optInt("start_line", 1),
                        args.optInt("end_line", -1)
                    )
                }
                "write_file" -> {
                    projectManager.writeFile(
                        pid,
                        args.optString("path"),
                        args.optString("content"),
                        args.optBoolean("append", false)
                    )
                }
                "edit_file" -> {
                    projectManager.editFile(
                        pid,
                        args.optString("path"),
                        args.optString("old_text"),
                        args.optString("new_text"),
                        args.optBoolean("replace_all", false)
                    )
                }
                "delete_file" -> {
                    projectManager.deleteFile(pid, args.optString("path"))
                }
                "search_files" -> {
                    projectManager.searchFiles(
                        pid,
                        args.optString("query"),
                        args.optString("path", ""),
                        args.optBoolean("is_regex", false)
                    )
                }
                "find_files" -> {
                    projectManager.findFiles(
                        pid,
                        args.optString("pattern", "*"),
                        args.optString("path", "")
                    )
                }

                // -------- Built-in Headless Chromium Browser --------
                "browser_open" -> {
                    val url = args.optString("url")
                    if (url.isBlank()) throw IllegalArgumentException("url 不能为空")
                    browserEngine.open(
                        url = url,
                        waitMs = args.optInt("wait_ms", 1800),
                        desktopMode = args.optBoolean("desktop_mode", false)
                    )
                }
                "browser_click" -> {
                    val target = args.optString("target").ifBlank { args.optString("selector") }
                    if (target.isBlank()) throw IllegalArgumentException("target 不能为空")
                    browserEngine.click(target, args.optInt("wait_ms", 1200))
                }
                "browser_type" -> {
                    val target = args.optString("target").ifBlank { args.optString("selector") }
                    val text = args.optString("text")
                    if (target.isBlank()) throw IllegalArgumentException("target 不能为空")
                    browserEngine.type(target, text, args.optBoolean("submit", false), args.optInt("wait_ms", 1200))
                }
                "browser_scroll" -> {
                    browserEngine.scroll(
                        args.optString("direction", "down"),
                        args.optInt("amount", 750)
                    )
                }
                "browser_eval" -> {
                    val script = args.optString("script").ifBlank { args.optString("code") }
                    if (script.isBlank()) throw IllegalArgumentException("script 不能为空")
                    browserEngine.eval(script)
                }
                "browser_extract" -> {
                    browserEngine.extract(
                        args.optString("mode", "text"),
                        args.optString("selector", ""),
                        args.optInt("max_length", 8000)
                    )
                }
                "browser_screenshot" -> {
                    browserEngine.screenshot(
                        projectDir,
                        pid,
                        args.optString("filename").ifBlank { null }
                    )
                }
                "browser_back" -> {
                    browserEngine.back()
                }

                // -------- Web Search & HTTP --------
                "web_search" -> {
                    searchEngine.search(
                        query = args.optString("query"),
                        engine = args.optString("engine", "bing"),
                        customUrl = args.optString("custom_url", ""),
                        maxResults = args.optInt("max_results", 5),
                        deepFetch = args.optBoolean("deep_fetch", false),
                        deepFetchCount = args.optInt("deep_fetch_count", 2)
                    )
                }
                "http_request" -> {
                    val url = args.optString("url")
                    if (url.isBlank()) throw IllegalArgumentException("url 不能为空")
                    searchEngine.httpRequest(
                        url = url,
                        method = args.optString("method", "GET"),
                        headers = args.optJSONObject("headers"),
                        body = if (args.has("body")) args.optString("body") else null
                    )
                }

                // -------- Agent Task Planning --------
                "todo_write" -> {
                    val todos = args.optJSONArray("todos") ?: JSONArray()
                    val todoFile = File(projectDir, ".agent_todos.json")
                    todoFile.writeText(todos.toString(2))
                    JSONObject().apply {
                        put("ok", true)
                        put("count", todos.length())
                        put("todos", todos)
                    }
                }

                else -> throw IllegalArgumentException("未知工具: $toolName")
            }

            JSONObject().apply {
                put("ok", true)
                put("tool", toolName)
                put("result", result)
            }
        } catch (e: Exception) {
            JSONObject().apply {
                put("ok", false)
                put("tool", toolName)
                put("error", e.message ?: e.toString())
            }
        }
    }
}
