package com.forgelab.ai.core

data class CodeBlock(val language: String, val code: String) {
    val isShell: Boolean
        get() = language.lowercase() in setOf("bash", "sh", "shell", "zsh", "console", "terminal", "")
}

/** Extracts fenced code blocks from model output so the UI can offer explicit execution. */
object CommandExtractor {

    private val fence = Regex("```([A-Za-z0-9_+-]*)\\n([\\s\\S]*?)```")

    fun blocks(markdown: String): List<CodeBlock> =
        fence.findAll(markdown).map { match ->
            CodeBlock(match.groupValues[1].trim(), match.groupValues[2].trimEnd('\n'))
        }.toList()

    /** Shell blocks only, with comment/blank lines removed and $ prompts stripped. */
    fun shellCommands(markdown: String): List<String> = blocks(markdown)
        .filter { it.isShell }
        .map { block ->
            block.code.lineSequence()
                .map { it.trimEnd() }
                .filter { it.isNotBlank() }
                .filterNot { it.trimStart().startsWith("#") }
                .joinToString("\n")
                .trim()
        }
        .filter { it.isNotBlank() }
        .toList()

    /** Splits a block into individually executable commands for review. */
    fun individualCommands(markdown: String): List<String> = shellCommands(markdown).flatMap { block ->
        block.lineSequence()
            .map { it.trim() }
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .filterNot { it.startsWith("$ ") }
            .map { it.removePrefix("$ ") }
            .toList()
    }

    fun stripFences(markdown: String): String = fence.replace(markdown) { m -> m.groupValues[2].trimEnd('\n') }
}
