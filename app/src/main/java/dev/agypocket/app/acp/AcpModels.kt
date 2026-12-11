package dev.agypocket.app.acp

import java.util.UUID

enum class MessageRole {
    USER,
    ASSISTANT,
    SYSTEM,
}

data class ToolCallItem(
    val id: String,
    val title: String,
    val status: String = "running",
    val kind: String = "",
    val detail: String = "",
)

data class SlashCommandInfo(
    val name: String,
    val description: String = "",
)

data class PlanStepItem(
    val content: String,
    val status: String = "pending",
)

enum class WorkbenchTab(val label: String) {
    FILES("文件"),
    TERMINAL("终端"),
    SKILLS("技能"),
    AGENTS("代理"),
    ACTIVITY("日志"),
}

data class TerminalLine(
    val id: String = UUID.randomUUID().toString(),
    val command: String,
    val output: String,
    val exitCode: Int,
)

data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val role: MessageRole,
    val content: String = "",
    val thinking: String = "",
    val isThinking: Boolean = false,
    val isStreaming: Boolean = false,
    val thinkingStartedAtMs: Long? = null,
    val thinkingDurationSec: Int? = null,
    val toolCalls: List<ToolCallItem> = emptyList(),
    val isError: Boolean = false,
)

data class ConversationRecord(
    val id: String = UUID.randomUUID().toString(),
    val acpSessionId: String? = null,
    val workspacePath: String? = null,
    val title: String = "新对话",
    val messages: List<ChatMessage> = emptyList(),
    val updatedAtMs: Long = System.currentTimeMillis(),
    val archived: Boolean = false,
    val manualTitle: Boolean = false,
)

data class PermissionOption(
    val optionId: String,
    val name: String,
    val kind: String,
)

data class PendingPermission(
    val requestId: Long,
    val title: String,
    val detail: String,
    val options: List<PermissionOption>,
)

data class AcpModelInfo(
    val id: String,
    val name: String,
    val description: String = "",
)

data class AcpModeInfo(
    val id: String,
    val name: String,
    val description: String = "",
)

data class AuthMethodInfo(
    val id: String,
    val name: String,
    val description: String,
)

sealed interface ConnectionState {
    data object Idle : ConnectionState
    data object Connecting : ConnectionState
    data class Ready(
        val agentVersion: String,
        val sessionId: String,
    ) : ConnectionState
    data class AuthRequired(
        val authMethods: List<AuthMethodInfo>,
        val reason: String? = null,
    ) : ConnectionState
    data class Error(val message: String) : ConnectionState
}

sealed interface OAuthLoginState {
    data object Idle : OAuthLoginState
    data object Starting : OAuthLoginState
    data class WaitingForCode(val authUrl: String) : OAuthLoginState
    data object Submitting : OAuthLoginState
    data object Success : OAuthLoginState
    data class Failed(val error: String) : OAuthLoginState
}
