package dev.agypocket.app.ui.preview

import android.content.Context
import dev.agypocket.app.binary.LocalPythonRuntime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Opt-in read-only tooling over ACP's stdio MCP registration. A private mailbox is the transport:
 * no listening port, no URL/command input, no UI automation outside the explicitly shared page.
 * The mailbox scopes this feature; it is not an OS sandbox against another same-UID process.
 */
object PreviewMcpBridge {
    private const val ASSET = "project-preview-mcp.py"
    private val leafRegex = Regex("""[a-f0-9]{32}""")
    private val requestRegex = Regex("""request-([a-f0-9]{32})[.]json""")
    private const val LIMIT = 16_384
    private const val IDLE_POLL_MS = 120L
    private const val MAX_SHARE_MS = 10 * 60 * 1000L

    enum class Action { INSPECT, CONSOLE }
    data class Observation(val text: String, val error: Boolean = false)

    /** IO dispatcher required. Only in-app, already-installed Python is eligible. */
    fun prepare(context: Context, workspacePath: String, enabled: Boolean): Registration? {
        if (!enabled) return null
        return runCatching {
            val app = context.applicationContext
            check(LocalPythonRuntime(app).installed)
            val workspaceRoot = File(app.filesDir, "workspaces").canonicalFile
            val workspace = File(workspacePath).canonicalFile
            check(workspace.isDirectory && workspace != workspaceRoot && workspace.toPath().startsWith(workspaceRoot.toPath()))
            val python = File(app.filesDir, "bin/python3").let {
                check(it.canonicalFile == it.absoluteFile && it.isFile && it.canExecute())
                it
            }
            val base = File(app.cacheDir.canonicalFile, "pocket-preview-mcp")
            check(base.canonicalFile == base.absoluteFile)
            check(base.isDirectory || base.mkdir())
            val directory = File(base, randomId())
            check(directory.mkdir())
            val helper = File(directory, "server.py")
            app.assets.open(ASSET).use { input -> helper.outputStream().use { output -> input.copyTo(output) } }
            Registration(workspace.absolutePath, python, directory, helper)
        }.getOrNull()
    }

