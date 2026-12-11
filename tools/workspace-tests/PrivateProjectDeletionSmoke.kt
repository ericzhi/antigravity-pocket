package dev.agypocket.app.workspace

import java.nio.file.Files
import java.nio.file.Path
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

/**
 * Standalone JVM regression fixture. No Gradle/Android, no app files. Compile alongside
 * PrivateProjectDeletion.kt, then run dev.agypocket.app.workspace.PrivateProjectDeletionSmokeKt.
 */
fun main() {
    val fixture = Files.createTempDirectory("pocket-private-project-fixture-").toRealPath()
    try {
        val appFiles = Files.createDirectory(fixture.resolve("files"))
        val workspaces = Files.createDirectory(appFiles.resolve("workspaces"))
        val external = Files.createDirectory(fixture.resolve("documents"))
        val externalFile = Files.write(external.resolve("must-not-touch.txt"), "external".toByteArray())
        val default = Files.createDirectory(workspaces.resolve("default"))
        val mr = Files.createDirectory(workspaces.resolve("managed-saf-copy"))
        val selected = Files.createDirectory(workspaces.resolve("selected"))
        val nested = Files.createDirectory(selected.resolve("nested"))
        val text = Files.write(nested.resolve("note.txt"), byteArrayOf(10, 20, 30))
        val empty = Files.createDirectory(selected.resolve("empty"))
        val other = Files.createDirectory(workspaces.resolve("other-private"))
        val otherFile = Files.write(other.resolve("other.txt"), "keep".toByteArray())
        val service = PrivateProjectDeletion(workspaces.toFile())
        val registered = setOf(selected.toString(), other.toString(), default.toString())
        val initial = service.plan(selected.toString(), registered)
        check(initial.fileCount == 1 && initial.directoryCount == 2 && initial.totalBytes == 3L)
        fun denied(path: Path, allowlist: Set<String>) {
            check(runCatching { service.plan(path.toString(), allowlist) }.isFailure)
        }
        denied(default, registered)
        denied(external, setOf(external.toString()))
        denied(nested, setOf(nested.toString()))
        denied(mr, registered)
        denied(selected.resolve("..").resolve("selected"), setOf(selected.resolve("..").resolve("selected").toString()))
        check(service.delete(initial, setOf(other.toString())) is PrivateProjectDeletion.Result.Rejected)
        check(PrivateProjectDeletion(workspaces.toFile()).delete(initial, registered) is PrivateProjectDeletion.Result.Rejected)
        check(Files.exists(text))

        // Same-size edit with identical timestamps must not pass stale-plan checking.
        val time = Files.getLastModifiedTime(text)
        Files.write(text, byteArrayOf(40, 50, 60))
        Files.setLastModifiedTime(text, time)
        check(service.delete(initial, registered) is PrivateProjectDeletion.Result.Rejected)
        check(Files.readAllBytes(text).contentEquals(byteArrayOf(40, 50, 60)))
        check(runCatching { service.writeZip(initial, registered, ByteArrayOutputStream()) }.isFailure)

        val beforeAddition = service.plan(selected.toString(), registered)
        Files.write(empty.resolve("arrived.txt"), byteArrayOf(2))
        check(service.delete(beforeAddition, registered) is PrivateProjectDeletion.Result.Rejected)
        check(Files.exists(text))

        var symlinkTest = "unavailable on this filesystem"
        val childLink = selected.resolve("outside-link")
        if (runCatching { Files.createSymbolicLink(childLink, external) }.isSuccess) {
            denied(selected, registered)
            val workspaceLink = workspaces.resolve("linked-project")
            Files.createSymbolicLink(workspaceLink, external)
            denied(workspaceLink, registered + workspaceLink.toString())
            Files.delete(workspaceLink)
            Files.delete(childLink)
            symlinkTest = "PASS"
        }
        val final = service.plan(selected.toString(), registered)
        check(final.fileCount == 2 && final.directoryCount == 2 && final.totalBytes == 4L)
        val staged = ByteArrayOutputStream()
        service.writeZip(final, registered, staged)
        val zipped = mutableMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(staged.toByteArray())).use { zip ->
            while (true) {
                val item = zip.nextEntry ?: break
                zipped[item.name] = zip.readBytes()
                zip.closeEntry()
            }
        }
        check(zipped.keys == setOf("nested/", "empty/", "nested/note.txt", "empty/arrived.txt"))
        check(zipped["nested/note.txt"]!!.contentEquals(byteArrayOf(40, 50, 60)))
        check(zipped["empty/arrived.txt"]!!.contentEquals(byteArrayOf(2)))
        check(Files.exists(text)) // staging did not delete or modify the live project.
        check(service.delete(final, registered) is PrivateProjectDeletion.Result.Deleted)
        check(Files.notExists(selected))
        check(Files.readAllBytes(externalFile).decodeToString() == "external")
        check(Files.readAllBytes(otherFile).decodeToString() == "keep")
        check(Files.isDirectory(default) && Files.isDirectory(mr))
        val quarantine = appFiles.resolve(".private-project-quarantine")
        check(Files.newDirectoryStream(quarantine).use { !it.iterator().hasNext() })
        check(service.delete(final, registered) is PrivateProjectDeletion.Result.Rejected)
        println("PASS: counts, registered scope, default guard, nested/alias rejection, stale and cross-service plans, relative ZIP and atomic deletion; symlinks=$symlinkTest")
    } finally {
        // Only the program's fresh system temp fixture, no FOLLOW_LINKS flag.
        check(fixture.fileName.toString().startsWith("pocket-private-project-fixture-"))
        Files.walk(fixture).use { paths -> paths.sorted(Comparator.reverseOrder()).forEach(Files::deleteIfExists) }
    }
}
