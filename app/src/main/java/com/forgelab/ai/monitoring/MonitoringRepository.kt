package com.forgelab.ai.monitoring

import com.forgelab.ai.core.Permission
import com.forgelab.ai.auth.SessionManager
import com.forgelab.ai.data.db.ServerEntity
import com.forgelab.ai.ssh.SshManager

data class MonitoringSnapshot(
    val cpuPercent: Double?,
    val memory: MemoryInfo?,
    val disks: List<DiskInfo>,
    val networks: List<NetInfo>,
    val processes: List<ProcessInfo>,
    val services: List<ServiceInfo>,
    val uptime: UptimeInfo?,
    val ollamaModels: List<OllamaModel>,
    val ollamaStatus: String,
    val gatewayStatus: String,
    val gatewayListener: String?,
    val telegramStatus: String,
    val loadAverage: String?,
    val updatedAt: Long,
    val errors: List<String>
)

/**
 * Reads real state over SSH. Each probe is an individual command so one failing
 * probe (e.g. missing systemd unit) does not blank the whole dashboard.
 */
class MonitoringRepository(
    private val ssh: SshManager,
    private val sessions: SessionManager
) {

    private val serviceNames = listOf("ollama", "forgelab-ai-api", "forgelab-bot", "telegram-bot", "ssh", "nginx", "docker")

    suspend fun sample(server: ServerEntity, previous: MonitoringSnapshot? = null): MonitoringSnapshot {
        sessions.authorizer.require(Permission.MONITOR_READ)
        val errors = mutableListOf<String>()

        suspend fun run(command: String, timeout: Int = 20): String? =
            runCatching { ssh.exec(server, command, timeout).combined }
                .onFailure { errors += "$command → ${it.message}" }
                .getOrNull()

        suspend fun runOk(command: String, timeout: Int = 20): ExecOutput? =
            runCatching {
                val r = ssh.exec(server, command, timeout)
                ExecOutput(r.combined, r.exitCode)
            }.onFailure { errors += "$command → ${it.message}" }.getOrNull()

        val firstCpu = run("cat /proc/stat")?.let { MetricParsers.parseCpuSample(it) }
        val procFirst = run("cat /proc/net/dev")
        Thread.sleep(700)
        val secondCpu = run("cat /proc/stat")?.let { MetricParsers.parseCpuSample(it) }
        val procSecond = run("cat /proc/net/dev")

        val meminfo = run("cat /proc/meminfo")
        val df = run("df -kP")
        val ps = run("ps -eo pid,pcpu,pmem,args --sort=-pcpu | head -n 15")
        val uptime = run("cat /proc/uptime")
        val load = run("cat /proc/loadavg")?.trim()?.split(" ")?.take(3)?.joinToString(" ")
        val servicesRaw = run("systemctl list-units --type=service --all --no-pager --no-legend 2>/dev/null | head -n 60")
        val ollamaList = run("ollama list 2>&1")
        val ollamaActive = run("systemctl is-active ollama 2>&1")
        val gatewayUnit = run("systemctl is-active forgelab-ai-api 2>&1")
        val ss = run("ss -ltnp 2>/dev/null")
        val processList = run("ps -eo args | grep -iE 'forgelab|uvicorn|fastapi|telegram' | grep -v grep | head -n 5")
        val gatewayPort = runOk("curl -s -m 4 -o /dev/null -w '%{http_code}' http://127.0.0.1:8000/ 2>&1")

        val gatewayListener = ss?.let { MetricParsers.listenerProcess(it, 8000) }
        val gatewayStatus = when {
            gatewayPort?.output?.trim()?.matches(Regex("^[2-5][0-9][0-9]$")) == true -> "HTTP ${gatewayPort.output.trim()} on 127.0.0.1:8000"
            gatewayUnit?.trim() == "active" -> "active (systemd forgelab-ai-api)"
            gatewayListener != null -> "listening (${gatewayListener}) on port 8000"
            !processList.isNullOrBlank() && processList.contains("uvicorn", true) -> "process detected, port 8000 not answering"
            else -> "not detected"
        }

        val telegramStatus = when {
            servicesRaw?.contains("telegram-bot.service", true) == true -> "unit telegram-bot present"
            !processList.isNullOrBlank() && processList.contains("telegram", true) -> "bot process detected"
            else -> "not detected"
        }

        return MonitoringSnapshot(
            cpuPercent = MetricParsers.cpuPercent(firstCpu, secondCpu),
            memory = meminfo?.let { MetricParsers.parseMemInfo(it) },
            disks = df?.let { MetricParsers.parseDf(it) } ?: emptyList(),
            networks = if (procFirst != null && procSecond != null) MetricParsers.parseNetDev(procFirst, procSecond, 0.7) else emptyList(),
            processes = ps?.let { MetricParsers.parseProcesses(it) } ?: emptyList(),
            services = servicesRaw?.let { MetricParsers.parseServices(it) }
                ?.filter { svc -> serviceNames.any { svc.name.startsWith(it) } } ?: emptyList(),
            uptime = uptime?.let { MetricParsers.parseUptime(it) },
            ollamaModels = ollamaList?.let { MetricParsers.parseOllamaModels(it) } ?: emptyList(),
            ollamaStatus = ollamaActive?.trim()?.lineSequence()?.firstOrNull() ?: "unknown",
            gatewayStatus = gatewayStatus,
            gatewayListener = gatewayListener,
            telegramStatus = telegramStatus,
            loadAverage = load,
            updatedAt = System.currentTimeMillis(),
            errors = errors.distinct()
        )
    }

    suspend fun logs(server: ServerEntity, unit: String, lines: Int = 120): String {
        sessions.authorizer.require(Permission.MONITOR_READ)
        val safeUnit = unit.takeIf { it.matches(Regex("[A-Za-z0-9@_.-]{1,64}")) } ?: throw IllegalArgumentException("Invalid unit name")
        val count = lines.coerceIn(10, 500)
        return ssh.exec(server, "journalctl -u $safeUnit -n $count --no-pager 2>&1 || tail -n $count /var/log/syslog", 30).combined
    }

    data class ExecOutput(val output: String, val exitCode: Int)
}
