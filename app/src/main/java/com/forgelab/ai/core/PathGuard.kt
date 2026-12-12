package com.forgelab.ai.core

import java.nio.file.Path
import java.nio.file.Paths

/**
 * Guards every remote path before it reaches SFTP or a shell command.
 * Remote paths are POSIX absolute paths; local OS path resolution is only used to
 * normalise segments, so Windows hosts behave like POSIX for validation purposes.
 */
object PathGuard {

    const val MAX_PATH_LENGTH = 4096

    sealed class Result {
        data class Valid(val path: String) : Result()
        data class Invalid(val reason: String) : Result()
    }

    fun normalize(rawPath: String): Result {
        val raw = rawPath.trim()
        if (raw.isEmpty()) return Result.Invalid("Path is empty")
        if (raw.length > MAX_PATH_LENGTH) return Result.Invalid("Path is too long")
        if (raw.contains('\u0000')) return Result.Invalid("Path contains a NUL byte")
        if (!raw.startsWith("/")) return Result.Invalid("Remote paths must be absolute")

        val stack = ArrayDeque<String>()
        for (part in raw.split('/')) {
            when (part) {
                "", "." -> continue
                ".." -> {
                    if (stack.isEmpty()) return Result.Invalid("Path traversal outside root")
                    stack.removeLast()
                }
                else -> {
                    if (part.contains('\\')) return Result.Invalid("Backslashes are not valid in remote paths")
                    stack.addLast(part)
                }
            }
        }
        val normalized = "/" + stack.joinToString("/")
        return Result.Valid(if (normalized == "/") "/" else normalized)
    }

    fun normalizeOrThrow(rawPath: String): String = when (val r = normalize(rawPath)) {
        is Result.Valid -> r.path
        is Result.Invalid -> throw SecurityException(r.reason)
    }

    fun isWithin(path: String, roots: List<String>): Boolean {
        val target = normalizeOrThrow(path)
        if (target == "/") return roots.any { it == "/" }
        return roots.any { root ->
            val cleanRoot = normalizeOrThrow(root)
            cleanRoot == "/" || target == cleanRoot || target.startsWith(cleanRoot.trimEnd('/') + "/")
        }
    }

    fun requireWithin(path: String, roots: List<String>): String {
        val normalized = normalizeOrThrow(path)
        if (!isWithin(normalized, roots)) {
            throw AuthorizationException("Path $normalized is outside the permitted file scope")
        }
        return normalized
    }

    /** Safely joins a directory and a single file name. */
    fun join(dir: String, name: String): String {
        val safeName = name.trim()
        require(safeName.isNotEmpty()) { "File name is empty" }
        require(!safeName.contains('/') && !safeName.contains('\\') && !safeName.contains('\u0000')) {
            "File name must not contain path separators"
        }
        require(safeName != "." && safeName != "..") { "Invalid file name" }
        val base = normalizeOrThrow(dir)
        return normalizeOrThrow(if (base == "/") "/$safeName" else "$base/$safeName")
    }

    /**
     * Validates a single archive entry (from tar/zip listings) before extraction.
     * Rejects absolute paths, parent traversal, and entries escaping [targetDir].
     */
    fun safeArchiveEntry(entry: String, targetDir: String): Boolean {
        val clean = entry.trim().removePrefix("./")
        if (clean.isEmpty()) return true
        if (clean.startsWith("/")) return false
        if (clean.contains('\u0000')) return false
        val resolved = try {
            val target: Path = Paths.get(normalizeOrThrow(targetDir)).normalize()
            target.resolve(clean).normalize()
        } catch (_: Exception) {
            return false
        }
        val base: Path = Paths.get(normalizeOrThrow(targetDir)).normalize()
        return resolved.startsWith(base)
    }

    fun validateArchiveListing(entries: List<String>, targetDir: String): List<String> =
        entries.filterNot { safeArchiveEntry(it, targetDir) }
}
