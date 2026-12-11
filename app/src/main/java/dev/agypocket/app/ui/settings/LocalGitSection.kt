package dev.agypocket.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.agypocket.app.binary.LocalGitRuntime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun LocalGitSection() {
    val context = LocalContext.current
    val tool = remember(context) { LocalGitRuntime(context.applicationContext) }
    val scope = rememberCoroutineScope()
    var available by remember { mutableStateOf(false) }
    var ready by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(tool) {
        val state = withContext(Dispatchers.IO) { runCatching { tool.included() to tool.ready() }.getOrDefault(false to false) }
        available = state.first
        ready = state.second
    }
    if (!available && !ready) return
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Git · 本机版本管理", style = MaterialTheme.typography.titleSmall)
        Text(if (ready) "Git ${LocalGitRuntime.VERSION} 已启用：可以建仓库、查看改动、提交和管理分支。"
             else "启用后可在平板本机用 Git，不下载任何文件。该版本不支持 Git HTTPS/SSH。",
            style = MaterialTheme.typography.bodySmall)
        if (ready) Text("不含 HTTPS/SSH，也未启用子代理自动隔离。", style = MaterialTheme.typography.bodySmall)
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (!ready) OutlinedButton(enabled = !busy, onClick = {
            scope.launch {
                busy = true
                error = null
                try { tool.enable(); ready = withContext(Dispatchers.IO) { tool.ready() } }
                catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                catch (e: Exception) { error = e.message ?: "未能启用本机 Git。" }
                finally { busy = false }
            }
        }) { Text(if (busy) "正在启用…" else "离线启用 Git") }
    }
}
