package dev.agypocket.app

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.agypocket.app.acp.AcpClient
import dev.agypocket.app.acp.AcpEventListener
import dev.agypocket.app.acp.AcpException
import dev.agypocket.app.acp.AcpModeInfo
import dev.agypocket.app.acp.AcpModelInfo
import dev.agypocket.app.acp.AgyAuthManager
import dev.agypocket.app.acp.ChatMessage
import dev.agypocket.app.acp.ConnectionState
import dev.agypocket.app.acp.ConversationRecord
import dev.agypocket.app.acp.MessageRole
import dev.agypocket.app.acp.OAuthLoginState
import dev.agypocket.app.acp.PendingPermission
import dev.agypocket.app.acp.PlanStepItem
import dev.agypocket.app.acp.SlashCommandInfo
import dev.agypocket.app.acp.TerminalLine
import dev.agypocket.app.acp.ToolCallItem
import dev.agypocket.app.acp.WorkbenchTab
import dev.agypocket.app.binary.AgyBinaryManager
import dev.agypocket.app.binary.InstallProgress
import dev.agypocket.app.service.AgyEngineService
import dev.agypocket.app.terminal.LocalShellRunner
import dev.agypocket.app.taskstatus.TaskStatusStore
import dev.agypocket.app.workspace.ProjectChanges
import dev.agypocket.app.workspace.ProjectChangeSet
import dev.agypocket.app.workspace.ProjectSnapshot
import dev.agypocket.app.ui.theme.ThemeMode
import dev.agypocket.app.ui.preview.PreviewMcpBridge
import dev.agypocket.app.workspace.CustomizationEntry
import dev.agypocket.app.workspace.FileEntry
import dev.agypocket.app.workspace.WorkspaceManager
import dev.agypocket.app.workspace.WorkspaceProject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class MainUiState(
    val isBinaryInstalled: Boolean = false,
    val installedVersion: String? = null,
    val platformLabel: String = "android_arm64",
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val isRealBashReady: Boolean = false,
    val isBusyboxReady: Boolean = false,
    val installProgress: InstallProgress? = null,
    val installError: String? = null,
    val authError: String? = null,
    val showSetup: Boolean = true,
    val showSettings: Boolean = false,
    val connectionState: ConnectionState = ConnectionState.Idle,
    // Workspaces & Conversations
    val workspaces: List<WorkspaceProject> = emptyList(),
    val activeWorkspacePath: String = "",
    val activeWorkspaceName: String = "default",
    val conversations: List<ConversationRecord> = emptyList(),
    val activeConversationId: String? = null,
    val messages: List<ChatMessage> = emptyList(),
    val isStreaming: Boolean = false,
    // ACP capabilities
    val models: List<AcpModelInfo> = emptyList(),
    val currentModelId: String? = null,
    val modes: List<AcpModeInfo> = emptyList(),
    val currentModeId: String? = null,
    val slashCommands: List<SlashCommandInfo> = emptyList(),
    val planSteps: List<PlanStepItem> = emptyList(),
    val pendingPermission: PendingPermission? = null,
    // Right Workbench state
    val activeWorkbenchTab: WorkbenchTab = WorkbenchTab.FILES,
    val workspaceFiles: List<FileEntry> = emptyList(),
    val openFilePath: String? = null,
    val openFileName: String? = null,
    val openFileContent: String = "",
    val openFileDirty: Boolean = false,
    val skills: List<CustomizationEntry> = emptyList(),
    val agents: List<CustomizationEntry> = emptyList(),
    val rulesAndConfigs: List<CustomizationEntry> = emptyList(),
    val terminalHistory: List<TerminalLine> = emptyList(),
    val isRunningTerminal: Boolean = false,
    val stderrLogs: List<String> = emptyList(),
    val projectChanges: ProjectChangeSet? = null,
    val changesWorkspacePath: String? = null,
    val previewRegistration: PreviewMcpBridge.Registration? = null,
    val previewNotice: String? = null,
) {
    val activeTitle: String
        get() = conversations.firstOrNull { it.id == activeConversationId }?.title ?: "新对话"
}

class MainViewModel(application: Application) : AndroidViewModel(application), AcpEventListener {

    val binaryManager = AgyBinaryManager(application)
    val authManager = AgyAuthManager(application, binaryManager)
    val workspaceManager = WorkspaceManager(binaryManager)
    private val shellRunner = LocalShellRunner(binaryManager)
    private val acpClient = AcpClient(binaryManager, this)

