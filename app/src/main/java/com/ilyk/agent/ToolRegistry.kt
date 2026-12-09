package com.ilyk.agent

import org.json.JSONArray
import org.json.JSONObject

data class ToolSpec(
    val category: String, // linux | files | browser | web | todo
    val name: String,
    val description: String,
    val parameters: JSONObject
)

object ToolRegistry {

    private fun objSchema(
        props: Map<String, JSONObject>,
        required: List<String> = emptyList()
    ): JSONObject = JSONObject().apply {
        put("type", "object")
        put("properties", JSONObject().apply {
            props.forEach { (k, v) -> put(k, v) }
        })
        if (required.isNotEmpty()) put("required", JSONArray(required))
    }

    private fun prop(type: String, desc: String, enumVals: List<String>? = null): JSONObject = JSONObject().apply {
        put("type", type)
        put("description", desc)
        if (enumVals != null) put("enum", JSONArray(enumVals))
    }

    val ALL_TOOLS: List<ToolSpec> = listOf(
        // Linux VM
        ToolSpec(
            "linux", "bash",
            "在本地 Alpine Linux 虚拟环境 (/workspace 为当前项目目录) 中执行 Shell 命令。可用于运行脚本、Git、curl、jq、文件处理、构建测试等。",
            objSchema(
                mapOf(
                    "command" to prop("string", "要执行的 bash/sh 命令"),
                    "timeout" to prop("integer", "超时秒数，默认 60，最大 300")
                ),
                listOf("command")
            )
        ),
        ToolSpec(
            "linux", "run_python",
            "在 Linux 环境中直接运行 Python 3 代码（保存到项目并执行 python3），适合数据分析、爬虫解析、数学计算、文件处理。",
            objSchema(
                mapOf(
                    "code" to prop("string", "完整的 Python 3 代码"),
                    "filename" to prop("string", "可选保存的文件名，默认 .agent_run.py"),
                    "timeout" to prop("integer", "超时秒数，默认 60")
                ),
                listOf("code")
            )
        ),
        ToolSpec(
            "linux", "install_package",
            "在本地 Linux 虚拟环境中安装软件包。支持 Alpine apk、Python pip、Node npm。",
            objSchema(
                mapOf(
                    "manager" to prop("string", "包管理器", listOf("apk", "pip", "npm")),
                    "packages" to prop("string", "包名，多个用空格分隔")
                ),
                listOf("manager", "packages")
            )
        ),
        // Virtual Workspace Files
        ToolSpec(
            "files", "list_dir",
            "列出当前项目虚拟工作区中的文件和子目录。",
            objSchema(
                mapOf(
                    "path" to prop("string", "相对路径，留空或 . 表示项目根目录"),
                    "recursive" to prop("boolean", "是否递归列出子目录，默认 false"),
                    "max_depth" to prop("integer", "递归最大深度 (1-5)")
                )
            )
        ),
        ToolSpec(
            "files", "read_file",
            "读取当前项目中的文本文件内容（带行号），支持分段按行读取。",
            objSchema(
                mapOf(
                    "path" to prop("string", "相对项目根目录的文件路径"),
                    "start_line" to prop("integer", "起始行号（从 1 开始）"),
                    "end_line" to prop("integer", "结束行号（-1 表示末尾）")
                ),
                listOf("path")
            )
        ),
        ToolSpec(
            "files", "write_file",
            "在当前项目中创建或写入文件（自动创建父目录）。",
            objSchema(
                mapOf(
                    "path" to prop("string", "文件路径"),
                    "content" to prop("string", "文件内容"),
                    "append" to prop("boolean", "是否追加写入，默认 false")
                ),
                listOf("path", "content")
            )
        ),
        ToolSpec(
            "files", "edit_file",
            "对已有文件进行精确的文本查找替换（比重写整个文件更安全省 Token）。",
            objSchema(
                mapOf(
                    "path" to prop("string", "文件路径"),
                    "old_text" to prop("string", "需要替换的精确原文本"),
                    "new_text" to prop("string", "替换后的新文本"),
                    "replace_all" to prop("boolean", "是否替换全部匹配项，默认 false")
                ),
                listOf("path", "old_text", "new_text")
            )
        ),
        ToolSpec(
            "files", "delete_file",
            "删除当前项目中的指定文件或子目录。",
            objSchema(mapOf("path" to prop("string", "要删除的路径")), listOf("path"))
        ),
        ToolSpec(
            "files", "search_files",
            "在当前项目所有文本文件中递归搜索关键词或正则表达式，返回文件路径与行号。",
            objSchema(
                mapOf(
                    "query" to prop("string", "搜索关键词或正则"),
                    "path" to prop("string", "限定子目录（可选）"),
                    "is_regex" to prop("boolean", "是否正则搜索，默认 false")
                ),
                listOf("query")
            )
        ),
        ToolSpec(
            "files", "find_files",
            "按文件名通配符（如 *.py, *test*）在当前项目中查找文件。",
            objSchema(
                mapOf(
                    "pattern" to prop("string", "通配符模式，如 *.py"),
                    "path" to prop("string", "限定子目录（可选）")
                ),
                listOf("pattern")
            )
        ),
        // Built-in Headless Chromium Browser
        ToolSpec(
            "browser", "browser_open",
            "使用内置无头 Chromium 浏览器打开网页（完整执行 JavaScript/SPA 渲染），返回标题、正文和带编号的可交互元素 [e1], [e2]...。",
            objSchema(
                mapOf(
                    "url" to prop("string", "完整 URL"),
                    "wait_ms" to prop("integer", "加载后额外等待 JS 渲染毫秒数，默认 1800"),
                    "desktop_mode" to prop("boolean", "是否使用桌面 Chrome UA")
                ),
                listOf("url")
            )
        ),
        ToolSpec(
            "browser", "browser_click",
            "在无头浏览器当前页面点击元素，支持元素编号 (如 e3)、CSS 选择器或可见文本。",
            objSchema(
                mapOf(
                    "target" to prop("string", "元素编号 (e3)、CSS 选择器或可见文字"),
                    "wait_ms" to prop("integer", "点击后等待毫秒数，默认 1200")
                ),
                listOf("target")
            )
        ),
        ToolSpec(
            "browser", "browser_type",
            "在无头浏览器输入框中输入文本，可选自动回车提交。",
            objSchema(
                mapOf(
                    "target" to prop("string", "输入框编号 (e2)、CSS 选择器或 placeholder 关键词"),
                    "text" to prop("string", "要输入的文本"),
                    "submit" to prop("boolean", "输入后是否回车提交，默认 false")
                ),
                listOf("target", "text")
            )
        ),
        ToolSpec(
            "browser", "browser_scroll",
            "滚动无头浏览器页面并获取更新后的内容。",
            objSchema(
                mapOf(
                    "direction" to prop("string", "滚动方向", listOf("down", "up", "top", "bottom")),
                    "amount" to prop("integer", "滚动像素数，默认 750")
                ),
                listOf("direction")
            )
        ),
        ToolSpec(
            "browser", "browser_eval",
            "在无头浏览器当前页面执行自定义 JavaScript（用 return 返回值）。",
            objSchema(mapOf("script" to prop("string", "JS 函数体")), listOf("script"))
        ),
        ToolSpec(
            "browser", "browser_extract",
            "从无头浏览器当前页面提取结构化文本(text)、链接(links)或 HTML(html)。",
            objSchema(
                mapOf(
                    "mode" to prop("string", "提取模式", listOf("text", "links", "html")),
                    "selector" to prop("string", "可选 CSS 选择器"),
                    "max_length" to prop("integer", "最大返回字符数，默认 8000")
                )
            )
        ),
        ToolSpec(
            "browser", "browser_screenshot",
            "对无头浏览器当前页面进行实时 PNG 截图并保存到项目 .screenshots/，同时展示给用户。",
            objSchema(mapOf("filename" to prop("string", "可选文件名，如 page.png")))
        ),
        ToolSpec(
            "browser", "browser_back",
            "无头浏览器返回上一页。",
            objSchema(emptyMap())
        ),
        // Web Search & HTTP
        ToolSpec(
            "web", "web_search",
            "使用搜索引擎（Bing / DuckDuckGo / SearXNG）联网搜索最新资料。",
            objSchema(
                mapOf(
                    "query" to prop("string", "精准搜索关键词"),
                    "engine" to prop("string", "搜索引擎", listOf("bing", "duckduckgo", "custom")),
                    "max_results" to prop("integer", "返回条数 (1-10)，默认 5"),
                    "deep_fetch" to prop("boolean", "是否抓取排名前 2 条网页正文")
                ),
                listOf("query")
            )
        ),
        ToolSpec(
            "web", "http_request",
            "发送 HTTP GET/POST/PUT/DELETE 请求调用接口或抓取数据。",
            objSchema(
                mapOf(
                    "url" to prop("string", "完整 URL"),
                    "method" to prop("string", "请求方法", listOf("GET", "POST", "PUT", "PATCH", "DELETE")),
                    "headers" to JSONObject().put("type", "object").put("description", "可选请求头键值对"),
                    "body" to prop("string", "可选请求体")
                ),
                listOf("url")
            )
        ),
        // Planning
        ToolSpec(
            "todo", "todo_write",
            "创建或更新当前复杂任务的进度清单，向用户实时展示执行步骤。",
            JSONObject().apply {
                put("type", "object")
                put("properties", JSONObject().apply {
                    put("todos", JSONObject().apply {
                        put("type", "array")
                        put("description", "任务项列表")
                        put("items", objSchema(
                            mapOf(
                                "content" to prop("string", "任务描述"),
                                "status" to prop("string", "状态", listOf("pending", "in_progress", "completed"))
                            ),
                            listOf("content", "status")
                        ))
                    })
                })
                put("required", JSONArray(listOf("todos")))
            }
        )
    )

