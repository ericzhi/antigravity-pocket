package dev.agypocket.app.workspace

import dev.agypocket.app.binary.AgyBinaryManager
import java.io.File

data class WorkspaceProject(
    val name: String,
    val path: String,
    val fileCount: Int,
)

data class FileEntry(
    val name: String,
    val relativePath: String,
    val absolutePath: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val depth: Int,
)

enum class CustomizationKind {
    SKILL,
    AGENT,
    RULE,
    SETTINGS,
}

data class CustomizationEntry(
    val id: String,
    val name: String,
    val description: String,
    val filePath: String,
    val kind: CustomizationKind,
    val scopeLabel: String,
)

class WorkspaceManager(private val binaryManager: AgyBinaryManager) {

    val workspacesRoot: File
        get() = File(binaryManager.homeDir.parentFile, "workspaces").apply { mkdirs() }

    val defaultWorkspace: File
        get() = File(workspacesRoot, "default").apply {
            mkdirs()
            // Migrate or seed a starter README so workspace isn't totally blank on first open
            val readme = File(this, "README.md")
            if (!readme.exists() && listFiles().isNullOrEmpty()) {
                readme.writeText(
                    "# Default Workspace\n\nThis workspace is managed by Antigravity Pocket.\nAsk the agent to create files, run Bash scripts, or scaffold projects here.\n",
                    Charsets.UTF_8,
                )
            }
        }

    val globalSkillsDir: File
        get() = File(binaryManager.homeDir, ".gemini/antigravity/skills").apply { mkdirs() }

    val crossToolSkillsDir: File
        get() = File(binaryManager.homeDir, ".agents/skills").apply { mkdirs() }

    val globalAgentsDir: File
        get() = File(binaryManager.homeDir, ".gemini/antigravity/agents").apply { mkdirs() }

    val cliSettingsFile: File
        get() = File(binaryManager.homeDir, ".gemini/antigravity-cli/settings.json").apply {
            parentFile?.mkdirs()
            if (!exists()) {
                writeText("{\n  \"mcpServers\": {}\n}\n", Charsets.UTF_8)
            }
        }

    fun listWorkspaces(): List<WorkspaceProject> {
        defaultWorkspace // ensure default exists
        val dirs = workspacesRoot.listFiles()?.filter { it.isDirectory }?.sortedBy { it.name.lowercase() }
            ?: listOf(defaultWorkspace)
        return dirs.map { dir ->
            val count = dir.listFiles()?.count { !it.name.startsWith(".") } ?: 0
            WorkspaceProject(name = dir.name, path = dir.absolutePath, fileCount = count)
        }
    }

    fun createWorkspace(rawName: String): WorkspaceProject {
        val safeName = rawName.trim().replace(Regex("""[^A-Za-z0-9._\-]"""), "-").ifBlank { "project" }
        val dir = File(workspacesRoot, safeName).apply { mkdirs() }
        val readme = File(dir, "README.md")
        if (!readme.exists()) {
            readme.writeText("# $safeName\n", Charsets.UTF_8)
        }
        return WorkspaceProject(name = dir.name, path = dir.absolutePath, fileCount = 1)
    }

