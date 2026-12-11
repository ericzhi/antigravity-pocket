package dev.agypocket.app.ui.preview

import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebView
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/** Workspace review only. Optional read-only stdio is scoped to the visibly shared page. */
@Composable
fun ProjectPreviewDialog(
    workspacePath: String,
    htmlRelativePath: String,
    mcpRegistration: PreviewMcpBridge.Registration? = null,
    onAskPreview: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val preview = remember(workspacePath, htmlRelativePath, context) {
        runCatching {
            val origin = ProjectPreviewOrigin(context, workspacePath)
            origin to origin.page(htmlRelativePath)
        }.getOrNull()
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize().padding(12.dp),
            shape = MaterialTheme.shapes.large,
        ) {
            if (preview == null) {
                Column(Modifier.padding(20.dp)) {
                    Text("无法预览", style = MaterialTheme.typography.titleLarge)
                    Text("请选择当前项目内的普通 HTML 文件。")
                    TextButton(onClick = onDismiss) { Text("返回") }
                }
            } else {
                PreviewContent(
                    preview.first, preview.second, htmlRelativePath, onDismiss,
                    mcpRegistration?.takeIf { it.matches(workspacePath) }, onAskPreview,
                )
            }
        }
    }
}

@Composable
private fun PreviewContent(
    origin: ProjectPreviewOrigin,
    url: String,
    fileName: String,
    onDismiss: () -> Unit,
    mcpRegistration: PreviewMcpBridge.Registration?,
    onAskPreview: (() -> Unit)?,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var mcpShared by remember(origin, mcpRegistration) { mutableStateOf(false) }
    var loaded by remember(origin) { mutableStateOf(false) }
    var showQa by remember(origin) { mutableStateOf(false) }
    var showConsole by remember(origin) { mutableStateOf(false) }
    var selector by remember(origin) { mutableStateOf("") }
    var testValue by remember(origin) { mutableStateOf("") }
    var result by remember(origin) { mutableStateOf("") }
    var snapshot by remember(origin) { mutableStateOf<ImageBitmap?>(null) }
    val logs = remember(origin) { mutableStateListOf<String>() }
    val qa = remember(origin) { ProjectPreviewQa(origin.origin) }
    val view = remember(origin, context) {
        WebView(context).apply {
            origin.configure(this) {
                loaded = it
                if (!it) mcpShared = false
            }
            webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(message: ConsoleMessage): Boolean {
                    while (logs.size >= 60) logs.removeAt(0)
                    val level = message.messageLevel().name
                    logs.add("[$level] 行 ${message.lineNumber()} · ${message.message().take(600)}")
                    return true
                }
            }
        }
    }
    LaunchedEffect(view, url) { view.loadUrl(url) }
    LaunchedEffect(view, mcpShared, mcpRegistration) {
        val registration = mcpRegistration ?: return@LaunchedEffect
        if (!mcpShared) return@LaunchedEffect
        registration.observeSharedPage(
            isAllowed = {
                mcpShared && loaded && view.url?.substringBefore('#') == url.substringBefore('#') &&
                    lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            },
            readPage = { operation ->
                when (operation) {
                    PreviewMcpBridge.Action.INSPECT -> suspendCancellableCoroutine { cont ->
                        qa.inspect(view) { if (cont.isActive) cont.resume(PreviewMcpBridge.Observation(it)) }
                    }
                    PreviewMcpBridge.Action.CONSOLE -> PreviewMcpBridge.Observation(
                        logs.takeLast(12).joinToString("\n") { it.take(180) }.ifBlank { "当前页面没有控制台消息。" }
                    )
                }
            }
        )
        mcpShared = false
    }
    DisposableEffect(view) {
        onDispose { view.stopLoading(); (view.parent as? android.view.ViewGroup)?.removeView(view); view.destroy() }
    }

    Column(Modifier.fillMaxSize().padding(14.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column(Modifier.weight(1f)) {
                Text("项目网页预览", style = MaterialTheme.typography.titleLarge)
                Text(fileName, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            TextButton(onClick = onDismiss) { Text("返回") }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val actions: @Composable () -> Unit = {
                TextButton(onClick = {
                    loaded=false; result=""; snapshot=null; logs.clear(); view.loadUrl(url)
                }) { Text("重新加载") }
                TextButton(enabled = loaded, onClick = {
                    showQa=true; showConsole=false; snapshot=null
                    qa.inspect(view) { result = it }
                }) { Text("检查页面") }
                TextButton(onClick = { showConsole=!showConsole; showQa=false; snapshot=null }) {
                    Text("控制台 · ${logs.count { it.startsWith("[ERROR]") }}")
                }
                TextButton(enabled = loaded, onClick = {
                    showQa = true; showConsole = false
                    runCatching { origin.snapshot(view) }.onSuccess { (file, bitmap) ->
                        snapshot=bitmap.asImageBitmap()
                        result="截图已写入项目的「成果/${file.name}」。若项目是导入的，请再保存回文件夹。"
                    }.onFailure { result="无法保存截图。"; snapshot=null }
                }) { Text("截图") }
            }
            if (maxWidth >= 370.dp) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { actions() }
            } else {
                Row(Modifier.fillMaxWidth().then(Modifier), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = { loaded=false; logs.clear(); view.loadUrl(url) }) { Text("重载") }
                    TextButton(enabled=loaded, onClick = {
                        showQa=true; showConsole=false; snapshot=null; qa.inspect(view) { result=it }
                    }) { Text("检查") }
                    TextButton(onClick = { showConsole=!showConsole; showQa=false }) { Text("控制台") }
                    TextButton(enabled=loaded, onClick = {
                        showQa=true; showConsole=false
                        runCatching { origin.snapshot(view) }.onSuccess { (file, bitmap) ->
                            snapshot=bitmap.asImageBitmap()
                            result="截图：成果/${file.name}"
                        }.onFailure { result="无法保存截图。"; snapshot=null }
                    }) { Text("截图") }
                }
            }
        }
        HorizontalDivider()
        if (mcpRegistration != null) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(enabled = loaded || mcpShared, onClick = { mcpShared = !mcpShared }) {
                    Text(if (mcpShared) "停止共享预览" else "允许助手读取本页")
                }
                if (mcpShared && onAskPreview != null) {
                    TextButton(onClick = onAskPreview) { Text("请助手检查本页") }
                }
            }
            if (mcpShared) Text(
                "当前页面的可见控件和控制台内容可发送给本对话的模型。不要在这里输入真实密码或密钥。",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        AndroidView(factory = { view }, modifier = Modifier.weight(1f).fillMaxWidth())
        if (showQa || showConsole) {
            HorizontalDivider()
            Column(Modifier.fillMaxWidth().heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
                if (showConsole) {
                    Text(if (logs.isEmpty()) "暂无日志。" else logs.joinToString("\n"), fontFamily = FontFamily.Monospace)
                } else {
                    if (result.isNotEmpty()) Text(result, fontFamily = FontFamily.Monospace)
                    snapshot?.let { Image(bitmap=it, contentDescription="网页截图", modifier=Modifier.height(100.dp)) }
                    OutlinedTextField(
                        value=selector, onValueChange={ selector=it.take(120) }, singleLine=true,
                        label={ Text("测试控件，例如 #submit") }, modifier=Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value=testValue, onValueChange={ testValue=it.take(500) }, singleLine=true,
                        label={ Text("测试文字") }, modifier=Modifier.fillMaxWidth(),
                    )
                    Row {
                        TextButton(enabled = loaded, onClick = {
                            qa.fill(view, selector, testValue) { result=it }
                        }) { Text("填写") }
                        TextButton(enabled = loaded, onClick = {
                            qa.click(view, selector) { result=it }
                        }) { Text("点控件") }
                    }
                }
                TextButton(onClick = { showQa=false; showConsole=false; snapshot=null }) { Text("收起") }
            }
        }
    }
}