    private val archive = ConversationArchive(application.filesDir)
    private val restoredConversations = archive.read()
    private val _uiState = MutableStateFlow(MainUiState(
        conversations = restoredConversations,
        activeConversationId = restoredConversations.firstOrNull()?.id,
        messages = restoredConversations.firstOrNull()?.messages.orEmpty(),
    ))
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()
    val oauthState: StateFlow<OAuthLoginState> = authManager.oauthState

    private val taskStatusStore = TaskStatusStore(application)
    val taskStatus = taskStatusStore.state
    @Volatile private var activePocketTaskId: String? = null
    private var creatingChat = false
    private var latestChangeTaskId: String? = null
    private var activeSessionId: String? = null
    private var activeAssistantMsgId: String? = null

    init {
        val platform = runCatching { binaryManager.detectPlatform() }.getOrElse { "unsupported" }
        val installed = binaryManager.isInstalled()
        val cachedVer = binaryManager.getCachedVersion()
        val defaultWs = workspaceManager.defaultWorkspace
        val restoredPath = application.getSharedPreferences("agy_ui_prefs", Context.MODE_PRIVATE)
            .getString("last_workspace_path", null) ?: restoredConversations.firstOrNull()?.workspacePath
        val startWs = workspaceManager.listWorkspaces()
            .firstOrNull { it.path == restoredPath }?.let { File(it.path) } ?: defaultWs
        val savedTheme = runCatching {
            val raw = getApplication<Application>()
                .getSharedPreferences("agy_ui_prefs", Context.MODE_PRIVATE)
                .getString("theme_mode", ThemeMode.SYSTEM.name)
            ThemeMode.valueOf(raw ?: ThemeMode.SYSTEM.name)
        }.getOrDefault(ThemeMode.SYSTEM)

        _uiState.update {
            it.copy(
                platformLabel = platform,
                themeMode = savedTheme,
                isBinaryInstalled = installed,
                installedVersion = cachedVer,
                isRealBashReady = binaryManager.isRealBashInstalled(),
                isBusyboxReady = binaryManager.isBusyboxInstalled(),
                activeWorkspacePath = startWs.absolutePath,
                activeWorkspaceName = startWs.name,
                showSetup = !installed || authManager.getSavedAuthMode() == null,
            )
        }

        refreshWorkspaceData()

        viewModelScope.launch(Dispatchers.IO) {
            _uiState.map { state ->
                state.conversations.mapNotNull { conversation ->
                    val messages = conversation.messages
                        .filter { it.content.isNotBlank() && !it.isStreaming }
                        .map { ChatMessage(id = it.id, role = it.role, content = it.content, isError = it.isError) }
                    conversation.copy(acpSessionId = null, messages = messages,
                        updatedAtMs = 0L).takeIf { messages.isNotEmpty() }
                }
            }.distinctUntilChanged().collect { snapshot ->
                try {
                    archive.write(snapshot)
                } catch (e: java.io.IOException) {
                    android.util.Log.w("ConversationArchive", "Unable to save conversation history", e)
                }
            }
        }

        viewModelScope.launch {
            authManager.oauthState.collect { st ->
                if (st is OAuthLoginState.Success) {
                    connectAcp(useSavedApiKey = false)
                }
            }
        }

        // Background provision GNU Bash 5.2 + BusyBox even for existing installs
        viewModelScope.launch {
            val bashOk = binaryManager.ensureBashInstalled()
            val bbOk = binaryManager.ensureBusyboxInstalled()
            _uiState.update {
                it.copy(
                    isRealBashReady = bashOk && binaryManager.isRealBashInstalled(),
                    isBusyboxReady = bbOk && binaryManager.isBusyboxInstalled(),
                )
            }
        }

        if (installed) {
            viewModelScope.launch {
                val ver = binaryManager.queryBinaryVersion()
                if (!ver.isNullOrBlank()) {
                    _uiState.update { it.copy(installedVersion = ver) }
                }
                if (authManager.getSavedAuthMode() != null) {
                    connectAcp(useSavedApiKey = authManager.getSavedAuthMode() == "api_key")
                }
            }
        }
    }