    fun enabledTools(cfg: AgentConfig): List<ToolSpec> {
        if (!cfg.enabled) return emptyList()
        return ALL_TOOLS.filter {
            when (it.category) {
                "linux" -> cfg.linux
                "files" -> cfg.files
                "browser" -> cfg.browser
                "web" -> cfg.web
                "todo" -> cfg.todo
                else -> false
            }
        }
    }

    fun toOpenAIArray(cfg: AgentConfig): JSONArray = JSONArray().apply {
        enabledTools(cfg).forEach { t ->
            put(JSONObject().apply {
                put("type", "function")
                put("function", JSONObject().apply {
                    put("name", t.name)
                    put("description", t.description)
                    put("parameters", t.parameters)
                })
            })
        }
    }

    fun toAnthropicArray(cfg: AgentConfig): JSONArray = JSONArray().apply {
        enabledTools(cfg).forEach { t ->
            put(JSONObject().apply {
                put("name", t.name)
                put("description", t.description)
                put("input_schema", t.parameters)
            })
        }
    }

    fun toGoogleArray(cfg: AgentConfig): JSONArray {
        val decls = JSONArray()
        enabledTools(cfg).forEach { t ->
            decls.put(JSONObject().apply {
                put("name", t.name)
                put("description", t.description)
                put("parameters", cleanSchemaForGoogle(t.parameters))
            })
        }
        return JSONArray().put(JSONObject().put("functionDeclarations", decls))
    }

