package com.forgelab.ai.core

data class AnsiSpan(
    val text: String,
    val fg: Int? = null,
    val bg: Int? = null,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false
)

/**
 * Minimal, dependency-free ANSI SGR parser. Non-SGR escape sequences are stripped so
 * raw terminal output never leaks control bytes into the Compose text layer.
 */
object Ansi {

    private val standardColors = intArrayOf(
        0xFF1B1B1B.toInt(), 0xFFE06C75.toInt(), 0xFF98C379.toInt(), 0xFFE5C07B.toInt(),
        0xFF61AFEF.toInt(), 0xFFC678DD.toInt(), 0xFF56B6C2.toInt(), 0xFFDCDFE4.toInt()
    )
    private val brightColors = intArrayOf(
        0xFF5C6370.toInt(), 0xFFFF7B86.toInt(), 0xFFB5E890.toInt(), 0xFFFFD68A.toInt(),
        0xFF7CC4FF.toInt(), 0xFFE29BFF.toInt(), 0xFF7DE2EC.toInt(), 0xFFFFFFFF.toInt()
    )

    fun strip(input: String): String = applyBackspace(input
        .replace(Regex("""\u001B\[[0-9;?]*[ -/]*[@-~]"""), "")
        .replace(Regex("""\u001B\][^\u0007]*\u0007"""), "")
        .replace("\r", ""))

    private fun applyBackspace(value: String): String {
        val out = StringBuilder()
        for (c in value) {
            if (c == '\u0008') { if (out.isNotEmpty()) out.deleteCharAt(out.length - 1) } else out.append(c)
        }
        return out.toString()
    }

    fun parse(input: String): List<AnsiSpan> {
        val spans = mutableListOf<AnsiSpan>()
        val builder = StringBuilder()
        var fg: Int? = null
        var bg: Int? = null
        var bold = false
        var italic = false
        var underline = false

        fun flush() {
            if (builder.isNotEmpty()) {
                spans += AnsiSpan(builder.toString(), fg, bg, bold, italic, underline)
                builder.clear()
            }
        }

        var i = 0
        while (i < input.length) {
            val c = input[i]
            if (c == '\u001B' && i + 1 < input.length) {
                val next = input[i + 1]
                if (next == '[') {
                    var j = i + 2
                    while (j < input.length && input[j] !in 'A'..'Z' && input[j] !in 'a'..'z') j++
                    if (j >= input.length) { i = input.length; break }
                    val final = input[j]
                    val params = input.substring(i + 2, j)
                    if (final == 'm') {
                        flush()
                        val codes = params.split(';').mapNotNull { it.toIntOrNull() }
                        if (codes.isEmpty()) {
                            fg = null; bg = null; bold = false; italic = false; underline = false
                        } else {
                            for (code in codes) when {
                                code == 0 -> { fg = null; bg = null; bold = false; italic = false; underline = false }
                                code == 1 -> bold = true
                                code == 3 -> italic = true
                                code == 4 -> underline = true
                                code == 22 -> bold = false
                                code == 23 -> italic = false
                                code == 24 -> underline = false
                                code == 39 -> fg = null
                                code == 49 -> bg = null
                                code in 30..37 -> fg = standardColors[code - 30]
                                code in 90..97 -> fg = brightColors[code - 90]
                                code in 40..47 -> bg = standardColors[code - 40]
                                code in 100..107 -> bg = brightColors[code - 100]
                            }
                        }
                    }
                    i = j + 1
                    continue
                } else if (next == ']') {
                    var j = i + 2
                    while (j < input.length && input[j] != '\u0007') j++
                    i = if (j < input.length) j + 1 else input.length
                    continue
                } else {
                    i += 2
                    continue
                }
            }
            if (c == '\r') { i++; continue }
            if (c == '\u0008') {
                if (builder.isNotEmpty()) builder.deleteCharAt(builder.length - 1)
                i++
                continue
            }
            builder.append(c)
            i++
        }
        flush()
        return spans
    }

    fun fromPalette(span: AnsiSpan): Long? = span.fg?.toLong()?.and(0xFFFFFFFFL)
}
