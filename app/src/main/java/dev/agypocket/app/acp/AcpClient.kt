package dev.agypocket.app.acp

import dev.agypocket.app.binary.AgyBinaryManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

interface AcpEventListener {
    fun onThoughtChunk(text: String)
    fun onMessageChunk(text: String)
    fun onToolCall(toolCall: ToolCallItem)
    fun onToolCallUpdate(toolCallId: String, status: String?, title: String?)
    fun onSessionTitleUpdated(title: String)
    fun onSlashCommandsAvailable(commands: List<SlashCommandInfo>)
    fun onPlanUpdated(steps: List<PlanStepItem>)
    fun onModelsAvailable(models: List<AcpModelInfo>, currentModelId: String?)
    fun onModesAvailable(modes: List<AcpModeInfo>, currentModeId: String?)
    fun onCurrentModeChanged(modeId: String)
    fun onPermissionRequested(permission: PendingPermission)
    fun onStderrLine(line: String)
    fun onDisconnected(reason: String)
}

data class InitializeResult(
    val agentName: String,
    val agentVersion: String,
    val authMethods: List<AuthMethodInfo>,
)

data class SessionResult(
    val sessionId: String,
    val models: List<AcpModelInfo>,
    val currentModelId: String?,
    val modes: List<AcpModeInfo>,
    val currentModeId: String?,
)

private class ManagedTerminal(
    val process: Process,
    val outputLimit: Int,
) {
    private val lock = Any()
    private val buffer = StringBuilder()
    var truncated: Boolean = false
        private set
    val exitDeferred = CompletableDeferred<Int>()

    fun appendOutput(chunk: String) {
        synchronized(lock) {
            buffer.append(chunk)
            if (outputLimit > 0 && buffer.length > outputLimit) {
                val excess = buffer.length - outputLimit
                buffer.delete(0, excess)
                truncated = true
            }
        }
    }

    fun snapshot(): Pair<String, Boolean> = synchronized(lock) {
        buffer.toString() to truncated
    }
}

