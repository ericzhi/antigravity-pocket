package dev.agypocket.app.workspace

import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.util.TreeMap
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Permanently deletes one explicitly confirmed app-private project. No ContentResolver or SAF
 * access. The caller supplies a fresh allowlist of registered PRIVATE projects, excludes mirror
 * copies, and serializes this operation against writes/jobs/exports. Run both methods on IO.
 */
class PrivateProjectDeletion(workspacesRoot: File) {
    private val suppliedRoot = workspacesRoot.absoluteFile.toPath().normalize()
    private val owner = UUID.randomUUID()

    private companion object {
        const val EXPORT_MAX_BYTES = 512L * 1024L * 1024L
        const val EXPORT_MAX_ENTRIES = 30_000
    }

    class Plan internal constructor(
        val projectPath: String,
        val fileCount: Int,
        /** Descendant directories; the project directory itself is not counted. */
        val directoryCount: Int,
        val totalBytes: Long,
        internal val owner: UUID,
        internal val fingerprint: String,
    )

    sealed interface Result {
        data object Deleted : Result
        /** Nothing was recursively deleted from the live project. Ask for a fresh plan. */
        data class Rejected(val reason: String) : Result
        /** The live project was moved atomically; unswept files remain in private quarantine. */
        data class Quarantined(val incidentId: String, val reason: String) : Result
    }

    @Synchronized
    fun plan(projectPath: String, registeredPrivatePaths: Set<String>): Plan {
        val project = validate(projectPath, registeredPrivatePaths)
        val scan = inspect(project)
        return Plan(projectPath, scan.files, scan.dirs, scan.bytes, owner, scan.fingerprint)
    }

    @Synchronized
    fun delete(plan: Plan, registeredPrivatePaths: Set<String>): Result {
        if (plan.owner != owner) return Result.Rejected("删除确认已过期，请重新检查项目。")
        val project = try {
            validate(plan.projectPath, registeredPrivatePaths).also {
                if (inspect(it).fingerprint != plan.fingerprint) {
                    return Result.Rejected("确认后项目已有变更，请重新检查，不会删除。")
                }
            }
        } catch (_: IOException) {
            return Result.Rejected("项目不能安全读取，未删除。请重新检查。")
        } catch (_: IllegalArgumentException) {
            return Result.Rejected("项目不再符合本地删除条件，未删除。")
        }
        val incident = UUID.randomUUID().toString()
        val slot = try {
            val quarantine = project.parent.parent.resolve(".private-project-quarantine")
            if (Files.notExists(quarantine, NOFOLLOW_LINKS)) {
                try { Files.createDirectory(quarantine) } catch (_: java.nio.file.FileAlreadyExistsException) { }
            }
            verifyDirectory(quarantine)
            Files.createDirectory(quarantine.resolve(incident))
        } catch (_: IOException) {
            return Result.Rejected("无法建立本机隔离区，未删除。")
        }
        val isolated = slot.resolve("project")
        try {
            validate(plan.projectPath, registeredPrivatePaths)
            verifyDirectory(slot)
            Files.move(project, isolated, ATOMIC_MOVE)
        } catch (_: IOException) {
            // If a provider reports failure after the move, preserve and report the detached data.
            if (Files.exists(isolated, NOFOLLOW_LINKS)) {
                return Result.Quarantined(incident, "移动报告异常，已保留隔离副本。")
            }
            runCatching { Files.deleteIfExists(slot) }
            return Result.Rejected("无法原子移出项目，未删除。")
        } catch (_: IllegalArgumentException) {
            runCatching { Files.deleteIfExists(slot) }
            return Result.Rejected("项目不再符合本地删除条件，未删除。")
        }
        return try {
            // Refuse to erase a replaced or modified tree even if it changed between scan and move.
            if (inspect(isolated).fingerprint != plan.fingerprint) {
                Result.Quarantined(incident, "移动期间项目发生变化，已保留隔离副本。")
            } else {
                sweep(isolated)
                Files.deleteIfExists(slot)
                Result.Deleted
            }
        } catch (_: IOException) {
            Result.Quarantined(incident, "项目已移出列表，但隔离区仍有未清理的文件。")
        }
    }

