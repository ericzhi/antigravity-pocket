package dev.agypocket.app.workspace

import android.content.Context
import java.io.File
import java.nio.file.Files

/**
 * Local list visibility only. A hidden project retains its workspace, conversation IDs,
 * SAF binding and original files. Directory names are stored relative to the app root
 * so a change to Android's app data root does not invalidate the list.
 */
internal class ProjectVisibilityStore(context: Context) {
    private val appContext = context.applicationContext
    private val projectsRoot = File(appContext.filesDir, "workspaces")
    private val preferences = appContext.getSharedPreferences("project-visibility", Context.MODE_PRIVATE)

    fun isHidden(path: String): Boolean = synchronized(lock) {
        val directory = projectDirectory(path) ?: return@synchronized false
        directory.name in names()
    }

    /**
     * A true result means the project is already hidden or the visibility change was durably saved.
     * False means the destination is invalid (including the default workspace) or a write failed.
     */
    fun hide(path: String): Boolean = update(path, hidden = true)

    /**
     * Explicitly re-show an existing project. Calling this on an already visible project is harmless.
     */
    fun restore(path: String): Boolean = update(path, hidden = false)

    fun hiddenPaths(): Set<String> = synchronized(lock) {
        names().mapNotNullTo(linkedSetOf()) { name ->
            if (name == "." || name == ".." || name.isBlank() || name.any { it == '/' || it == '\\' }) null
            else projectDirectory(File(projectsRoot, name).absolutePath)?.path
        }
    }

    private fun update(path: String, hidden: Boolean): Boolean = synchronized(lock) {
        val project = projectDirectory(path) ?: return@synchronized false
        val edited = names().toMutableSet()
        val changed = if (hidden) edited.add(project.name) else edited.remove(project.name)
        if (!changed) true else preferences.edit().putStringSet(HIDDEN, edited).commit()
    }

    private fun names(): Set<String> = preferences.getStringSet(HIDDEN, emptySet()).orEmpty().toSet()

    private fun projectDirectory(path: String): File? = runCatching {
        if (path.isBlank()) return@runCatching null
        val supplied = File(path)
        if (!supplied.isAbsolute || Files.isSymbolicLink(supplied.toPath())) return@runCatching null
        val root = projectsRoot.canonicalFile
        val project = supplied.canonicalFile
        if (project.parentFile != root || !project.isDirectory || project.name.equals(DEFAULT, ignoreCase = true))
            return@runCatching null
        project
    }.getOrNull()

    private companion object {
        const val HIDDEN = "hidden-projects-v1"
        const val DEFAULT = "default"
        val lock = Any()
    }
}
