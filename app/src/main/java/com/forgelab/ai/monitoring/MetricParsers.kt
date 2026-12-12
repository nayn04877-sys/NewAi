package com.forgelab.ai.monitoring

data class CpuSample(val total: Long, val idle: Long)
data class MemoryInfo(val totalKb: Long, val availableKb: Long, val usedKb: Long, val percent: Double)
data class DiskInfo(val filesystem: String, val mount: String, val sizeKb: Long, val usedKb: Long, val availKb: Long, val percent: Double)
data class NetInfo(val name: String, val rxTotal: Long, val txTotal: Long, val rxPerSec: Double, val txPerSec: Double)
data class ProcessInfo(val pid: Int, val command: String, val cpuPercent: Double, val memPercent: Double)
data class ServiceInfo(val name: String, val load: String, val active: String, val sub: String, val description: String)
data class OllamaModel(val name: String, val id: String, val size: String, val modified: String)
data class UptimeInfo(val seconds: Long) {
    fun human(): String {
        val d = seconds / 86400
        val h = (seconds % 86400) / 3600
        val m = (seconds % 3600) / 60
        return buildString {
            if (d > 0) append("${d}d ")
            if (d > 0 || h > 0) append("${h}h ")
            append("${m}m")
        }
    }
}

/** Pure parsers for real Linux command output; every parse failure returns null/empty. */
object MetricParsers {

    fun parseCpuSample(procStat: String): CpuSample? {
        val line = procStat.lineSequence().firstOrNull { it.trimStart().startsWith("cpu ") } ?: return null
        val fields = line.trim().split(Regex("\\s+")).drop(1).mapNotNull { it.toLongOrNull() }
        if (fields.size < 4) return null
        val idle = fields[3] + (fields.getOrNull(4) ?: 0L)
        return CpuSample(total = fields.sum(), idle = idle)
    }

    fun cpuPercent(first: CpuSample?, second: CpuSample?): Double? {
        if (first == null || second == null) return null
        val totalDelta = second.total - first.total
        val idleDelta = second.idle - first.idle
        if (totalDelta <= 0) return null
        return ((totalDelta - idleDelta).toDouble() / totalDelta * 100.0).coerceIn(0.0, 100.0)
    }

    fun parseMemInfo(meminfo: String): MemoryInfo? {
        var total = 0L
        var available = 0L
        var free = 0L
        var buffers = 0L
        var cached = 0L
        meminfo.lineSequence().forEach { line ->
            val parts = line.split(':')
            if (parts.size != 2) return@forEach
            val value = parts[1].trim().split(Regex("\\s+")).firstOrNull()?.toLongOrNull() ?: return@forEach
            when (parts[0].trim()) {
                "MemTotal" -> total = value
                "MemAvailable" -> available = value
                "MemFree" -> free = value
                "Buffers" -> buffers = value
                "Cached" -> cached = value
            }
        }
        if (total <= 0) return null
        val avail = if (available > 0) available else free + buffers + cached
        val used = (total - avail).coerceAtLeast(0)
        return MemoryInfo(total, avail, used, used.toDouble() / total * 100.0)
    }

    fun parseDf(output: String): List<DiskInfo> = output.lineSequence()
        .drop(1)
        .mapNotNull { line ->
            val parts = line.trim().split(Regex("\\s+"))
            if (parts.size < 6) return@mapNotNull null
            val size = parts[1].toLongOrNull() ?: return@mapNotNull null
            val used = parts[2].toLongOrNull() ?: return@mapNotNull null
            val avail = parts[3].toLongOrNull() ?: return@mapNotNull null
            val percent = parts[4].removeSuffix("%").toDoubleOrNull() ?: 0.0
            DiskInfo(parts[0], parts[5], size, used, avail, percent)
        }
        .filterNot { it.filesystem.startsWith("tmpfs") || it.filesystem.startsWith("devtmpfs") || it.filesystem.startsWith("overlay") }
        .toList()