    /**
     * Creates a ZIP only into caller-owned fresh private staging. Closes the supplied stream.
     * Discard the entire staging file if this method throws. Never pass a user destination here.
     * This exports only the same plan and does not grant deletion or modify the live project.
     */
    @Synchronized
    fun writeZip(plan: Plan, registeredPrivatePaths: Set<String>, output: OutputStream) {
        output.use { staging ->
            require(plan.owner == owner) { "导出计划已过期，请重新检查项目。" }
            require(plan.totalBytes <= EXPORT_MAX_BYTES &&
                plan.fileCount.toLong() + plan.directoryCount <= EXPORT_MAX_ENTRIES) {
                "此项目超过 ZIP 导出上限：512 MiB 或 30,000 个文件与目录。"
            }
            val project = validate(plan.projectPath, registeredPrivatePaths)
            if (inspect(project, enforceExportLimit = true).fingerprint != plan.fingerprint) {
                throw IOException("项目已变化，请重新检查后导出。")
            }
            ZipOutputStream(staging).use { archive ->
                val written = inspect(project, archive, enforceExportLimit = true)
                if (written.fingerprint != plan.fingerprint ||
                    inspect(project, enforceExportLimit = true).fingerprint != plan.fingerprint) {
                    throw IOException("导出期间项目发生变化；未生成可用 ZIP。")
                }
                archive.finish()
            }
        }
    }

    private fun validate(projectPath: String, registeredPrivatePaths: Set<String>): Path {
        require(projectPath in registeredPrivatePaths) { "只能删除仍在登记的本机项目。" }
        // Resolve only the trusted app-provided parent (Android may alias its data root).
        // Neither the workspace root itself nor any path within it may be a symlink.
        val root = suppliedRoot.parent.toRealPath().resolve(suppliedRoot.fileName)
        verifyDirectory(root)
        val registered = Paths.get(projectPath)
        require(registered.isAbsolute && registered.normalize() == registered &&
            (registered.parent == suppliedRoot || registered.parent == root)) { "只能删除项目目录下的直接子目录。" }
        require(!registered.fileName.toString().equals("default", ignoreCase = true)) {
            "不能删除默认项目。"
        }
        val project = root.resolve(registered.fileName)
        verifyDirectory(project)
        return project
    }

