package dev.agypocket.app.ui.settings

import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import dev.agypocket.app.binary.LocalDataTools
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun LocalDataToolsSection() {
    val context = LocalContext.current
    val runtime = remember(context) { LocalDataTools(context.applicationContext) }
    val included = remember(runtime) { runtime.included() }
    if (!included) return
    val scope = rememberCoroutineScope()
    var ready by remember(runtime) { mutableStateOf<Boolean?>(null) }
    var busy by remember(runtime) { mutableStateOf(false) }
    var detail by remember(runtime) { mutableStateOf<String?>(null) }
    LaunchedEffect(runtime) { ready = runtime.ready() }
    Text("本机数据工具", style = MaterialTheme.typography.titleSmall)
    Text(
        if (ready == true) "jq 和 SQLite 已启用。可在 Pocket 终端直接处理 JSON、查询数据库。"
        else "不联网处理 JSON 和 SQLite 数据库。只在这台设备上启用。",
        style = MaterialTheme.typography.bodySmall,
    )
    if (ready == false) {
        Button(enabled = !busy, onClick = {
            busy = true
            detail = null
            scope.launch {
                try {
                    runtime.enable()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    detail = e.message ?: "暂时无法启用。"
                } finally {
                    busy = false
                }
                ready = runtime.ready()
            }
        }) { Text(if (busy) "正在校验…" else "启用 jq 和 SQLite") }
    }
    detail?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
}