    fun parseNetDev(first: String, second: String, elapsedSeconds: Double): List<NetInfo> {
        if (elapsedSeconds <= 0) return emptyList()
        val a = netSamples(first)
        val b = netSamples(second)
        return b.mapNotNull { (name, totals) ->
            val prev = a[name] ?: return@mapNotNull null
            val rx = totals.first - prev.first
            val tx = totals.second - prev.second
            if (rx < 0 || tx < 0) return@mapNotNull null
            NetInfo(name, totals.first, totals.second, rx / elapsedSeconds, tx / elapsedSeconds)
        }.filterNot { it.name == "lo" }.sortedByDescending { it.rxPerSec + it.txPerSec }
    }

    private fun netSamples(text: String): Map<String, Pair<Long, Long>> = buildMap {
        text.lineSequence().forEach { line ->
            val idx = line.indexOf(':')
            if (idx <= 0) return@forEach
            val name = line.substring(0, idx).trim()
            val fields = line.substring(idx + 1).trim().split(Regex("\\s+")).mapNotNull { it.toLongOrNull() }
            if (fields.size >= 9) put(name, fields[0] to fields[8])
        }
    }

    fun parseProcesses(psOutput: String): List<ProcessInfo> = psOutput.lineSequence()
        .drop(1)
        .mapNotNull { line ->
            val parts = line.trim().split(Regex("\\s+"), limit = 4)
            if (parts.size < 4) return@mapNotNull null
            val pid = parts[0].toIntOrNull() ?: return@mapNotNull null
            val cpu = parts[1].toDoubleOrNull() ?: 0.0
            val mem = parts[2].toDoubleOrNull() ?: 0.0
            ProcessInfo(pid, parts[3], cpu, mem)
        }
        .toList()

    fun parseServices(systemctlOutput: String): List<ServiceInfo> = systemctlOutput.lineSequence()
        .map { it.trim() }
        .filter { it.endsWith(".service") || it.contains(".service") }
        .mapNotNull { line ->
            val parts = line.split(Regex("\\s+"), limit = 5)
            if (parts.size < 4) return@mapNotNull null
            ServiceInfo(parts[0], parts[1], parts[2], parts[3], parts.getOrElse(4) { "" })
        }
        .toList()

    fun parseOllamaModels(output: String): List<OllamaModel> {
        val lines = output.lineSequence().filter { it.isNotBlank() }.toList()
        if (lines.isEmpty()) return emptyList()
        val hasHeader = lines.first().trimStart().startsWith("NAME")
        return lines.drop(if (hasHeader) 1 else 0).mapNotNull { line ->
            val parts = line.trim().split(Regex("\\s+"))
            if (parts.isEmpty()) return@mapNotNull null
            val size = if (parts.size > 3) "${parts[2]} ${parts[3]}" else parts.getOrElse(2) { "" }
            OllamaModel(
                name = parts[0],
                id = parts.getOrElse(1) { "" },
                size = size,
                modified = parts.drop(4).joinToString(" ")
            )
        }.toList()
    }

    fun parseUptime(procUptime: String): UptimeInfo? {
        val seconds = procUptime.trim().split(Regex("\\s+")).firstOrNull()?.toDoubleOrNull() ?: return null
        return UptimeInfo(seconds.toLong())
    }

    fun humanBytes(bytes: Double): String {
        if (bytes < 1024) return "${bytes.toInt()} B"
        val units = listOf("KB", "MB", "GB", "TB")
        var value = bytes / 1024
        var index = 0
        while (value >= 1024 && index < units.lastIndex) {
            value /= 1024
            index++
        }
        return String.format(java.util.Locale.US, "%.1f %s", value, units[index])
    }

    fun humanKb(kb: Long): String = humanBytes(kb * 1024.0)

    /** Parses `systemctl is-active` style output. */
    fun serviceState(output: String): String = output.trim().lineSequence().firstOrNull()?.trim().orEmpty()

    /** Extracts the process listening on a port from `ss -ltnp` output. */
    fun listenerProcess(ssOutput: String, port: Int): String? = ssOutput.lineSequence()
        .firstOrNull { it.contains(":$port ") || it.contains(":$port\t") }
        ?.let { line -> Regex("users:\\(\\(\"([^\"]+)\"").find(line)?.groupValues?.get(1) }
}