    private fun cleanSchemaForGoogle(schema: JSONObject): JSONObject {
        val out = JSONObject()
        if (schema.has("type")) out.put("type", schema.optString("type").uppercase())
        if (schema.has("description")) out.put("description", schema.optString("description"))
        if (schema.has("enum")) out.put("enum", schema.getJSONArray("enum"))
        if (schema.has("required")) out.put("required", schema.getJSONArray("required"))
        val props = schema.optJSONObject("properties")
        if (props != null) {
            val outProps = JSONObject()
            val keys = props.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                outProps.put(k, cleanSchemaForGoogle(props.getJSONObject(k)))
            }
            out.put("properties", outProps)
        }
        val items = schema.optJSONObject("items")
        if (items != null) out.put("items", cleanSchemaForGoogle(items))
        return out
    }

    fun isDangerous(name: String, args: JSONObject, cfg: AgentConfig): Boolean {
        if (!cfg.confirmDanger) return false
        if (name == "bash") {
            val cmd = args.optString("command")
            return Regex("(^|\\s|;|&)(rm\\s+-rf\\s+/|mkfs|dd\\s+if=|shutdown|reboot)|\\brm\\s+-[a-z]*r[a-z]*f", RegexOption.IGNORE_CASE)
                .containsMatchIn(cmd)
        }
        return false
    }

    fun summarizeArgs(name: String, args: JSONObject): String {
        return when (name) {
            "bash" -> args.optString("command").take(90)
            "run_python" -> (args.optString("filename").ifBlank { "python3" }) + " (${args.optString("code").lines().size} 行)"
            "install_package" -> "${args.optString("manager", "apk")} ${args.optString("packages")}"
            "browser_open" -> args.optString("url")
            "browser_click" -> args.optString("target")
            "browser_type" -> "${args.optString("target")} → ${args.optString("text").take(30)}"
            "web_search" -> args.optString("query")
            "http_request" -> "${args.optString("method", "GET")} ${args.optString("url")}"
            else -> when {
                args.has("path") -> args.optString("path").ifBlank { "/workspace" }
                args.has("query") -> args.optString("query")
                else -> args.toString().take(70)
            }
        }
    }
}