    class Registration internal constructor(
        val workspacePath: String,
        private val python: File,
        private val directory: File,
        private val helper: File,
    ) : AutoCloseable {
        private val retired = AtomicBoolean(false)
        private val serving = AtomicBoolean(false)

        fun toAcpStdioServer(): JSONObject {
            check(!retired.get())
            return JSONObject().apply {
                put("name", "pocket-local-preview")
                put("command", python.absolutePath)
                put("args", JSONArray().put("-I").put("-B").put(helper.absolutePath).put(directory.absolutePath))
                put("env", JSONArray())
            }
        }

        suspend fun awaitToolDiscovery(): Boolean = withContext(Dispatchers.IO) {
            var confirmed = false
            withTimeoutOrNull(4000L) {
                while (!retired.get() && safeDirectory()) {
                    val marker = File(directory, ".tool-list-confirmed").toPath()
                    if (Files.isRegularFile(marker, LinkOption.NOFOLLOW_LINKS)) {
                        confirmed = true
                        break
                    }
                    delay(120L)
                }
            }
            confirmed && !retired.get()
        }

        fun matches(path: String): Boolean =
            !retired.get() && runCatching { File(path).canonicalPath == workspacePath }.getOrDefault(false)

        /**
         * Call from the UI with explicit sharing enabled. Scope cancellation stops all reads on
         * dismissal/navigation. Closing the registration retires it permanently for that ACP session.
         */
        suspend fun observeSharedPage(
            isAllowed: () -> Boolean,
            readPage: suspend (Action) -> Observation,
        ) {
            if (!serving.compareAndSet(false, true)) return
            try {
                if (retired.get()) return
                val expires = android.os.SystemClock.elapsedRealtime() + MAX_SHARE_MS
                withContext(Dispatchers.IO) { discardWaitingRequests() }
                var requests = 0
                while (currentCoroutineContext().isActive && !retired.get() &&
                    android.os.SystemClock.elapsedRealtime() < expires && requests < 80) {
                    val request = withContext(Dispatchers.IO) { claimRequest() }
                    if (request == null) {
                        delay(IDLE_POLL_MS)
                        continue
                    }
                    requests++
                    val result = if (request.second == null || !isAllowed()) {
                        Observation("The preview is not shared or is no longer on the approved page.", true)
                    } else {
                        val action = request.second ?: error("Missing action")
                        withTimeoutOrNull(2200L) { readPage(action) }
                            ?: Observation("The preview did not respond in time.", true)
                    }
                    // Recheck after the async WebView callback: no result escapes after revocation.
                    if (!retired.get() && isAllowed()) withContext(Dispatchers.IO) {
                        if (!retired.get()) writeReply(request.first, result)
                    }
                }
            } finally { serving.set(false) }
        }

        /** Does not affect the selected project or other ACP registrations. */
        override fun close() {
            if (!retired.compareAndSet(false, true) || !safeDirectory()) return
            directory.listFiles()?.take(160)?.forEach {
                if (it.name == "server.py" || it.name == ".tool-list-confirmed" || requestRegex.matches(it.name) ||
                    Regex("""(?:[.]request|[.]reply|reply|claim)-[a-f0-9]{32}(?:[.]json)?""").matches(it.name)) {
                    runCatching { Files.deleteIfExists(it.toPath()) }
                }
            }
            directory.delete()
        }

        private fun safeDirectory(): Boolean = runCatching {
            directory.isDirectory && directory.canonicalFile == directory.absoluteFile &&
                directory.parentFile?.name == "pocket-preview-mcp" && leafRegex.matches(directory.name)
        }.getOrDefault(false)

        private fun discardWaitingRequests() {
            if (!safeDirectory()) return
            directory.list()?.asSequence()?.filter { requestRegex.matches(it) }?.take(80)?.forEach {
                runCatching { Files.deleteIfExists(File(directory, it).toPath()) }
            }
        }

        private fun claimRequest(): Pair<String, Action?>? {
            if (!safeDirectory()) return null
            val name = directory.list()?.firstOrNull { requestRegex.matches(it) } ?: return null
            val id = requestRegex.matchEntire(name)?.groupValues?.get(1) ?: return null
            val pending = File(directory, name).toPath()
            if (!Files.isRegularFile(pending, LinkOption.NOFOLLOW_LINKS)) return null
            val claimed = File(directory, "claim-$id.json").toPath()
            return runCatching {
                Files.move(pending, claimed, StandardCopyOption.ATOMIC_MOVE)
                val action = Files.newInputStream(claimed, LinkOption.NOFOLLOW_LINKS).use { reader ->
                    val bytes = ByteArray(257)
                    var size = 0
                    while (size < bytes.size) {
                        val count = reader.read(bytes, size, bytes.size - size)
                        if (count < 0) break
                        if (count == 0) break
                        size += count
                    }
                    if (size >= bytes.size) null else {
                        val msg = JSONObject(String(bytes, 0, size, Charsets.UTF_8))
                        if (msg.length() != 1) null else when (msg.optString("action")) {
                            "inspect" -> Action.INSPECT
                            "console" -> Action.CONSOLE
                            else -> null
                        }
                    }
                }
                id to action
            }.getOrElse { id to null }.also {
                runCatching { Files.deleteIfExists(claimed) }
            }
        }

        private fun writeReply(id: String, observation: Observation) {
            if (!leafRegex.matches(id) || !safeDirectory()) return
            runCatching {
                val reply = File(directory, "reply-$id.json").toPath()
                val temp = File(directory, ".reply-$id").toPath()
                val data = JSONObject().put("text", observation.text.take(2400)).put("error", observation.error)
                    .toString().toByteArray(Charsets.UTF_8)
                require(data.size <= LIMIT)
                try {
                    Files.write(temp, data, java.nio.file.StandardOpenOption.CREATE_NEW)
                    Files.move(temp, reply, StandardCopyOption.ATOMIC_MOVE)
                } finally {
                    Files.deleteIfExists(temp)
                }
            }
        }
    }
    private fun randomId() = UUID.randomUUID().toString().replace("-", "").lowercase(Locale.ROOT)
}
