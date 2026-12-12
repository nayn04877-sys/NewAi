package com.forgelab.ai.core

/**
 * Line-preserving .env editor. Comments, blank lines and unrelated content are kept
 * byte-for-byte so editing one secret never rewrites the rest of the file.
 */
object DotEnv {

    data class Line(
        val raw: String,
        val key: String?,
        val value: String?,
        val isComment: Boolean,
        val isBlank: Boolean,
        val quote: Char = '"'
    )

    private val assignment = Regex("""^(\s*(?:export\s+)?)([A-Za-z_][A-Za-z0-9_.-]*)\s*=\s*(.*)$""")

    fun parse(text: String): List<Line> = text.split("\n").map { raw ->
        val trimmed = raw.trim()
        when {
            trimmed.isEmpty() -> Line(raw, null, null, false, true)
            trimmed.startsWith("#") -> Line(raw, null, null, true, false)
            else -> {
                val m = assignment.find(raw)
                if (m == null) {
                    Line(raw, null, null, false, false)
                } else {
                    val key = m.groupValues[2]
                    val rawValue = m.groupValues[3].trim()
                    val quote = rawValue.firstOrNull()?.takeIf { it == '"' || it == '\'' } ?: '"'
                    val value = if (rawValue.length >= 2 && (rawValue.first() == '"' || rawValue.first() == '\'') && rawValue.last() == rawValue.first()) {
                        rawValue.substring(1, rawValue.length - 1)
                    } else rawValue.substringBefore(" #").trim()
                    Line(raw, key, value, false, false, quote)
                }
            }
        }
    }

    fun entries(text: String): Map<String, String> =
        parse(text).mapNotNull { line -> line.key?.let { it to (line.value ?: "") } }.toMap()

    fun render(lines: List<Line>): String = lines.joinToString("\n") { it.raw }

    fun setValue(text: String, key: String, newValue: String): String {
        require(key.matches(Regex("[A-Za-z_][A-Za-z0-9_.-]*"))) { "Invalid environment key" }
        require(!newValue.contains('\n') && !newValue.contains('\u0000')) { "Value must be a single line" }
        val lines = parse(text).toMutableList()
        val index = lines.indexOfFirst { it.key == key }
        val serialized = serialize(key, newValue)
        if (index >= 0) {
            val old = lines[index]
            lines[index] = old.copy(raw = serialized, value = newValue)
        } else {
            lines += Line(serialized, key, newValue, false, false)
        }
        return render(lines)
    }

    fun removeValue(text: String, key: String): String =
        render(parse(text).filterNot { it.key == key })

    fun serialize(key: String, value: String): String {
        val needsQuotes = value.isEmpty() || value.any { it.isWhitespace() || it == '#' || it == '"' || it == '\'' }
        val escaped = value.replace("\\", "\\\\").replace("\"", "\\\"")
        return if (needsQuotes) "export $key=\"$escaped\"" else "$key=$value"
    }

    fun masked(text: String): String = SecretRedactor.redact(text)

    fun secrets(text: String): List<DetectedSecret> = SecretRedactor.detect(text)

    fun secretValues(text: String): List<String> =
        entries(text).filterKeys { key ->
            listOf("key", "token", "secret", "password", "passwd", "pwd", "dsn").any { key.contains(it, true) }
        }.values.filter { it.length >= 4 }.toList()
}
