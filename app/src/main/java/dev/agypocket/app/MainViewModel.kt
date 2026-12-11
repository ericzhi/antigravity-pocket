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
import dev.agypocket.app.taskstatus.TaskResultLedger
import dev.agypocket.app.taskstatus.TaskResultMetadata
import dev.agypocket.app.workspace.ProjectChanges
import dev.agypocket.app.workspace.WorkspaceTextUpdates
import dev.agypocket.app.workspace.ProjectChangeSet
import dev.agypocket.app.workspace.ProjectSnapshot
import dev.agypocket.app.ui.theme.ThemeMode
import dev.agypocket.app.ui.preview.PreviewMcpBridge
import dev.agypocket.app.workspace.CustomizationEntry
import dev.agypocket.app.workspace.FileEntry
import dev.agypocket.app.workspace.WorkspaceManager
import dev.agypocket.app.workspace.WorkspaceProject
import dev.agypocket.app.workspace.ProjectVisibilityStore
import dev.agypocket.app.workspace.PrivateProjectDeletion
import dev.agypocket.app.workspace.VisibleWorkspaceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
    val hiddenWorkspaces: List<WorkspaceProject> = emptyList(),
    val historyNotice: String? = null,
    val chatLibraryNotice: String? = null,
    val chatLibraryBusy: Boolean = false,
    val privateProjectBusy: Boolean = false,
    val restoringChat: Boolean = false,
    val chatCanSend: Boolean = false,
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
    val openFileBaseSha256: String? = null,
    val editorSaving: Boolean = false,
    val editorNotice: String? = null,
    val skills: List<CustomizationEntry> = emptyList(),
    val agents: List<CustomizationEntry> = emptyList(),
    val rulesAndConfigs: List<CustomizationEntry> = emptyList(),
    val terminalHistory: List<TerminalLine> = emptyList(),
    val isRunningTerminal: Boolean = false,
    val stderrLogs: List<String> = emptyList(),
    val projectChanges: ProjectChangeSet? = null,
    val changesWorkspacePath: String? = null,
    val changesConversationId: String? = null,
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
    private val projects = ProjectVisibilityStore(application)
    private val visibleWorkspaceProjects = VisibleWorkspaceManager(application)
    private val privateProjectDeletion by lazy { PrivateProjectDeletion(workspaceManager.workspacesRoot) }
    private val shellRunner = LocalShellRunner(binaryManager)
    private val acpClient = AcpClient(binaryManager, this)

    private val archive = ConversationArchive(application.filesDir)
    private val archiveMutex = Mutex()
    private val restoredConversations = archive.read()
    private val _uiState = MutableStateFlow(MainUiState(
        conversations = restoredConversations,
        activeConversationId = restoredConversations.firstOrNull { !it.archived }?.id,
        messages = restoredConversations.firstOrNull { !it.archived }?.messages.orEmpty(),
        chatLibraryNotice = if (archive.isReadable) null else "无法读取已有对话记录。原文件已保留，本次不会覆盖。"
    ))
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()
    val oauthState: StateFlow<OAuthLoginState> = authManager.oauthState

    private val taskStatusStore = TaskStatusStore(application)
    private val taskResultLedger = TaskResultLedger(application.filesDir)
    val taskStatus = taskStatusStore.state
    @Volatile private var activePocketTaskId: String? = null
    private var creatingChat = false
    private var latestChangeTaskId: String? = null
    @Volatile private var activeSessionId: String? = null
    private var activeAssistantMsgId: String? = null

    init {
        val platform = runCatching { binaryManager.detectPlatform() }.getOrElse { "unsupported" }
        val installed = binaryManager.isInstalled()
        val cachedVer = binaryManager.getCachedVersion()
        val defaultWs = workspaceManager.defaultWorkspace
        val restoredPath = application.getSharedPreferences("agy_ui_prefs", Context.MODE_PRIVATE)
            .getString("last_workspace_path", null) ?: restoredConversations.firstOrNull { !it.archived }?.workspacePath
        val startWs = workspaceManager.listWorkspaces()
            .firstOrNull { it.path == restoredPath && !projects.isHidden(it.path) }?.let { File(it.path) } ?: defaultWs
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
            _uiState.map { persistentChatRows(it.conversations) }.distinctUntilChanged().collect {
                if (!archive.isReadable) return@collect
                try {
                    // Re-read the current snapshot under the same lock as row mutations.
                    // A queued observer can never resurrect a chat just deleted.
                    archiveMutex.withLock { archive.write(persistentChatRows(_uiState.value.conversations)) }
                } catch (e: java.io.IOException) {
                    android.util.Log.w("ConversationArchive", "Unable to save conversation history", e)
                    _uiState.update { it.copy(chatLibraryNotice = "对话记录暂未保存，请稍后重试。") }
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
                    workspaces = workspaces.filterNot { projects.isHidden(it.path) },
                    hiddenWorkspaces = workspaces.filter { projects.isHidden(it.path) },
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
        if (_uiState.value.chatLibraryBusy || _uiState.value.privateProjectBusy) return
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
                try {
                    dev.agypocket.app.binary.LocalPythonRuntime(getApplication<Application>()).refreshInstalledIntegration()
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    android.util.Log.w("LocalPythonRuntime", "Unable to refresh optional Python integration", e)
                }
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
                        .toList()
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
                        chatCanSend = selected == null,
                        historyNotice = null,
                        messages = selected?.messages.orEmpty(),
                        models = session.models,
                        currentModelId = session.currentModelId,
                        modes = session.modes,
                        currentModeId = session.currentModeId,
                    )
                }
                refreshWorkspaceData()
                _uiState.value.activeConversationId?.takeIf { it != initialConv.id }?.let(::selectConversation)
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
        if (_uiState.value.editorSaving || _uiState.value.openFileDirty) {
            _uiState.update { it.copy(editorNotice = "先保存或明确放弃当前草稿，再切换项目。") }
            return
        }
        if (_uiState.value.isStreaming || _uiState.value.restoringChat || creatingChat || _uiState.value.chatLibraryBusy || _uiState.value.privateProjectBusy || _uiState.value.connectionState is ConnectionState.Connecting) return
        val dir = File(path)
        if (!dir.exists() || !dir.isDirectory) return
        if (projects.isHidden(dir.absolutePath) || workspaceManager.listWorkspaces().none { it.path == dir.absolutePath }) return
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

    fun openImportedWorkspace(path: String) {
        if (_uiState.value.privateProjectBusy) return
        if (projects.isHidden(path) && !projects.restore(path)) return
        selectWorkspace(path)
        refreshWorkspaceData()
    }

    fun removeWorkspace(path: String) {
        val state = _uiState.value
        if (state.privateProjectBusy || state.isStreaming || state.isRunningTerminal || creatingChat || state.restoringChat ||
            state.openFileDirty || state.connectionState is ConnectionState.Connecting || !projects.hide(path)) return
        if (File(path).absolutePath == state.activeWorkspacePath) {
            selectWorkspace(workspaceManager.defaultWorkspace.absolutePath)
        } else refreshWorkspaceData()
    }

    fun restoreWorkspace(path: String) {
        if (_uiState.value.privateProjectBusy) return
        if (!projects.restore(path)) return
        refreshWorkspaceData()
    }

    /** Inspect without deleting; only an explicit, reviewed Plan can be submitted. */
    suspend fun planPrivateProjectDeletion(path: String): PrivateProjectDeletion.Plan =
        withContext(Dispatchers.Main.immediate) {
            checkPrivateProjectDeletionEligibility(path)
            visibleWorkspaceProjects.withUnlinkedPrivateProject(path) {
                privateProjectDeletion.plan(path, currentRegisteredPrivateTarget(path))
            }
        }

    /** Build an isolated ZIP for CreateDocument. The caller must dispose of it after copying. */
    suspend fun stagePrivateProjectExport(plan: PrivateProjectDeletion.Plan): File =
        withContext(Dispatchers.Main.immediate) {
            checkPrivateProjectDeletionEligibility(plan.projectPath)
            _uiState.update { it.copy(privateProjectBusy = true) }
            var staged: File? = null
            var returned = false
            try {
                val file = visibleWorkspaceProjects.withUnlinkedPrivateProject(plan.projectPath) {
                    val temp = File.createTempFile("pocket-project-", ".zip", getApplication<Application>().cacheDir)
                    staged = temp
                    temp.outputStream().buffered().use { out ->
                        privateProjectDeletion.writeZip(plan, currentRegisteredPrivateTarget(plan.projectPath), out)
                    }
                    temp
                }
                returned = true
                file
            } finally {
                if (!returned) staged?.let { runCatching { it.delete() } }
                _uiState.update { it.copy(privateProjectBusy = false) }
            }
        }


    /** Never touches the SAF directory or removes chats that referenced the workspace. */
    suspend fun deletePrivateProject(plan: PrivateProjectDeletion.Plan): String =
        withContext(Dispatchers.Main.immediate) {
            checkPrivateProjectDeletionEligibility(plan.projectPath)
            _uiState.update { it.copy(privateProjectBusy = true) }
            try {
                when (val result = visibleWorkspaceProjects.withUnlinkedPrivateProject(plan.projectPath) {
                    privateProjectDeletion.delete(plan, currentRegisteredPrivateTarget(plan.projectPath))
                }) {
                    PrivateProjectDeletion.Result.Deleted -> {
                        refreshWorkspaceData()
                        "已删除本机项目。对话和系统文档未改动。"
                    }
                    is PrivateProjectDeletion.Result.Rejected -> throw IllegalStateException(result.reason)
                    is PrivateProjectDeletion.Result.Quarantined -> {
                        refreshWorkspaceData()
                        "项目已移出列表，但未完全删除；剩余内容已保留在本机隔离区。"
                    }
                }
            } finally {
                _uiState.update { it.copy(privateProjectBusy = false) }
            }
        }

    private fun checkPrivateProjectDeletionEligibility(path: String) {
        val state = _uiState.value
        check(!state.privateProjectBusy && !state.chatLibraryBusy && !state.isStreaming &&
            !state.isRunningTerminal && !state.restoringChat && !creatingChat && !state.openFileDirty &&
            state.pendingPermission == null && state.connectionState !is ConnectionState.Connecting
        ) { "请先结束当前任务或保存编辑，再删除项目。" }
        require(state.workspaces.any { it.path == path }) { "只能删除列表中可见的本机项目。" }
        require(path != state.activeWorkspacePath) { "请先切换到另一个项目，再删除这个项目。" }
        require(!File(path).name.equals("default", ignoreCase = true)) { "不能删除默认项目。" }
    }

    private fun currentRegisteredPrivateTarget(path: String): Set<String> {
        val project = workspaceManager.listWorkspaces().firstOrNull { it.path == path && !projects.isHidden(path) }
            ?: throw IllegalStateException("项目已不在本机项目列表，未删除。")
        return setOf(project.path)
    }


    fun createWorkspace(name: String) {
        if (_uiState.value.privateProjectBusy) return
        viewModelScope.launch {
            val ws = withContext(Dispatchers.IO) { workspaceManager.createWorkspace(name) }
            openImportedWorkspace(ws.path)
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

    private var editorLoadTicket = 0L

    fun clearEditorNotice() { _uiState.update { it.copy(editorNotice = null) } }

    fun openFile(path: String, displayName: String) {
        val before = _uiState.value
        if (before.openFilePath == path || before.editorSaving || before.privateProjectBusy) return
        if (before.openFileDirty) {
            _uiState.update { it.copy(editorNotice = "这个文件还有未保存的修改。先保存，或明确放弃当前草稿，再打开另一个文件。") }
            return
        }
        val workspace = currentWorkspaceDir()
        val ticket = ++editorLoadTicket
        viewModelScope.launch {
            try {
                val snapshot = withContext(Dispatchers.IO) {
                    WorkspaceTextUpdates.read(workspaceManager.workspacesRoot, workspace, File(path))
                }
                if (ticket != editorLoadTicket || _uiState.value.activeWorkspacePath != before.activeWorkspacePath ||
                    _uiState.value.openFileDirty || _uiState.value.editorSaving) return@launch
                _uiState.update {
                    it.copy(openFilePath = path, openFileName = displayName, openFileContent = snapshot.text,
                        openFileBaseSha256 = snapshot.sha256, openFileDirty = false, editorNotice = null)
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (error: Exception) {
                if (ticket == editorLoadTicket) _uiState.update { it.copy(editorNotice = error.message ?: "无法打开这个文件。") }
            }
        }
    }

    fun editOpenFileContent(newContent: String) {
        _uiState.update { if (it.openFilePath == null) it else it.copy(openFileContent = newContent, openFileDirty = true) }
    }

    fun saveOpenFile() {
        val before = _uiState.value
        val path = before.openFilePath ?: return
        val baseDigest = before.openFileBaseSha256 ?: return
        if (!before.openFileDirty || before.editorSaving) return
        if (before.isStreaming || before.isRunningTerminal || before.privateProjectBusy) {
            _uiState.update { it.copy(editorNotice = "等当前任务结束再保存，草稿仍保留。") }
            return
        }
        val workspace = currentWorkspaceDir()
        _uiState.update { it.copy(editorSaving = true, editorNotice = null) }
        viewModelScope.launch {
            try {
                val saved = withContext(Dispatchers.IO) { WorkspaceTextUpdates.save(
                    workspaceManager.workspacesRoot, workspace, File(path), baseDigest, before.openFileContent
                ) }
                when (saved) {
                    is WorkspaceTextUpdates.SaveResult.Saved -> {
                        _uiState.update { live ->
                            if (live.openFilePath != path || live.activeWorkspacePath != before.activeWorkspacePath) live
                            else live.copy(openFileBaseSha256 = saved.sha256, openFileDirty = live.openFileContent != before.openFileContent)
                        }
                        refreshWorkspaceData()
                    }
                    is WorkspaceTextUpdates.SaveResult.Conflict ->
                        _uiState.update { it.copy(editorNotice = "磁盘上的文件已有新改动，没有覆盖。你的草稿还在，可先复制出来再比较。") }
                    is WorkspaceTextUpdates.SaveResult.Rejected -> _uiState.update { it.copy(editorNotice = saved.message) }
                    is WorkspaceTextUpdates.SaveResult.Failed -> _uiState.update { it.copy(editorNotice = saved.message) }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) {
                _uiState.update { it.copy(editorNotice = "保存未完成，草稿仍保留。") }
            } finally { _uiState.update { it.copy(editorSaving = false) } }
        }
    }

    fun closeOpenFile() {
        if (_uiState.value.editorSaving) return
        if (_uiState.value.openFileDirty) {
            _uiState.update { it.copy(editorNotice = "文件还没保存。先保存，或明确放弃当前草稿。") }
            return
        }
        discardOpenDraft()
    }

    fun discardOpenDraft() {
        if (_uiState.value.editorSaving) return
        ++editorLoadTicket
        _uiState.update { it.copy(openFilePath = null, openFileName = null, openFileContent = "",
            openFileBaseSha256 = null, openFileDirty = false, editorNotice = null) }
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
        if (_uiState.value.editorSaving || _uiState.value.openFileDirty) {
            _uiState.update { it.copy(editorNotice = "先保存或明确放弃当前草稿，再删除项目文件。") }
            return
        }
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
        if (_uiState.value.editorSaving) return
        if (_uiState.value.privateProjectBusy) return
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

    /** Most recent recorded scan for this exact chat and working directory. */
    suspend fun lastObservedChanges(conversationId: String, workspacePath: String): TaskResultMetadata? =
        withContext(Dispatchers.IO) { taskResultLedger.latestFor(conversationId, workspacePath) }

    // ---- Chat & ACP ----

    fun sendMessage(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || _uiState.value.chatLibraryBusy || _uiState.value.privateProjectBusy || _uiState.value.editorSaving) return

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
                        title = if (!conv.manualTitle && (conv.title == "新对话" || conv.title == "New Conversation")) autoTitle else conv.title,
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
        val originatingConversationId = _uiState.value.activeConversationId
        val taskId = taskStatusStore.start(originatingConversationId)
        activePocketTaskId = taskId
        latestChangeTaskId = taskId
        _uiState.update { it.copy(projectChanges = null, changesWorkspacePath = null, changesConversationId = null) }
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
                        val observed = runCatching { ProjectChanges.compare(snapshot, ProjectChanges.snapshot(workDir)) }.getOrNull()
                        if (observed != null && originatingConversationId != null) archiveMutex.withLock {
                            if (latestChangeTaskId == taskId && _uiState.value.conversations.any { it.id == originatingConversationId }) {
                                runCatching {
                                    taskResultLedger.record(taskId, originatingConversationId, workDir.absolutePath, observed)
                                }.onFailure { android.util.Log.w("PocketResults", "Could not save observed path metadata") }
                            }
                        }
                        observed
                    }
                    if (latestChangeTaskId == taskId) {
                        _uiState.update { it.copy(projectChanges = changes, changesWorkspacePath = workDir.absolutePath, changesConversationId = originatingConversationId) }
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
        if (_uiState.value.isStreaming || creatingChat || _uiState.value.restoringChat || _uiState.value.chatLibraryBusy || _uiState.value.privateProjectBusy) return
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
                        previewNotice = if (enablePreview) "正在确认网页检查工具是否连上；页面还没有共享。" else null,
                        conversations = listOf(newConv) + cleaned,
                        activeConversationId = newConv.id,
                        historyNotice = null,
                        restoringChat = false,
                        chatCanSend = true,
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
                prepared?.let { registration ->
                    viewModelScope.launch {
                        val confirmed = registration.awaitToolDiscovery()
                        _uiState.update { state ->
                            if (state.previewRegistration !== registration) state else state.copy(
                                previewNotice = if (confirmed) "网页检查工具已接入。只有你在预览里点共享，才会读取当前页。"
                                else "尚未收到网页检查工具的响应。可以手动预览；引擎也可能在首次使用时才加载工具。",
                            )
                        }
                    }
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
        val current = _uiState.value
        if (current.isStreaming || creatingChat || current.restoringChat || current.openFileDirty || current.chatLibraryBusy || current.privateProjectBusy ||
            current.connectionState is ConnectionState.Connecting) return
        val selected = current.conversations.firstOrNull { it.id == convId } ?: return
        if (current.activeConversationId != convId) revokePreview()
        val ws = selected.workspacePath?.let { path ->
            workspaceManager.listWorkspaces().firstOrNull { it.path == path && !projects.isHidden(path) }?.let { File(it.path) }
        }
        val id = selected.acpSessionId
        val attached = !selected.archived && id != null && ws != null && acpClient.isSessionAttached(id, ws)
        val canRestore = !selected.archived && id != null && ws != null && current.connectionState is ConnectionState.Ready && !attached
        activeSessionId = if (attached) id else null
        _uiState.update {
            val workspaceChanged = ws != null && ws.absolutePath != it.activeWorkspacePath
            it.copy(
                activeConversationId = selected.id,
                messages = selected.messages,
                activeWorkspacePath = ws?.absolutePath ?: it.activeWorkspacePath,
                activeWorkspaceName = ws?.name ?: it.activeWorkspaceName,
                openFilePath = if (workspaceChanged) null else it.openFilePath,
                openFileName = if (workspaceChanged) null else it.openFileName,
                planSteps = emptyList(),
                pendingPermission = null,
                restoringChat = canRestore,
                chatCanSend = attached,
                historyNotice = when {
                    selected.archived -> "已归档。恢复至最近对话后可继续。"
                    attached -> null
                    canRestore -> "正在恢复原对话…"
                    ws == null && selected.workspacePath != null -> "项目当前未打开。恢复项目后可重试续聊。"
                    id == null -> "这段旧记录未保存会话编号，可查看，但不能原地续聊。"
                    else -> "连接引擎后再试续聊。"
                },
            )
        }
        if (ws != null) refreshWorkspaceData()
        if (canRestore && id != null && ws != null) {
            viewModelScope.launch {
                try {
                    val session = acpClient.resumeSession(id, ws)
                    if (_uiState.value.activeConversationId != convId) return@launch
                    activeSessionId = session.sessionId
                    _uiState.update {
                        it.copy(restoringChat = false, chatCanSend = true, historyNotice = null,
                            models = session.models.ifEmpty { it.models },
                            currentModelId = session.currentModelId ?: it.currentModelId,
                            modes = session.modes.ifEmpty { it.modes },
                            currentModeId = session.currentModeId ?: it.currentModeId,
                        )
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    if (_uiState.value.activeConversationId == convId) {
                        _uiState.update { it.copy(restoringChat = false, chatCanSend = false,
                            historyNotice = "原会话恢复失败；记录仍在。可重试或明确开启新对话。") }
                    }
                }
            }
        }
    }

    fun clearChatLibraryNotice() {
        _uiState.update { it.copy(chatLibraryNotice = null) }
    }

    fun renameConversation(convId: String, newTitle: String) {
        val safeTitle = newTitle.trim().replace(Regex("[\\p{Cc}\\p{Zl}\\p{Zp}]+"), " ").trim()
        if (safeTitle.isBlank() || safeTitle.length > 80) {
            _uiState.update { it.copy(chatLibraryNotice = "请输入 1 到 80 个字符的对话名称。") }
            return
        }
        mutateChatLibrary(convId) { rows ->
            rows.map { if (it.id == convId) it.copy(title = safeTitle, manualTitle = true) else it }
        }
    }

    fun archiveConversation(convId: String) = mutateChatLibrary(convId, deactivate = true) { rows ->
        rows.map { if (it.id == convId) it.copy(archived = true) else it }
    }

    fun restoreConversation(convId: String) = mutateChatLibrary(convId) { rows ->
        rows.map { if (it.id == convId) it.copy(archived = false) else it }
    }

    /** Remove this row from the private chat index only, never from a project or ACP storage. */
    fun deleteConversation(convId: String) = mutateChatLibrary(convId, deactivate = true) { rows ->
        rows.filterNot { it.id == convId }
    }

    private fun mutateChatLibrary(
        convId: String,
        deactivate: Boolean = false,
        change: (List<ConversationRecord>) -> List<ConversationRecord>,
    ) {
        val current = _uiState.value
        if (current.chatLibraryBusy || current.privateProjectBusy || current.isStreaming || current.restoringChat ||
            creatingChat || current.connectionState is ConnectionState.Connecting
        ) return
        if (current.conversations.none { it.id == convId && it.messages.any { msg -> msg.content.isNotBlank() } }) return

        _uiState.update { it.copy(chatLibraryBusy = true, chatLibraryNotice = null) }
        viewModelScope.launch {
            var closePreview = false
            try {
                withContext(Dispatchers.IO) {
                    archiveMutex.withLock {
                        val before = _uiState.value
                        val after = change(before.conversations)
                        if (after == before.conversations) return@withLock
                        archive.write(persistentChatRows(after))
                        val changedRecord = after.firstOrNull { it.id == convId }
                        if (changedRecord == null) {
                            runCatching { taskResultLedger.forgetConversation(convId) }.onFailure {
                                _uiState.update { it.copy(chatLibraryNotice = "对话已从本机删除，但附属的改动索引清理未确认。") }
                            }
                        }
                        val isCurrent = before.activeConversationId == convId
                        if (isCurrent && deactivate) {
                            activeSessionId = null
                            closePreview = true
                        }
                        _uiState.update { live ->
                            val updated = change(live.conversations)
                            if (!isCurrent) return@update live.copy(conversations = updated)
                            when {
                                changedRecord == null -> live.copy(
                                    conversations = updated,
                                    activeConversationId = null,
                                    messages = emptyList(),
                                    planSteps = emptyList(),
                                    pendingPermission = null,
                                    chatCanSend = false,
                                    historyNotice = null,
                                )
                                changedRecord.archived -> live.copy(
                                    conversations = updated,
                                    chatCanSend = false,
                                    historyNotice = "已归档。恢复至最近对话后可继续。",
                                )
                                before.conversations.firstOrNull { it.id == convId }?.archived == true ->
                                    live.copy(conversations = updated, historyNotice = "已移回最近对话。再次打开即可尝试续聊。")
                                else -> live.copy(conversations = updated)
                            }
                        }
                    }
                }
                if (closePreview) revokePreview()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: java.io.IOException) {
                _uiState.update { it.copy(chatLibraryNotice = "未能保存这次操作，原记录没有改动。") }
            } finally {
                _uiState.update { it.copy(chatLibraryBusy = false) }
            }
        }
    }

    private fun persistentChatRows(rows: List<ConversationRecord>): List<ConversationRecord> =
        rows.mapNotNull { conversation ->
            val messages = conversation.messages
                .filter { it.content.isNotBlank() && !it.isStreaming }
                .map { ChatMessage(id = it.id, role = it.role, content = it.content, isError = it.isError) }
            conversation.copy(messages = messages).takeIf { messages.isNotEmpty() }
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
                    conv.copy(messages = updated)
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
                if (conv.id == state.activeConversationId) conv.copy(messages = updated, updatedAtMs = System.currentTimeMillis()) else conv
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
                    if (conv.id == state.activeConversationId && !conv.manualTitle && !conv.archived) conv.copy(title = title) else conv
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
