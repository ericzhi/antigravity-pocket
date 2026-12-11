package dev.agypocket.app.ui.preview

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import java.io.ByteArrayInputStream
import java.io.File
import java.util.UUID

/** Local files only; a new synthetic origin for each preview. No native JS bridge. */
internal class ProjectPreviewOrigin(context: Context, workspacePath: String) {
    private val workspaceRoot = File(context.filesDir, "workspaces").canonicalFile
    private val root = File(workspacePath).canonicalFile.also {
        require(it.isDirectory && it.toPath().startsWith(workspaceRoot.toPath()) && it != workspaceRoot)
    }
    val host = "pocket-" + UUID.randomUUID().toString() + ".invalid"
    val origin = "https://$host"

    private val contentPolicy =
        "default-src 'none'; script-src 'self' 'unsafe-inline'; style-src 'self' 'unsafe-inline'; " +
            "img-src 'self' data:; font-src 'self'; media-src 'self'; connect-src 'self'; " +
            "form-action 'none'; frame-src 'none'; object-src 'none'; base-uri 'none'; worker-src 'none'"

    fun page(relativePath: String): String {
        val segments = relativePath.split('/')
        require(mime(segments.last()).first == "text/html")
        require(resolve(segments)?.isFile == true)
        return Uri.Builder().scheme("https").authority(host)
            .apply { segments.forEach { appendPath(it) } }.build().toString()
    }

    private fun allowed(uri: Uri): Boolean =
        uri.scheme == "https" && uri.host == host && uri.port == -1 && uri.userInfo == null

    private fun resolve(segments: List<String>): File? {
        if (segments.isEmpty() || segments.any {
                it.isEmpty() || it.startsWith('.') || it.contains('/') || it.contains('\\') ||
                    it.any(Char::isISOControl)
            }) return null
        val candidate = segments.fold(root) { parent, segment -> File(parent, segment) }
        val canonical = candidate.canonicalFile
        if (candidate.absolutePath != canonical.absolutePath || !canonical.toPath().startsWith(root.toPath())) {
            return null
        }
        return canonical
    }

    private fun response(request: WebResourceRequest): WebResourceResponse {
        if (!allowed(request.url) || request.method != "GET") return status(403, "Forbidden")
        return try {
            val file = resolve(request.url.pathSegments)
            if (file == null || !file.isFile) return status(404, "Not Found")
            if (file.length() > 25L * 1024 * 1024) return status(413, "Content Too Large")
            val (type, encoding) = mime(file.name)
            if (request.isForMainFrame && type != "text/html") return status(403, "Forbidden")
            WebResourceResponse(type, encoding, 200, "OK", headers(), file.inputStream())
        } catch (_: Exception) {
            status(404, "Not Found")
        }
    }

    private fun headers() = mapOf(
        "Content-Security-Policy" to contentPolicy,
        "Cache-Control" to "no-store",
        "X-Content-Type-Options" to "nosniff",
        "Referrer-Policy" to "no-referrer",
        "Permissions-Policy" to "camera=(), microphone=(), geolocation=()",
    )

    private fun status(code: Int, message: String) = WebResourceResponse(
        "text/plain", "UTF-8", code, message, headers(), ByteArrayInputStream(message.toByteArray())
    )

    @Suppress("DEPRECATION")
    fun configure(view: WebView, onLoaded: (Boolean) -> Unit) {
        with(view.settings) {
            javaScriptEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            allowFileAccessFromFileURLs = false
            allowUniversalAccessFromFileURLs = false
            domStorageEnabled = false
            databaseEnabled = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            cacheMode = WebSettings.LOAD_NO_CACHE
            blockNetworkLoads = true
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            setGeolocationEnabled(false)
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(view, false)
        view.setDownloadListener { _, _, _, _, _ -> }
        view.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest) =
                response(request)

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                !allowed(request.url) || !request.isForMainFrame

            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                onLoaded(false)
            }

            override fun onPageFinished(view: WebView, url: String) {
                onLoaded(allowed(Uri.parse(url)))
            }
        }
    }

    /** Only our own unique PNG files; never overwrite user files. Called on the UI thread. */
    fun snapshot(view: WebView): Pair<File, Bitmap> {
        require(view.width > 0 && view.height > 0)
        require(view.url?.let { allowed(Uri.parse(it)) } == true)
        val scale = minOf(1f, 1800f / maxOf(view.width, view.height))
        val bitmap = Bitmap.createBitmap(
            (view.width * scale).toInt().coerceAtLeast(1),
            (view.height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888,
        )
        val canvas = Canvas(bitmap)
        canvas.scale(scale, scale)
        view.draw(canvas)
        val dir = File(root, "成果")
        require(dir.absolutePath == dir.canonicalPath)
        if (!dir.exists()) require(dir.mkdir())
        require(dir.isDirectory)
        val file = File.createTempFile("preview-", ".png", dir)
        try {
            file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        } catch(e: Exception) {
            file.delete()
            bitmap.recycle()
            throw e
        }
        return file to bitmap
    }

    private fun mime(name: String): Pair<String, String?> = when (name.substringAfterLast('.', "").lowercase(java.util.Locale.ROOT)) {
        "html", "htm" -> "text/html" to "UTF-8"
        "js", "mjs" -> "application/javascript" to "UTF-8"
        "css" -> "text/css" to "UTF-8"
        "json", "map" -> "application/json" to "UTF-8"
        "txt" -> "text/plain" to "UTF-8"
        "jpg", "jpeg" -> "image/jpeg" to null
        "png" -> "image/png" to null
        "webp" -> "image/webp" to null
        "gif" -> "image/gif" to null
        "ico" -> "image/x-icon" to null
        "svg" -> "image/svg+xml" to "UTF-8"
        "woff2" -> "font/woff2" to null
        "woff" -> "font/woff" to null
        "ttf" -> "font/ttf" to null
        "mp4" -> "video/mp4" to null
        "mp3" -> "audio/mpeg" to null
        "wasm" -> "application/wasm" to null
        else -> "application/octet-stream" to null
    }
}
