package dev.agypocket.app.workspace

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract as Docs
import android.provider.OpenableColumns
import android.util.AtomicFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.security.MessageDigest

internal data class VisibleFolder(val pickedTree: Uri, val document: Uri, val label: String)
internal data class SaveVisibleResult(val written: Int, val unchanged: Int, val conflicts: List<String>, val failures: List<String>)

@Suppress("DEPRECATION")
internal fun sharedProjectUris(intent: Intent?): List<Uri> {
    if (intent?.action != Intent.ACTION_SEND && intent?.action != Intent.ACTION_SEND_MULTIPLE) return emptyList()
    val itemUris = intent?.clipData?.let { clip ->
        (0 until minOf(clip.itemCount, 30)).mapNotNull { clip.getItemAt(it).uri }
    }.orEmpty()
    val extras: List<Uri> = when (intent?.action) {
        Intent.ACTION_SEND -> listOfNotNull(intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
        Intent.ACTION_SEND_MULTIPLE -> intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty().take(30)
        else -> emptyList()
    }
    return (itemUris + extras).filter { it.scheme == ContentResolver.SCHEME_CONTENT && !it.authority.isNullOrBlank() }
        .distinct().take(30)
}

internal class VisibleWorkspaceManager(context: Context) {
    private val ctx = context.applicationContext
    private val resolver = ctx.contentResolver
    private val root = File(ctx.filesDir, "workspaces")
    private val stateRoot = File(ctx.filesDir, "visible-workspaces")

    companion object {
        private val gate = Mutex()
        private const val MAX_BYTES = 64L * 1024 * 1024
        private const val MAX_TOTAL = 300L * 1024 * 1024
        private const val MAX_ITEMS = 2500
        private const val MAX_DEPTH = 24
        private val omitted = setOf(".git", ".gradle", ".venv", ".env", ".ssh", "node_modules", "__pycache__")
        internal const val EXPORT_ROOT = "Antigravity Pocket"
        internal const val IMPORT_DIR = "导入"
    }

    private data class Entry(val path: String, val title: String, val uri: Uri, val mime: String) {
        val directory: Boolean get() = mime == Docs.Document.MIME_TYPE_DIR
    }
    private data class State(val folder: VisibleFolder, val baseline: MutableMap<String, String>)
    private class Budget(var bytes: Long = 0, var items: Int = 0) {
        fun add(n: Long) {
            check(n >= 0 && bytes + n <= MAX_TOTAL) { "项目超过 300 MB；请选择较小的项目目录。" }
            bytes += n
        }
        fun entry() { check(++items <= MAX_ITEMS) { "项目条目超过 2500；请选择较小的目录。" } }
    }

    suspend fun current(path: String?): VisibleFolder? = withContext(Dispatchers.IO) {
        path?.let { runCatching { readState(localProject(it))?.folder }.getOrNull() }
    }

    /**
     * Check binding existence rather than parsing it. A corrupt, revoked, or
     * interrupted AtomicFile write is still evidence of an external project.
     * Hold the same gate as project linking and write-back through the operation.
     */
    suspend fun <T> withUnlinkedPrivateProject(path: String, operation: () -> T): T = io {
        val local = localProject(path)
        val dir = stateRoot.toPath()
        val stateDirectory = try {
            Files.readAttributes(dir, java.nio.file.attribute.BasicFileAttributes::class.java, java.nio.file.LinkOption.NOFOLLOW_LINKS)
        } catch (_: java.nio.file.NoSuchFileException) {
            null
        }
        if (stateDirectory != null) {
            check(stateDirectory.isDirectory && !stateDirectory.isSymbolicLink) { "暂时无法确认项目没有关联外部目录。" }
            val base = local.name + ".json"
            val bindingNames = setOf(base, "$base.bak", "$base.new")
            val hasBinding = Files.newDirectoryStream(dir).use { entries ->
                entries.any { it.fileName.toString() in bindingNames }
            }
            check(!hasBinding) { "此项目有关联外部目录或尚未确认的关联记录，只能从列表移除。" }
        }
        operation()
    }
    suspend fun importProject(tree: Uri): String = io {
        requireTree(tree)
        val document = treeRoot(tree)
        val name = queryTitle(document).orEmpty().ifBlank { "项目" }
        root.mkdirs()
        for (local in root.listFiles().orEmpty().filter { it.isDirectory }) {
            val state = runCatching { readState(local) }.getOrNull()
            if (state?.folder?.pickedTree == tree && state.folder.document == document) return@io local.absolutePath
        }
        val local = nextProject(name)
        val stageParent = File(ctx.cacheDir, "visible-import").apply { mkdirs() }
        val stage = Files.createTempDirectory(stageParent.toPath(), "project-").toFile()
        val baseline = linkedMapOf<String, String>()
        try {
            val budget = Budget()
            traverseRemote(document, "", 0, budget) { entry ->
                val to = safeLocal(stage, entry.path)
                if (entry.directory) check(to.mkdirs() || to.isDirectory) { "无法创建项目目录。" }
                else {
                    check(to.parentFile?.let { it.mkdirs() || it.isDirectory } == true)
                    val hash = remoteInput(entry.uri).use { input ->
                        to.outputStream().use { output -> copyHash(input, output, budget) }
                    }
                    baseline[entry.path] = hash
                }
            }
            check(stage.renameTo(local)) { "暂时无法完成项目导入。" }
            writeState(local, State(VisibleFolder(tree, document, name), baseline))
            local.absolutePath
        } finally {
            // stage is a generated child of this app's cache, never the selected directory
            if (stage.exists()) stage.deleteRecursively()
        }
    }

    suspend fun linkToDocuments(path: String, tree: Uri): VisibleFolder = io {
        requireTree(tree)
        val local = localProject(path)
        readState(local)?.let { return@io it.folder }
        val document = treeRoot(tree)
        val rootTitle = queryTitle(document)
        val container = if (rootTitle == EXPORT_ROOT) document else directoryChild(document, EXPORT_ROOT)
        // Do not bind to a populated namesake; that could silently overwrite a different project.
        val taken = children(container, "").map { it.title }.toSet()
        val chosen = generateSequence(1) { it + 1 }.map { i -> if (i == 1) local.name else "${local.name} ($i)" }.first { it !in taken }
        val visible = create(container, Docs.Document.MIME_TYPE_DIR, chosen)
        val shown = "${rootTitle ?: "所选位置"}/" + (if (rootTitle == EXPORT_ROOT) "" else "$EXPORT_ROOT/") + chosen
        val result = VisibleFolder(tree, visible, shown)
        writeState(local, State(result, linkedMapOf()))
        result
    }

    suspend fun publish(path: String): SaveVisibleResult = io {
        val local = localProject(path)
        val state = readState(local) ?: error("请先为当前项目选择文件夹。")
        check(resolver.persistedUriPermissions.any { it.uri == state.folder.pickedTree && it.isWritePermission }) {
            "写入授权已失效。系统可能撤销了文件夹权限。"
        }
        val current = linkedMapOf<String, Entry>()
        val dirs = linkedMapOf("" to state.folder.document)
        val remoteBudget = Budget()
        traverseRemote(state.folder.document, "", 0, remoteBudget) { entry ->
            check(current.put(entry.path, entry) == null) { "选中的文件夹包含重名文件，暂不支持同步。" }
            if (entry.directory) dirs[entry.path] = entry.uri
        }
        var written = 0
        var unchanged = 0
        val conflicts = mutableListOf<String>()
        val failures = mutableListOf<String>()
        val work = Budget()
        walkLocal(local, "", 0, work) { relative, file, hash ->
            val baseline = state.baseline[relative]
            if (baseline == hash) { unchanged++; return@walkLocal }
            val existing = current[relative]
            if (existing != null && existing.directory || baseline != null && existing == null) {
                conflicts.add(relative); return@walkLocal
            }
            try {
                // Compare contents rather than provider timestamps (some providers always return 0).
                val existingHash = existing?.let { remoteInput(it.uri).use { source -> copyHash(source, null, remoteBudget) } }
                if (existingHash == hash) {
                    state.baseline[relative] = hash
                    writeState(local, state)
                    unchanged++
                    return@walkLocal
                }
                if (existing != null && existingHash != baseline) {
                    conflicts.add(relative); return@walkLocal
                }
                val parentRel = relative.substringBeforeLast('/', "")
                val filename = relative.substringAfterLast('/')
                val parent = ensureRemoteDirectory(parentRel, dirs, current)
                if (hash == "!oversized") { failures.add(relative); return@walkLocal }
                val isNew = existing == null
                val destination = existing?.uri ?: create(parent, mimeType(filename), filename)
                // Keep an independent private recovery copy before any provider truncation.
                // SAF cannot make the external hash check and write a single atomic operation.
                val backup = if (existing != null) backupOriginal(local, destination, baseline!!) else null
                try {
                    check(queryTitle(destination) == filename) { "外部目录出现同名文件，未覆盖。" }
                    if (backup != null) {
                        val rechecked = remoteInput(destination).use { copyHash(it, null, null) }
                        if (rechecked != baseline) { conflicts.add(relative); return@walkLocal }
                    }
                    val actual = file.inputStream().use { input ->
                        (resolver.openOutputStream(destination, if (isNew) "w" else "rwt") ?: error("无法写入所选文件。"))
                            .use { output -> copyHash(input, output, null) }
                    }
                    check(actual == hash) { "文件写入期间发生了变化，请等任务停止后重试。" }
                    check(remoteInput(destination).use { copyHash(it, null, null) } == hash) { "无法确认文件保存完整。" }
                    backup?.delete()
                } catch (e: Exception) {
                    // Only delete a newly created document, never the original.
                    if (isNew) runCatching { Docs.deleteDocument(resolver, destination) }
                    throw e
                }
                state.baseline[relative] = hash
                writeState(local, state)
                written++
            } catch (_: Exception) {
                failures.add(relative)
            }
        }
        SaveVisibleResult(written, unchanged, conflicts, failures)
    }

    suspend fun exportConflictCopy(path: String, relative: String): String = io {
        val local = localProject(path)
        val state = readState(local) ?: error("请先为当前项目选择文件夹。")
        val source = safeLocal(local, relative)
        requireRegular(source, local)
        val folder = directoryChild(state.folder.document, "成果")
        val basename = source.name
        val dot = basename.lastIndexOf('.')
        val stem = if (dot > 0) basename.substring(0, dot) else basename
        val extension = if (dot > 0) basename.substring(dot) else ""
        val existing = children(folder, "").map { it.title }.toSet()
        val name = generateSequence(1) { it + 1 }.map { i ->
            "${stem.take(100)}-新版" + (if (i == 1) "" else "-$i") + extension
        }.first { it !in existing }
        val target = create(folder, mimeType(name), name)
        try {
            source.inputStream().use { input ->
                (resolver.openOutputStream(target, "w") ?: error("无法写入成果。")).use { output -> copyHash(input, output, null) }
            }
        } catch (e: Exception) {
            runCatching { Docs.deleteDocument(resolver, target) }
            throw e
        }
        "${state.folder.label}/成果/${queryTitle(target) ?: name}"
    }

    suspend fun importShares(path: String, uris: List<Uri>): Int = io {
        val local = localProject(path)
        val inbox = safeLocal(local, IMPORT_DIR)
        check(inbox.mkdirs() || inbox.isDirectory) { "无法创建导入目录。" }
        val budget = Budget()
        var imported = 0
        uris.take(30).forEach { uri ->
            if (uri.scheme != ContentResolver.SCHEME_CONTENT || uri.authority.isNullOrBlank()) return@forEach
            budget.entry()
            val original = queryTitle(uri, OpenableColumns.DISPLAY_NAME).orEmpty().ifBlank { "附件" }
            val name = original.replace(Regex("[/\\\\\\p{Cntrl}]"), "_").take(120).ifBlank { "附件" }
            val base = if (accept(name)) name else "附件"
            val extension = base.substringAfterLast('.', "")
            val stem = if (extension.isEmpty()) base else base.substringBeforeLast('.')
            val dst = generateSequence(1) { it + 1 }.map { i ->
                val next = if (i == 1) base else "$stem-$i" + (if (extension.isEmpty()) "" else ".$extension")
                safeLocal(inbox, next)
            }.first { !it.exists() }
            val temp = File.createTempFile("incoming-", ".tmp", inbox)
            try {
                remoteInput(uri).use { input -> temp.outputStream().use { output -> copyHash(input, output, budget) } }
                check(temp.renameTo(dst)) { "无法完成附件导入。" }
                imported++
            } finally { temp.delete() }
        }
        imported
    }

    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { gate.withLock { block() } }

    private fun readState(local: File): State? {
        val f = File(stateRoot, local.name + ".json")
        if (!f.exists()) return null
        val result = JSONObject(AtomicFile(f).readFully().toString(Charsets.UTF_8))
        val baseline = result.getJSONObject("baseline")
        val hashes = baseline.keys().asSequence().associateWith { baseline.getString(it) }.toMutableMap()
        return State(VisibleFolder(Uri.parse(result.getString("tree")), Uri.parse(result.getString("document")), result.getString("label")), hashes)
    }

    private fun writeState(local: File, state: State) {
        stateRoot.mkdirs()
        val f = AtomicFile(File(stateRoot, local.name + ".json"))
        val bytes = JSONObject().put("tree", state.folder.pickedTree.toString())
            .put("document", state.folder.document.toString()).put("label", state.folder.label)
            .put("baseline", JSONObject(state.baseline)).toString().toByteArray(Charsets.UTF_8)
        val stream = f.startWrite()
        try { stream.write(bytes); f.finishWrite(stream) }
        catch (e: Exception) { f.failWrite(stream); throw e }
    }

    private fun requireTree(tree: Uri) {
        check(tree.scheme == ContentResolver.SCHEME_CONTENT && Docs.isTreeUri(tree)) { "请选择一个系统文件夹。" }
        try { resolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
        catch (_: SecurityException) { error("请选择可写的文件夹并允许访问。") }
    }

    private fun treeRoot(tree: Uri): Uri = Docs.buildDocumentUriUsingTree(tree, Docs.getTreeDocumentId(tree))

    private fun queryTitle(uri: Uri, column: String = Docs.Document.COLUMN_DISPLAY_NAME): String? =
        resolver.query(uri, arrayOf(column), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }

    private fun directoryChild(parent: Uri, name: String): Uri {
        val matches = children(parent, "").filter { it.title == name }
        check(matches.size <= 1) { "所选位置存在同名条目。" }
        val match = matches.firstOrNull()
        if (match != null) {
            check(match.directory) { "所选位置存在同名文件，请换一个文件夹。" }
            return match.uri
        }
        return create(parent, Docs.Document.MIME_TYPE_DIR, name)
    }

    private fun ensureRemoteDirectory(relative: String, dirs: MutableMap<String, Uri>, current: Map<String, Entry>): Uri {
        dirs[relative]?.let { return it }
        check(relative.isNotBlank() && current[relative] == null) { "外部目录和文件重名。" }
        val parent = ensureRemoteDirectory(relative.substringBeforeLast('/', ""), dirs, current)
        val result = directoryChild(parent, relative.substringAfterLast('/'))
        dirs[relative] = result
        return result
    }

    private fun create(parent: Uri, mime: String, name: String): Uri =
        Docs.createDocument(resolver, parent, mime, name) ?: error("系统文件夹不支持创建此文件。")

    private fun children(parent: Uri, prefix: String): List<Entry> {
        val childUri = Docs.buildChildDocumentsUriUsingTree(parent, Docs.getDocumentId(parent))
        return resolver.query(childUri, arrayOf(Docs.Document.COLUMN_DOCUMENT_ID, Docs.Document.COLUMN_DISPLAY_NAME,
            Docs.Document.COLUMN_MIME_TYPE), null, null, null)?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    check(size < MAX_ITEMS) { "文件夹条目超过 2500，请选择较小的项目。" }
                    val name = c.getString(1) ?: continue
                    if (!accept(name)) continue
                    add(Entry(if (prefix.isEmpty()) name else "$prefix/$name", name,
                        Docs.buildDocumentUriUsingTree(parent, c.getString(0)), c.getString(2).orEmpty()))
                }
            }
        } ?: error("系统文件夹不可读。")
    }

    private fun traverseRemote(parent: Uri, prefix: String, depth: Int, budget: Budget, visit: (Entry) -> Unit) {
        check(depth <= MAX_DEPTH) { "目录层级过深。" }
        val all = children(parent, prefix)
        check(all.map { it.title }.distinct().size == all.size) { "选中的文件夹包含重名文件。" }
        for (entry in all) {
            budget.entry()
            visit(entry)
            if (entry.directory) traverseRemote(entry.uri, entry.path, depth + 1, budget, visit)
        }
    }

    private fun walkLocal(local: File, prefix: String, depth: Int, budget: Budget, visit: (String, File, String) -> Unit) {
        check(depth <= MAX_DEPTH) { "目录层级过深。" }
        val folder = if (prefix.isEmpty()) local else safeLocal(local, prefix)
        for (f in folder.listFiles().orEmpty().filter { accept(it.name) }.sortedBy { it.name }) {
            budget.entry()
            // Do not follow project-created symlinks into private account data or another project.
            if (Files.isSymbolicLink(f.toPath())) continue
            val rel = if (prefix.isEmpty()) f.name else "$prefix/${f.name}"
            val safe = safeLocal(local, rel)
            if (safe.isDirectory) walkLocal(local, rel, depth + 1, budget, visit)
            else if (safe.isFile) {
                requireRegular(safe, local)
                if (safe.length() > MAX_BYTES) { visit(rel, safe, "!oversized"); continue }
                val hash = safe.inputStream().use { copyHash(it, null, budget) }
                visit(rel, safe, hash)
            }
        }
    }

    private fun backupOriginal(local: File, uri: Uri, expected: String): File {
        val directory = File(stateRoot, "recovery/" + local.name)
        check(directory.mkdirs() || directory.isDirectory) { "无法建立原文件备份。" }
        val backup = File.createTempFile("original-", ".bak", directory)
        try {
            val fingerprint = remoteInput(uri).use { source ->
                backup.outputStream().use { copyHash(source, it, null) }
            }
            check(fingerprint == expected) { "原文件已被外部修改。" }
            return backup
        } catch (e: Exception) { backup.delete(); throw e }
    }
    private fun remoteInput(uri: Uri): InputStream =
        resolver.openInputStream(uri) ?: error("文件不可读。")

    private fun copyHash(source: InputStream, destination: OutputStream?, budget: Budget?): String {
        val hash = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(32768)
        var bytes = 0L
        while (true) {
            val n = source.read(buf)
            if (n < 0) break
            bytes += n
            check(bytes <= MAX_BYTES) { "单个文件超过 64 MB。" }
            budget?.add(n.toLong())
            hash.update(buf, 0, n)
            destination?.write(buf, 0, n)
        }
        return hash.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    private fun nextProject(raw: String): File {
        val name = raw.trim().replace(Regex("[/\\\\\\p{Cntrl}]"), "_").take(80)
            .takeIf(::accept) ?: "项目"
        return generateSequence(1) { it + 1 }.map { i -> File(root, if (i == 1) name else "$name ($i)") }
            .first { !it.exists() }
    }

    private fun localProject(path: String): File {
        val requested = File(path)
        check(!Files.isSymbolicLink(requested.toPath())) { "项目目录不能是链接。" }
        val target = requested.canonicalFile
        check(target.parentFile == root.canonicalFile && target.isDirectory) { "当前没有可用的本机项目。" }
        return target
    }

    private fun safeLocal(base: File, child: String): File {
        val parts = child.split('/')
        check(parts.all(::accept)) { "不支持此文件名。" }
        var current = base
        for (part in parts) {
            current = File(current, part)
            check(!Files.isSymbolicLink(current.toPath())) { "不允许打开项目链接。" }
        }
        val prefix = base.canonicalPath + File.separator
        check(current.canonicalPath.startsWith(prefix)) { "文件不在本机项目内。" }
        return current
    }

    private fun requireRegular(file: File, local: File) {
        check(!Files.isSymbolicLink(file.toPath()) && file.isFile && file.canonicalPath.startsWith(local.canonicalPath + File.separator)) {
            "文件无效或不在当前项目内。"
        }
    }

    private fun accept(name: String): Boolean =
        name.isNotBlank() && name.length <= 180 && name != "." && name != ".." &&
            !name.startsWith(".env", ignoreCase = true) && name.lowercase() !in omitted &&
            name.none { it == '/' || it == '\\' || it.isISOControl() }

    private fun mimeType(name: String): String =
        android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase())
            ?: "application/octet-stream"
}