    /** Reject even an in-tree symlink. NOFOLLOW on file opens, no FOLLOW_LINKS during visits. */
    private fun verifyDirectory(path: Path) {
        val attrs = Files.readAttributes(path, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
        if (!attrs.isDirectory || attrs.isSymbolicLink || path.toRealPath() != path) {
            throw IOException("不是普通的本机目录。")
        }
    }

    private data class Scan(val files: Int, val dirs: Int, val bytes: Long, val fingerprint: String)

    private fun inspect(base: Path, archive: ZipOutputStream? = null, enforceExportLimit: Boolean = false): Scan {
        verifyDirectory(base)
        val entries = TreeMap<String, String>()
        val buf = ByteArray(64 * 1024)
        var files = 0
        var dirs = 0
        var bytes = 0L
        Files.walkFileTree(base, object : SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                ensureWithin(base, dir)
                verifyDirectory(dir)
                if (dir != base) {
                    dirs++
                    if (enforceExportLimit && dirs.toLong() + files > EXPORT_MAX_ENTRIES) {
                        throw IOException("项目超过 ZIP 目录数量上限。")
                    }
                    if (archive != null) {
                        archive.putNextEntry(ZipEntry(zipName(base, dir) + "/"))
                        archive.closeEntry()
                    }
                }
                entries[base.relativize(dir).toString()] = "D|${stamp(attrs)}"
                return FileVisitResult.CONTINUE
            }

            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                ensureWithin(base, file)
                if (!attrs.isRegularFile || attrs.isSymbolicLink || file.toRealPath() != file) {
                    throw IOException("项目内含链接或特殊文件，未删除。")
                }
                if (enforceExportLimit &&
                    (dirs.toLong() + files >= EXPORT_MAX_ENTRIES || attrs.size() > EXPORT_MAX_BYTES - bytes)) {
                    throw IOException("项目超过 ZIP 导出上限。")
                }
                val digest = MessageDigest.getInstance("SHA-256")
                var read = 0L
                if (archive != null) archive.putNextEntry(ZipEntry(zipName(base, file)))
                Files.newInputStream(file, NOFOLLOW_LINKS).use { src ->
                    while (true) {
                        val count = src.read(buf)
                        if (count < 0) break
                        digest.update(buf, 0, count)
                        read += count
                        if (enforceExportLimit && read > EXPORT_MAX_BYTES - bytes) throw IOException("项目超过 ZIP 导出上限。")
                        archive?.write(buf, 0, count)
                    }
                }
                archive?.closeEntry()
                val after = Files.readAttributes(file, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
                if (!after.isRegularFile || after.isSymbolicLink || stamp(after) != stamp(attrs) ||
                    after.size() != read || Long.MAX_VALUE - bytes < read) {
                    throw IOException("检查期间文件发生变化。")
                }
                files++
                bytes += read
                entries[base.relativize(file).toString()] = "F|${stamp(attrs)}|${digest.finishHex()}"
                return FileVisitResult.CONTINUE
            }

            override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult {
                if (exc != null) throw exc
                val attrs = Files.readAttributes(dir, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
                if (!attrs.isDirectory || attrs.isSymbolicLink ||
                    entries[base.relativize(dir).toString()] != "D|${stamp(attrs)}") {
                    throw IOException("检查期间目录发生变化。")
                }
                return FileVisitResult.CONTINUE
            }
        })
        val fingerprint = MessageDigest.getInstance("SHA-256")
        entries.forEach { (name, metadata) ->
            val encoded = name.toByteArray(Charsets.UTF_8)
            fingerprint.update(encoded.size.toString().toByteArray(Charsets.US_ASCII))
            fingerprint.update(0.toByte())
            fingerprint.update(encoded)
            fingerprint.update(0.toByte())
            fingerprint.update(metadata.toByteArray(Charsets.UTF_8))
            fingerprint.update(0.toByte())
        }
        return Scan(files, dirs, bytes, fingerprint.finishHex())
    }

    private fun sweep(base: Path) {
        verifyDirectory(base)
        Files.walkFileTree(base, object : SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                ensureWithin(base, dir)
                verifyDirectory(dir)
                return FileVisitResult.CONTINUE
            }

            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                ensureWithin(base, file)
                // Do not follow, and do not erase a different type if a write raced the sweep.
                if (!attrs.isRegularFile || attrs.isSymbolicLink || file.toRealPath() != file) {
                    throw IOException("隔离后文件类型改变。")
                }
                Files.delete(file)
                return FileVisitResult.CONTINUE
            }

            override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult {
                if (exc != null) throw exc
                ensureWithin(base, dir)
                verifyDirectory(dir)
                Files.delete(dir)
                return FileVisitResult.CONTINUE
            }
        })
    }

    private fun zipName(base: Path, path: Path): String {
        ensureWithin(base, path)
        val parts = base.relativize(path).map { it.toString() }
        if (parts.isEmpty() || parts.any {
                it.isEmpty() || it == "." || it == ".." || '\\' in it || ':' in it ||
                    it.any(Char::isISOControl)
            }) throw IOException("项目内有无法安全导出的文件名。")
        val name = parts.joinToString("/")
        if (name.toByteArray(Charsets.UTF_8).size > 4096) throw IOException("ZIP 文件路径过长。")
        return name
    }

    private fun ensureWithin(base: Path, path: Path) {
        if (!path.startsWith(base) || path != path.normalize()) throw IOException("项目路径无效。")
    }

    private fun stamp(attrs: BasicFileAttributes) =
        "${attrs.fileKey()}|${attrs.lastModifiedTime()}|${if (attrs.isDirectory) 0 else attrs.size()}"

    private fun MessageDigest.finishHex() = digest().joinToString("") { "%02x".format(it.toInt() and 255) }
}
