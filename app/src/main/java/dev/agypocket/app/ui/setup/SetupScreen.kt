package dev.agypocket.app.ui.setup

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.agypocket.app.acp.OAuthLoginState
import dev.agypocket.app.binary.InstallProgress

@Composable
fun SetupScreen(
    isBinaryInstalled: Boolean,
    installedVersion: String?,
    platformLabel: String,
    installProgress: InstallProgress?,
    installError: String?,
    oauthState: OAuthLoginState,
    authError: String?,
    isConnecting: Boolean,
    onInstallBinary: () -> Unit,
    onStartOAuth: () -> Unit,
    onSubmitOAuthCode: (String) -> Unit,
    onSubmitApiKey: (String) -> Unit,
    onConnectExisting: () -> Unit,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var selectedTab by remember { mutableIntStateOf(0) }
    var oauthCodeInput by remember { mutableStateOf("") }
    var apiKeyInput by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Spacer(Modifier.height(8.dp))

        // Header
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(26.dp),
                )
            }
            Spacer(Modifier.width(14.dp))
            Column {
                Text(
                    text = "Antigravity Pocket",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = "开源原生 Android 客户端 · 基于官方 agy ACP",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // Step 1: Official Binary Download
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "1. 官方 agy 原生引擎",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    if (isBinaryInstalled) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "v${installedVersion ?: "已安装"}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.tertiary,
                            )
                        }
                    }
                }

                Text(
                    text = "本应用不内置闭源程序，直接从 Google 官方发布清单下载 $platformLabel 原生二进制并执行 SHA-512 校验，无需安装 Termux。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                when (installProgress) {
                    is InstallProgress.FetchingManifest -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text("正在查询 Google 官方版本清单 (${installProgress.platform})...", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    is InstallProgress.Downloading -> {
                        val mbDone = installProgress.bytesRead / (1024f * 1024f)
                        val mbTotal = if (installProgress.totalBytes > 0) installProgress.totalBytes / (1024f * 1024f) else 0f
                        val ratio = if (installProgress.totalBytes > 0) {
                            (installProgress.bytesRead.toFloat() / installProgress.totalBytes.toFloat()).coerceIn(0f, 1f)
                        } else null

                        Text(
                            text = if (mbTotal > 0f) {
                                "正在下载 v${installProgress.version} (%.1f / %.1f MB)".format(mbDone, mbTotal)
                            } else {
                                "正在下载 v${installProgress.version} (%.1f MB)".format(mbDone)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (ratio != null) {
                            LinearProgressIndicator(
                                progress = { ratio },
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)),
                            )
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    }
                    is InstallProgress.Verifying -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Shield, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("正在校验 SHA-512 安全指纹...", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    is InstallProgress.Extracting -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text("正在解压原生二进制文件...", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    else -> {
                        if (!isBinaryInstalled) {
                            Button(
                                onClick = onInstallBinary,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("下载并安装官方 agy 引擎")
                            }
                        }
                    }
                }

                if (!installError.isNullOrBlank()) {
                    Text(
                        text = installError,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    OutlinedButton(
                        onClick = onInstallBinary,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text("重试下载")
                    }
                }
            }
        }

        // Step 2: Login (enabled once binary is installed)
        if (isBinaryInstalled) {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "2. 登录并连接",
                        style = MaterialTheme.typography.titleMedium,
                    )

                    TabRow(selectedTabIndex = selectedTab) {
                        Tab(
                            selected = selectedTab == 0,
                            onClick = { selectedTab = 0 },
                            text = { Text("Google 账号") },
                            icon = { Icon(Icons.AutoMirrored.Rounded.Login, null, modifier = Modifier.size(18.dp)) },
                        )
                        Tab(
                            selected = selectedTab == 1,
                            onClick = { selectedTab = 1 },
                            text = { Text("Gemini API Key") },
                            icon = { Icon(Icons.Rounded.Key, null, modifier = Modifier.size(18.dp)) },
                        )
                    }

                    if (selectedTab == 0) {
                        when (oauthState) {
                            is OAuthLoginState.Idle, is OAuthLoginState.Failed -> {
                                Text(
                                    text = "调用官方 agy acp --login 生成 Google 授权链接，在浏览器登录完成后粘贴授权码即可，凭据仅保存在本机应用私有目录。",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (oauthState is OAuthLoginState.Failed) {
                                    Text(
                                        text = oauthState.error,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                                Button(
                                    onClick = onStartOAuth,
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                ) {
                                    Text("获取 Google 登录链接")
                                }
                                OutlinedButton(
                                    onClick = onConnectExisting,
                                    enabled = !isConnecting,
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                ) {
                                    Text("我之前已登录过，直接连接")
                                }
                            }
                            is OAuthLoginState.Starting -> {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                    Spacer(Modifier.width(10.dp))
                                    Text("正在生成 Google 授权链接...")
                                }
                            }
                            is OAuthLoginState.WaitingForCode -> {
                                Button(
                                    onClick = {
                                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(oauthState.authUrl))
                                        context.startActivity(intent)
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                ) {
                                    Icon(Icons.Rounded.OpenInBrowser, null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("在浏览器中打开 Google 登录")
                                }
                                OutlinedTextField(
                                    value = oauthCodeInput,
                                    onValueChange = { oauthCodeInput = it },
                                    label = { Text("粘贴授权码或完整回调链接") },
                                    singleLine = true,
                                    trailingIcon = {
                                        IconButton(onClick = {
                                            clipboard.getText()?.text?.trim()?.let { oauthCodeInput = it }
                                        }) {
                                            Icon(Icons.Rounded.ContentPaste, contentDescription = "Paste")
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                )
                                Button(
                                    onClick = { onSubmitOAuthCode(oauthCodeInput) },
                                    enabled = oauthCodeInput.isNotBlank(),
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                ) {
                                    Text("提交授权码并进入对话")
                                }
                            }
                            is OAuthLoginState.Submitting -> {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                    Spacer(Modifier.width(10.dp))
                                    Text("正在验证授权码...")
                                }
                            }
                            is OAuthLoginState.Success -> {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.CheckCircle, null, tint = MaterialTheme.colorScheme.tertiary)
                                    Spacer(Modifier.width(8.dp))
                                    Text("登录成功，正在连接 ACP 引擎...")
                                }
                            }
                        }
                    } else {
                        Text(
                            text = "输入个人 Gemini API Key 直接启动 ACP 引擎（来自 Google AI Studio）。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedTextField(
                            value = apiKeyInput,
                            onValueChange = { apiKeyInput = it },
                            label = { Text("Gemini API Key") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                        )
                        Button(
                            onClick = { onSubmitApiKey(apiKeyInput) },
                            enabled = apiKeyInput.isNotBlank() && !isConnecting,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            if (isConnecting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            Text("使用 API Key 连接")
                        }
                    }

                    if (!authError.isNullOrBlank()) {
                        Text(
                            text = authError,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
    }
}
