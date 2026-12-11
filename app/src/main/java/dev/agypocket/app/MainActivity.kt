package dev.agypocket.app

import android.os.Bundle
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.agypocket.app.taskstatus.TaskStatusStore
import dev.agypocket.app.workspace.sharedProjectUris
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.agypocket.app.acp.ConnectionState
import dev.agypocket.app.ui.desktop.DesktopWorkspaceScreen
import dev.agypocket.app.ui.settings.SettingsSheet
import dev.agypocket.app.ui.setup.SetupScreen
import dev.agypocket.app.ui.theme.AntigravityPocketTheme

class MainActivity : ComponentActivity() {
    private var incomingShares by mutableStateOf<List<Uri>>(emptyList())
    private var pendingTaskChat by mutableStateOf<String?>(null)

    private fun receiveIntent(intent: Intent?) {
        incomingShares = sharedProjectUris(intent)
        pendingTaskChat = intent?.let { TaskStatusStore.notificationConversationId(it) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        receiveIntent(intent)
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) receiveIntent(intent)
        setContent {
            val vm: MainViewModel = viewModel()
            val uiState by vm.uiState.collectAsStateWithLifecycle()
            val oauthState by vm.oauthState.collectAsStateWithLifecycle()
            val taskStatus by vm.taskStatus.collectAsStateWithLifecycle()
            LaunchedEffect(pendingTaskChat, uiState.connectionState, uiState.isStreaming) {
                val target = pendingTaskChat ?: return@LaunchedEffect
                if (!uiState.showSetup && uiState.connectionState is ConnectionState.Ready && !uiState.isStreaming) {
                    pendingTaskChat = null
                    if (uiState.conversations.any { it.id == target }) vm.selectConversation(target)
                }
            }

            AntigravityPocketTheme(themeMode = uiState.themeMode) {
                if (uiState.showSetup) {
                    SetupScreen(
                        isBinaryInstalled = uiState.isBinaryInstalled,
                        installedVersion = uiState.installedVersion,
                        platformLabel = uiState.platformLabel,
                        installProgress = uiState.installProgress,
                        installError = uiState.installError,
                        oauthState = oauthState,
                        authError = uiState.authError,
                        isConnecting = uiState.connectionState is ConnectionState.Connecting,
                        onInstallBinary = vm::installOrUpdateBinary,
                        onStartOAuth = vm::startOAuthLogin,
                        onSubmitOAuthCode = vm::submitOAuthCode,
                        onSubmitApiKey = vm::submitApiKey,
                        onConnectExisting = vm::connectExistingAuth,
                    )
                } else {
                    DesktopWorkspaceScreen(
                        state = uiState,
                        taskLabel = taskStatus?.takeIf { it.conversationId == uiState.activeConversationId || it.phase.active }?.label,
                        incomingShares = incomingShares,
                        onSharedHandled = { incomingShares = emptyList(); vm.refreshWorkspaceData() },
                        onSendMessage = vm::sendMessage,
                        onStopStreaming = vm::stopStreaming,
                        onNewChat = vm::newChat,
                        onNewPreviewChat = vm::newPreviewChat,
                        onSelectConversation = vm::selectConversation,
                        onDeleteConversation = vm::deleteConversation,
                        onRenameConversation = vm::renameConversation,
                        onLastObservedChanges = vm::lastObservedChanges,
                        onArchiveConversation = vm::archiveConversation,
                        onRestoreConversation = vm::restoreConversation,
                        onClearChatNotice = vm::clearChatLibraryNotice,
                        onSelectWorkspace = vm::selectWorkspace,
                        onOpenImportedWorkspace = vm::openImportedWorkspace,
                        onRemoveWorkspace = vm::removeWorkspace,
                        onRestoreWorkspace = vm::restoreWorkspace,
                        onPlanPrivateDelete = vm::planPrivateProjectDeletion,
                        onConfirmPrivateDelete = vm::deletePrivateProject,
                        onStagePrivateExport = vm::stagePrivateProjectExport,
                        onCreateWorkspace = vm::createWorkspace,
                        onSelectModel = vm::selectModel,
                        onSelectMode = vm::selectMode,
                        onResolvePermission = vm::resolvePermission,
                        onOpenSettings = { vm.setShowSettings(true) },
                        onCycleTheme = vm::cycleThemeMode,
                        onReconnect = vm::reconnect,
                        onSelectWorkbenchTab = vm::selectWorkbenchTab,
                        onRefreshFiles = vm::refreshWorkspaceData,
                        onOpenFile = vm::openFile,
                        onEditFileContent = vm::editOpenFileContent,
                        onSaveOpenFile = vm::saveOpenFile,
                        onCloseOpenFile = vm::closeOpenFile,
                        onClearEditorNotice = vm::clearEditorNotice,
                        onDiscardEditorDraft = vm::discardOpenDraft,
                        onCreateFile = vm::createFile,
                        onDeleteFile = vm::deleteFile,
                        onRunTerminalCommand = vm::runTerminalCommand,
                        onClearTerminal = vm::clearTerminal,
                        onCreateSkill = vm::createSkill,
                        onCreateAgent = vm::createAgent,
                    )

                    if (uiState.showSettings) {
                        SettingsSheet(
                            installedVersion = uiState.installedVersion,
                            platformLabel = uiState.platformLabel,
                            workspacePath = uiState.activeWorkspacePath,
                            themeMode = uiState.themeMode,
                            isRealBashReady = uiState.isRealBashReady,
                            isBusyboxReady = uiState.isBusyboxReady,
                            stderrLogs = uiState.stderrLogs,
                            onSelectThemeMode = vm::setThemeMode,
                            onUpdateBinary = vm::installOrUpdateBinary,
                            onSwitchLogin = vm::openSetupForAuth,
                            onDismiss = { vm.setShowSettings(false) },
                        )
                    }
                }
            }
        }
    }
}
