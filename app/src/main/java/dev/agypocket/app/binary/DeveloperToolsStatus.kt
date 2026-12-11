package dev.agypocket.app.binary

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Reports presence only. Never launches a command found on PATH. */
object DeveloperToolsStatus {
    val names = listOf("git", "node", "npx", "uvx")

    suspend fun scan(context: Context): Set<String> = withContext(Dispatchers.IO) {
        // Match the built-in terminal/ACP PATH; do not inspect other apps or directories.
        val search = listOf(File(context.filesDir, "bin"), File("/system/bin"), File("/system/xbin"))
        names.filterTo(linkedSetOf()) { name ->
            search.any { dir -> File(dir, name).let { it.isFile && it.canExecute() } }
        }
    }
}