    private fun currentWorkspaceDir(): File {
        val path = _uiState.value.activeWorkspacePath
        return if (path.isNotBlank()) File(path).apply { mkdirs() } else workspaceManager.defaultWorkspace
    }

    fun refreshWorkspaceData() {
        viewModelScope.launch(Dispatchers.IO) {
            val wsDir = currentWorkspaceDir()
            val workspaces = workspaceManager.listWorkspaces()
            val files = workspaceManager.listFilesTree(wsDir)
            val skills = workspaceManager.listSkills(wsDir)
            val agents = workspaceManager.listAgents(wsDir)
            val rules = workspaceManager.listRulesAndConfigs(wsDir)
            _uiState.update {
                if (it.activeWorkspacePath != wsDir.absolutePath) return@update it
                it.copy(
                    workspaces = workspaces,
                    workspaceFiles = files,
                    skills = skills,
                    agents = agents,
                    rulesAndConfigs = rules,
                )
            }
        }
    }

    // ---- Binary & Auth ----

    fun installOrUpdateBinary() {
        viewModelScope.launch {
            acpClient.stop()
            activeSessionId = null
            _uiState.update {
                it.copy(
                    installError = null,
                    showSetup = true,
                    installProgress = InstallProgress.FetchingManifest(it.platformLabel),
                )
            }
            try {
                val version = binaryManager.downloadAndInstall { progress ->
                    _uiState.update { it.copy(installProgress = progress) }
                }
                binaryManager.ensureBusyboxInstalled()
                _uiState.update {
                    it.copy(
                        isBinaryInstalled = true,
                        installedVersion = version,
                        isRealBashReady = binaryManager.isRealBashInstalled(),
                        isBusyboxReady = binaryManager.isBusyboxInstalled(),
                        installProgress = null,
                        installError = null,
                    )
                }
                if (authManager.getSavedAuthMode() != null) {
                    connectAcp(useSavedApiKey = authManager.getSavedAuthMode() == "api_key")
                }
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        installProgress = null,
                        installError = t.message ?: "下载安装失败，请检查网络连接",
                    )
                }
            }
        }
    }

    fun startOAuthLogin() {
        _uiState.update { it.copy(authError = null) }
        authManager.startOAuthLogin(viewModelScope)
    }

    fun submitOAuthCode(codeOrUrl: String) {
        viewModelScope.launch { authManager.submitOAuthCode(codeOrUrl) }
    }

    fun submitApiKey(apiKey: String) {
        authManager.saveApiKey(apiKey)
        connectAcp(useSavedApiKey = true)
    }

    fun connectExistingAuth() {
        authManager.markOAuthConfigured()
        connectAcp(useSavedApiKey = false)
    }

    fun openSetupForAuth() {
        acpClient.stop()
        activeSessionId = null
        authManager.cancelOAuthLogin()
        _uiState.update {
            it.copy(showSetup = true, authError = null, connectionState = ConnectionState.Idle)
        }
    }

    fun setShowSettings(show: Boolean) {
        _uiState.update { it.copy(showSettings = show) }
    }

    fun setThemeMode(mode: ThemeMode) {
        getApplication<Application>()
            .getSharedPreferences("agy_ui_prefs", Context.MODE_PRIVATE)
            .edit()
            .putString("theme_mode", mode.name)
            .apply()
        _uiState.update { it.copy(themeMode = mode) }
    }

    fun cycleThemeMode() {
        val next = when (_uiState.value.themeMode) {
            ThemeMode.LIGHT -> ThemeMode.DARK
            ThemeMode.DARK -> ThemeMode.LIGHT
            ThemeMode.SYSTEM -> ThemeMode.DARK
        }
        setThemeMode(next)
    }

    fun reconnect() {
        connectAcp(useSavedApiKey = authManager.getSavedAuthMode() == "api_key")
    }

    private fun connectAcp(useSavedApiKey: Boolean) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(connectionState = ConnectionState.Connecting, authError = null)
            }
            try {
                val apiKey = if (useSavedApiKey) authManager.getSavedApiKey() else null
                revokePreview()
                val init = acpClient.startAndInitialize(geminiApiKey = apiKey)
                _uiState.update {
                    it.copy(
                        installedVersion = init.agentVersion,
                        isRealBashReady = binaryManager.isRealBashInstalled(),
                        isBusyboxReady = binaryManager.isBusyboxInstalled(),
                    )
                }

                if (!apiKey.isNullOrBlank()) {
                    acpClient.authenticate("gemini-api-key")
                }

                val sessionWorkspace = currentWorkspaceDir()
                val session = acpClient.newSession(sessionWorkspace)
                activeSessionId = session.sessionId
                AgyEngineService.start(
                    getApplication(),
                    "Antigravity v${init.agentVersion} 运行中 · ${currentWorkspaceDir().name}",
                )
                val initialConv = ConversationRecord(
                    acpSessionId = session.sessionId,
                    workspacePath = sessionWorkspace.absolutePath,
                    title = "新对话",
                )
                _uiState.update { state ->
                    val archived = state.conversations.filter { it.messages.isNotEmpty() }
                        .map { it.copy(acpSessionId = null) }
                    val selected = archived.firstOrNull { it.id == state.activeConversationId }
                    val list = listOf(initialConv) + archived
                    activeSessionId = if (selected == null) session.sessionId else null
                    state.copy(
                        showSetup = false,
                        connectionState = ConnectionState.Ready(
                            agentVersion = init.agentVersion,
                            sessionId = session.sessionId,
                        ),
                        conversations = list,
                        activeConversationId = selected?.id ?: initialConv.id,
                        messages = selected?.messages.orEmpty(),
                        models = session.models,
                        currentModelId = session.currentModelId,
                        modes = session.modes,
                        currentModeId = session.currentModeId,
                    )
                }
                refreshWorkspaceData()
            } catch (e: AcpException) {
                _uiState.update {
                    it.copy(
                        authError = "连接或认证失败：${e.message}",
                        connectionState = ConnectionState.Error(e.message),
                    )
                }
            } catch (t: Throwable) {
                val msg = t.message ?: "启动 ACP 引擎失败"
                _uiState.update {
                    it.copy(authError = msg, connectionState = ConnectionState.Error(msg))
                }
            }
        }
    }

    // ---- Workspaces & Files & Customizations ----

    fun selectWorkspace(path: String) {
        if (_uiState.value.isStreaming || _uiState.value.connectionState is ConnectionState.Connecting) return
        val dir = File(path)
        if (!dir.exists() || !dir.isDirectory) return
        if (workspaceManager.listWorkspaces().none { it.path == dir.absolutePath }) return
        getApplication<Application>().getSharedPreferences("agy_ui_prefs", Context.MODE_PRIVATE)
            .edit().putString("last_workspace_path", dir.absolutePath).apply()
        revokePreview()
        activeSessionId = null
        _uiState.update {
            it.copy(
                connectionState = ConnectionState.Connecting,
                activeWorkspacePath = dir.absolutePath,
                activeWorkspaceName = dir.name,
                openFilePath = null,
                openFileName = null,
                openFileContent = "",
                openFileDirty = false,
            )
        }
        refreshWorkspaceData()
        newChat()
    }

    fun createWorkspace(name: String) {
        viewModelScope.launch {
            val ws = withContext(Dispatchers.IO) { workspaceManager.createWorkspace(name) }
            selectWorkspace(ws.path)
        }
    }

    fun selectWorkbenchTab(tab: WorkbenchTab) {
        _uiState.update {
            it.copy(
                activeWorkbenchTab = tab,
                openFilePath = if (tab == WorkbenchTab.TERMINAL || tab == WorkbenchTab.ACTIVITY) null else it.openFilePath,
            )
        }
        refreshWorkspaceData()
    }

    fun openFile(path: String, displayName: String) {
        viewModelScope.launch {
            val text = withContext(Dispatchers.IO) { workspaceManager.readFileText(path) }
            _uiState.update {
                it.copy(
                    openFilePath = path,
                    openFileName = displayName,
                    openFileContent = text,
                    openFileDirty = false,
                )
            }
        }
    }

    fun editOpenFileContent(newContent: String) {
        _uiState.update { it.copy(openFileContent = newContent, openFileDirty = true) }
    }

    fun saveOpenFile() {
        val path = _uiState.value.openFilePath ?: return
        val content = _uiState.value.openFileContent
        viewModelScope.launch {
            withContext(Dispatchers.IO) { workspaceManager.writeFileText(path, content) }
            _uiState.update { it.copy(openFileDirty = false) }
            refreshWorkspaceData()
        }
    }

    fun closeOpenFile() {
        _uiState.update {
            it.copy(openFilePath = null, openFileName = null, openFileContent = "", openFileDirty = false)
        }
    }

    fun createFile(relativePath: String, isDirectory: Boolean) {
        viewModelScope.launch {
            val created = withContext(Dispatchers.IO) {
                workspaceManager.createNewFile(currentWorkspaceDir(), relativePath, isDirectory)
            }
            refreshWorkspaceData()
            if (!isDirectory) {
                openFile(created.absolutePath, relativePath)
            }
        }
    }

    fun deleteFile(path: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { workspaceManager.deletePath(path) }
            if (_uiState.value.openFilePath == path) closeOpenFile()
            refreshWorkspaceData()
        }
    }

    fun createSkill(name: String, description: String) {
        viewModelScope.launch {
            val entry = withContext(Dispatchers.IO) { workspaceManager.createSkill(name, description) }
            refreshWorkspaceData()
            openFile(entry.filePath, entry.name)
        }
    }

    fun createAgent(name: String, description: String) {
        viewModelScope.launch {
            val entry = withContext(Dispatchers.IO) { workspaceManager.createAgent(name, description) }
            refreshWorkspaceData()
            openFile(entry.filePath, entry.name)
        }
    }

    // ---- Integrated Bash Terminal ----

    fun runTerminalCommand(command: String) {
        if (_uiState.value.isRunningTerminal) return
        _uiState.update { it.copy(isRunningTerminal = true) }
        viewModelScope.launch {
            try {
                val res = shellRunner.runCommand(command, currentWorkspaceDir())
                _uiState.update {
                    it.copy(
                        terminalHistory = (it.terminalHistory + TerminalLine(
                            command = res.command,
                            output = res.output,
                            exitCode = res.exitCode,
                        )).takeLast(60),
                        isRunningTerminal = false,
                        isRealBashReady = binaryManager.isRealBashInstalled(),
                    )
                }
                refreshWorkspaceData()
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        terminalHistory = it.terminalHistory + TerminalLine(
                            command = command,
                            output = t.message ?: "Command failed",
                            exitCode = -1,
                        ),
                        isRunningTerminal = false,
                    )
                }
            }
        }
    }

    fun clearTerminal() {
        _uiState.update { it.copy(terminalHistory = emptyList()) }
    }

    // ---- Chat & ACP ----

    fun sendMessage(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return

        when (trimmed.lowercase()) {
            "/new", "/clear" -> {
                newChat()
                return
            }
            "/settings", "/config" -> {
                setShowSettings(true)
                return
            }
        }

        val sessionId = activeSessionId ?: run {
            if (_uiState.value.messages.isNotEmpty()) {
                val notice = "\u8fd9\u662f\u5df2\u4fdd\u5b58\u7684\u5386\u53f2\u5bf9\u8bdd\u3002\u8bf7\u65b0\u5efa\u5bf9\u8bdd\u4ee5\u7ee7\u7eed\u3002"
                _uiState.update { state ->
                    if (state.messages.lastOrNull()?.content == notice) state
                    else state.copy(messages = state.messages + ChatMessage(role = MessageRole.ASSISTANT, content = notice, isError = true))
                }
            }
            return
        }
        if (_uiState.value.isStreaming) return

        val userMsg = ChatMessage(role = MessageRole.USER, content = trimmed)
        val assistantMsg = ChatMessage(role = MessageRole.ASSISTANT, isStreaming = true)
        activeAssistantMsgId = assistantMsg.id

        _uiState.update { state ->
            val newMessages = state.messages + userMsg + assistantMsg
            val autoTitle = trimmed.replace("\n", " ").take(28)
            val updatedConvs = state.conversations.map { conv ->
                if (conv.id == state.activeConversationId) {
                    conv.copy(
                        title = if (conv.title == "新对话" || conv.title == "New Conversation") autoTitle else conv.title,
                        messages = newMessages,
                        updatedAtMs = System.currentTimeMillis(),
                    )
                } else conv
            }
            state.copy(
                messages = newMessages,
                conversations = updatedConvs,
                planSteps = emptyList(),
                isStreaming = true,
            )
        }

        val workDir = currentWorkspaceDir()
        val taskId = taskStatusStore.start(_uiState.value.activeConversationId)
        activePocketTaskId = taskId
        latestChangeTaskId = taskId
        _uiState.update { it.copy(projectChanges = null, changesWorkspacePath = null) }
        viewModelScope.launch {
            var before: ProjectSnapshot? = null
            try {
                before = withContext(Dispatchers.IO) { runCatching { ProjectChanges.snapshot(workDir) }.getOrNull() }
                if (activePocketTaskId != taskId) return@launch
                val stopReason = acpClient.sendPrompt(sessionId, trimmed)
                if (activePocketTaskId == taskId) {
                    when (stopReason.lowercase()) {
                        "cancelled", "canceled" -> {
                            taskStatusStore.interrupt(taskId)
                            activePocketTaskId = null
                            finishStreaming(error = "任务已中断")
                        }
                        "refusal", "max_tokens", "max_turn_requests" -> finishStreaming(error = "任务未完成")
                        else -> finishStreaming(error = null)
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                if (activePocketTaskId == taskId) {
                    taskStatusStore.interrupt(taskId)
                    activePocketTaskId = null
                    finishStreaming(error = "请求已中断")
                }
                throw e
            } catch (t: Throwable) {
                if (activePocketTaskId == taskId) finishStreaming(error = t.message ?: "请求中断")
            } finally {
                val snapshot = before
                if (snapshot != null && latestChangeTaskId == taskId) {
                    val changes = withContext(Dispatchers.IO) {
                        runCatching { ProjectChanges.compare(snapshot, ProjectChanges.snapshot(workDir)) }.getOrNull()
                    }
                    if (latestChangeTaskId == taskId) {
                        _uiState.update { it.copy(projectChanges = changes, changesWorkspacePath = workDir.absolutePath) }
                    }
                }
                refreshWorkspaceData()
            }
        }
    }

    fun stopStreaming() {
        val sessionId = activeSessionId ?: return
        viewModelScope.launch {
            val taskId = activePocketTaskId ?: return@launch
            taskStatusStore.interrupt(taskId)
            activePocketTaskId = null
            runCatching { acpClient.cancelTurn(sessionId) }
            finishStreaming(error = "已停止")
        }
    }

    fun newChat() = createChat(enablePreview = false)

    fun newPreviewChat() = createChat(enablePreview = true)

    private fun revokePreview() {
        _uiState.value.previewRegistration?.close()
        _uiState.update { it.copy(previewRegistration = null) }
    }

    private fun createChat(enablePreview: Boolean) {
        if (_uiState.value.isStreaming || creatingChat) return
        creatingChat = true
        viewModelScope.launch {
            var prepared: PreviewMcpBridge.Registration? = null
            try {
                val sessionWorkspace = currentWorkspaceDir()
                if (enablePreview) {
                    prepared = withContext(Dispatchers.IO) {
                        PreviewMcpBridge.prepare(getApplication(), sessionWorkspace.absolutePath, enabled = true)
                    }
                    if (prepared == null) {
                        _uiState.update { it.copy(previewNotice = "先在设置中启用本机 Python，再开启网页检查会话。") }
                        return@launch
                    }
                }
                val servers = prepared?.let { listOf(it.toAcpStdioServer()) }.orEmpty()
                val session = acpClient.newSession(sessionWorkspace, servers)
                revokePreview()
                activeSessionId = session.sessionId
                val newConv = ConversationRecord(
                    acpSessionId = session.sessionId,
                    workspacePath = sessionWorkspace.absolutePath,
                    title = "新对话",
                )
                _uiState.update { state ->
                    val cleaned = state.conversations.filterNot { it.messages.isEmpty() }
                    state.copy(
                        previewRegistration = prepared,
                        previewNotice = if (enablePreview) "检查会话已开启；请在预览里只授权要检查的这一页。" else null,
                        conversations = listOf(newConv) + cleaned,
                        activeConversationId = newConv.id,
                        messages = emptyList(),
                        planSteps = emptyList(),
                        pendingPermission = null,
                        connectionState = ConnectionState.Ready(
                            agentVersion = state.installedVersion ?: "",
                            sessionId = session.sessionId,
                        ),
                        models = session.models.ifEmpty { state.models },
                        currentModelId = session.currentModelId ?: state.currentModelId,
                        modes = session.modes.ifEmpty { state.modes },
                        currentModeId = session.currentModeId ?: state.currentModeId,
                    )
                }
                prepared = null // The active session now owns this capability.
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (t: Throwable) {
                _uiState.update {
                    if (enablePreview) it.copy(previewNotice = "暂时无法开启网页检查会话。仍可手动预览。")
                    else it.copy(connectionState = ConnectionState.Error(t.message ?: "创建新会话失败"))
                }
            } finally {
                prepared?.close()
                creatingChat = false
            }
        }
    }

    fun selectConversation(convId: String) {
        if (_uiState.value.isStreaming) return
        val target = _uiState.value.conversations.firstOrNull { it.id == convId } ?: return
        if (_uiState.value.activeConversationId != convId) revokePreview()
        val workspace = target.workspacePath?.let { path ->
            _uiState.value.workspaces.firstOrNull { it.path == path }?.let { File(it.path) }
        }
        activeSessionId = target.acpSessionId.takeIf { workspace != null || target.workspacePath == null }
        _uiState.update {
            it.copy(
                activeConversationId = target.id,
                messages = target.messages,
                activeWorkspacePath = workspace?.absolutePath ?: it.activeWorkspacePath,
                activeWorkspaceName = workspace?.name ?: it.activeWorkspaceName,
                openFilePath = if (workspace != null && workspace.absolutePath != it.activeWorkspacePath) null else it.openFilePath,
                planSteps = emptyList(),
                pendingPermission = null,
            )
        }
        if (workspace != null) refreshWorkspaceData()
    }

    fun deleteConversation(convId: String) {
        if (_uiState.value.isStreaming) return
        val state = _uiState.value
        if (state.conversations.none { it.id == convId && it.messages.isNotEmpty() }) return
        val remaining = state.conversations.filterNot { it.id == convId }
        if (remaining.isEmpty()) {
            activeSessionId = null
            _uiState.update { it.copy(conversations = emptyList(), activeConversationId = null, messages = emptyList()) }
            newChat()
        } else if (state.activeConversationId == convId) {
            _uiState.update { it.copy(conversations = remaining) }
            selectConversation(remaining.first().id)
        } else {
            _uiState.update { it.copy(conversations = remaining) }
        }
    }

    fun selectModel(modelId: String) {
        val sessionId = activeSessionId ?: return
        viewModelScope.launch {
            if (acpClient.setModel(sessionId, modelId)) {
                _uiState.update { it.copy(currentModelId = modelId) }
            }
        }
    }

    fun selectMode(modeId: String) {
        val sessionId = activeSessionId ?: return
        viewModelScope.launch {
            if (acpClient.setMode(sessionId, modeId)) {
                _uiState.update { it.copy(currentModeId = modeId) }
            }
        }
    }

    fun resolvePermission(requestId: Long, optionId: String?) {
        if (_uiState.value.pendingPermission?.requestId != requestId) return
        taskStatusStore.resume(activePocketTaskId)
        _uiState.update { it.copy(pendingPermission = null) }
        acpClient.resolvePermission(requestId, optionId)
    }

    private fun updateActiveMessages(transform: (List<ChatMessage>) -> List<ChatMessage>) {
        _uiState.update { state ->
            val updated = transform(state.messages)
            val convs = state.conversations.map { conv ->
                if (conv.id == state.activeConversationId) {
                    conv.copy(messages = updated, updatedAtMs = System.currentTimeMillis())
                } else conv
            }
            state.copy(messages = updated, conversations = convs)
        }
    }

    private fun finishStreaming(error: String?) {
        taskStatusStore.complete(activePocketTaskId, error != null)
        activePocketTaskId = null
        val targetId = activeAssistantMsgId
        activeAssistantMsgId = null
        _uiState.update { state ->
            val updated = state.messages.map { msg ->
                if (msg.id == targetId) {
                    val now = System.currentTimeMillis()
                    val dur = msg.thinkingDurationSec ?: msg.thinkingStartedAtMs?.let {
                        ((now - it) / 1000L).toInt().coerceAtLeast(1)
                    }
                    msg.copy(
                        isStreaming = false,
                        isThinking = false,
                        thinkingDurationSec = dur,
                        content = if (!error.isNullOrBlank() && msg.content.isBlank()) "错误：$error" else msg.content,
                        isError = !error.isNullOrBlank() && msg.content.isBlank(),
                    )
                } else msg
            }
            val convs = state.conversations.map { conv ->
                if (conv.id == state.activeConversationId) conv.copy(messages = updated) else conv
            }
            state.copy(messages = updated, conversations = convs, isStreaming = false, pendingPermission = null)
        }
    }

    // ---- AcpEventListener ----

    override fun onThoughtChunk(text: String) {
        val targetId = activeAssistantMsgId ?: return
        updateActiveMessages { list ->
            list.map { msg ->
                if (msg.id == targetId) {
                    msg.copy(
                        thinking = msg.thinking + text,
                        isThinking = true,
                        thinkingStartedAtMs = msg.thinkingStartedAtMs ?: System.currentTimeMillis(),
                    )
                } else msg
            }
        }
    }

    override fun onMessageChunk(text: String) {
        val targetId = activeAssistantMsgId ?: return
        updateActiveMessages { list ->
            list.map { msg ->
                if (msg.id == targetId) {
                    val finishedDur = if (msg.isThinking && msg.thinkingStartedAtMs != null) {
                        ((System.currentTimeMillis() - msg.thinkingStartedAtMs) / 1000L).toInt().coerceAtLeast(1)
                    } else msg.thinkingDurationSec
                    msg.copy(
                        content = msg.content + text,
                        isThinking = false,
                        thinkingDurationSec = finishedDur,
                    )
                } else msg
            }
        }
    }

    override fun onToolCall(toolCall: ToolCallItem) {
        val targetId = activeAssistantMsgId ?: return
        updateActiveMessages { list ->
            list.map { msg ->
                if (msg.id == targetId) {
                    val existing = msg.toolCalls.filterNot { it.id == toolCall.id }
                    msg.copy(toolCalls = existing + toolCall)
                } else msg
            }
        }
    }

    override fun onToolCallUpdate(toolCallId: String, status: String?, title: String?) {
        val targetId = activeAssistantMsgId ?: return
        updateActiveMessages { list ->
            list.map { msg ->
                if (msg.id == targetId) {
                    msg.copy(
                        toolCalls = msg.toolCalls.map { tc ->
                            if (tc.id == toolCallId) {
                                tc.copy(status = status ?: tc.status, title = title ?: tc.title)
                            } else tc
                        }
                    )
                } else msg
            }
        }
        if (status?.contains("complete", true) == true) {
            refreshWorkspaceData()
        }
    }

    override fun onSessionTitleUpdated(title: String) {
        _uiState.update { state ->
            state.copy(
                conversations = state.conversations.map { conv ->
                    if (conv.id == state.activeConversationId) conv.copy(title = title) else conv
                }
            )
        }
    }

    override fun onSlashCommandsAvailable(commands: List<SlashCommandInfo>) {
        _uiState.update { it.copy(slashCommands = commands) }
    }

    override fun onPlanUpdated(steps: List<PlanStepItem>) {
        _uiState.update { it.copy(planSteps = steps) }
    }

    override fun onModelsAvailable(models: List<AcpModelInfo>, currentModelId: String?) {
        _uiState.update { it.copy(models = models, currentModelId = currentModelId ?: it.currentModelId) }
    }

    override fun onModesAvailable(modes: List<AcpModeInfo>, currentModeId: String?) {
        _uiState.update { it.copy(modes = modes, currentModeId = currentModeId ?: it.currentModeId) }
    }

    override fun onCurrentModeChanged(modeId: String) {
        _uiState.update { it.copy(currentModeId = modeId) }
    }

    override fun onPermissionRequested(permission: PendingPermission) {
        taskStatusStore.waiting(activePocketTaskId)
        _uiState.update { it.copy(pendingPermission = permission) }
    }

    override fun onStderrLine(line: String) {
        if (line.isBlank()) return
        _uiState.update { state ->
            state.copy(stderrLogs = (state.stderrLogs + line).takeLast(50))
        }
    }

    override fun onDisconnected(reason: String) {
        if (_uiState.value.isStreaming) {
            taskStatusStore.interrupt(activePocketTaskId)
            activePocketTaskId = null
            finishStreaming(error = reason)
        }
        _uiState.update { state ->
            if (!state.showSetup && state.connectionState is ConnectionState.Ready) {
                state.copy(connectionState = ConnectionState.Error(reason))
            } else state
        }
    }

    override fun onCleared() {
        revokePreview()
        taskStatusStore.interrupt(activePocketTaskId)
        activePocketTaskId = null
        authManager.cancelOAuthLogin()
        acpClient.shutdown()
        AgyEngineService.stop(getApplication())
        super.onCleared()
    }
}
