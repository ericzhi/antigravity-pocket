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

    fun read(): List<ConversationRecord> = try {
        val rows = JSONArray(String(file.readFully(), Charsets.UTF_8))
        List(rows.length()) { i ->
            val row = rows.getJSONObject(i)
            val messages = row.getJSONArray("messages")
            ConversationRecord(
                id = row.getString("id"),
                title = row.getString("title"),
                workspacePath = row.optString("workspacePath").takeIf { it.isNotBlank() },
                updatedAtMs = row.getLong("updatedAtMs"),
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
    } catch (_: FileNotFoundException) {
        emptyList()
    } catch (e: Exception) {
        Log.w("ConversationArchive", "Unable to read conversation history", e)
        emptyList()
    }

    fun write(conversations: List<ConversationRecord>) {
        val rows = JSONArray()
        conversations.forEach { row ->
            val messages = JSONArray()
            row.messages.filter { it.content.isNotBlank() }.forEach { msg ->
                messages.put(JSONObject().put("id", msg.id).put("role", msg.role.name)
                    .put("content", msg.content).put("isError", msg.isError))
            }
            if (messages.length() > 0) {
                rows.put(JSONObject().put("id", row.id).put("title", row.title)
                    .put("updatedAtMs", row.updatedAtMs).put("workspacePath", row.workspacePath).put("messages", messages))
            }
        }
        val stream = file.startWrite()
        try {
            stream.write(rows.toString().toByteArray(Charsets.UTF_8))
            file.finishWrite(stream)
        } catch (e: Exception) {
            file.failWrite(stream)
            throw e
        }
    }
}
