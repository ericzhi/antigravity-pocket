package dev.agypocket.app.storage

import android.content.Context
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class StorageSnapshot(
    val conversations: StorageSize,
    val workspacesAndImports: StorageSize,
    val tools: StorageSize,
    val otherPrivateFiles: StorageSize,
    val quotaScratch: StorageSize,
    val otherCache: StorageSize,
    val reclaimable: StorageSize,
)

internal object RegenerableCache {
    fun newQuotaFile(context: Context, credits: Boolean): File =
        QuotaScratch(context.applicationContext.cacheDir.canonicalFile).create(credits)
}

internal class PocketStorage(context: Context) {
    private val app = context.applicationContext

    suspend fun readStorage(): StorageSnapshot = withContext(Dispatchers.IO) {
        val files = app.filesDir.canonicalFile.toPath()
        val cache = app.cacheDir.canonicalFile.toPath()
        val (fileRoots, filesPartial) = SafeStorageTree.list(files)
        val (cacheRoots, cachePartial) = SafeStorageTree.list(cache)
        var chats = StorageSize()
        var projects = StorageSize()
        var tools = StorageSize()
        var other = StorageSize(partial = filesPartial)
        var otherCache = StorageSize(partial = cachePartial)
        for (entry in fileRoots) {
            val size = SafeStorageTree.measure(entry)
            val name = entry.fileName.toString()
            when {
                chatName.matches(name) -> chats += size
                name in projectNames -> projects += size
                name == "bin" || pythonName.matches(name) -> tools += size
                else -> other += size
            }
        }
        for (entry in cacheRoots) {
            if (entry.fileName.toString() != QuotaScratch.DIRECTORY) otherCache += SafeStorageTree.measure(entry)
        }
        val scratch = QuotaScratch(cache.toFile())
        StorageSnapshot(chats, projects, tools, other, scratch.measure(), otherCache, scratch.eligible())
    }

    suspend fun clearRegenerableCache(): CacheClearResult = withContext(Dispatchers.IO) {
        QuotaScratch(app.cacheDir.canonicalFile).clear()
    }

    private companion object {
        val chatName = Regex("""chat-history-v[0-9]+\.json(?:\.bak|\.new)?""")
        val pythonName = Regex("""python-[0-9]+(?:\.[0-9]+)*""")
        val projectNames = setOf("workspaces", "visible-workspaces", "attachments", "conversation-attachments", "chat-attachments")
    }
}
