package dev.agypocket.app.terminal

import dev.agypocket.app.binary.AgyBinaryManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader

data class ShellCommandResult(
    val command: String,
    val output: String,
    val exitCode: Int,
)

class LocalShellRunner(private val binaryManager: AgyBinaryManager) {

    suspend fun runCommand(
        command: String,
        cwd: File,
        onOutputLine: ((String) -> Unit)? = null,
    ): ShellCommandResult = withContext(Dispatchers.IO) {
        require(cwd.isDirectory) { "The selected terminal workspace no longer exists" }
        check(binaryManager.ensureBashInstalled()) { "Bash is not available" }

        val pb = ProcessBuilder(binaryManager.bashFile.absolutePath, "-c", command).apply {
            directory(cwd)
            redirectErrorStream(true)
            environment().apply {
                put("HOME", binaryManager.homeDir.absolutePath)
                put("TMPDIR", binaryManager.tmpDir.absolutePath)
                put("PATH", "${binaryManager.binDir.absolutePath}:/system/bin:/system/xbin")
                put("SHELL", binaryManager.bashFile.absolutePath)
                put("TERM", "xterm-256color")
            }
        }

        val proc = pb.start()
        val sb = StringBuilder()
        BufferedReader(InputStreamReader(proc.inputStream, Charsets.UTF_8)).use { reader ->
            while (true) {
                val line = reader.readLine() ?: break
                if (sb.isNotEmpty()) sb.append('\n')
                sb.append(line)
                onOutputLine?.invoke(line)
            }
        }
        val exitCode = proc.waitFor()
        ShellCommandResult(command = command, output = sb.toString(), exitCode = exitCode)
    }
}