    fun listFilesTree(workspaceDir: File, maxEntries: Int = 250): List<FileEntry> {
        if (!workspaceDir.exists() || !workspaceDir.isDirectory) return emptyList()
        val result = mutableListOf<FileEntry>()
        val rootPath = workspaceDir.canonicalPath

        fun walk(dir: File, depth: Int) {
            if (result.size >= maxEntries || depth > 5) return
            val children = dir.listFiles()
                ?.filterNot { it.name == ".git" || it.name == "node_modules" || it.name == "__pycache__" }
                ?.sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() })
                ?: return
            for (f in children) {
                if (result.size >= maxEntries) break
                val rel = f.canonicalPath.removePrefix(rootPath).trimStart(File.separatorChar)
                result.add(
                    FileEntry(
                        name = f.name,
                        relativePath = rel,
                        absolutePath = f.absolutePath,
                        isDirectory = f.isDirectory,
                        sizeBytes = if (f.isFile) f.length() else 0L,
                        depth = depth,
                    )
                )
                if (f.isDirectory) walk(f, depth + 1)
            }
        }
        walk(workspaceDir, 0)
        return result
    }

    fun readFileText(path: String): String {
        val file = File(path)
        if (!file.exists() || !file.isFile) return ""
        if (file.length() > 512_000L) {
            return file.inputStream().bufferedReader().use { r ->
                val buf = CharArray(512_000)
                val n = r.read(buf)
                String(buf, 0, n.coerceAtLeast(0)) + "\n\n... [File truncated at 512 KB]"
            }
        }
        return file.readText(Charsets.UTF_8)
    }

    fun writeFileText(path: String, content: String) {
        val file = File(path)
        file.parentFile?.mkdirs()
        file.writeText(content, Charsets.UTF_8)
    }

    fun createNewFile(workspaceDir: File, relativePath: String, isDirectory: Boolean): File {
        val clean = relativePath.trim().trimStart('/').replace("..", "")
        val target = File(workspaceDir, clean)
        if (isDirectory) {
            target.mkdirs()
        } else {
            target.parentFile?.mkdirs()
            if (!target.exists()) target.writeText("", Charsets.UTF_8)
        }
        return target
    }

    fun deletePath(path: String): Boolean {
        val f = File(path)
        return if (f.isDirectory) f.deleteRecursively() else f.delete()
    }

    // ---- Skills, Agents, Rules, MCP / Settings ----

    fun listSkills(workspaceDir: File): List<CustomizationEntry> {
        val out = mutableListOf<CustomizationEntry>()
        val roots = listOf(
            globalSkillsDir to "Global (~/.gemini)",
            crossToolSkillsDir to "User (~/.agents)",
            File(workspaceDir, ".agents/skills") to "Workspace",
        )
        for ((root, scopeLabel) in roots) {
            if (!root.exists()) continue
            root.listFiles()?.filter { it.isDirectory }?.sortedBy { it.name }?.forEach { skillDir ->
                val skillMd = File(skillDir, "SKILL.md")
                if (skillMd.exists()) {
                    val desc = extractFrontmatterField(skillMd, "description")
                        .ifBlank { "Skill in ${skillDir.name}" }
                    out.add(
                        CustomizationEntry(
                            id = skillMd.absolutePath,
                            name = extractFrontmatterField(skillMd, "name").ifBlank { skillDir.name },
                            description = desc,
                            filePath = skillMd.absolutePath,
                            kind = CustomizationKind.SKILL,
                            scopeLabel = scopeLabel,
                        )
                    )
                }
            }
        }
        return out
    }

    fun createSkill(rawName: String, description: String): CustomizationEntry {
        val slug = rawName.trim().lowercase().replace(Regex("""[^a-z0-9_-]"""), "-").ifBlank { "my-skill" }
        val dir = File(globalSkillsDir, slug).apply { mkdirs() }
        val file = File(dir, "SKILL.md")
        if (!file.exists()) {
            file.writeText(
                """---
name: $slug
description: ${description.ifBlank { "Custom skill instructions for $slug" }}
---

# $slug

Describe when and how Antigravity should use this skill.
""",
                Charsets.UTF_8,
            )
        }
        return CustomizationEntry(
            id = file.absolutePath,
            name = slug,
            description = description.ifBlank { "Custom skill instructions" },
            filePath = file.absolutePath,
            kind = CustomizationKind.SKILL,
            scopeLabel = "Global (~/.gemini)",
        )
    }

    fun listAgents(workspaceDir: File): List<CustomizationEntry> {
        val out = mutableListOf<CustomizationEntry>()
        val roots = listOf(
            globalAgentsDir to "Global",
            File(workspaceDir, ".agents/agents") to "Workspace",
        )
        for ((root, scopeLabel) in roots) {
            if (!root.exists()) continue
            root.listFiles()?.filter { it.isFile && it.extension.lowercase() == "md" }
                ?.sortedBy { it.name }
                ?.forEach { md ->
                    out.add(
                        CustomizationEntry(
                            id = md.absolutePath,
                            name = extractFrontmatterField(md, "name").ifBlank { md.nameWithoutExtension },
                            description = extractFrontmatterField(md, "description").ifBlank { "Custom agent definition" },
                            filePath = md.absolutePath,
                            kind = CustomizationKind.AGENT,
                            scopeLabel = scopeLabel,
                        )
                    )
                }
        }
        return out
    }

    fun createAgent(rawName: String, description: String): CustomizationEntry {
        val slug = rawName.trim().lowercase().replace(Regex("""[^a-z0-9_-]"""), "-").ifBlank { "custom-agent" }
        val file = File(globalAgentsDir, "$slug.md")
        if (!file.exists()) {
            file.writeText(
                """---
name: $slug
description: ${description.ifBlank { "Specialized subagent for $slug" }}
---

You are a specialized subagent. Follow best practices and return concise, verified results.
""",
                Charsets.UTF_8,
            )
        }
        return CustomizationEntry(
            id = file.absolutePath,
            name = slug,
            description = description.ifBlank { "Custom agent definition" },
            filePath = file.absolutePath,
            kind = CustomizationKind.AGENT,
            scopeLabel = "Global",
        )
    }

    fun listRulesAndConfigs(workspaceDir: File): List<CustomizationEntry> {
        val wsAgentsMd = File(workspaceDir, "AGENTS.md")
        val globalGeminiMd = File(binaryManager.homeDir, ".gemini/GEMINI.md")
        return listOf(
            CustomizationEntry(
                id = wsAgentsMd.absolutePath,
                name = "AGENTS.md",
                description = if (wsAgentsMd.exists()) "当前工作区专属代理规则" else "点击创建当前工作区 AGENTS.md 规则",
                filePath = wsAgentsMd.absolutePath,
                kind = CustomizationKind.RULE,
                scopeLabel = "工作区",
            ),
            CustomizationEntry(
                id = globalGeminiMd.absolutePath,
                name = "GEMINI.md",
                description = if (globalGeminiMd.exists()) "全局用户偏好与行为规则" else "点击创建全局 GEMINI.md 规则",
                filePath = globalGeminiMd.absolutePath,
                kind = CustomizationKind.RULE,
                scopeLabel = "全局",
            ),
            CustomizationEntry(
                id = cliSettingsFile.absolutePath,
                name = "settings.json（MCP 与引擎配置）",
                description = "配置 MCP 服务器、工具权限与 Antigravity CLI 选项",
                filePath = cliSettingsFile.absolutePath,
                kind = CustomizationKind.SETTINGS,
                scopeLabel = "全局",
            ),
        )
    }

    private fun extractFrontmatterField(file: File, key: String): String {
        return runCatching {
            val lines = file.bufferedReader().use { r -> (1..20).mapNotNull { r.readLine() } }
            val prefix = "$key:"
            lines.firstOrNull { it.trim().startsWith(prefix, ignoreCase = true) }
                ?.substringAfter(":")
                ?.trim()
                ?.trim('"', '\'')
                .orEmpty()
        }.getOrDefault("")
    }
}
