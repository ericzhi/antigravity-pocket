package dev.agypocket.app.ui.workbench

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.agypocket.app.acp.TerminalLine
import dev.agypocket.app.acp.ToolCallItem
import dev.agypocket.app.acp.WorkbenchTab
import dev.agypocket.app.workspace.CustomizationEntry
import dev.agypocket.app.workspace.FileEntry

@Composable
fun RightWorkbenchPane(
    activeTab: WorkbenchTab,
    workspaceName: String,
    files: List<FileEntry>,
    openFilePath: String?,
    openFileName: String?,
    openFileContent: String,
    openFileDirty: Boolean,
    skills: List<CustomizationEntry>,
    agents: List<CustomizationEntry>,
    rulesAndConfigs: List<CustomizationEntry>,
    terminalHistory: List<TerminalLine>,
    isRunningTerminal: Boolean,
    isRealBashReady: Boolean,
    isBusyboxReady: Boolean,
    toolCalls: List<ToolCallItem>,
    stderrLogs: List<String>,
    onSelectTab: (WorkbenchTab) -> Unit,
    onClosePane: () -> Unit,
    onRefreshFiles: () -> Unit,
    onOpenFile: (String, String) -> Unit,
    onEditFileContent: (String) -> Unit,
    onSaveOpenFile: () -> Unit,
    onCloseOpenFile: () -> Unit,
    onCreateFile: (String, Boolean) -> Unit,
    onDeleteFile: (String) -> Unit,
    onMentionFileInChat: (String) -> Unit,
    onRunTerminalCommand: (String) -> Unit,
    onClearTerminal: () -> Unit,
    onCreateSkill: (String, String) -> Unit,
    onCreateAgent: (String, String) -> Unit,
    onReloadAcp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxHeight()
            .background(MaterialTheme.colorScheme.surface),
    ) {
        // Refined Material 3 tonal pill tab bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                WorkbenchTab.entries.forEach { tab ->
                    val selected = tab == activeTab
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(
                                if (selected) MaterialTheme.colorScheme.primaryContainer
                                else Color.Transparent
                            )
                            .clickable { onSelectTab(tab) }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = when (tab) {
                                WorkbenchTab.SKILLS -> "方法与规则"
                                WorkbenchTab.AGENTS -> "分工与连接"
                                else -> tab.label
                            },
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            ),
                            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            IconButton(onClick = onClosePane, modifier = Modifier.size(30.dp)) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "收起右侧工作台",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(17.dp),
                )
            }
        }
        HorizontalDivider(thickness = 0.6.dp, color = MaterialTheme.colorScheme.outlineVariant)

        if (openFilePath != null && (activeTab == WorkbenchTab.FILES || activeTab == WorkbenchTab.SKILLS || activeTab == WorkbenchTab.AGENTS)) {
            InlineCodeEditor(
                fileName = openFileName ?: openFilePath.substringAfterLast('/'),
                filePath = openFilePath,
                content = openFileContent,
                isDirty = openFileDirty,
                onContentChange = onEditFileContent,
                onSave = onSaveOpenFile,
                onClose = onCloseOpenFile,
                onMentionInChat = { onMentionFileInChat(openFileName ?: openFilePath) },
            )
            return
        }

        when (activeTab) {
            WorkbenchTab.FILES -> FilesExplorerTab(
                workspaceName = workspaceName,
                files = files,
                onRefresh = onRefreshFiles,
                onOpenFile = { entry -> onOpenFile(entry.absolutePath, entry.relativePath) },
                onCreate = onCreateFile,
                onDelete = onDeleteFile,
                onMention = onMentionFileInChat,
            )
            WorkbenchTab.TERMINAL -> IntegratedTerminalTab(
                workspaceName = workspaceName,
                history = terminalHistory,
                isRunning = isRunningTerminal,
                isRealBashReady = isRealBashReady,
                isBusyboxReady = isBusyboxReady,
                onRunCommand = onRunTerminalCommand,
                onClear = onClearTerminal,
            )
            WorkbenchTab.SKILLS -> SkillsAndRulesTab(
                skills = skills,
                rules = rulesAndConfigs.filter { it.name.endsWith(".md") },
                onOpenItem = { item -> onOpenFile(item.filePath, item.name) },
                onCreateSkill = onCreateSkill,
                onReloadAcp = onReloadAcp,
            )
            WorkbenchTab.AGENTS -> AgentsAndMcpTab(
                agents = agents,
                configs = rulesAndConfigs.filter { it.name.contains("settings.json") },
                onOpenItem = { item -> onOpenFile(item.filePath, item.name) },
                onCreateAgent = onCreateAgent,
                onReloadAcp = onReloadAcp,
            )
            WorkbenchTab.ACTIVITY -> ActivityAndLogsTab(
                toolCalls = toolCalls,
                stderrLogs = stderrLogs,
            )
        }
    }
}

