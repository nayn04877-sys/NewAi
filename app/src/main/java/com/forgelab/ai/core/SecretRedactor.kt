package com.forgelab.ai.core

enum class SecretKind(val label: String) {
    API_KEY("API key"),
    TOKEN("Token"),
    PASSWORD("Password"),
    PRIVATE_KEY("Private key"),
    TELEGRAM_TOKEN("Telegram bot token"),
    DATABASE_URL("Database URL"),
    UNKNOWN("Secret")
}

data class DetectedSecret(val key: String, val kind: SecretKind, val masked: String, val lineNumber: Int)

/**
 * Masks and redacts credential material. Used for logs, command output shown in the UI,
 * and anything sent to the AI backend.
 */
object SecretRedactor {

    private val keyValue = Regex(
        """(?im)^(\s*(?:export\s+)?)([A-Za-z0-9_.-]*(?:api[_-]?key|token|secret|password|passwd|pwd|private[_-]?key|access[_-]?key|client[_-]?secret)[A-Za-z0-9_.-]*)\s*[:=]\s*(['"]?)([^\s'"]{4,})\3""",
        setOf(RegexOption.IGNORE_CASE)
    )
    private val inline = Regex(
        """(?i)\b(api[_-]?key|access[_-]?token|auth[_-]?token|bearer|password|passwd|secret|client[_-]?secret)\b\s*[:=]\s*(['"]?)([^\s'",;]{6,})\2"""
    )
    private val telegram = Regex("""\b\d{6,12}:[A-Za-z0-9_-]{30,}\b""")
    private val aws = Regex("""\b(AKIA|ASIA)[0-9A-Z]{16}\b""")
    private val github = Regex("""\b(gh[pousr]_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,})\b""")
    private val openAi = Regex("""\bsk-[A-Za-z0-9_-]{16,}\b""")
    private val pem = Regex("""-----BEGIN [A-Z ]*PRIVATE KEY-----[\s\S]*?-----END [A-Z ]*PRIVATE KEY-----""")
    private val dbUrl = Regex("""(?i)\b(postgres(ql)?|mysql|mongodb(\+srv)?|redis)://[^\s:@/]+:[^\s@]+@[^\s]+""")

    fun maskValue(value: String): String {
        if (value.length <= 4) return "•".repeat(value.length.coerceAtLeast(1))
        val keep = if (value.length >= 12) 3 else 1
        val tail = if (value.length >= 12) 2 else 0
        return value.take(keep) + "•".repeat((value.length - keep - tail).coerceAtLeast(3)) + value.takeLast(tail)
    }

    fun redact(text: String): String {
        var out = text
        out = out.replace(pem) { "[REDACTED PRIVATE KEY]" }
        out = out.replace(telegram) { "••••••••:[REDACTED]" }
        out = out.replace(aws) { "AKIA••••••••••••••••" }
        out = out.replace(github) { "gh••••••••••••••••" }
        out = out.replace(openAi) { "sk-••••••••••••••••" }
        out = out.replace(dbUrl) { m -> m.value.replace(Regex("""://[^@]*@"""), "://***:***@") }
        out = keyValue.replace(out) { m ->
            val indent = m.groupValues[1]
            val key = m.groupValues[2]
            val quote = m.groupValues[3]
            val value = m.groupValues[4]
            "$indent$key=$quote${maskValue(value)}$quote"
        }
        out = inline.replace(out) { m ->
            val key = m.groupValues[1]
            val quote = m.groupValues[2]
            "$key=${quote}${maskValue(m.groupValues[3])}$quote"
        }
        return out
    }

    fun detect(envText: String): List<DetectedSecret> {
        val result = mutableListOf<DetectedSecret>()
        envText.lineSequence().forEachIndexed { index, raw ->
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) return@forEachIndexed
            val match = keyValue.find(line) ?: return@forEachIndexed
            val key = match.groupValues[2]
            val value = match.groupValues[4]
            val kind = when {
                key.contains("private", true) && value.contains("BEGIN") -> SecretKind.PRIVATE_KEY
                telegram.matches(value) -> SecretKind.TELEGRAM_TOKEN
                key.contains("database", true) || key.equals("DATABASE_URL", true) || value.startsWith("postgres") -> SecretKind.DATABASE_URL
                key.contains("pass", true) || key.contains("pwd", true) -> SecretKind.PASSWORD
                key.contains("token", true) -> SecretKind.TOKEN
                key.contains("key", true) -> SecretKind.API_KEY
                else -> SecretKind.UNKNOWN
            }
            result += DetectedSecret(key, kind, maskValue(value), index + 1)
        }
        return result
    }

    /** Replaces exact secret values inside arbitrary text (e.g. AI context). */
    fun redactKnownValues(text: String, values: Collection<String>): String {
        var out = text
        values.filter { it.length >= 4 }.sortedByDescending { it.length }.forEach { value ->
            out = out.replace(value, maskValue(value))
        }
        return redact(out)
    }
}
