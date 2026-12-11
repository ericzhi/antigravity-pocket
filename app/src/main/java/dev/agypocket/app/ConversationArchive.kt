package dev.agypocket.app

import android.util.AtomicFile
import android.util.Log
import dev.agypocket.app.acp.ChatMessage
import dev.agypocket.app.acp.ConversationRecord
import dev.agypocket.app.acp.MessageRole
import java.io.File
import java.io.FileNotFoundException
import org.json.JSONArray
import org.json.JSONObject

internal class ConversationArchive(root: File) {
    private val file = AtomicFile(File(root, "chat-history-v1.json"))

    var isReadable: Boolean = true
        private set

    fun read(): List<ConversationRecord> = try {
        val rows = JSONArray(String(file.readFully(), Charsets.UTF_8))
        val seen = mutableSetOf<String>()
        List(rows.length()) { i ->
            val row = rows.getJSONObject(i)
            val id = row.getString("id")
            require(id.isNotBlank() && seen.add(id)) { "An archived conversation identifier is missing or duplicated" }
            val messages = row.getJSONArray("messages")
            ConversationRecord(
                id = id,
                title = row.getString("title"),
                acpSessionId = row.optString("acpSessionId").takeIf { it.isNotBlank() && it.length <= 1024 },
                workspacePath = row.optString("workspacePath").takeIf { it.isNotBlank() },
                updatedAtMs = row.getLong("updatedAtMs"),
                archived = row.optBoolean("archived", false),
                manualTitle = row.optBoolean("manualTitle", false),
                messages = List(messages.length()) { j ->
                    val msg = messages.getJSONObject(j)
                    ChatMessage(
                        id = msg.getString("id"),
                        role = MessageRole.valueOf(msg.getString("role")),
                        content = msg.getString("content"),
                        isError = msg.optBoolean("isError"),
                    )
                },
            )
        }
    } catch (e: FileNotFoundException) {
        if (file.baseFile.exists()) {
            isReadable = false
            Log.w("ConversationArchive", "An existing conversation archive could not be opened", e)
        }
        emptyList()
    } catch (e: Exception) {
        // Never overwrite a file we could not interpret. This preserves it for recovery.
        isReadable = false
        Log.w("ConversationArchive", "Unable to read conversation history", e)
        emptyList()
    }

    @Throws(java.io.IOException::class)
    fun write(conversations: List<ConversationRecord>) {
        if (!isReadable) throw java.io.IOException("The existing chat archive needs recovery")
        val rows = JSONArray()
        conversations.forEach { row ->
            val messages = JSONArray()
            row.messages.filter { it.content.isNotBlank() }.forEach { msg ->
                messages.put(JSONObject().put("id", msg.id).put("role", msg.role.name)
                    .put("content", msg.content).put("isError", msg.isError))
            }
            if (messages.length() > 0) {
                rows.put(JSONObject().put("id", row.id).put("title", row.title)
                    .put("updatedAtMs", row.updatedAtMs)
                    .put("workspacePath", row.workspacePath)
                    .put("acpSessionId", row.acpSessionId)
                    .put("archived", row.archived)
                    .put("manualTitle", row.manualTitle)
                    .put("messages", messages))
            }
        }
        val bytes = rows.toString().toByteArray(Charsets.UTF_8)
        val stream = file.startWrite()
        try {
            stream.write(bytes)
            file.finishWrite(stream)
        } catch (e: Exception) {
            file.failWrite(stream)
            throw e
        }
        if (!file.readFully().contentEquals(bytes)) throw java.io.IOException("Chat archive commit failed verification")
    }
}
