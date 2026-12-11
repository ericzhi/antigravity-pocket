package dev.agypocket.app.workspace

import java.io.File
import java.nio.file.Files

/** Standalone JVM smoke; run only with a generated fixture root under build output. */
fun main(args: Array<String>) {
    val fixture = Files.createTempDirectory(File(args.single()).toPath(), "workspace-text-").toFile()
    try {
        val root = File(fixture, "workspaces").apply { mkdir() }
        val mine = File(root, "alpha").apply { mkdir() }
        val theirs = File(root, "beta").apply { mkdir() }
        val outside = File(fixture, "outside.txt").apply { writeText("outside") }
        val good = File(File(mine, "src").apply { mkdir() }, "test.txt").apply { writeText("base") }
        val other = File(theirs, "test.txt").apply { writeText("beta") }
        val updater = WorkspaceTextUpdates
        val first = updater.read(root, mine, good)
        check(first.text == "base")
        val timestamp = Files.getLastModifiedTime(good.toPath())
        good.writeText("edit")
        Files.setLastModifiedTime(good.toPath(), timestamp)
        check(updater.save(root, mine, good, first.sha256, "draft") is WorkspaceTextUpdates.SaveResult.Conflict)
        check(good.readText() == "edit")
        val rebased = updater.read(root, mine, good)
        val saved = updater.save(root, mine, good, rebased.sha256, "保存")
        check(saved is WorkspaceTextUpdates.SaveResult.Saved) { saved.toString() }
        check(updater.read(root, mine, good).sha256 == saved.sha256 && good.readText() == "保存")
        check(good.parentFile.listFiles().orEmpty().map { it.name } == listOf("test.txt"))

        check(updater.save(root, mine, other, saved.sha256, "bad") is WorkspaceTextUpdates.SaveResult.Rejected)
        check(updater.save(root, mine, outside, saved.sha256, "bad") is WorkspaceTextUpdates.SaveResult.Rejected)
        check(updater.save(root, good.parentFile, good, saved.sha256, "bad") is WorkspaceTextUpdates.SaveResult.Rejected)
        check(updater.save(root, mine, File(mine, "../beta/test.txt"), saved.sha256, "bad") is WorkspaceTextUpdates.SaveResult.Rejected)
        check(other.readText() == "beta" && outside.readText() == "outside")

        val invalid = File(mine, "binary").apply { writeBytes(byteArrayOf(0, -1, 20)) }
        check(runCatching { updater.read(root, mine, invalid) }.exceptionOrNull() is WorkspaceTextUpdates.InvalidDocument)
        val large = File(mine, "large").apply { writeBytes(ByteArray(WorkspaceTextUpdates.MAX_EDIT_BYTES + 1)) }
        check(runCatching { updater.read(root, mine, large) }.exceptionOrNull() is WorkspaceTextUpdates.InvalidDocument)
        check(updater.save(root, mine, good, saved.sha256, "汉".repeat(200_000)) is WorkspaceTextUpdates.SaveResult.Rejected)

        val link = File(mine, "link.txt")
        val nestedLink = File(mine, "nested-link")
        val linked = runCatching {
            Files.createSymbolicLink(link.toPath(), outside.toPath())
            Files.createSymbolicLink(nestedLink.toPath(), theirs.toPath())
            true
        }.getOrDefault(false)
        if (linked) {
            check(runCatching { updater.read(root, mine, link) }.exceptionOrNull() is WorkspaceTextUpdates.InvalidDocument)
            check(updater.save(root, mine, File(nestedLink, "test.txt"), saved.sha256, "bad") is WorkspaceTextUpdates.SaveResult.Rejected)
            check(other.readText() == "beta" && outside.readText() == "outside")
            Files.delete(link.toPath())
            Files.delete(nestedLink.toPath())
        }

        check(good.delete())
        check(updater.save(root, mine, good, saved.sha256, "bad") is WorkspaceTextUpdates.SaveResult.Conflict)
        check(!good.exists())
        println("WORKSPACE_TEXT_PASS same-size=true mtime-reset=true atomic=true scope=true symlink=$linked missing=true")
    } finally {
        // Generated test fixtures only. No existing project or application files.
        fixture.deleteRecursively()
    }
}
