package dev.agypocket.app.taskstatus

import android.util.AtomicFile
import dev.agypocket.app.workspace.ProjectChangeKind
import dev.agypocket.app.workspace.ProjectChangeSet
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/** A path/type found in a snapshot comparison, not proof that a task worked. */
data class TaskPathMetadata(val relativePath: String, val kind: ProjectChangeKind)

data class TaskResultMetadata(
    val taskId: String,
    val conversationId: String,
    val recordedAtMillis: Long,
    val entries: List<TaskPathMetadata>,
    /** At least a part of the workspace was not examined. */
    val scanIncomplete: Boolean,
    /** Candidate entries intentionally not retained because of size limits or privacy. */
    val omittedEntryCount: Int,
) {
    val incomplete: Boolean get() = scanIncomplete || omittedEntryCount > 0
}

/**
 * Local inventory of latest task-result candidates. Never stores file contents, commands or logs.
 * Call from Dispatchers.IO. Throws IOException for unreadable or uncommitted data rather than
 * erasing the ledger or implying a successful write. Retention and all intentionally omitted
 * candidate rows are counted separately from unknown changes in an incomplete scan.
 */
class TaskResultLedger(root: File) {
    private val atom = AtomicFile(File(root, "task-result-ledger-v1.json"))
    private data class Row(val workspaceKey: String, val result: TaskResultMetadata)
    private data class Ledger(val rows: List<Row>, val evicted: Long)

    @Throws(IOException::class)
    fun record(
        taskId: String,
        conversationId: String,
        workspacePath: String,
        changes: ProjectChangeSet,
        recordedAtMillis: Long = System.currentTimeMillis(),
    ): TaskResultMetadata = synchronized(gate) {
        requireUuid(taskId)
        requireUuid(conversationId)
        require(recordedAtMillis > 0) { "Task result time must be positive" }
        val key = workspaceKey(workspacePath)
        val previous = read()
        val existing = previous.rows.singleOrNull {
            it.workspaceKey == key && it.result.conversationId == conversationId
        }
        // A late completion callback must not replace a newer result for the same chat/workspace.
        if (existing != null && existing.result.recordedAtMillis >= recordedAtMillis) {
            return@synchronized existing.result
        }
        val entries = changes.entries.asSequence()
            .filter { allowedRelative(it.relativePath) }
            .distinctBy { it.relativePath }
            .take(MAX_ENTRIES)
            .map { TaskPathMetadata(it.relativePath, it.kind) }
            .toList()
        val result = TaskResultMetadata(taskId, conversationId, recordedAtMillis, entries,
            changes.incomplete, changes.entries.size - entries.size)
        val priorRows = previous.rows.filterNot {
            it.workspaceKey == key && it.result.conversationId == conversationId
        }
        val all = (listOf(Row(key, result)) + priorRows).sortedByDescending { it.result.recordedAtMillis }
        val kept = all.take(MAX_RESULTS)
        if (kept.none { it.result.taskId == taskId && it.result.conversationId == conversationId && it.workspaceKey == key }) {
            throw IOException("Task result predates the local retention window")
        }
        val evictedNow = (all.size - kept.size).toLong()
        val totalEvicted = previous.evicted.coerceAtMost(Long.MAX_VALUE - evictedNow) + evictedNow
        write(Ledger(kept, totalEvicted))
        result
    }

    @Throws(IOException::class)
    fun latestFor(conversationId: String, workspacePath: String): TaskResultMetadata? = synchronized(gate) {
        requireUuid(conversationId)
        val key = workspaceKey(workspacePath)
        read().rows.singleOrNull { it.result.conversationId == conversationId && it.workspaceKey == key }?.result
    }

    /** Remove this conversation's metadata only; does not inspect or delete any project file. */
    @Throws(IOException::class)
    fun forgetConversation(conversationId: String): Boolean = synchronized(gate) {
        requireUuid(conversationId)
        val ledger = read()
        val remaining = ledger.rows.filterNot { it.result.conversationId == conversationId }
        if (remaining.size == ledger.rows.size) return@synchronized false
        write(Ledger(remaining, ledger.evicted))
        true
    }

    /** A missing old result is not evidence that it never existed. */
    @Throws(IOException::class)
    fun evictedRecordCount(): Long = synchronized(gate) { read().evicted }

