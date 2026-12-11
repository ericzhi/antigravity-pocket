package dev.agypocket.app.storage

import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.FileTime

/**
 * Standalone JVM smoke for the storage primitives (no Android runtime or app data).
 * Compile this file together with SafeStorageTree.kt, then run the Kotlin main class.
 */
fun main(args: Array<String>) {
    val root = Files.createTempDirectory(File(args.single()).toPath(), "storage-boundary-").toFile()
    try {
        val cache = File(root, "cache").apply { mkdir() }
        val files = File(root, "files").apply { mkdir() }
        val temporary = File(cache, QuotaScratch.DIRECTORY).apply { mkdir() }
        val now = System.currentTimeMillis()
        val grace = QuotaScratch.GRACE_MS
        val manager = QuotaScratch(cache) { now }
        fun fixture(parent: File, name: String, text: String, stamp: Long): File =
            File(parent, name).apply {
                writeText(text, Charsets.UTF_8)
                Files.setLastModifiedTime(toPath(), FileTime.fromMillis(stamp))
            }

        val stale = fixture(temporary, "quota-123.json", "reclaim me", now - grace - 1000)
        val staleCredits = fixture(temporary, "credits-456.json", "reclaim me too", now - grace - 1000)
        val fresh = fixture(temporary, "credits-123.json", "still fresh", now - 10)
        val unknown = fixture(temporary, "report.txt", "keep unknown", now - grace - 1000)
        val active = manager.create(credits = false)
        active.writeText("active", Charsets.UTF_8)
        Files.setLastModifiedTime(active.toPath(), FileTime.fromMillis(now - grace - 1000))
        val nested = File(temporary, "nested").apply { mkdir() }
        val noTraverse = fixture(nested, "quota-123.json", "not a module file", now - grace - 1000)
        val otherCache = File(cache, "tmp").apply { mkdir() }
        val engine = fixture(otherCache, "quota-123.json", "engine area", now - grace - 1000)
        val content = fixture(files, "chat-history-v1.json", "existing history", now - grace - 1000)
        val export = fixture(root, "export.md", "existing export", now - grace - 1000)
        val tool = fixture(files, "bash", "existing runtime", now - grace - 1000)
        val link = File(temporary, "quota-777.json")
        val linked = runCatching { Files.createSymbolicLink(link.toPath(), content.toPath()); true }.getOrDefault(false)
        val reclaimed = stale.length() + staleCredits.length()
        check(SafeStorageTree.measure(files.toPath()).bytes == content.length() + tool.length())
        check(manager.eligible() == StorageSize(reclaimed))
        check(manager.clear() == CacheClearResult(reclaimed, 2, 0))
        check(!stale.exists() && !staleCredits.exists())
        check(listOf(fresh, unknown, active, noTraverse, engine, content, export, tool).all { it.exists() })
        if (linked) check(Files.isSymbolicLink(link.toPath()))
        check(manager.eligible().bytes == 0L)
        check(manager.clear() == CacheClearResult(0, 0, 0))
        println("STORAGE_BOUNDARY_PASS removed=2 protected=8 optionalFileSymlink=$linked")
    } finally {
        // Fixture root is a generated descendant of the mutable build output passed by the launcher.
        root.deleteRecursively()
    }
}
