package com.forgelab.ai.core

/** POSIX-safe quoting for paths and user values interpolated into remote commands. */
object ShellQuote {

    fun quote(value: String): String {
        if (value.isEmpty()) return "''"
        if (value.matches(Regex("[A-Za-z0-9_./:@%+=,-]+"))) return value
        return "'" + value.replace("'", "'\\''") + "'"
    }

    fun command(vararg parts: String): String = parts.joinToString(" ") { quote(it) }
}