@Composable
private fun FilesExplorerTab(
    workspaceName: String,
    files: List<FileEntry>,
    onRefresh: () -> Unit,
    onOpenFile: (FileEntry) -> Unit,
    onCreate: (String, Boolean) -> Unit,
    onDelete: (String) -> Unit,
    onMention: (String) -> Unit,
) {
    var showCreateDialog by remember { mutableStateOf<Boolean?>(null) }
    var newName by remember { mutableStateOf("") }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "工作区 · $workspaceName",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Row {
                IconButton(onClick = { showCreateDialog = false }, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Rounded.Add, contentDescription = "新建文件", modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = { showCreateDialog = true }, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Rounded.CreateNewFolder, contentDescription = "新建文件夹", modifier = Modifier.size(17.dp))
                }
                IconButton(onClick = onRefresh, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "刷新", modifier = Modifier.size(17.dp))
                }
            }
        }

        if (files.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(
                    text = "当前工作区暂无文件\n点击右上角「+」新建文件，或直接让助手帮你创建项目",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                items(files, key = { it.absolutePath }) { entry ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(enabled = !entry.isDirectory) { onOpenFile(entry) }
                            .padding(
                                start = (10 + entry.depth * 14).dp,
                                end = 6.dp,
                                top = 7.dp,
                                bottom = 7.dp,
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = if (entry.isDirectory) Icons.Rounded.Folder else Icons.AutoMirrored.Rounded.InsertDriveFile,
                            contentDescription = null,
                            tint = if (entry.isDirectory) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(17.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = entry.name,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (!entry.isDirectory) {
                            Text(
                                text = "@引用",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { onMention(entry.relativePath) }
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                        IconButton(
                            onClick = { onDelete(entry.absolutePath) },
                            modifier = Modifier.size(26.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "删除",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier.size(15.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog != null) {
        val isDir = showCreateDialog == true
        AlertDialog(
            onDismissRequest = { showCreateDialog = null; newName = "" },
            title = { Text(if (isDir) "新建文件夹" else "新建文件") },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text(if (isDir) "目录路径（如 src/utils）" else "文件路径（如 main.sh）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(onClick = {
                    if (newName.isNotBlank()) {
                        onCreate(newName.trim(), isDir)
                        newName = ""
                        showCreateDialog = null
                    }
                }) { Text("创建") }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = null; newName = "" }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun InlineCodeEditor(
    fileName: String,
    filePath: String,
    content: String,
    isDirty: Boolean,
    onContentChange: (String) -> Unit,
    onSave: () -> Unit,
    onClose: () -> Unit,
    onMentionInChat: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose, modifier = Modifier.size(30.dp)) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回列表", modifier = Modifier.size(18.dp))
            }
            Column(modifier = Modifier.weight(1f).padding(horizontal = 6.dp)) {
                Text(
                    text = if (isDirty) "$fileName（未保存）" else fileName,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = filePath.substringAfter("/files/"),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            TextButton(onClick = onMentionInChat, contentPadding = PaddingValues(horizontal = 8.dp)) {
                Text("@引用", fontSize = 12.sp)
            }
            IconButton(onClick = onSave, enabled = isDirty, modifier = Modifier.size(32.dp)) {
                Icon(
                    imageVector = Icons.Rounded.Save,
                    contentDescription = "保存",
                    tint = if (isDirty) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                    modifier = Modifier.size(19.dp),
                )
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(Color(0xFF0E1117))
                .padding(14.dp),
        ) {
            BasicTextField(
                value = content,
                onValueChange = onContentChange,
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    color = Color(0xFFE6EDF3),
                ),
                cursorBrush = SolidColor(Color(0xFF8AB4F8)),
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun IntegratedTerminalTab(
    workspaceName: String,
    history: List<TerminalLine>,
    isRunning: Boolean,
    isRealBashReady: Boolean,
    isBusyboxReady: Boolean,
    onRunCommand: (String) -> Unit,
    onClear: () -> Unit,
) {
    var cmdInput by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(history.size) {
        if (history.isNotEmpty()) listState.animateScrollToItem(history.lastIndex)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Rounded.Terminal, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                Text(
                    text = buildString {
                        append(if (isRealBashReady) "GNU Bash 5.2" else "sh 兼容壳")
                        if (isBusyboxReady) append(" + BusyBox")
                        append(" · $workspaceName")
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = "清空",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClick = onClear)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }

        // Quick command pills
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(start = 12.dp, end = 12.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            listOf(
                "查看文件" to "ls -la",
                "Bash 版本" to "bash --version | head -n 1",
                "当前路径" to "pwd",
                "可用工具" to "ls -1 \$HOME/../bin",
            ).forEach { (title, cmd) ->
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .clickable(enabled = !isRunning) { onRunCommand(cmd) }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 10.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xFF0E1117)),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (history.isEmpty()) {
                item {
                    Text(
                        text = "内置 GNU Bash 终端已就绪（当前目录：workspaces/$workspaceName）\n输入命令按回车即可执行。",
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                        color = Color(0xFF8B949E),
                    )
                }
            }
            items(history, key = { it.id }) { line ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "$ ${line.command}",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = Color(0xFF8AB4F8),
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = if (line.exitCode == 0) "成功" else "退出 ${line.exitCode}",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (line.exitCode == 0) Color(0xFF6DD58C) else Color(0xFFF28B82),
                        )
                    }
                    if (line.output.isNotBlank()) {
                        Text(
                            text = line.output,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                            ),
                            color = Color(0xFFE6EDF3),
                        )
                    }
                }
            }
        }

        // Terminal input bar (Enter executes on physical keyboard!)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "$ ",
                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.primary,
            )
            Box(modifier = Modifier.weight(1f)) {
                if (cmdInput.isEmpty()) {
                    Text(
                        text = "输入 Bash 命令后回车执行...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                    )
                }
                BasicTextField(
                    value = cmdInput,
                    onValueChange = { cmdInput = it },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .onPreviewKeyEvent { ev ->
                            if (ev.type == KeyEventType.KeyDown && ev.key == Key.Enter && !isRunning) {
                                val c = cmdInput.trim()
                                if (c.isNotEmpty()) {
                                    cmdInput = ""
                                    onRunCommand(c)
                                }
                                true
                            } else false
                        },
                )
            }
            if (isRunning) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            } else {
                IconButton(
                    onClick = {
                        val c = cmdInput.trim()
                        if (c.isNotEmpty()) {
                            cmdInput = ""
                            onRunCommand(c)
                        }
                    },
                    enabled = cmdInput.isNotBlank(),
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = "执行", tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@Composable
private fun SkillsAndRulesTab(
    skills: List<CustomizationEntry>,
    rules: List<CustomizationEntry>,
    onOpenItem: (CustomizationEntry) -> Unit,
    onCreateSkill: (String, String) -> Unit,
    onReloadAcp: () -> Unit,
) {
    var showCreate by remember { mutableStateOf(false) }
    var skillName by remember { mutableStateOf("") }
    var skillDesc by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            CustomizationHint(
                title = "方法是步骤，规则是约定",
                description = "方法用来重复某套做法，比如每次修改后怎样检查；规则用来说明这个项目一直要遵守什么，比如先测试再提交。",
            )
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("自定义方法（${skills.size}）", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(onClick = { showCreate = true }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp)) {
                        Text("新增方法", fontSize = 12.sp)
                    }
                }
            }
        }
        if (skills.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "还没有自定义方法。直接在对话里交代任务就能开始；反复要做的事，可以请助手写成可复用的方法。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp),
                    )
                }
            }
        }
        items(skills, key = { it.id }) { item ->
            CustomizationCard(item = item, icon = Icons.Rounded.AutoAwesome, onClick = { onOpenItem(item) })
        }

        item {
            Spacer(Modifier.height(4.dp))
            Text("项目规则", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        item {
            TextButton(onClick = onReloadAcp) { Text("修改配置后重新连接助手") }
        }
        items(rules, key = { it.id }) { item ->
            CustomizationCard(item = item, icon = Icons.Rounded.Description, onClick = { onOpenItem(item) })
        }
    }

    if (showCreate) {
        AlertDialog(
            onDismissRequest = { showCreate = false },
            title = { Text("新增可复用方法") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = skillName,
                        onValueChange = { skillName = it },
                        label = { Text("方法名称（如 code-review）") },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = skillDesc,
                        onValueChange = { skillDesc = it },
                        label = { Text("什么时候用，按什么步骤做") },
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (skillName.isNotBlank()) {
                        onCreateSkill(skillName, skillDesc)
                        skillName = ""
                        skillDesc = ""
                        showCreate = false
                    }
                }) { Text("创建并编辑") }
            },
            dismissButton = {
                TextButton(onClick = { showCreate = false }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun AgentsAndMcpTab(
    agents: List<CustomizationEntry>,
    configs: List<CustomizationEntry>,
    onOpenItem: (CustomizationEntry) -> Unit,
    onCreateAgent: (String, String) -> Unit,
    onReloadAcp: () -> Unit,
) {
    var showCreate by remember { mutableStateOf(false) }
    var agentName by remember { mutableStateOf("") }
    var agentDesc by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            CustomizationHint(
                title = "直接在对话里交代怎么分工",
                description = "例如：「如果可以并行，一个助手查项目文件，另一个检查测试，最后汇总。」是否分派、能用哪些工具，由当前助手和权限决定。",
            )
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("自定义角色（${agents.size}）", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(onClick = { showCreate = true }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp)) {
                    Text("新增角色", fontSize = 12.sp)
                }
            }
        }
        if (agents.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "没有自定义角色也可以分工。只有想把同一种分工反复用在不同任务上，才需要在这里保存角色。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp),
                    )
                }
            }
        }
        items(agents, key = { it.id }) { item ->
            CustomizationCard(item = item, icon = Icons.Rounded.SmartToy, onClick = { onOpenItem(item) })
        }

        item {
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("外部工具连接", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(onClick = onReloadAcp, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)) {
                    Text("重新连接助手", fontSize = 12.sp)
                }
            }
        }
        item {
            Text(
                "只有需要连接外部服务时才配置（MCP），例如团队自己的资料库。这里能编辑配置，不代表已连接；仍需服务地址及必要授权。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        items(configs, key = { it.id }) { item ->
            CustomizationCard(item = item, icon = Icons.Rounded.Description, onClick = { onOpenItem(item) })
        }
    }

    if (showCreate) {
        AlertDialog(
            onDismissRequest = { showCreate = false },
            title = { Text("新增可复用角色") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = agentName,
                        onValueChange = { agentName = it },
                        label = { Text("角色名称（如 android-reviewer）") },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = agentDesc,
                        onValueChange = { agentDesc = it },
                        label = { Text("这个角色负责什么") },
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (agentName.isNotBlank()) {
                        onCreateAgent(agentName, agentDesc)
                        agentName = ""
                        agentDesc = ""
                        showCreate = false
                    }
                }) { Text("创建并编辑") }
            },
            dismissButton = {
                TextButton(onClick = { showCreate = false }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun CustomizationHint(title: String, description: String) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.58f),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
            Text(description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
        }
    }
}

@Composable
private fun CustomizationCard(
    item: CustomizationEntry,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = item.description,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ActivityAndLogsTab(
    toolCalls: List<ToolCallItem>,
    stderrLogs: List<String>,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Text(
                text = "工具执行记录（${toolCalls.size}）",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (toolCalls.isEmpty()) {
            item {
                Text("当前会话尚未触发工具调用", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            items(toolCalls, key = { it.id }) { tc ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = "${tc.title} · ${tc.status}",
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (tc.detail.isNotBlank()) {
                            Text(
                                text = tc.detail,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
        item {
            Spacer(Modifier.height(4.dp))
            Text(
                text = "ACP 引擎运行日志",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF0E1117))
                    .padding(12.dp),
            ) {
                Text(
                    text = if (stderrLogs.isEmpty()) "暂无引擎日志" else stderrLogs.takeLast(30).joinToString("\n"),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                    ),
                    color = Color(0xFF8B949E),
                )
            }
        }
    }
}
