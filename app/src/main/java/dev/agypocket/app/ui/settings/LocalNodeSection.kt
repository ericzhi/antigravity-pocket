package dev.agypocket.app.ui.settings

import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import dev.agypocket.app.binary.LocalNodeRuntime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun LocalNodeSection() {
    val context = LocalContext.current
    val tool = remember(context) { LocalNodeRuntime(context.applicationContext) }
    if (!remember(tool) { tool.included() }) return
    var ready by remember(tool) { mutableStateOf<Boolean?>(null) }
    var busy by remember(tool) { mutableStateOf(false) }
    var error by remember(tool) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(tool) { ready = tool.ready() }
    Text("本机 Node.js", style = MaterialTheme.typography.titleSmall)
    Text(
        if (ready == true) "Node.js、npm 和 npx 已启用。可在 Pocket 终端使用。"
        else "在这台设备上运行 JavaScript。启用工具不会自动安装 npm 包或 MCP 服务。",
        style = MaterialTheme.typography.bodySmall,
    )
    if (ready == false) {
        Button(enabled = !busy, onClick = {
            busy = true
            error = null
            scope.launch {
                try {
                    tool.enable()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    error = e.message ?: "暂时无法启用。"
                } finally { busy = false }
                ready = tool.ready()
            }
        }) { Text(if (busy) "正在校验并启动测试…" else "启用 Node.js") }
    }
    error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
}
