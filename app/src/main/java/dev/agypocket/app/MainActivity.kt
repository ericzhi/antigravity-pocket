package dev.agypocket.app

import android.os.Bundle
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
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val vm: MainViewModel = viewModel()
            val uiState by vm.uiState.collectAsStateWithLifecycle()
            val oauthState by vm.oauthState.collectAsStateWithLifecycle()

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
                        onSendMessage = vm::sendMessage,
                        onStopStreaming = vm::stopStreaming,
                        onNewChat = vm::newChat,
                        onSelectConversation = vm::selectConversation,
                        onDeleteConversation = vm::deleteConversation,
                        onSelectWorkspace = vm::selectWorkspace,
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
