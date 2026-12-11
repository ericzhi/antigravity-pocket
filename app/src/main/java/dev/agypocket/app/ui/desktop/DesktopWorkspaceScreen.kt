package dev.agypocket.app.ui.desktop

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuOpen
import androidx.compose.material.icons.automirrored.rounded.ViewSidebar
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.agypocket.app.workspace.PrivateProjectDeletion
import dev.agypocket.app.taskstatus.TaskResultMetadata
import dev.agypocket.app.workspace.ProjectChangeKind
import androidx.compose.ui.unit.sp
import dev.agypocket.app.MainUiState
import dev.agypocket.app.ui.glass.pocketCanvas
import dev.agypocket.app.ui.glass.pocketGlass
import androidx.compose.material.icons.rounded.Archive
import android.net.Uri
import dev.agypocket.app.ui.changes.ProjectChangesDialog
import dev.agypocket.app.ui.preview.ProjectPreviewDialog
import dev.agypocket.app.ui.workspace.VisibleWorkspaceActions
import dev.agypocket.app.acp.AcpModeInfo
import dev.agypocket.app.acp.AcpModelInfo
import dev.agypocket.app.acp.ChatMessage
import dev.agypocket.app.acp.ConnectionState
import dev.agypocket.app.acp.MessageRole
import dev.agypocket.app.acp.PendingPermission
import dev.agypocket.app.acp.PlanStepItem
import dev.agypocket.app.acp.SlashCommandInfo
import dev.agypocket.app.acp.WorkbenchTab
import dev.agypocket.app.ui.components.MarkdownRenderer
import dev.agypocket.app.ui.components.ThinkingCard
import dev.agypocket.app.ui.theme.ThemeMode
import dev.agypocket.app.ui.workbench.RightWorkbenchPane
import dev.agypocket.app.workspace.FileEntry
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DesktopWorkspaceScreen(
    state: MainUiState,
    taskLabel: String? = null,
    incomingShares: List<Uri> = emptyList(),
    onSharedHandled: () -> Unit = {},
    onNewPreviewChat: () -> Unit = {},
    onSendMessage: (String) -> Unit,
    onStopStreaming: () -> Unit,
    onNewChat: () -> Unit,
    onSelectConversation: (String) -> Unit,
    onDeleteConversation: (String) -> Unit,
    onRenameConversation: (String, String) -> Unit,
    onLastObservedChanges: suspend (String, String) -> TaskResultMetadata?,
    onArchiveConversation: (String) -> Unit,
    onRestoreConversation: (String) -> Unit,
    onClearChatNotice: () -> Unit,
    onSelectWorkspace: (String) -> Unit,
    onOpenImportedWorkspace: (String) -> Unit,
    onRemoveWorkspace: (String) -> Unit,
    onRestoreWorkspace: (String) -> Unit,
    onPlanPrivateDelete: suspend (String) -> PrivateProjectDeletion.Plan,
    onConfirmPrivateDelete: suspend (PrivateProjectDeletion.Plan) -> String,
    onStagePrivateExport: suspend (PrivateProjectDeletion.Plan) -> java.io.File,
    onCreateWorkspace: (String) -> Unit,
    onSelectModel: (String) -> Unit,
    onSelectMode: (String) -> Unit,
    onResolvePermission: (Long, String?) -> Unit,
    onOpenSettings: () -> Unit,
    onCycleTheme: () -> Unit,
    onReconnect: () -> Unit,
    onSelectWorkbenchTab: (WorkbenchTab) -> Unit,
    onRefreshFiles: () -> Unit,
    onOpenFile: (String, String) -> Unit,
    onEditFileContent: (String) -> Unit,
    onSaveOpenFile: () -> Unit,
    onCloseOpenFile: () -> Unit,
    onClearEditorNotice: () -> Unit,
    onDiscardEditorDraft: () -> Unit,
    onCreateFile: (String, Boolean) -> Unit,
    onDeleteFile: (String) -> Unit,
    onRunTerminalCommand: (String) -> Unit,
    onClearTerminal: () -> Unit,
    onCreateSkill: (String, String) -> Unit,
    onCreateAgent: (String, String) -> Unit,
) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        val screenWidth = maxWidth
        val isTabletWide = screenWidth >= 760.dp
        // Start focused on chat. The Files shortcut opens the workbench on demand.
        var showRightPane by rememberSaveable { mutableStateOf(false) }

        var showLeftSidebar by remember(isTabletWide) { mutableStateOf(isTabletWide) }

        var inputText by remember { mutableStateOf("") }
        var showNewWorkspaceDialog by remember { mutableStateOf(false) }
        var newWorkspaceName by remember { mutableStateOf("") }
        var showFileChanges by remember(state.activeConversationId, state.activeWorkspacePath) { mutableStateOf(false) }
        var choosePreview by remember { mutableStateOf(false) }
        var previewFile by remember(state.activeWorkspacePath) { mutableStateOf<String?>(null) }
        var chatAction by rememberSaveable { mutableStateOf<String?>(null) }
        val activeChat = state.conversations.firstOrNull {
            it.id == state.activeConversationId && it.messages.isNotEmpty()
        }
        val archivedChats = state.conversations.filter { it.archived }.sortedByDescending { it.updatedAtMs }
        val chatActionReady = activeChat != null && !state.isStreaming && !state.chatLibraryBusy && !state.restoringChat
        chatAction?.let { action ->
            PocketChatActionDialog(action, activeChat, archivedChats, { chatAction = null },
                onRenameConversation, onArchiveConversation, onRestoreConversation, onDeleteConversation)
        }
        state.chatLibraryNotice?.let { message ->
            AlertDialog(onDismissRequest = onClearChatNotice, title = { Text("对话操作") },
                text = { Text(message) }, confirmButton = { TextButton(onClick = onClearChatNotice) { Text("知道了") } })
        }
        state.editorNotice?.let { notice ->
            AlertDialog(onDismissRequest = onClearEditorNotice, title = { Text("文件编辑") },
                text = { Text(notice) },
                confirmButton = { TextButton(onClick = onClearEditorNotice) { Text("保留草稿") } },
                dismissButton = {
                    if (state.openFileDirty && !state.editorSaving) TextButton(onClick = onDiscardEditorDraft) {
                        Text("放弃未保存的草稿", color = MaterialTheme.colorScheme.error)
                    }
                })
        }
        var showRecordedChanges by remember(state.activeConversationId, state.activeWorkspacePath) { mutableStateOf(false) }
        if (showRecordedChanges) {
            val conversation = state.activeConversationId
            val workspace = state.activeWorkspacePath
            var loading by remember(conversation, workspace) { mutableStateOf(true) }
            var record by remember(conversation, workspace) { mutableStateOf<TaskResultMetadata?>(null) }
            var failed by remember(conversation, workspace) { mutableStateOf(false) }
            LaunchedEffect(conversation, workspace) {
                try {
                    if (conversation != null && workspace != null) record = onLastObservedChanges(conversation, workspace)
                } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                catch (_: Exception) { failed = true }
                finally { loading = false }
            }
            AlertDialog(onDismissRequest = { showRecordedChanges = false }, title = { Text("最近一次改动记录") },
                text = {
                    Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(when {
                            loading -> "正在读取…"
                            failed -> "本机记录读取失败；文件和对话没有被修改。"
                            record == null -> "没有保存这个对话与项目的改动记录。"
                            else -> "这是最近一次记录到的本地文件变化；它不代表文件仍存在、已写回或任务成功。"
                        })
                        record?.let { result ->
                            if (result.incomplete) Text("结果不完整，部分路径未扫描或未保留。")
                            if (result.entries.isEmpty() && !result.incomplete) Text("未观察到文件改动。")
                            result.entries.forEach { entry ->
                                val label = when (entry.kind) {
                                    ProjectChangeKind.ADDED -> "新增"
                                    ProjectChangeKind.MODIFIED -> "修改"
                                    ProjectChangeKind.DELETED -> "删除"
                                }
                                Text("$label：${entry.relativePath}", style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }, confirmButton = { TextButton(onClick = { showRecordedChanges = false }) { Text("关闭") } })
        }
        val hasChanges = state.projectChanges?.takeIf {
            state.activeConversationId != null && state.changesConversationId == state.activeConversationId &&
                state.changesWorkspacePath == state.activeWorkspacePath
        }
        if (showFileChanges && hasChanges != null) {
            ProjectChangesDialog(hasChanges, onDismiss = { showFileChanges = false })
        }
        previewFile?.let { relativePath ->
            ProjectPreviewDialog(
                workspacePath = state.activeWorkspacePath,
                htmlRelativePath = relativePath,
                mcpRegistration = state.previewRegistration,
                onAskPreview = if (!state.isStreaming && state.previewRegistration != null) ({
                    onSendMessage("请用本次明确授权的网页预览工具 inspect_preview 和 preview_console 检查当前页面，只汇报实际看到的结果。不要访问外部网站或执行命令。")
                }) else null,
                onDismiss = { previewFile = null },
            )
        }
        if (choosePreview) {
            val pages = state.workspaceFiles.filter {
                !it.isDirectory && (it.name.endsWith(".html", true) || it.name.endsWith(".htm", true))
            }
            AlertDialog(
                onDismissRequest = { choosePreview = false },
                title = { Text("预览项目网页") },
                text = {
                    Column(Modifier.heightIn(max = 330.dp).verticalScroll(rememberScrollState())) {
                        if (pages.isEmpty()) Text("当前项目还没有 HTML 文件。让助手生成页面后，就可以在这里打开。")
                        state.previewNotice?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                        if (state.previewRegistration == null) {
                            TextButton(
                                enabled = !state.isStreaming && state.connectionState is ConnectionState.Ready,
                                onClick = onNewPreviewChat,
                            ) { Text("新建网页检查会话") }
                        }
                        pages.take(80).forEach { page ->
                            TextButton(onClick = { choosePreview = false; previewFile = page.relativePath }) {
                                Text(page.relativePath)
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { choosePreview = false }) { Text("关闭") } },
            )
        }

        val drawerState = rememberDrawerState(DrawerValue.Closed)
        val scope = rememberCoroutineScope()
        val allToolCalls = remember(state.messages) { state.messages.flatMap { it.toolCalls } }

        val sidebarContent: @Composable () -> Unit = {
            DesktopLeftSidebar(
                state = state,
                onNewChat = {
                    if (!isTabletWide) scope.launch { drawerState.close() }
                    onNewChat()
                },
                onSelectConversation = { id ->
                    if (!isTabletWide) scope.launch { drawerState.close() }
                    onSelectConversation(id)
                },
                onDeleteConversation = onDeleteConversation,
                onRemoveWorkspace = onRemoveWorkspace,
                onRestoreWorkspace = onRestoreWorkspace,
                onPlanPrivateDelete = onPlanPrivateDelete,
                onConfirmPrivateDelete = onConfirmPrivateDelete,
                onStagePrivateExport = onStagePrivateExport,
                onSelectWorkspace = { path ->
                    if (!isTabletWide) scope.launch { drawerState.close() }
                    onSelectWorkspace(path)
                },
                onOpenNewWorkspaceDialog = { showNewWorkspaceDialog = true },
                onOpenWorkbenchTab = { tab ->
                    if (!isTabletWide) scope.launch { drawerState.close() }
                    onSelectWorkbenchTab(tab)
                    showRightPane = true
                },
                onCycleTheme = onCycleTheme,
                onOpenSettings = {
                    if (!isTabletWide) scope.launch { drawerState.close() }
                    onOpenSettings()
                },
            )
        }

        val centerContent: @Composable (Modifier) -> Unit = { mod ->
            CenterAgentCanvas(
                state = state,
                projectToolbar = {
                    var menuOpen by remember { mutableStateOf(false) }
                    VisibleWorkspaceActions(
                        workspacePath = state.activeWorkspacePath,
                        sharedUris = incomingShares,
                        onImported = onOpenImportedWorkspace,
                        onSharedHandled = onSharedHandled,
                        busy = state.isStreaming || state.isRunningTerminal,
                        trigger = { openProject ->
                            Box {
                                IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(40.dp)) {
                                    Icon(Icons.Rounded.MoreHoriz, contentDescription = "更多聊天操作")
                                }
                                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                    DropdownMenuItem(text = { Text("重命名") }, enabled = chatActionReady, onClick = { menuOpen = false; chatAction = "rename" })
                                    DropdownMenuItem(text = { Text("分享") }, enabled = chatActionReady, onClick = { menuOpen = false; chatAction = "share" })
                                    DropdownMenuItem(text = { Text("摘要") }, enabled = chatActionReady, onClick = { menuOpen = false; chatAction = "summary" })
                                    DropdownMenuItem(text = { Text("归档对话") }, enabled = chatActionReady && activeChat?.archived == false, onClick = { menuOpen = false; chatAction = "archive" })
                                    DropdownMenuItem(text = { Text("删除对话", color = if (chatActionReady) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant) }, enabled = chatActionReady, onClick = { menuOpen = false; chatAction = "delete" })
                                    DropdownMenuItem(text = { Text("已归档对话") }, enabled = !state.chatLibraryBusy && !state.isStreaming, onClick = { menuOpen = false; chatAction = "archived" })
                                    HorizontalDivider()
                                    DropdownMenuItem(text = { Text("项目与成果") }, onClick = {
                                        menuOpen = false; openProject()
                                    })
                                    DropdownMenuItem(text = { Text("文件差异") }, enabled = hasChanges != null, onClick = {
                                        menuOpen = false; showFileChanges = true
                                    })
                                    DropdownMenuItem(text = { Text("最近一次改动记录") }, enabled = activeChat != null, onClick = {
                                        menuOpen = false; showRecordedChanges = true
                                    })
                                    DropdownMenuItem(text = { Text("网页预览") }, onClick = {
                                        menuOpen = false; choosePreview = true
                                    })
                                }
                            }
                        },
                    )
                },
                projectActivity = {
                    if (taskLabel != null || hasChanges?.entries?.isNotEmpty() == true) {
                        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            taskLabel?.let { status ->
                                Text(status, modifier = Modifier.padding(start = 4.dp),
                                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (hasChanges?.entries?.isNotEmpty() == true) {
                                TextButton(onClick = { showFileChanges = true }) { Text("查看本轮改动") }
                            }
                        }
                    }
                },
                inputText = inputText,
                onInputChange = { inputText = it },
                isLeftSidebarOpen = if (isTabletWide) showLeftSidebar else drawerState.isOpen,
                isRightPaneOpen = showRightPane,
                onToggleLeftSidebar = {
                    if (isTabletWide) showLeftSidebar = !showLeftSidebar
                    else scope.launch { drawerState.open() }
                },
                onToggleRightPane = { showRightPane = !showRightPane },
                onSendMessage = { text ->
                    inputText = ""
                    onSendMessage(text)
                },
                onStopStreaming = onStopStreaming,
                onNewChat = onNewChat,
                onSelectModel = onSelectModel,
                onSelectMode = onSelectMode,
                onResolvePermission = onResolvePermission,
                onReconnect = onReconnect,
                onOpenWorkbenchTab = { tab ->
                    onSelectWorkbenchTab(tab)
                    showRightPane = true
                },
                onOpenSettings = onOpenSettings,
                modifier = mod,
            )
        }

        val rightPaneContent: @Composable (Modifier) -> Unit = { mod ->
            RightWorkbenchPane(
                activeTab = state.activeWorkbenchTab,
                workspaceName = workspaceDisplayName(state.activeWorkspaceName),
                files = state.workspaceFiles,
                openFilePath = state.openFilePath,
                openFileName = state.openFileName,
                openFileContent = state.openFileContent,
                openFileDirty = state.openFileDirty,
                skills = state.skills,
                agents = state.agents,
                rulesAndConfigs = state.rulesAndConfigs,
                terminalHistory = state.terminalHistory,
                isRunningTerminal = state.isRunningTerminal,
                isRealBashReady = state.isRealBashReady,
                isBusyboxReady = state.isBusyboxReady,
                toolCalls = allToolCalls,
                stderrLogs = state.stderrLogs,
                onSelectTab = onSelectWorkbenchTab,
                onClosePane = { showRightPane = false },
                onRefreshFiles = onRefreshFiles,
                onOpenFile = onOpenFile,
                onEditFileContent = onEditFileContent,
                onSaveOpenFile = onSaveOpenFile,
                onCloseOpenFile = onCloseOpenFile,
                onCreateFile = onCreateFile,
                onDeleteFile = onDeleteFile,
                onMentionFileInChat = { relPath ->
                    val prefix = if (inputText.isNotEmpty() && !inputText.endsWith(" ")) " " else ""
                    inputText = "$inputText$prefix@$relPath "
                },
                onRunTerminalCommand = onRunTerminalCommand,
                onClearTerminal = onClearTerminal,
                onCreateSkill = onCreateSkill,
                onCreateAgent = onCreateAgent,
                onReloadAcp = onReconnect,
                modifier = mod,
            )
        }

        if (isTabletWide) {
            Row(modifier = Modifier.fillMaxSize()) {
                AnimatedVisibility(visible = showLeftSidebar) {
                    Row(modifier = Modifier.fillMaxHeight()) {
                        Box(modifier = Modifier.width(220.dp).fillMaxHeight()) {
                            sidebarContent()
                        }
                        VerticalDivider(thickness = 0.6.dp, color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }

                centerContent(Modifier.weight(1f).fillMaxHeight())

                AnimatedVisibility(visible = showRightPane) {
                    Row(modifier = Modifier.fillMaxHeight()) {
                        VerticalDivider(thickness = 0.6.dp, color = MaterialTheme.colorScheme.outlineVariant)
                        val rightWidth = if (screenWidth >= 1100.dp) 390.dp else 330.dp
                        rightPaneContent(Modifier.width(rightWidth).fillMaxHeight())
                    }
                }
            }
        } else {
            ModalNavigationDrawer(
                drawerState = drawerState,
                drawerContent = {
                    ModalDrawerSheet(
                        drawerContainerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.width(288.dp),
                    ) {
                        sidebarContent()
                    }
                },
            ) {
                centerContent(Modifier.fillMaxSize())
            }

            if (showRightPane) {
                ModalBottomSheet(
                    onDismissRequest = { showRightPane = false },
                    containerColor = MaterialTheme.colorScheme.surface,
                ) {
                    rightPaneContent(Modifier.fillMaxWidth().height(560.dp))
                }
            }
        }

        if (showNewWorkspaceDialog) {
            AlertDialog(
                onDismissRequest = { showNewWorkspaceDialog = false; newWorkspaceName = "" },
                title = { Text("新建本地工作区") },
                text = {
                    OutlinedTextField(
                        value = newWorkspaceName,
                        onValueChange = { newWorkspaceName = it },
                        label = { Text("工作区名称（如 demo-app）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                },
                confirmButton = {
                    Button(onClick = {
                        if (newWorkspaceName.isNotBlank()) {
                            onCreateWorkspace(newWorkspaceName.trim())
                            newWorkspaceName = ""
                            showNewWorkspaceDialog = false
                        }
                    }) { Text("创建并切换") }
                },
                dismissButton = {
                    TextButton(onClick = { showNewWorkspaceDialog = false; newWorkspaceName = "" }) { Text("取消") }
                },
            )
        }
    }
}

@Composable
private fun DesktopLeftSidebar(
    state: MainUiState,
    onNewChat: () -> Unit,
    onSelectConversation: (String) -> Unit,
    onDeleteConversation: (String) -> Unit,
    onSelectWorkspace: (String) -> Unit,
    onRemoveWorkspace: (String) -> Unit,
    onRestoreWorkspace: (String) -> Unit,
    onPlanPrivateDelete: suspend (String) -> PrivateProjectDeletion.Plan,
    onConfirmPrivateDelete: suspend (PrivateProjectDeletion.Plan) -> String,
    onStagePrivateExport: suspend (PrivateProjectDeletion.Plan) -> java.io.File,
    onOpenNewWorkspaceDialog: () -> Unit,
    onOpenWorkbenchTab: (WorkbenchTab) -> Unit,
    onCycleTheme: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    var searchQuery by remember { mutableStateOf("") }
    var expandedProjectPath by rememberSaveable { mutableStateOf<String?>(null) }
    var removingPath by rememberSaveable { mutableStateOf<String?>(null) }
    var showRemoved by rememberSaveable { mutableStateOf(false) }
    val projectScope = rememberCoroutineScope()
    var deletionPlan by remember { mutableStateOf<PrivateProjectDeletion.Plan?>(null) }
    var privateDeleteBusy by remember { mutableStateOf(false) }
    var privateDeleteNote by remember { mutableStateOf<String?>(null) }
    val projectBusy = privateDeleteBusy || state.privateProjectBusy || state.isStreaming || state.isRunningTerminal || state.openFileDirty ||
        state.restoringChat || state.connectionState is ConnectionState.Connecting
    val exportContext = LocalContext.current
    var pendingExportPath by rememberSaveable { mutableStateOf<String?>(null) }
    val exportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val staged = pendingExportPath?.let { java.io.File(it) }
        pendingExportPath = null
        if (staged != null) projectScope.launch {
            privateDeleteBusy = true
            try {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    if (uri != null) {
                        val root = exportContext.cacheDir.canonicalFile
                        check(staged.canonicalFile.parentFile == root && !java.nio.file.Files.isSymbolicLink(staged.toPath()))
                        val output = exportContext.contentResolver.openOutputStream(uri, "w") ?: error("No destination")
                        output.use { stream -> staged.inputStream().use { it.copyTo(stream) } }
                    }
                }
                if (uri != null) privateDeleteNote = "已导出 ZIP。项目与聊天都还在；确认备份后可重新选择彻底删除。"
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) { privateDeleteNote = "未确认导出完成。项目未删除；请检查目标文件并重试。" }
            finally {
                runCatching { if (staged.canonicalFile.parentFile == exportContext.cacheDir.canonicalFile &&
                    !java.nio.file.Files.isSymbolicLink(staged.toPath())) staged.delete() }
                privateDeleteBusy = false
            }
        }
    }
    fun requestPrivateDelete(path: String) {
        if (projectBusy) return
        if (path == state.activeWorkspacePath) {
            privateDeleteNote = "这个项目正在打开。可先从「项目与成果」导出，再打开另一段对话或新建普通对话后删除。"
            return
        }
        privateDeleteBusy = true
        projectScope.launch {
            try { deletionPlan = onPlanPrivateDelete(path) }
            catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) { privateDeleteNote = "这个项目暂不能彻底删除。请确认它是 Pocket 本地项目，没有链接外部文件夹，也没有在运行。" }
            finally { privateDeleteBusy = false }
        }
    }
    deletionPlan?.let { plan ->
        AlertDialog(onDismissRequest = { if (!privateDeleteBusy) deletionPlan = null },
            title = { Text("彻底删除本机项目？") },
            text = { Text("将永久删除「${java.io.File(plan.projectPath).name}」的 Pocket 私有目录，含 ${plan.fileCount} 个文件（${plan.totalBytes} 字节）。聊天、外部原件与已导出成果保留。有未导出的文件时，建议先导出 ZIP。") },
            confirmButton = { TextButton(enabled = !projectBusy, onClick = {
                privateDeleteBusy = true
                projectScope.launch {
                    try { privateDeleteNote = onConfirmPrivateDelete(plan); if (expandedProjectPath == plan.projectPath) expandedProjectPath = null }
                    catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                    catch (_: Exception) { privateDeleteNote = "项目有变化或无法安全删除。未确认清理完成，请重新检查。" }
                    finally { deletionPlan = null; privateDeleteBusy = false }
                }
            }) { Text("彻底删除", color = MaterialTheme.colorScheme.error) } },
            dismissButton = {
                Row {
                    TextButton(enabled = !projectBusy, onClick = {
                        privateDeleteBusy = true
                        projectScope.launch {
                            try {
                                val staged = onStagePrivateExport(plan)
                                pendingExportPath = staged.absolutePath
                                deletionPlan = null
                                exportPicker.launch(java.io.File(plan.projectPath).name + ".zip")
                            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                            catch (_: Exception) { privateDeleteNote = "未能准备导出。项目未删除，可以重新检查。" }
                            finally { privateDeleteBusy = false }
                        }
                    }) { Text("先导出 ZIP") }
                    TextButton(enabled = !privateDeleteBusy, onClick = { deletionPlan = null }) { Text("取消") }
                }
            })
    }
    privateDeleteNote?.let { note ->
        AlertDialog(onDismissRequest = { privateDeleteNote = null }, title = { Text("项目文件") },
            text = { Text(note) }, confirmButton = { TextButton(onClick = { privateDeleteNote = null }) { Text("知道了") } })
    }
    removingPath?.let { path ->
        val ws = state.workspaces.firstOrNull { it.path == path }
        if (ws != null) AlertDialog(
            onDismissRequest = { removingPath = null },
            title = { Text("从项目列表移除「${workspaceDisplayName(ws.name)}」？") },
            text = { Text("不会删除项目文件、外部原件或历史对话。以后可以从「已移除项目」恢复。") },
            confirmButton = { TextButton(enabled = !projectBusy, onClick = { onRemoveWorkspace(path); if (expandedProjectPath == path) expandedProjectPath = null; removingPath = null }) { Text("移除项目") } },
            dismissButton = { TextButton(onClick = { removingPath = null }) { Text("取消") } },
        )
    }
    if (showRemoved) AlertDialog(
        onDismissRequest = { showRemoved = false },
        title = { Text("已移除项目") },
        text = {
            Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
                state.hiddenWorkspaces.forEach { ws ->
                    TextButton(enabled = !projectBusy, onClick = { onRestoreWorkspace(ws.path) }) {
                        Text("恢复 ${workspaceDisplayName(ws.name)}")
                    }
                }
                if (state.hiddenWorkspaces.isEmpty()) Text("没有已移除项目。")
            }
        },
        confirmButton = { TextButton(onClick = { showRemoved = false }) { Text("关闭") } },
    )
    var pendingDeleteId by rememberSaveable { mutableStateOf<String?>(null) }
    val recentConversations = remember(state.conversations, searchQuery) {
        state.conversations.filter { !it.archived && it.messages.isNotEmpty() }
            .filter { searchQuery.isBlank() || it.title.contains(searchQuery, ignoreCase = true) }
            .sortedByDescending { it.updatedAtMs }
    }
    val defaultWorkspacePath = state.workspaces.firstOrNull { it.name == "default" }?.path
    fun startChatIn(path: String?) {
        if (path == null || path == state.activeWorkspacePath) onNewChat() else onSelectWorkspace(path)
    }
    val isCurrentlyDark = when (state.themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 12.dp, vertical = 12.dp),
    ) {
        // Brand Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "Pocket",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Text(
                text = "v${state.installedVersion ?: "—"}",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(Modifier.height(14.dp))

        // Soft tonal Search pill
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(MaterialTheme.colorScheme.background.copy(alpha = 0.7f))
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Box(modifier = Modifier.weight(1f)) {
                if (searchQuery.isEmpty()) {
                    Text(
                        text = "搜索对话",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    )
                }
                BasicTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.labelMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "项目",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "新建项目",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(18.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onOpenNewWorkspaceDialog),
                    )
                }
            }

            state.workspaces.forEach { ws ->
              item(key = "project:${ws.path}") {
                val active = ws.path == state.activeWorkspacePath
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(if (active) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                        .clickable { expandedProjectPath = if (expandedProjectPath == ws.path) null else ws.path }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = if (active) Icons.Rounded.FolderOpen else Icons.Rounded.Folder,
                        contentDescription = null,
                        tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = workspaceDisplayName(ws.name),
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                        color = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (ws.name != "default") {
                        var projectMenu by remember { mutableStateOf(false) }
                        Box {
                            IconButton(onClick = { projectMenu = true }, enabled = !projectBusy) {
                                Icon(Icons.Rounded.MoreHoriz, contentDescription = "项目操作：${ws.name}")
                            }
                            DropdownMenu(expanded = projectMenu, onDismissRequest = { projectMenu = false }) {
                                DropdownMenuItem(text = { Text("移除项目") }, onClick = {
                                    projectMenu = false; removingPath = ws.path
                                })
                                DropdownMenuItem(text = { Text("彻底删除本机项目", color = MaterialTheme.colorScheme.error) },
                                    onClick = { projectMenu = false; requestPrivateDelete(ws.path) })
                            }
                        }
                    }
                }
              }
              if (expandedProjectPath == ws.path) {
                item(key = "project-start:${ws.path}") {
                    TextButton(onClick = { startChatIn(ws.path) }, enabled = !projectBusy,
                        modifier = Modifier.padding(start = 18.dp)) { Text("＋ 在此项目新建对话") }
                }
                val projectChats = recentConversations.filter {
                    it.workspacePath == ws.path || (ws.name == "default" && it.workspacePath == null)
                }
                if (projectChats.isEmpty()) item(key = "project-empty:${ws.path}") {
                    Text("此项目暂无对话", modifier = Modifier.padding(start = 24.dp, bottom = 8.dp),
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items(projectChats, key = { "project-chat:${it.id}" }) { conv ->
                    TextButton(onClick = { onSelectConversation(conv.id) },
                        modifier = Modifier.fillMaxWidth().padding(start = 14.dp)) {
                        Text(conv.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth())
                    }
                }
              }
            }
            if (state.hiddenWorkspaces.isNotEmpty()) item(key = "projects-removed") {
                TextButton(onClick = { showRemoved = true }) { Text("已移除项目") }
            }
            item(key = "recent-heading") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 10.dp, top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("最近对话",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f))
                    IconButton(onClick = { startChatIn(defaultWorkspacePath) }, enabled = !projectBusy,
                        modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Rounded.Add, contentDescription = "新建对话", tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            if (recentConversations.isEmpty()) item {
                Text(
                    if (searchQuery.isBlank()) "还没有对话，点 ＋ 开始。"
                    else "没有匹配的对话",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                )
            }
            items(recentConversations, key = { it.id }) { conv ->
                val selected = conv.id == state.activeConversationId
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                        .clickable { onSelectConversation(conv.id) }
                        .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ChatBubbleOutline,
                        contentDescription = null,
                        tint = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = conv.title,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                        color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (!state.isStreaming && !state.chatLibraryBusy) {
                        IconButton(
                            onClick = { pendingDeleteId = conv.id },
                            modifier = Modifier.size(24.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "删除对话：${conv.title}",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }
            }
        }

        HorizontalDivider(thickness = 0.6.dp, color = MaterialTheme.colorScheme.outlineVariant, modifier = Modifier.padding(vertical = 8.dp))

        // Workbench Quick Shortcuts (Pure Chinese)
        SidebarShortcutRow(Icons.Rounded.Folder, "项目文件", "${state.workspaceFiles.size}") { onOpenWorkbenchTab(WorkbenchTab.FILES) }
        SidebarShortcutRow(Icons.Rounded.Terminal, "终端", "") { onOpenWorkbenchTab(WorkbenchTab.TERMINAL) }
        SidebarShortcutRow(Icons.Rounded.AutoAwesome, "技能与规则", "${state.skills.size}") { onOpenWorkbenchTab(WorkbenchTab.SKILLS) }
        SidebarShortcutRow(Icons.Rounded.SmartToy, "助手与连接", "${state.agents.size}") { onOpenWorkbenchTab(WorkbenchTab.AGENTS) }

        HorizontalDivider(thickness = 0.6.dp, color = MaterialTheme.colorScheme.outlineVariant, modifier = Modifier.padding(vertical = 8.dp))

        // Bottom Settings + Theme Toggle + Status
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(20.dp))
                    .clickable(onClick = onOpenSettings)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Settings, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(8.dp))
                Text("设置", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.width(8.dp))
                val online = state.connectionState is ConnectionState.Ready
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(if (online) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error),
                )
            }
            IconButton(onClick = onCycleTheme, modifier = Modifier.size(34.dp)) {
                Icon(
                    imageVector = if (isCurrentlyDark) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                    contentDescription = "切换深浅主题",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
    val pendingDelete = state.conversations.firstOrNull { it.id == pendingDeleteId && it.messages.isNotEmpty() }
    if (pendingDelete != null) {
        AlertDialog(
            onDismissRequest = { pendingDeleteId = null },
            title = { Text("删除这段对话？") },
            text = { Text("「${pendingDelete.title}」的本机聊天记录会被删除，不能撤回。项目文件、共享附件、已导出文件及引擎端记录不会删除。") },
            confirmButton = {
                TextButton(
                    enabled = !state.isStreaming,
                    onClick = {
                        pendingDeleteId = null
                        onDeleteConversation(pendingDelete.id)
                    },
                ) { Text("删除对话", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { pendingDeleteId = null }) { Text("取消") } },
        )
    }
}

@Composable
private fun SidebarShortcutRow(
    icon: ImageVector,
    label: String,
    badge: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(10.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(
            text = badge,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
        )
    }
}

@Composable
private fun CenterAgentCanvas(
    state: MainUiState,
    projectToolbar: @Composable () -> Unit,
    projectActivity: @Composable () -> Unit,
    inputText: String,
    onInputChange: (String) -> Unit,
    isLeftSidebarOpen: Boolean,
    isRightPaneOpen: Boolean,
    onToggleLeftSidebar: () -> Unit,
    onToggleRightPane: () -> Unit,
    onSendMessage: (String) -> Unit,
    onStopStreaming: () -> Unit,
    onNewChat: () -> Unit,
    onSelectModel: (String) -> Unit,
    onSelectMode: (String) -> Unit,
    onResolvePermission: (Long, String?) -> Unit,
    onReconnect: () -> Unit,
    onOpenWorkbenchTab: (WorkbenchTab) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val lastMsg = state.messages.lastOrNull()

    LaunchedEffect(state.messages.size, lastMsg?.content?.length, lastMsg?.thinking?.length) {
        if (state.messages.isNotEmpty()) {
            listState.animateScrollToItem(state.messages.lastIndex)
        }
    }

    Column(
        modifier = modifier
            .pocketCanvas()
            .imePadding(),
    ) {
        // Airy Desktop Header Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 7.dp, vertical = 5.dp)
                .height(52.dp)
                .pocketGlass(elevation = 3.dp)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onToggleLeftSidebar, modifier = Modifier.size(36.dp)) {
                Icon(
                    imageVector = if (isLeftSidebarOpen) Icons.AutoMirrored.Rounded.MenuOpen else Icons.Rounded.Menu,
                    contentDescription = if (isLeftSidebarOpen) "收起项目与对话" else "打开项目与对话",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(Modifier.width(4.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            ) {
                Text(
                    text = workspaceDisplayName(state.activeWorkspaceName),
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = state.activeTitle,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            ModelQuotaBadge(state.models.firstOrNull { it.id == state.currentModelId }?.name ?: state.currentModelId)
            IconButton(onClick = onNewChat, enabled = !state.isStreaming, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Rounded.Add, contentDescription = "新建对话", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
            }
            IconButton(onClick = onToggleRightPane, modifier = Modifier.size(36.dp)) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ViewSidebar,
                    contentDescription = if (isRightPaneOpen) "收起工作台" else "打开工作台",
                    tint = if (isRightPaneOpen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
            projectToolbar()
        }
        HorizontalDivider(thickness = 0.6.dp, color = MaterialTheme.colorScheme.outlineVariant)

        projectActivity()
        state.historyNotice?.let { notice ->
            Text(notice, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp))
        }
        if (state.planSteps.isNotEmpty()) {
            LivePlanBanner(steps = state.planSteps)
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            if (state.messages.isEmpty()) {
                DesktopWelcomeCanvas(
                    workspaceName = workspaceDisplayName(state.activeWorkspaceName),
                    isRealBashReady = state.isRealBashReady,
                    onPickPrompt = { p ->
                        if (state.connectionState is ConnectionState.Ready && state.chatCanSend && !state.isStreaming) onSendMessage(p)
                        else onInputChange(p)
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 720.dp),
                )
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 780.dp),
                    contentPadding = PaddingValues(horizontal = 24.dp, vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(22.dp),
                ) {
                    items(state.messages, key = { it.id }) { msg ->
                        when (msg.role) {
                            MessageRole.USER -> DesktopUserPromptCard(msg)
                            MessageRole.ASSISTANT -> DesktopAssistantResponse(
                                message = msg,
                                onOpenActivity = { onOpenWorkbenchTab(WorkbenchTab.ACTIVITY) },
                            )
                            MessageRole.SYSTEM -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                Text(msg.content, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }

        // Floating Desktop Composer
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.BottomCenter,
        ) {
            DesktopComposerWithPopups(
                inputText = inputText,
                onInputChange = onInputChange,
                state = state,
                onSend = {
                    val trimmed = inputText.trim()
                    if (trimmed.isNotEmpty()) {
                        when (trimmed.lowercase()) {
                            "/files", "/文件" -> {
                                onInputChange("")
                                onOpenWorkbenchTab(WorkbenchTab.FILES)
                            }
                            "/terminal", "/终端" -> {
                                onInputChange("")
                                onOpenWorkbenchTab(WorkbenchTab.TERMINAL)
                            }
                            "/skills", "/技能" -> {
                                onInputChange("")
                                onOpenWorkbenchTab(WorkbenchTab.SKILLS)
                            }
                            "/agents", "/代理" -> {
                                onInputChange("")
                                onOpenWorkbenchTab(WorkbenchTab.AGENTS)
                            }
                            else -> onSendMessage(trimmed)
                        }
                    }
                },
                onStop = onStopStreaming,
                onSelectModel = onSelectModel,
                onSelectMode = onSelectMode,
                onResolvePermission = onResolvePermission,
                onReconnect = onReconnect,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 780.dp),
            )
        }
    }
}

private fun workspaceDisplayName(name: String): String =
    if (name.equals("default", ignoreCase = true)) "默认项目" else name

@Composable
private fun LivePlanBanner(steps: List<PlanStepItem>) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val done = steps.count { it.status.equals("completed", ignoreCase = true) }
    Column(
        Modifier.fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.56f)),
    ) {
        Row(
            Modifier.fillMaxWidth()
                .clickable(onClickLabel = if (expanded) "收起任务步骤" else "展开任务步骤") { expanded = !expanded }
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("任务进度", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
            Text("已完成 $done / ${steps.size} 步", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(6.dp))
            Icon(
                Icons.Rounded.KeyboardArrowDown,
                contentDescription = null,
                modifier = Modifier.size(18.dp).rotate(if (expanded) 180f else 0f),
            )
        }
        if (expanded) {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 140.dp).verticalScroll(rememberScrollState())
                    .padding(start = 14.dp, end = 14.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                steps.forEach { step ->
                    val status = when (step.status.lowercase()) {
                        "completed" -> "已完成"
                        "in_progress", "in-progress" -> "进行中"
                        else -> "待开始"
                    }
                    Text("$status · ${step.content}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/**
 * Refined Google Material 3 Expressive 2x2 Bento Welcome Canvas (Pure Chinese).
 */
@Composable
private fun DesktopWelcomeCanvas(
    workspaceName: String,
    isRealBashReady: Boolean,
    onPickPrompt: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    data class BentoItem(
        val icon: ImageVector,
        val tint: Color,
        val title: String,
        val subtitle: String,
        val prompt: String,
    )

    val cards = listOf(
        BentoItem(
            icon = Icons.Rounded.Terminal,
            tint = Color(0xFF1A73E8),
            title = "编写并运行脚本",
            subtitle = "在平板上执行，查看真实运行结果",
            prompt = "用 bash 检查当前工作区环境，写一个 hello.sh 脚本并运行验证",
        ),
        BentoItem(
            icon = Icons.Rounded.Code,
            tint = Color(0xFF188038),
            title = "做一个网页",
            subtitle = "在当前项目里生成可打开的网页",
            prompt = "在当前工作区创建一个精美的番茄钟单页应用 index.html",
        ),
        BentoItem(
            icon = Icons.Rounded.AutoAwesome,
            tint = Color(0xFF9334E6),
            title = "定下协作规则",
            subtitle = "让助手按你的方法检查代码",
            prompt = "帮我在工作区规划一个代码审查 Skill 的结构并解释触发机制",
        ),
        BentoItem(
            icon = Icons.Rounded.Tune,
            tint = Color(0xFFE37400),
            title = "解释一个技术问题",
            subtitle = "给一个例子，把复杂概念讲明白",
            prompt = "用通俗清晰的例子对比 Android 跨进程通信中 Binder 与 Socket 的差异",
        ),
    )

    Column(
        modifier = modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(26.dp),
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = "今天想做什么？",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Spacer(Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(horizontal = 12.dp, vertical = 4.dp),
        ) {
            Text(
                text = "$workspaceName · ${if (isRealBashReady) "本机终端已就绪" else "基础终端可用"}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(Modifier.height(28.dp))

        // Clean 2x2 Bento Grid (zero harsh borders!)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            cards.chunked(2).forEach { pair ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    pair.forEach { item ->
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(18.dp))
                                .clickable { onPickPrompt(item.prompt) },
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(item.tint.copy(alpha = 0.14f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(item.icon, null, tint = item.tint, modifier = Modifier.size(18.dp))
                                }
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = item.subtitle,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopUserPromptCard(message: ChatMessage) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = message.content,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        )
    }
}

@Composable
private fun DesktopAssistantResponse(
    message: ChatMessage,
    onOpenActivity: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1500)
            copied = false
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (message.thinking.isNotBlank() || message.isThinking) {
            ThinkingCard(
                thinkingText = message.thinking,
                isThinking = message.isThinking,
                thinkingStartedAtMs = message.thinkingStartedAtMs,
                finalDurationSec = message.thinkingDurationSec,
            )
        }

        if (message.toolCalls.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                message.toolCalls.forEach { tc ->
                    val done = tc.status.contains("complete", true) || tc.status.contains("done", true)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))
                            .clickable(onClick = onOpenActivity)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (done) {
                            Icon(Icons.Rounded.CheckCircleOutline, null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(16.dp))
                        } else {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 1.8.dp, color = MaterialTheme.colorScheme.primary)
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = tc.title,
                                style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (tc.detail.isNotBlank()) {
                                Text(
                                    text = tc.detail,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (done) "已完成" else "执行中",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (done) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }

        if (message.content.isNotBlank()) {
            if (message.isError) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = message.content,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(14.dp),
                    )
                }
            } else {
                MarkdownRenderer(markdown = message.content)
            }

            if (!message.isStreaming) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            clipboard.setText(AnnotatedString(message.content))
                            copied = true
                        }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                        contentDescription = "复制内容",
                        tint = if (copied) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = if (copied) "已复制" else "复制回答",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (copied) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else if (message.isStreaming && !message.isThinking) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 1.8.dp, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text("正在生成回答...", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun DesktopComposerWithPopups(
    inputText: String,
    onInputChange: (String) -> Unit,
    state: MainUiState,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onSelectModel: (String) -> Unit,
    onSelectMode: (String) -> Unit,
    onResolvePermission: (Long, String?) -> Unit,
    onReconnect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showModelMenu by remember { mutableStateOf(false) }
    var showModeMenu by remember { mutableStateOf(false) }
    val isCurrentlyDark = when (state.themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }

    val slashQuery = if (inputText.startsWith("/") && !inputText.contains(" ")) {
        inputText.removePrefix("/")
    } else null

    val atMatch = Regex("""@([^\s@]*)$""").find(inputText)
    val atQuery = atMatch?.groupValues?.get(1)

    val combinedSlashCommands = remember(state.slashCommands, state.skills) {
        val local = listOf(
            SlashCommandInfo("new", "开启全新对话"),
            SlashCommandInfo("files", "打开工作区文件管理器"),
            SlashCommandInfo("terminal", "打开内置 GNU Bash 终端"),
            SlashCommandInfo("skills", "管理技能与规则文件"),
            SlashCommandInfo("agents", "管理子代理与 MCP 配置"),
            SlashCommandInfo("settings", "引擎版本、保活与诊断日志"),
        )
        val fromSkills = state.skills.map { SlashCommandInfo(it.name, "技能 · ${it.description}") }
        (state.slashCommands + fromSkills + local).distinctBy { it.name }
    }

    val matchingSlash = remember(slashQuery, combinedSlashCommands) {
        if (slashQuery == null) emptyList()
        else combinedSlashCommands.filter { it.name.contains(slashQuery, ignoreCase = true) }.take(6)
    }

    val matchingFiles = remember(atQuery, state.workspaceFiles) {
        if (atQuery == null) emptyList()
        else state.workspaceFiles.filter { !it.isDirectory && it.relativePath.contains(atQuery, ignoreCase = true) }.take(6)
    }

    val currentModelName = state.models.firstOrNull { it.id == state.currentModelId }?.name
        ?: state.currentModelId
        ?: "默认模型"
    val currentModeName = state.modes.firstOrNull { it.id == state.currentModeId }?.name
        ?: state.currentModeId
        ?: "自动模式"

    Column(
        modifier = modifier.padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (state.pendingPermission != null) {
            DesktopPermissionCard(
                permission = state.pendingPermission,
                onSelect = { optId -> onResolvePermission(state.pendingPermission.requestId, optId) },
            )
        }

        if (state.connectionState is ConnectionState.Error) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = state.connectionState.message,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(onClick = onReconnect, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp)) {
                        Text("重连", fontSize = 12.sp)
                    }
                }
            }
        }

        if (matchingSlash.isNotEmpty()) {
            AutocompletePopupCard {
                matchingSlash.forEach { cmd ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onInputChange("/${cmd.name} ") }
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "/${cmd.name}",
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = cmd.description,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        if (matchingFiles.isNotEmpty()) {
            AutocompletePopupCard {
                matchingFiles.forEach { file: FileEntry ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val start = atMatch?.range?.first ?: inputText.length
                                onInputChange(inputText.substring(0, start) + "@${file.relativePath} ")
                            }
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "@${file.relativePath}",
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        // Elevated Floating Google M3 / Antigravity Composer Card
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = Color.Transparent,
            shadowElevation = 0.dp,
            modifier = Modifier.fillMaxWidth().pocketGlass(shape = RoundedCornerShape(24.dp)),
        ) {
            Column(
                modifier = Modifier.padding(start = 18.dp, end = 12.dp, top = 14.dp, bottom = 10.dp),
            ) {
                Box(modifier = Modifier.fillMaxWidth()) {
                    if (inputText.isEmpty()) {
                        Text(
                            text = "输入需求或问题（实体键盘按 Enter 发送，Shift+Enter 换行，@ 引用文件，/ 唤起技能）",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                        )
                    }
                    val canSendNow = inputText.isNotBlank() && state.connectionState is ConnectionState.Ready && state.chatCanSend && !state.isStreaming
                    BasicTextField(
                        value = inputText,
                        onValueChange = onInputChange,
                        maxLines = 6,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onPreviewKeyEvent { ev ->
                                if (ev.type == KeyEventType.KeyDown && ev.key == Key.Enter && !ev.isShiftPressed) {
                                    if (canSendNow) onSend()
                                    true
                                } else false
                            },
                    )
                }

                Spacer(Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        ComposerPillChip("/ 指令") { onInputChange("/") }
                        ComposerPillChip("@ 文件") {
                            val sp = if (inputText.isNotEmpty() && !inputText.endsWith(" ")) " " else ""
                            onInputChange("$inputText$sp@")
                        }

                        if (state.modes.isNotEmpty()) {
                            Box {
                                ComposerPillChip(currentModeName, chevron = true) { showModeMenu = true }
                                DropdownMenu(expanded = showModeMenu, onDismissRequest = { showModeMenu = false }) {
                                    state.modes.forEach { m: AcpModeInfo ->
                                        DropdownMenuItem(
                                            text = { Text(m.name, fontWeight = if (m.id == state.currentModeId) FontWeight.SemiBold else FontWeight.Normal) },
                                            onClick = { showModeMenu = false; onSelectMode(m.id) },
                                        )
                                    }
                                }
                            }
                        }

                        Box {
                            ComposerPillChip(
                                label = "模型 · $currentModelName",
                                chevron = true,
                                modifier = Modifier.widthIn(max = 210.dp),
                            ) { showModelMenu = true }
                            DropdownMenu(expanded = showModelMenu, onDismissRequest = { showModelMenu = false }) {
                                if (state.models.isEmpty()) DropdownMenuItem(text = { Text("模型列表暂不可用") }, enabled = false, onClick = {})
                                state.models.forEach { m: AcpModelInfo ->
                                    DropdownMenuItem(
                                        text = { Text(m.name, fontWeight = if (m.id == state.currentModelId) FontWeight.SemiBold else FontWeight.Normal) },
                                        onClick = { showModelMenu = false; onSelectModel(m.id) },
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.width(8.dp))

                    if (state.isStreaming) {
                        FilledIconButton(
                            onClick = onStop,
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError,
                            ),
                            modifier = Modifier.size(36.dp),
                        ) {
                            Icon(Icons.Rounded.Stop, contentDescription = "停止生成", modifier = Modifier.size(18.dp))
                        }
                    } else {
                        val canSend = inputText.isNotBlank() && state.connectionState is ConnectionState.Ready && state.chatCanSend
                        FilledIconButton(
                            onClick = onSend,
                            enabled = canSend,
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                                disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                                disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                            ),
                            modifier = Modifier.size(36.dp),
                        ) {
                            Icon(Icons.Rounded.ArrowUpward, contentDescription = "发送", modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AutocompletePopupCard(content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 4.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(vertical = 4.dp)) {
            content()
        }
    }
}

@Composable
private fun ComposerPillChip(
    label: String,
    chevron: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (chevron) {
            Spacer(Modifier.width(2.dp))
            Icon(Icons.Rounded.KeyboardArrowDown, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(15.dp))
        }
    }
}

@Composable
private fun DesktopPermissionCard(
    permission: PendingPermission,
    onSelect: (String?) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Shield, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "需要确认权限 · ${permission.title}",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (permission.detail.isNotBlank()) {
                Text(
                    text = permission.detail,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                if (permission.options.isEmpty()) {
                    Button(onClick = { onSelect("allow_once") }, modifier = Modifier.weight(1f)) { Text("允许执行") }
                    OutlinedButton(onClick = { onSelect(null) }, modifier = Modifier.weight(1f)) { Text("拒绝") }
                } else {
                    permission.options.take(3).forEach { opt ->
                        if (opt.kind.contains("reject", true)) {
                            OutlinedButton(onClick = { onSelect(opt.optionId) }, modifier = Modifier.weight(1f)) {
                                Text(opt.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        } else {
                            Button(onClick = { onSelect(opt.optionId) }, modifier = Modifier.weight(1f)) {
                                Text(opt.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}
