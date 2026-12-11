package dev.agypocket.app.ui.desktop

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.agypocket.app.acp.ConversationRecord
import dev.agypocket.app.acp.MessageRole

private fun ConversationRecord.publicLines() = messages.filter {
    it.role != MessageRole.SYSTEM && !it.isThinking && !it.isError && it.content.isNotBlank()
}

@Composable
internal fun PocketChatActionDialog(
    action: String,
    selected: ConversationRecord?,
    archived: List<ConversationRecord>,
    onDismiss: () -> Unit,
    onRename: (String, String) -> Unit,
    onArchive: (String) -> Unit,
    onRestore: (String) -> Unit,
    onDelete: (String) -> Unit,
) {
    val context = LocalContext.current
    if (action == "archived") {
        AlertDialog(onDismissRequest = onDismiss, title = { Text("已归档对话") },
            text = {
                Column(Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (archived.isEmpty()) Text("没有归档的对话。")
                    archived.forEach { chat ->
                        TextButton(onClick = { onRestore(chat.id) }) { Text("恢复「${chat.title}」") }
                    }
                }
            },
            confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } })
        return
    }
    val chat = selected ?: return
    when (action) {
        "rename" -> {
            var name by remember(chat.id) { mutableStateOf(chat.title) }
            AlertDialog(onDismissRequest = onDismiss, title = { Text("重命名对话") },
                text = { OutlinedTextField(value = name, onValueChange = { name = it.take(80) },
                    singleLine = true, label = { Text("对话名称") }) },
                confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = {
                    onRename(chat.id, name.trim()); onDismiss()
                }) { Text("保存") } },
                dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
        }
        "archive", "delete" -> {
            val deletion = action == "delete"
            AlertDialog(onDismissRequest = onDismiss,
                title = { Text(if (deletion) "删除这段对话？" else "归档这段对话？") },
                text = { Text(if (deletion)
                    "将永久删除「${chat.title}」在 Pocket 保存的聊天记录。项目文件、共享文件、已导出文件和引擎端记录不会随之删除。"
                    else "「${chat.title}」将从项目和最近列表中隐藏，聊天记录和文件保留，可在「已归档对话」恢复。") },
                confirmButton = { TextButton(onClick = {
                    if (deletion) onDelete(chat.id) else onArchive(chat.id)
                    onDismiss()
                }) { if (deletion) Text("删除", color = MaterialTheme.colorScheme.error) else Text("归档") } },
                dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
        }
        "share", "summary" -> {
            val share = action == "share"
            val visible = remember(chat.id, chat.messages) { chat.publicLines() }
            val text = remember(visible, share, chat.title) {
                if (share) {
                    val transcript = visible.joinToString("\n\n") {
                        val role = if (it.role == MessageRole.USER) "我" else "助手"
                        "$role：${it.content}"
                    }
                    val body = transcript.take(32_000)
                    chat.title + "\n\n" + body + if (body.length < transcript.length) "\n\n［超出长度，分享内容已截断］" else ""
                } else visible.takeLast(6).mapIndexed { i, message ->
                    val first = message.content.trim().replace(Regex("\\s+"), " ").take(180)
                    "${i + 1}. ${if (message.role == MessageRole.USER) "我" else "助手"}：$first"
                }.joinToString("\n\n").ifEmpty { "暂无可摘录的内容。" }
            }
            AlertDialog(onDismissRequest = onDismiss,
                title = { Text(if (share) "预览要分享的对话" else "对话摘要 · 本机摘录") },
                text = {
                    Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(if (share) "只分享下面的文本，不会附上项目文件。"
                            else "摘录最近的聊天内容，不联网，也不会写回对话。",
                            style = MaterialTheme.typography.bodySmall)
                        Text(text)
                    }
                },
                confirmButton = { TextButton(enabled = !share || visible.isNotEmpty(), onClick = {
                    if (share) {
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, text)
                        }
                        context.startActivity(Intent.createChooser(intent, "选择分享方式"))
                    }
                    onDismiss()
                }) { Text(if (share) "打开分享菜单" else "关闭") } },
                dismissButton = { if (share) TextButton(onClick = onDismiss) { Text("取消") } })
        }
    }
}