    private fun write(ledger: Ledger) {
        val rows = JSONArray()
        ledger.rows.forEach { row ->
            val result = row.result
            val entries = JSONArray()
            result.entries.forEach { candidate ->
                entries.put(JSONObject().put("path", candidate.relativePath).put("kind", candidate.kind.name))
            }
            rows.put(JSONObject()
                .put("workspaceKey", row.workspaceKey)
                .put("taskId", result.taskId)
                .put("conversationId", result.conversationId)
                .put("recordedAtMillis", result.recordedAtMillis)
                .put("scanIncomplete", result.scanIncomplete)
                .put("omittedEntryCount", result.omittedEntryCount)
                .put("entries", entries))
        }
        val bytes = JSONObject().put("schema", 1).put("evicted", ledger.evicted).put("rows", rows)
            .toString().toByteArray(Charsets.UTF_8)
        if (bytes.size > MAX_BYTES) throw IOException("Task result ledger exceeds its byte limit")
        val stream = atom.startWrite()
        try {
            stream.write(bytes)
            atom.finishWrite(stream)
        } catch (e: IOException) {
            atom.failWrite(stream)
            throw e
        }
        if (!readBytes().contentEquals(bytes)) throw IOException("Task result ledger failed commit verification")
    }

    private fun read(): Ledger {
        val bytes = try { readBytes() } catch (e: FileNotFoundException) {
            if (atom.baseFile.exists() || File(atom.baseFile.path + ".bak").exists() ||
                File(atom.baseFile.path + ".new").exists()
            ) throw IOException("Existing task result ledger could not be opened", e)
            return Ledger(emptyList(), 0)
        }
        try {
            val json = JSONObject(Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .decode(java.nio.ByteBuffer.wrap(bytes)).toString())
            require(json.getInt("schema") == 1)
            val rows = json.getJSONArray("rows")
            require(rows.length() <= MAX_RESULTS)
            val evicted = json.getLong("evicted").also { require(it >= 0) }
            val seen = mutableSetOf<Pair<String, String>>()
            return Ledger(List(rows.length()) { index ->
                val entry = rows.getJSONObject(index)
                val key = entry.getString("workspaceKey")
                val id = entry.getString("conversationId").also(::requireUuid)
                require(workspaceKeyPattern.matches(key) && seen.add(id to key))
                val task = entry.getString("taskId").also(::requireUuid)
                val candidates = entry.getJSONArray("entries")
                require(candidates.length() <= MAX_ENTRIES)
                val paths = mutableSetOf<String>()
                val results = List(candidates.length()) { candidateIndex ->
                    val candidate = candidates.getJSONObject(candidateIndex)
                    val path = candidate.getString("path").also { require(allowedRelative(it) && paths.add(it)) }
                    TaskPathMetadata(path, ProjectChangeKind.valueOf(candidate.getString("kind")))
                }
                Row(key, TaskResultMetadata(task, id, entry.getLong("recordedAtMillis").also { require(it > 0) },
                    results, entry.getBoolean("scanIncomplete"),
                    entry.getInt("omittedEntryCount").also { require(it >= 0) }))
            }, evicted)
        } catch (e: Exception) {
            throw IOException("Task result ledger is invalid; original file retained", e)
        }
    }

    private fun readBytes(): ByteArray = atom.openRead().use { input ->
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (output.size() + count > MAX_BYTES) throw IOException("Task result ledger exceeds its byte limit")
            output.write(buffer, 0, count)
        }
        output.toByteArray()
    }

    private fun workspaceKey(path: String): String {
        val workspace = File(path)
        require(path.length in 1..4096 && workspace.isAbsolute) { "A valid workspace path is required" }
        val resolved = workspace.canonicalPath
        val hashed = MessageDigest.getInstance("SHA-256").digest(resolved.toByteArray(Charsets.UTF_8))
        return hashed.joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    private companion object {
        const val MAX_RESULTS = 32
        const val MAX_ENTRIES = 24
        const val MAX_BYTES = 1024 * 1024
        val gate = Any()
        val workspaceKeyPattern = Regex("[0-9a-f]{64}")
        val excludedSegments = setOf(".git", ".ssh", ".aws", ".gnupg")
        val credentialName = Regex("(?i)(^|[._-])(credentials?|secrets?|tokens?|passwords?|api[-_]?keys?)([._-]|$)")
        val credentialMarker = Regex("(AIza[0-9A-Za-z_-]{24,}|gh[pousr]_[A-Za-z0-9_]{18,}|github_pat_[A-Za-z0-9_]{18,}|(?:AKIA|ASIA)[0-9A-Z]{14,}|sk-[A-Za-z0-9_-]{20,})")

        fun requireUuid(value: String) {
            require(value.length == 36 && runCatching { UUID.fromString(value).toString().equals(value, true) }.getOrDefault(false)) {
                "Task or conversation identifier is invalid"
            }
        }

        fun allowedRelative(path: String): Boolean {
            if (path.length !in 1..240 || path.any { it.isISOControl() || it == '\\' || it == ':' } ||
                credentialMarker.containsMatchIn(path)) return false
            return path.split('/').all { segment ->
                segment.isNotBlank() && segment != "." && segment != ".." &&
                    segment.lowercase() !in excludedSegments &&
                    !segment.startsWith(".env", ignoreCase = true) &&
                    !segment.endsWith(".pem", ignoreCase = true) && !segment.endsWith(".key", ignoreCase = true) &&
                    !credentialName.containsMatchIn(segment)
            }
        }
    }
}