class AcpClient(
    private val binaryManager: AgyBinaryManager,
    private val listener: AcpEventListener,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val idCounter = AtomicLong(1L)
    private val pendingResponses = ConcurrentHashMap<Long, CompletableDeferred<JSONObject>>()
    private val pendingPermissions = ConcurrentHashMap<Long, CompletableDeferred<String?>>()
    private val terminals = ConcurrentHashMap<String, ManagedTerminal>()
    private val sessionDirectories = ConcurrentHashMap<String, File>()
    private val writeLock = Any()

    @Volatile
    private var process: Process? = null
    @Volatile
    private var writer: BufferedWriter? = null
    private var stdoutJob: Job? = null
    private var stderrJob: Job? = null

    val isRunning: Boolean
        get() = process?.isAlive == true

    private fun buildBaseEnv(geminiApiKey: String? = null): Map<String, String> {
        val env = mutableMapOf(
            "HOME" to binaryManager.homeDir.absolutePath,
            "TMPDIR" to binaryManager.tmpDir.absolutePath,
            "PATH" to "${binaryManager.binDir.absolutePath}:/system/bin:/system/xbin",
            "SHELL" to binaryManager.bashFile.absolutePath,
            "TERM" to "xterm-256color",
        )
        if (!geminiApiKey.isNullOrBlank()) {
            env["GEMINI_API_KEY"] = geminiApiKey.trim()
        }
        return env
    }

    suspend fun startAndInitialize(geminiApiKey: String? = null): InitializeResult =
        withContext(Dispatchers.IO) {
            stop()

            val binary = binaryManager.binaryFile
            if (!binary.exists() || !binary.canExecute()) {
                throw IllegalStateException("Antigravity CLI binary is not installed.")
            }

            // Ensure GNU Bash 5.2 + BusyBox utilities are available in filesDir/bin
            binaryManager.ensureBashInstalled()
            binaryManager.ensureBusyboxInstalled()

            val pb = ProcessBuilder(binary.absolutePath, "acp").apply {
                directory(binaryManager.workspaceDir)
                redirectErrorStream(false)
                environment().putAll(buildBaseEnv(geminiApiKey))
            }

            val proc = pb.start()
            process = proc
            writer = BufferedWriter(OutputStreamWriter(proc.outputStream, Charsets.UTF_8))

            startReaders(proc)

            val params = JSONObject().apply {
                put("protocolVersion", 1)
                put("clientInfo", JSONObject().apply {
                    put("name", "Antigravity Pocket")
                    put("version", "0.2.0")
                })
                put("clientCapabilities", JSONObject().apply {
                    put("fs", JSONObject().apply {
                        put("readTextFile", true)
                        put("writeTextFile", true)
                    })
                    put("terminal", true)
                })
            }

            val response = sendRequest("initialize", params, timeoutMs = 20_000L)
            val result = response.optJSONObject("result")
                ?: throw IllegalStateException(extractErrorMessage(response))

            val agentInfo = result.optJSONObject("agentInfo")
            val agentName = agentInfo?.optString("name").orEmpty().ifBlank { "Antigravity ACP" }
            val agentVersion = agentInfo?.optString("version").orEmpty().ifBlank { "unknown" }

            val authMethods = mutableListOf<AuthMethodInfo>()
            val authArr = result.optJSONArray("authMethods") ?: JSONArray()
            for (i in 0 until authArr.length()) {
                val obj = authArr.optJSONObject(i) ?: continue
                authMethods.add(
                    AuthMethodInfo(
                        id = obj.optString("id"),
                        name = obj.optString("name"),
                        description = obj.optString("description"),
                    )
                )
            }

            InitializeResult(
                agentName = agentName,
                agentVersion = agentVersion,
                authMethods = authMethods,
            )
        }

    suspend fun authenticate(methodId: String): Boolean = withContext(Dispatchers.IO) {
        val params = JSONObject().apply {
            put("methodId", methodId)
        }
        val response = sendRequest("authenticate", params, timeoutMs = 20_000L)
        !response.has("error")
    }

    suspend fun newSession(cwd: File = binaryManager.workspaceDir, mcpServers: List<JSONObject> = emptyList()): SessionResult =
        withContext(Dispatchers.IO) {
            val params = JSONObject().apply {
                put("cwd", cwd.absolutePath)
                put("mcpServers", JSONArray().apply { mcpServers.forEach { put(it) } })
            }
            val response = sendRequest("session/new", params, timeoutMs = 30_000L)
            if (response.has("error")) {
                throw AcpException(
                    code = response.optJSONObject("error")?.optInt("code", -1) ?: -1,
                    message = extractErrorMessage(response),
                )
            }
            val result = response.optJSONObject("result")
                ?: throw AcpException(-1, "Empty session/new response")

            val sessionId = result.optString("sessionId")
                .ifBlank { result.optString("session_id") }
            if (sessionId.isBlank()) {
                throw AcpException(-1, "Missing sessionId in session/new response")
            }

            sessionDirectories[sessionId] = cwd.canonicalFile
            val modelsObj = result.optJSONObject("models")
            val models = parseModels(modelsObj)
            val currentModelId = modelsObj?.optString("currentModelId")
                ?.ifBlank { modelsObj.optString("current_model_id") }
                ?.takeIf { it.isNotBlank() }

            val modesObj = result.optJSONObject("modes")
            val modes = parseModes(modesObj)
            val currentModeId = modesObj?.optString("currentModeId")
                ?.ifBlank { modesObj.optString("current_mode_id") }
                ?.takeIf { it.isNotBlank() }

            if (models.isNotEmpty()) listener.onModelsAvailable(models, currentModelId)
            if (modes.isNotEmpty()) listener.onModesAvailable(modes, currentModeId)

            SessionResult(
                sessionId = sessionId,
                models = models,
                currentModelId = currentModelId,
                modes = modes,
                currentModeId = currentModeId,
            )
        }

    suspend fun sendPrompt(sessionId: String, text: String): String = withContext(Dispatchers.IO) {
        val params = JSONObject().apply {
            put("sessionId", sessionId)
            put("prompt", JSONArray().apply {
                put(JSONObject().apply {
                    put("type", "text")
                    put("text", text)
                })
            })
        }
        val response = sendRequest("session/prompt", params, timeoutMs = 600_000L)
        if (response.has("error")) {
            throw AcpException(
                code = response.optJSONObject("error")?.optInt("code", -1) ?: -1,
                message = extractErrorMessage(response),
            )
        }
        response.optJSONObject("result")?.optString("stopReason").orEmpty().ifBlank { "end_turn" }
    }

    suspend fun cancelTurn(sessionId: String) = withContext(Dispatchers.IO) {
        val params = JSONObject().apply {
            put("sessionId", sessionId)
        }
        sendNotification("session/cancel", params)
    }

    suspend fun setModel(sessionId: String, modelId: String): Boolean = withContext(Dispatchers.IO) {
        val params = JSONObject().apply {
            put("sessionId", sessionId)
            put("modelId", modelId)
        }
        val response = sendRequest("session/set_model", params, timeoutMs = 15_000L)
        !response.has("error")
    }

    suspend fun setMode(sessionId: String, modeId: String): Boolean = withContext(Dispatchers.IO) {
        val params = JSONObject().apply {
            put("sessionId", sessionId)
            put("modeId", modeId)
        }
        val response = sendRequest("session/set_mode", params, timeoutMs = 15_000L)
        !response.has("error")
    }

    fun resolvePermission(requestId: Long, selectedOptionId: String?) {
        pendingPermissions.remove(requestId)?.complete(selectedOptionId)
    }

    fun stop() {
        stdoutJob?.cancel()
        stderrJob?.cancel()
        stdoutJob = null
        stderrJob = null

        terminals.values.forEach { term ->
            runCatching { term.process.destroyForcibly() }
            term.exitDeferred.complete(-1)
        }
        terminals.clear()

        pendingResponses.values.forEach {
            it.completeExceptionally(IllegalStateException("ACP connection closed"))
        }
        pendingResponses.clear()

        pendingPermissions.values.forEach { it.complete(null) }
        pendingPermissions.clear()

        synchronized(writeLock) {
            try {
                writer?.close()
            } catch (_: Throwable) {
            }
            writer = null
        }

        try {
            process?.destroyForcibly()
        } catch (_: Throwable) {
        }
        process = null
    }

    fun shutdown() {
        stop()
        scope.cancel()
    }

    private fun startReaders(proc: Process) {
        stderrJob = scope.launch {
            try {
                BufferedReader(InputStreamReader(proc.errorStream, Charsets.UTF_8)).use { reader ->
                    while (true) {
                        val line = reader.readLine() ?: break
                        listener.onStderrLine(line)
                    }
                }
            } catch (_: Throwable) {
            }
        }

        stdoutJob = scope.launch {
            try {
                BufferedReader(InputStreamReader(proc.inputStream, Charsets.UTF_8)).use { reader ->
                    while (true) {
                        val line = reader.readLine() ?: break
                        val trimmed = line.trim()
                        if (trimmed.isEmpty() || !trimmed.startsWith("{")) continue
                        try {
                            val msg = JSONObject(trimmed)
                            handleIncomingJson(msg)
                        } catch (_: Throwable) {
                            listener.onStderrLine("Non-JSON stdout: ${trimmed.take(120)}")
                        }
                    }
                }
                val code = try {
                    proc.waitFor()
                } catch (_: Throwable) {
                    -1
                }
                failAllPending("ACP process exited (code $code)")
                listener.onDisconnected("ACP process exited (code $code)")
            } catch (t: Throwable) {
                failAllPending(t.message ?: "ACP stream closed")
                listener.onDisconnected(t.message ?: "ACP stream closed")
            }
        }
    }

    private fun failAllPending(reason: String) {
        val ex = IllegalStateException(reason)
        pendingResponses.values.forEach { it.completeExceptionally(ex) }
        pendingResponses.clear()
        pendingPermissions.values.forEach { it.complete(null) }
        pendingPermissions.clear()
    }

    private fun handleIncomingJson(msg: JSONObject) {
        val hasMethod = msg.has("method")
        val hasId = msg.has("id") && !msg.isNull("id")

        when {
            !hasMethod && hasId -> {
                val id = msg.optLong("id", -1L)
                pendingResponses.remove(id)?.complete(msg)
            }
            hasMethod && !hasId -> {
                val method = msg.optString("method")
                val params = msg.optJSONObject("params") ?: JSONObject()
                if (method == "session/update") {
                    handleSessionUpdate(params)
                }
            }
            hasMethod && hasId -> {
                val reqId = msg.optLong("id", -1L)
                val method = msg.optString("method")
                val params = msg.optJSONObject("params") ?: JSONObject()
                scope.launch {
                    handleServerRequest(reqId, method, params)
                }
            }
        }
    }

    private fun handleSessionUpdate(params: JSONObject) {
        val update = params.optJSONObject("update") ?: params
        val kind = update.optString("sessionUpdate")
            .ifBlank { update.optString("session_update") }
            .ifBlank { update.optString("type") }

        when (kind) {
            "agent_thought_chunk" -> {
                val text = extractContentText(update)
                if (text.isNotEmpty()) listener.onThoughtChunk(text)
            }
            "agent_message_chunk" -> {
                val text = extractContentText(update)
                if (text.isNotEmpty()) listener.onMessageChunk(text)
            }
            "tool_call" -> {
                val toolId = update.optString("toolCallId").ifBlank { update.optString("tool_call_id") }
                val title = update.optString("title").ifBlank { update.optString("kind", "Tool") }
                val status = update.optString("status", "in_progress")
                val toolKind = update.optString("kind", "")
                val rawInput = update.opt("rawInput")?.toString()?.takeIf { it != "null" }.orEmpty().take(240)
                if (toolId.isNotBlank()) {
                    listener.onToolCall(
                        ToolCallItem(id = toolId, title = title, status = status, kind = toolKind, detail = rawInput)
                    )
                }
            }
            "tool_call_update" -> {
                val toolId = update.optString("toolCallId").ifBlank { update.optString("tool_call_id") }
                val status = update.optString("status").takeIf { it.isNotBlank() }
                val title = update.optString("title").takeIf { it.isNotBlank() }
                if (toolId.isNotBlank()) {
                    listener.onToolCallUpdate(toolId, status, title)
                }
            }
            "available_commands_update" -> {
                val arr = update.optJSONArray("availableCommands")
                    ?: update.optJSONArray("available_commands")
                    ?: JSONArray()
                val cmds = mutableListOf<SlashCommandInfo>()
                for (i in 0 until arr.length()) {
                    val c = arr.optJSONObject(i) ?: continue
                    val name = c.optString("name").trimStart('/')
                    if (name.isNotBlank()) {
                        cmds.add(SlashCommandInfo(name = name, description = c.optString("description")))
                    }
                }
                if (cmds.isNotEmpty()) listener.onSlashCommandsAvailable(cmds)
            }
            "plan" -> {
                val entries = update.optJSONArray("entries") ?: JSONArray()
                val steps = mutableListOf<PlanStepItem>()
                for (i in 0 until entries.length()) {
                    val e = entries.optJSONObject(i) ?: continue
                    val content = e.optString("content")
                    if (content.isNotBlank()) {
                        steps.add(PlanStepItem(content = content, status = e.optString("status", "pending")))
                    }
                }
                listener.onPlanUpdated(steps)
            }
            "session_info_update" -> {
                val title = update.optString("title").takeIf { it.isNotBlank() }
                if (title != null) listener.onSessionTitleUpdated(title)
            }
            "current_mode_update" -> {
                val modeId = update.optString("currentModeId").ifBlank { update.optString("modeId") }
                if (modeId.isNotBlank()) listener.onCurrentModeChanged(modeId)
            }
        }
    }

    private suspend fun handleServerRequest(reqId: Long, method: String, params: JSONObject) {
        try {
            when (method) {
                "session/request_permission" -> handlePermissionRequest(reqId, params)
                "fs/read_text_file" -> handleReadFile(reqId, params)
                "fs/write_text_file" -> handleWriteFile(reqId, params)
                "terminal/create" -> handleTerminalCreate(reqId, params)
                "terminal/output" -> handleTerminalOutput(reqId, params)
                "terminal/wait_for_exit" -> handleTerminalWaitForExit(reqId, params)
                "terminal/kill" -> handleTerminalKill(reqId, params)
                "terminal/release" -> handleTerminalRelease(reqId, params)
                else -> sendError(reqId, -32601, "Method not supported by mobile client: $method")
            }
        } catch (t: Throwable) {
            sendError(reqId, -32603, t.message ?: "Internal client error")
        }
    }

    private suspend fun handlePermissionRequest(reqId: Long, params: JSONObject) {
        val toolCall = params.optJSONObject("toolCall") ?: params.optJSONObject("tool_call")
        val title = toolCall?.optString("title").orEmpty().ifBlank { "Tool Permission Request" }
        val rawInput = toolCall?.opt("rawInput")?.toString().orEmpty()
        val optionsArr = params.optJSONArray("options") ?: JSONArray()
        val options = mutableListOf<PermissionOption>()
        for (i in 0 until optionsArr.length()) {
            val opt = optionsArr.optJSONObject(i) ?: continue
            options.add(
                PermissionOption(
                    optionId = opt.optString("optionId").ifBlank { opt.optString("option_id") },
                    name = opt.optString("name", "Allow"),
                    kind = opt.optString("kind", ""),
                )
            )
        }

        val deferred = CompletableDeferred<String?>()
        pendingPermissions[reqId] = deferred
        listener.onPermissionRequested(
            PendingPermission(
                requestId = reqId,
                title = title,
                detail = rawInput.take(300),
                options = options,
            )
        )

        val chosenOptionId = deferred.await()
        val outcome = if (!chosenOptionId.isNullOrBlank()) {
            JSONObject().apply {
                put("outcome", "selected")
                put("optionId", chosenOptionId)
            }
        } else {
            JSONObject().apply {
                put("outcome", "cancelled")
            }
        }
        sendResult(reqId, JSONObject().put("outcome", outcome))
    }

    private fun handleReadFile(reqId: Long, params: JSONObject) {
        val path = params.optString("path")
        val file = resolveWorkspaceFile(params, path)
        if (file == null || !file.exists() || !file.isFile) {
            sendError(reqId, -32002, "File not accessible: $path")
        } else {
            val content = file.readText(Charsets.UTF_8)
            sendResult(reqId, JSONObject().put("content", content))
        }
    }

    private fun handleWriteFile(reqId: Long, params: JSONObject) {
        val path = params.optString("path")
        val content = params.optString("content")
        val file = resolveWorkspaceFile(params, path)
        if (file == null) {
            sendError(reqId, -32002, "Path outside app workspace: $path")
        } else {
            file.parentFile?.mkdirs()
            file.writeText(content, Charsets.UTF_8)
            sendResult(reqId, JSONObject())
        }
    }

    private fun handleTerminalCreate(reqId: Long, params: JSONObject) {
        val rawCommand = params.optString("command").trim()
        val argsArr = params.optJSONArray("args")
        val cwdStr = params.optString("cwd").takeIf { it.isNotBlank() }
        val outputLimit = params.optInt("outputByteLimit", 262_144).coerceIn(4096, 1_048_576)

        val cmdList = mutableListOf<String>()
        if (argsArr != null && argsArr.length() > 0) {
            val resolvedCmd = when (rawCommand) {
                "bash", "/bin/bash", "/usr/bin/bash" -> binaryManager.bashFile.absolutePath
                "sh", "/bin/sh" -> "/system/bin/sh"
                else -> rawCommand
            }
            cmdList.add(resolvedCmd)
            for (i in 0 until argsArr.length()) {
                cmdList.add(argsArr.optString(i))
            }
        } else {
            // Single shell command string -> run through our native GNU Bash
            cmdList.add(binaryManager.bashFile.absolutePath)
            cmdList.add("-c")
            cmdList.add(rawCommand)
        }

        val workDir = (if (cwdStr == null) sessionWorkspace(params)
            else resolveWorkspaceFile(params, cwdStr))?.takeIf { it.isDirectory }
        if (workDir == null) {
            sendError(reqId, -32002, "Terminal directory is missing or outside the active workspace")
            return
        }

        val pb = ProcessBuilder(cmdList).apply {
            directory(workDir)
            redirectErrorStream(true)
            environment().putAll(buildBaseEnv())
            val envArr = params.optJSONArray("env")
            if (envArr != null) {
                for (i in 0 until envArr.length()) {
                    val item = envArr.optJSONObject(i) ?: continue
                    val k = item.optString("name")
                    val v = item.optString("value")
                    if (k.isNotBlank()) environment()[k] = v
                }
            }
        }

        val proc = pb.start()
        val termId = "term-${UUID.randomUUID().toString().take(8)}"
        val managed = ManagedTerminal(proc, outputLimit)
        terminals[termId] = managed

        scope.launch {
            try {
                BufferedReader(InputStreamReader(proc.inputStream, Charsets.UTF_8)).use { reader ->
                    val cbuf = CharArray(4096)
                    while (true) {
                        val n = reader.read(cbuf)
                        if (n <= 0) break
                        managed.appendOutput(String(cbuf, 0, n))
                    }
                }
            } catch (_: Throwable) {
            } finally {
                val exit = runCatching { proc.waitFor() }.getOrElse { -1 }
                managed.exitDeferred.complete(exit)
            }
        }

        sendResult(reqId, JSONObject().put("terminalId", termId))
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private fun handleTerminalOutput(reqId: Long, params: JSONObject) {
        val termId = params.optString("terminalId")
        val managed = terminals[termId]
        if (managed == null) {
            sendError(reqId, -32002, "Unknown terminalId: $termId")
            return
        }
        val (output, truncated) = managed.snapshot()
        val res = JSONObject().apply {
            put("output", output)
            put("truncated", truncated)
            if (managed.exitDeferred.isCompleted) {
                val exitCode = runCatching { managed.exitDeferred.getCompleted() }.getOrElse { -1 }
                put("exitStatus", JSONObject().apply {
                    put("exitCode", exitCode)
                    put("signal", JSONObject.NULL)
                })
            }
        }
        sendResult(reqId, res)
    }

    private suspend fun handleTerminalWaitForExit(reqId: Long, params: JSONObject) {
        val termId = params.optString("terminalId")
        val managed = terminals[termId]
        if (managed == null) {
            sendError(reqId, -32002, "Unknown terminalId: $termId")
            return
        }
        val exitCode = managed.exitDeferred.await()
        sendResult(
            reqId,
            JSONObject().apply {
                put("exitCode", exitCode)
                put("signal", JSONObject.NULL)
            },
        )
    }

    private fun handleTerminalKill(reqId: Long, params: JSONObject) {
        val termId = params.optString("terminalId")
        val managed = terminals[termId]
        if (managed != null) {
            runCatching { managed.process.destroyForcibly() }
            managed.exitDeferred.complete(-9)
        }
        sendResult(reqId, JSONObject())
    }

    private fun handleTerminalRelease(reqId: Long, params: JSONObject) {
        val termId = params.optString("terminalId")
        val managed = terminals.remove(termId)
        if (managed != null) {
            runCatching { managed.process.destroyForcibly() }
            managed.exitDeferred.complete(-1)
        }
        sendResult(reqId, JSONObject())
    }

    private fun sessionWorkspace(params: JSONObject): File? =
        sessionDirectories[params.optString("sessionId").ifBlank { params.optString("session_id") }]

    private fun resolveWorkspaceFile(params: JSONObject, rawPath: String): File? {
        if (rawPath.isBlank()) return null
        val root = sessionWorkspace(params) ?: return null
        val candidate = File(rawPath).let {
            if (it.isAbsolute) it else File(root, rawPath)
        }.canonicalFile
        return candidate.takeIf { it == root || it.toPath().startsWith(root.toPath()) }
    }

    private fun extractContentText(update: JSONObject): String {
        val contentObj = update.optJSONObject("content")
        if (contentObj != null) {
            return contentObj.optString("text", "")
        }
        val text = update.optString("text", "")
        if (text.isNotEmpty()) return text
        return ""
    }

    private fun parseModels(modelsObj: JSONObject?): List<AcpModelInfo> {
        if (modelsObj == null) return emptyList()
        val arr = modelsObj.optJSONArray("availableModels")
            ?: modelsObj.optJSONArray("available_models")
            ?: return emptyList()
        val out = mutableListOf<AcpModelInfo>()
        for (i in 0 until arr.length()) {
            val m = arr.optJSONObject(i) ?: continue
            val id = m.optString("modelId").ifBlank { m.optString("id") }
            val name = m.optString("name").ifBlank { id }
            if (id.isNotBlank()) {
                out.add(AcpModelInfo(id = id, name = name, description = m.optString("description")))
            }
        }
        return out
    }

    private fun parseModes(modesObj: JSONObject?): List<AcpModeInfo> {
        if (modesObj == null) return emptyList()
        val arr = modesObj.optJSONArray("availableModes")
            ?: modesObj.optJSONArray("available_modes")
            ?: return emptyList()
        val out = mutableListOf<AcpModeInfo>()
        for (i in 0 until arr.length()) {
            val m = arr.optJSONObject(i) ?: continue
            val id = m.optString("id")
            val name = m.optString("name").ifBlank { id }
            if (id.isNotBlank()) {
                out.add(AcpModeInfo(id = id, name = name, description = m.optString("description")))
            }
        }
        return out
    }

    private suspend fun sendRequest(
        method: String,
        params: JSONObject,
        timeoutMs: Long,
    ): JSONObject {
        val id = idCounter.getAndIncrement()
        val deferred = CompletableDeferred<JSONObject>()
        pendingResponses[id] = deferred

        val payload = JSONObject().apply {
            put("jsonrpc", "2.0")
            put("id", id)
            put("method", method)
            put("params", params)
        }
        writeJsonLine(payload)

        return try {
            withTimeout(timeoutMs) { deferred.await() }
        } catch (t: Throwable) {
            pendingResponses.remove(id)
            throw t
        }
    }

    private fun sendNotification(method: String, params: JSONObject) {
        val payload = JSONObject().apply {
            put("jsonrpc", "2.0")
            put("method", method)
            put("params", params)
        }
        writeJsonLine(payload)
    }

    private fun sendResult(id: Long, result: JSONObject) {
        val payload = JSONObject().apply {
            put("jsonrpc", "2.0")
            put("id", id)
            put("result", result)
        }
        writeJsonLine(payload)
    }

    private fun sendError(id: Long, code: Int, message: String) {
        val payload = JSONObject().apply {
            put("jsonrpc", "2.0")
            put("id", id)
            put("error", JSONObject().apply {
                put("code", code)
                put("message", message)
            })
        }
        writeJsonLine(payload)
    }

    private fun writeJsonLine(json: JSONObject) {
        synchronized(writeLock) {
            val w = writer ?: throw IllegalStateException("ACP server is not connected")
            w.write(json.toString())
            w.newLine()
            w.flush()
        }
    }

    private fun extractErrorMessage(response: JSONObject): String {
        val err = response.optJSONObject("error") ?: return "Unknown ACP error"
        val msg = err.optString("message", "ACP error")
        val data = err.opt("data")?.toString()?.takeIf { it.isNotBlank() && it != "null" }
        return if (data != null) "$msg ($data)" else msg
    }
}

class AcpException(val code: Int, override val message: String) : Exception(message)
