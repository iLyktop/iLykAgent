package com.ilyk.agent

import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class WebSearchEngine {

    private val ua =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

    val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private fun decodeEntities(s: String): String {
        return s
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&#x27;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&nbsp;", " ")
            .replace(Regex("&#(\\d+);")) { m ->
                try {
                    String(Character.toChars(m.groupValues[1].toInt()))
                } catch (_: Exception) {
                    ""
                }
            }
    }

    private fun stripTags(html: String): String {
        return decodeEntities(html.replace(Regex("<[^>]*>"), ""))
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    fun fetchPageText(targetUrl: String, maxLength: Int = 4000): JSONObject {
        val req = Request.Builder()
            .url(targetUrl)
            .header("User-Agent", ua)
            .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
            .build()
        httpClient.newCall(req).execute().use { res ->
            if (!res.isSuccessful) throw RuntimeException("HTTP ${res.code}")
            var html = res.body?.string() ?: ""
            val titleMatch = Regex("<title[^>]*>([\\s\\S]*?)</title>", RegexOption.IGNORE_CASE).find(html)
            val title = titleMatch?.let { stripTags(it.groupValues[1]) } ?: ""
            html = html
                .replace(Regex("<!--[\\s\\S]*?-->"), "")
                .replace(Regex("<(script|style|noscript|svg|iframe|nav|footer|header)[\\s\\S]*?</\\1>", RegexOption.IGNORE_CASE), "")
                .replace(Regex("<(br|p|div|li|h[1-6]|tr)[^>]*>", RegexOption.IGNORE_CASE), "\n")
            val text = decodeEntities(html.replace(Regex("<[^>]*>"), ""))
                .replace(Regex("[ \\t]+"), " ")
                .replace(Regex("\\n{2,}"), "\n")
                .trim()
                .take(maxLength.coerceIn(500, 16000))
            return JSONObject().apply {
                put("url", targetUrl)
                put("title", title)
                put("text", text)
            }
        }
    }

    fun search(
        query: String,
        engine: String = "bing",
        customUrl: String = "",
        maxResults: Int = 5,
        deepFetch: Boolean = false,
        deepFetchCount: Int = 2,
        deepFetchMaxLen: Int = 3000
    ): JSONObject {
        val q = query.trim()
        if (q.isEmpty()) throw IllegalArgumentException("缺少搜索关键词")
        val limit = maxResults.coerceIn(1, 10)
        val results = when (engine.lowercase()) {
            "duckduckgo" -> searchDuckDuckGo(q, limit)
            "custom" -> searchCustom(customUrl, q, limit)
            else -> searchBing(q, limit)
        }
        if (deepFetch && results.length() > 0) {
            val n = deepFetchCount.coerceIn(0, minOf(5, results.length()))
            for (i in 0 until n) {
                val item = results.getJSONObject(i)
                val u = item.optString("url")
                if (u.startsWith("http")) {
                    try {
                        val pg = fetchPageText(u, deepFetchMaxLen)
                        item.put("fullText", pg.optString("text"))
                    } catch (e: Exception) {
                        item.put("fetchError", e.message ?: "fetch failed")
                    }
                }
            }
        }
        return JSONObject().apply {
            put("engine", engine)
            put("query", q)
            put("results", results)
        }
    }

    private fun searchBing(query: String, maxResults: Int): JSONArray {
        val url = "https://www.bing.com/search?q=${URLEncoder.encode(query, "UTF-8")}&count=$maxResults"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", ua)
            .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
            .build()
        val out = JSONArray()
        httpClient.newCall(req).execute().use { res ->
            if (!res.isSuccessful) throw RuntimeException("Bing 请求失败: ${res.code}")
            val html = res.body?.string() ?: ""
            val blockRe = Regex("<li class=\"b_algo\"[^>]*>([\\s\\S]*?)</li>")
            val titleRe = Regex("<h2[^>]*>\\s*<a[^>]+href=\"([^\"]+)\"[^>]*>([\\s\\S]*?)</a>")
            val snippetRe = Regex("<p[^>]*>([\\s\\S]*?)</p>")
            for (m in blockRe.findAll(html)) {
                if (out.length() >= maxResults) break
                val block = m.groupValues[1]
                val tm = titleRe.find(block) ?: continue
                val link = decodeEntities(tm.groupValues[1])
                val title = stripTags(tm.groupValues[2])
                val snippet = snippetRe.find(block)?.let { stripTags(it.groupValues[1]) } ?: ""
                if (title.isNotEmpty() && link.startsWith("http")) {
                    out.put(JSONObject().apply {
                        put("title", title)
                        put("url", link)
                        put("snippet", snippet)
                    })
                }
            }
        }
        return out
    }

    private fun searchDuckDuckGo(query: String, maxResults: Int): JSONArray {
        val url = "https://html.duckduckgo.com/html/?q=${URLEncoder.encode(query, "UTF-8")}"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", ua)
            .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
            .build()
        val out = JSONArray()
        httpClient.newCall(req).execute().use { res ->
            if (!res.isSuccessful) throw RuntimeException("DuckDuckGo 请求失败: ${res.code}")
            val html = res.body?.string() ?: ""
            val titleRe = Regex("<a[^>]+class=\"result__a\"[^>]*href=\"([^\"]+)\"[^>]*>([\\s\\S]*?)</a>")
            val snippetRe = Regex("<a[^>]+class=\"result__snippet\"[^>]*>([\\s\\S]*?)</a>")
            val titles = titleRe.findAll(html).take(maxResults * 2).map {
                Pair(it.groupValues[1], stripTags(it.groupValues[2]))
            }.toList()
            val snippets = snippetRe.findAll(html).take(maxResults * 2).map {
                stripTags(it.groupValues[1])
            }.toList()
            for (i in titles.indices) {
                if (out.length() >= maxResults) break
                var href = titles[i].first
                val uddg = Regex("[?&]uddg=([^&]+)").find(href)
                if (uddg != null) {
                    href = try { URLDecoder.decode(uddg.groupValues[1], "UTF-8") } catch (_: Exception) { href }
                } else if (href.startsWith("//")) {
                    href = "https:$href"
                }
                if (titles[i].second.isNotEmpty() && href.startsWith("http")) {
                    out.put(JSONObject().apply {
                        put("title", titles[i].second)
                        put("url", href)
                        put("snippet", snippets.getOrNull(i) ?: "")
                    })
                }
            }
        }
        return out
    }

    private fun searchCustom(baseUrl: String, query: String, maxResults: Int): JSONArray {
        if (baseUrl.isBlank()) throw IllegalArgumentException("未配置自定义搜索引擎地址")
        val sep = if (baseUrl.contains("?")) "&" else "?"
        val url = "$baseUrl${sep}q=${URLEncoder.encode(query, "UTF-8")}&format=json"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", ua)
            .header("Accept", "application/json")
            .build()
        val out = JSONArray()
        httpClient.newCall(req).execute().use { res ->
            if (!res.isSuccessful) throw RuntimeException("自定义搜索请求失败: ${res.code}")
            val data = JSONObject(res.body?.string() ?: "{}")
            val list = data.optJSONArray("results") ?: data.optJSONArray("items") ?: JSONArray()
            for (i in 0 until minOf(maxResults, list.length())) {
                val r = list.optJSONObject(i) ?: continue
                val title = r.optString("title").ifBlank { r.optString("name") }
                val link = r.optString("url").ifBlank { r.optString("link") }
                val snippet = r.optString("content").ifBlank { r.optString("snippet").ifBlank { r.optString("description") } }
                if (title.isNotEmpty() && link.isNotEmpty()) {
                    out.put(JSONObject().apply {
                        put("title", title)
                        put("url", link)
                        put("snippet", snippet)
                    })
                }
            }
        }
        return out
    }

    fun httpRequest(
        url: String,
        method: String = "GET",
        headers: JSONObject? = null,
        body: String? = null,
        maxLen: Int = 8000
    ): JSONObject {
        val m = method.uppercase()
        val builder = Request.Builder().url(url).header("User-Agent", ua)
        var contentType = "application/json; charset=utf-8"
        if (headers != null) {
            val keys = headers.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = headers.optString(k)
                if (k.equals("content-type", true)) contentType = v
                builder.header(k, v)
            }
        }
        if (m in setOf("POST", "PUT", "PATCH", "DELETE")) {
            val reqBody = (body ?: "").toRequestBody(contentType.toMediaTypeOrNull())
            builder.method(m, reqBody)
        } else {
            builder.method(m, null)
        }
        httpClient.newCall(builder.build()).execute().use { res ->
            val raw = res.body?.string() ?: ""
            return JSONObject().apply {
                put("status", res.code)
                put("ok", res.isSuccessful)
                put("contentType", res.header("Content-Type") ?: "")
                put("body", raw.take(maxLen))
                put("truncated", raw.length > maxLen)
            }
        }
    }
}
