package com.ilyk.agent

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class HeadlessBrowserEngine {

    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile private var webView: WebView? = null
    @Volatile private var currentUrl: String = "about:blank"
    @Volatile private var currentTitle: String = ""
    @Volatile private var lastError: String? = null
    @Volatile private var pageFinishedLatch: CountDownLatch? = null
    @Volatile private var onUrlChanged: ((String, String) -> Unit)? = null

    fun setOnUrlChangedListener(listener: (String, String) -> Unit) {
        onUrlChanged = listener
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun attachWebView(wv: WebView) {
        webView = wv
        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = false
            displayZoomControls = false
            allowFileAccess = true
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            userAgentString =
                "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true)

        wv.webChromeClient = object : WebChromeClient() {
            override fun onReceivedTitle(view: WebView?, title: String?) {
                if (!title.isNullOrBlank()) {
                    currentTitle = title
                    onUrlChanged?.invoke(currentUrl, currentTitle)
                }
            }
        }
        wv.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                if (!url.isNullOrBlank()) {
                    currentUrl = url
                    lastError = null
                    onUrlChanged?.invoke(currentUrl, currentTitle)
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                if (!url.isNullOrBlank()) currentUrl = url
                currentTitle = view?.title ?: currentTitle
                onUrlChanged?.invoke(currentUrl, currentTitle)
                pageFinishedLatch?.countDown()
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                if (request?.isForMainFrame == true) {
                    lastError = "HTTP/Load Error: ${error?.description}"
                    pageFinishedLatch?.countDown()
                }
            }
        }
    }

    fun isReady(): Boolean = webView != null

    fun getState(): JSONObject = JSONObject().apply {
        put("ready", webView != null)
        put("url", currentUrl)
        put("title", currentTitle)
        put("lastError", lastError ?: JSONObject.NULL)
    }

    private fun requireWebView(): WebView =
        webView ?: throw IllegalStateException("无头浏览器尚未初始化，请等待界面加载完成")

    private fun evalJsSync(script: String, timeoutSec: Long = 15): String {
        val wv = requireWebView()
        val latch = CountDownLatch(1)
        val resultRef = AtomicReference<String>("null")
        mainHandler.post {
            try {
                wv.evaluateJavascript(script) { value ->
                    resultRef.set(value ?: "null")
                    latch.countDown()
                }
            } catch (e: Exception) {
                resultRef.set(JSONObject.quote("JS_ERROR: ${e.message}"))
                latch.countDown()
            }
        }
        if (!latch.await(timeoutSec, TimeUnit.SECONDS)) {
            throw RuntimeException("浏览器脚本执行超时 (${timeoutSec}s)")
        }
        return resultRef.get()
    }

    private fun decodeEvalJson(raw: String): JSONObject {
        val trimmed = raw.trim()
        if (trimmed == "null" || trimmed == "undefined" || trimmed.isEmpty()) {
            return JSONObject().put("value", JSONObject.NULL)
        }
        // WebView evaluateJavascript returns a JSON-encoded string when JS returns JSON.stringify(...)
        val unwrapped = if (trimmed.startsWith("\"") && trimmed.endsWith("\"")) {
            JSONArray("[$trimmed]").getString(0)
        } else {
            trimmed
        }
        return try {
            JSONObject(unwrapped)
        } catch (_: Exception) {
            JSONObject().put("value", unwrapped)
        }
    }

    fun open(url: String, waitMs: Int = 1500, desktopMode: Boolean = false): JSONObject {
        val wv = requireWebView()
        var targetUrl = url.trim()
        if (!targetUrl.startsWith("http://") && !targetUrl.startsWith("https://") && !targetUrl.startsWith("file://")) {
            targetUrl = "https://$targetUrl"
        }

        val latch = CountDownLatch(1)
        pageFinishedLatch = latch
        lastError = null

        mainHandler.post {
            wv.settings.userAgentString = if (desktopMode) {
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
            } else {
                "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
            }
            wv.loadUrl(targetUrl)
        }

        latch.await(20, TimeUnit.SECONDS)
        // Give SPA/JS hydration extra settle time
        Thread.sleep(waitMs.coerceIn(300, 8000).toLong())

        return snapshotPage(maxTextLen = 6000)
    }

    fun snapshotPage(maxTextLen: Int = 6000): JSONObject {
        val script = """
            (function() {
              try {
                var interactive = [];
                var nodes = document.querySelectorAll('a[href], button, input, textarea, select, [role="button"], [onclick]');
                var idx = 1;
                for (var i = 0; i < nodes.length && interactive.length < 60; i++) {
                  var el = nodes[i];
                  var rect = el.getBoundingClientRect();
                  if (rect.width < 2 || rect.height < 2) continue;
                  var style = window.getComputedStyle(el);
                  if (style.display === 'none' || style.visibility === 'hidden' || style.opacity === '0') continue;
                  var ref = 'e' + (idx++);
                  el.setAttribute('data-ilyk-ref', ref);
                  var tag = el.tagName.toLowerCase();
                  var text = (el.innerText || el.value || el.getAttribute('aria-label') || el.getAttribute('placeholder') || el.getAttribute('title') || '').replace(/\s+/g, ' ').trim().slice(0, 80);
                  var href = tag === 'a' ? (el.getAttribute('href') || '').slice(0, 120) : '';
                  var type = el.getAttribute('type') || '';
                  if (!text && tag !== 'input' && tag !== 'textarea' && tag !== 'select') continue;
                  interactive.push({ ref: ref, tag: tag, type: type, text: text, href: href });
                }
                var bodyClone = document.body ? document.body.cloneNode(true) : null;
                var text = '';
                if (bodyClone) {
                  bodyClone.querySelectorAll('script,style,noscript,svg').forEach(function(n){ n.remove(); });
                  text = (bodyClone.innerText || bodyClone.textContent || '').replace(/[ \t]+/g, ' ').replace(/\n{3,}/g, '\n\n').trim();
                }
                return JSON.stringify({
                  url: location.href,
                  title: document.title || '',
                  scrollY: Math.round(window.scrollY || 0),
                  scrollHeight: Math.round((document.documentElement && document.documentElement.scrollHeight) || 0),
                  text: text.slice(0, $maxTextLen),
                  truncated: text.length > $maxTextLen,
                  elements: interactive
                });
              } catch (e) {
                return JSON.stringify({ error: String(e) });
              }
            })();
        """.trimIndent()
        val snap = decodeEvalJson(evalJsSync(script))
        if (lastError != null) snap.put("loadWarning", lastError)
        return snap
    }

    fun click(target: String, waitMs: Int = 1200): JSONObject {
        val quoted = JSONObject.quote(target.trim())
        val script = """
            (function() {
              try {
                var t = $quoted;
                var el = document.querySelector('[data-ilyk-ref="' + t.replace(/"/g, '') + '"]');
                if (!el) {
                  try { el = document.querySelector(t); } catch (_) {}
                }
                if (!el) {
                  var all = document.querySelectorAll('a,button,input[type="submit"],[role="button"],span,div');
                  var low = t.toLowerCase();
                  for (var i = 0; i < all.length; i++) {
                    var txt = (all[i].innerText || all[i].value || '').trim().toLowerCase();
                    if (txt && (txt === low || txt.indexOf(low) !== -1)) { el = all[i]; break; }
                  }
                }
                if (!el) return JSON.stringify({ ok: false, error: '未找到目标元素: ' + t });
                el.scrollIntoView({ behavior: 'instant', block: 'center' });
                el.focus();
                el.click();
                return JSON.stringify({ ok: true, tag: el.tagName.toLowerCase(), text: (el.innerText || el.value || '').trim().slice(0, 80) });
              } catch (e) {
                return JSON.stringify({ ok: false, error: String(e) });
              }
            })();
        """.trimIndent()
        val res = decodeEvalJson(evalJsSync(script))
        if (!res.optBoolean("ok", false)) return res
        Thread.sleep(waitMs.coerceIn(300, 6000).toLong())
        val snap = snapshotPage(4500)
        snap.put("clicked", res)
        return snap
    }

    fun type(target: String, text: String, submit: Boolean = false, waitMs: Int = 1000): JSONObject {
        val qTarget = JSONObject.quote(target.trim())
        val qText = JSONObject.quote(text)
        val script = """
            (function() {
              try {
                var t = $qTarget;
                var val = $qText;
                var el = document.querySelector('[data-ilyk-ref="' + t.replace(/"/g, '') + '"]');
                if (!el) {
                  try { el = document.querySelector(t); } catch (_) {}
                }
                if (!el) {
                  var inputs = document.querySelectorAll('input,textarea,[contenteditable="true"]');
                  var low = t.toLowerCase();
                  for (var i = 0; i < inputs.length; i++) {
                    var p = (inputs[i].placeholder || inputs[i].name || inputs[i].getAttribute('aria-label') || '').toLowerCase();
                    if (p.indexOf(low) !== -1) { el = inputs[i]; break; }
                  }
                }
                if (!el) return JSON.stringify({ ok: false, error: '未找到输入框: ' + t });
                el.scrollIntoView({ behavior: 'instant', block: 'center' });
                el.focus();
                if (el.isContentEditable) {
                  el.innerText = val;
                } else {
                  var proto = el.tagName === 'TEXTAREA' ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
                  var setter = Object.getOwnPropertyDescriptor(proto, 'value');
                  if (setter && setter.set) setter.set.call(el, val);
                  else el.value = val;
                }
                el.dispatchEvent(new Event('input', { bubbles: true }));
                el.dispatchEvent(new Event('change', { bubbles: true }));
                if (${if (submit) "true" else "false"}) {
                  el.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', code: 'Enter', keyCode: 13, bubbles: true }));
                  el.dispatchEvent(new KeyboardEvent('keyup', { key: 'Enter', code: 'Enter', keyCode: 13, bubbles: true }));
                  if (el.form) {
                    if (el.form.requestSubmit) el.form.requestSubmit();
                    else el.form.submit();
                  }
                }
                return JSON.stringify({ ok: true, tag: el.tagName.toLowerCase(), typedLength: val.length, submitted: ${if (submit) "true" else "false"} });
              } catch (e) {
                return JSON.stringify({ ok: false, error: String(e) });
              }
            })();
        """.trimIndent()
        val res = decodeEvalJson(evalJsSync(script))
        if (!res.optBoolean("ok", false)) return res
        if (submit) {
            Thread.sleep(waitMs.coerceIn(500, 6000).toLong())
            val snap = snapshotPage(4500)
            snap.put("typed", res)
            return snap
        }
        return res
    }

    fun scroll(direction: String = "down", amount: Int = 700): JSONObject {
        val delta = when (direction.lowercase()) {
            "up" -> -amount
            "top" -> -999999
            "bottom" -> 999999
            else -> amount
        }
        val script = """
            (function() {
              window.scrollBy(0, $delta);
              return JSON.stringify({ ok: true, scrollY: Math.round(window.scrollY || 0), scrollHeight: Math.round(document.documentElement.scrollHeight || 0) });
            })();
        """.trimIndent()
        decodeEvalJson(evalJsSync(script))
        Thread.sleep(400)
        return snapshotPage(5000)
    }

    fun eval(jsCode: String): JSONObject {
        val wrapped = """
            (function() {
              try {
                var __r = (function() { $jsCode })();
                if (typeof __r === 'undefined') return JSON.stringify({ ok: true, result: null });
                return JSON.stringify({ ok: true, result: __r });
              } catch (e) {
                return JSON.stringify({ ok: false, error: String(e) });
              }
            })();
        """.trimIndent()
        return decodeEvalJson(evalJsSync(wrapped, timeoutSec = 20))
    }

    fun extract(mode: String = "text", selector: String? = null, maxLen: Int = 8000): JSONObject {
        val qSel = JSONObject.quote((selector ?: "").trim())
        val qMode = JSONObject.quote(mode.lowercase())
        val script = """
            (function() {
              try {
                var sel = $qSel;
                var mode = $qMode;
                var root = sel ? document.querySelector(sel) : document.body;
                if (!root) return JSON.stringify({ ok: false, error: '未找到选择器: ' + sel });
                if (mode === 'html') {
                  return JSON.stringify({ ok: true, url: location.href, html: root.innerHTML.slice(0, $maxLen) });
                }
                if (mode === 'links') {
                  var links = [];
                  root.querySelectorAll('a[href]').forEach(function(a) {
                    if (links.length < 100) links.push({ text: (a.innerText || '').trim().slice(0, 100), href: a.href });
                  });
                  return JSON.stringify({ ok: true, url: location.href, count: links.length, links: links });
                }
                var clone = root.cloneNode(true);
                clone.querySelectorAll('script,style,noscript,svg').forEach(function(n){ n.remove(); });
                var txt = (clone.innerText || clone.textContent || '').replace(/[ \t]+/g, ' ').replace(/\n{3,}/g, '\n\n').trim();
                return JSON.stringify({ ok: true, url: location.href, title: document.title, text: txt.slice(0, $maxLen), truncated: txt.length > $maxLen });
              } catch (e) {
                return JSON.stringify({ ok: false, error: String(e) });
              }
            })();
        """.trimIndent()
        return decodeEvalJson(evalJsSync(script))
    }

    fun back(): JSONObject {
        val wv = requireWebView()
        val latch = CountDownLatch(1)
        val wentBack = AtomicReference(false)
        mainHandler.post {
            if (wv.canGoBack()) {
                wv.goBack()
                wentBack.set(true)
            }
            latch.countDown()
        }
        latch.await(5, TimeUnit.SECONDS)
        if (!wentBack.get()) return JSONObject().put("ok", false).put("error", "没有可返回的上一页")
        Thread.sleep(1000)
        return snapshotPage(4500)
    }

    fun screenshot(projectDir: File, projectId: String, fileName: String? = null): JSONObject {
        val wv = requireWebView()
        val shotsDir = File(projectDir, ".screenshots").apply { mkdirs() }
        val safeName = (fileName ?: "shot_${System.currentTimeMillis()}.png")
            .replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .let { if (it.endsWith(".png", true)) it else "$it.png" }
        val outFile = File(shotsDir, safeName)

        val latch = CountDownLatch(1)
        val errRef = AtomicReference<String?>(null)
        mainHandler.post {
            try {
                val w = wv.width.coerceAtLeast(720)
                val h = wv.height.coerceAtLeast(1080)
                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bmp)
                wv.draw(canvas)
                FileOutputStream(outFile).use { fos ->
                    bmp.compress(Bitmap.CompressFormat.PNG, 90, fos)
                }
                bmp.recycle()
            } catch (e: Exception) {
                errRef.set(e.message ?: "截图失败")
            } finally {
                latch.countDown()
            }
        }
        if (!latch.await(10, TimeUnit.SECONDS)) {
            return JSONObject().put("ok", false).put("error", "截图超时")
        }
        errRef.get()?.let { return JSONObject().put("ok", false).put("error", it) }

        val relPath = ".screenshots/$safeName"
        return JSONObject().apply {
            put("ok", true)
            put("url", currentUrl)
            put("title", currentTitle)
            put("path", relPath)
            put("absPath", outFile.absolutePath)
            put("workspacePath", "/workspace/$relPath")
            put("previewUrl", "/api/projects/$projectId/raw/$relPath")
            put("size", outFile.length())
        }
    }
}
