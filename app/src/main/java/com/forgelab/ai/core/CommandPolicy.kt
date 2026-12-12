package com.forgelab.ai.core

enum class RiskLevel(val label: String, val weight: Int) {
    SAFE("Safe", 0),
    ELEVATED("Elevated", 1),
    DESTRUCTIVE("Destructive", 2)
}

enum class CommandDecision { ALLOW, REQUIRE_CONFIRMATION, DENY }

data class CommandAssessment(
    val command: String,
    val risk: RiskLevel,
    val decision: CommandDecision,
    val reasons: List<String>,
    val timeoutSeconds: Int,
    val requiresBackup: Boolean
) {
    val isExecutable: Boolean get() = decision != CommandDecision.DENY
}

/**
 * Deterministic command gate. It inspects every shell segment, never trusts the model,
 * and applies the caller's role before anything is executed over SSH.
 */
object CommandPolicy {

    const val MAX_COMMAND_LENGTH = 4000
    private const val DEFAULT_TIMEOUT = 60
    private const val LONG_TIMEOUT = 300

    private val catastrophic: List<Pair<Regex, String>> = listOf(
        Regex(""":\s*\(\s*\)\s*\{.*\}\s*;?\s*:""") to "fork bomb pattern",
        Regex("""\brm\s+(-[a-zA-Z]*[rf][a-zA-Z]*\s+)+/(\s|$)""") to "recursive delete of root filesystem",
        Regex("""\bmkfs(\.[a-z0-9]+)?\s+/(dev/)?(sd|nvme|vd)""") to "filesystem format command",
        Regex("""\bdd\b[^\n]*\bof=/dev/(sd|nvme|vd)""") to "raw write to a block device",
        Regex("""(curl|wget)\b[^\n|]*\|\s*(sudo\s+)?(ba|z|da|k)?sh\b""") to "remote script piped into a shell"
    )

    private val destructive: List<Pair<Regex, String>> = listOf(
        Regex("""\brm\b""") to "file deletion",
        Regex("""\brm\s+(-[a-zA-Z]*[rR][a-zA-Z]*f?|-[a-zA-Z]*f[a-zA-Z]*r?)\b""") to "recursive/forced delete",
        Regex("""\b(shutdown|reboot|poweroff|halt)\b""") to "system power action",
        Regex("""\b(iptables|ip6tables|nft|ufw|firewall-cmd)\b""") to "firewall change",
        Regex("""\b(systemctl\s+(disable|mask|stop|restart|reload)|service\s+\S+\s+(stop|restart))\b""") to "service state change",
        Regex("""\b(useradd|userdel|usermod|groupadd|groupdel|passwd|chpasswd|visudo)\b""") to "account or privilege change",
        Regex("""\b(chmod|chown)\s+(-[a-zA-Z]+\s+)*(777|root[:/])""") to "unsafe permission change",
        Regex("""\b(ssh-keygen|authorized_keys|sshd_config|/etc/ssh)\b""") to "SSH authentication change",
        Regex("""\b(drop\s+(database|table)|truncate\s+table|delete\s+from|flushall|dropdb)\b""", RegexOption.IGNORE_CASE) to "database destruction",
        Regex("""\b(mysql|mysqldump|pg_dump|psql|sqlite3)\b[^\n]*(<|>|\||\bDROP\b)""", RegexOption.IGNORE_CASE) to "database write operation",
        Regex("""\b(crontab\s+-r|at\s+now\s*\+)\b""") to "scheduled job removal",
        Regex("""\bchattr\b|\bshred\b|\bwipefs\b""") to "irreversible file operation"
    )

    private val elevated: List<Pair<Regex, String>> = listOf(
        Regex("""\bsystemctl\s+(start|enable|daemon-reload)\b""") to "service start/enable",
        Regex("""\b(apt|apt-get|yum|dnf|apk|pip3?|npm|bun)\s+(install|remove|purge|upgrade|update)\b""") to "package or dependency change",
        Regex("""\bgit\s+(reset\s+--hard|clean\s+-[a-z]*f|push\s+--force)""") to "destructive git operation",
        Regex("""\b(docker|podman)\s+(rm|rmi|system|prune|stop|kill)\b""") to "container state change",
        Regex("""\bkill\s+-(9|KILL)\b""") to "forced process termination",
        Regex("""\b(sudo|su)\b""") to "privilege escalation",
        Regex("""(^|[;&|\s])>\s*/(etc|boot|usr|bin|sbin|lib)/""") to "overwrite of system path",
        Regex("""\b(mv|cp)\b[^\n]*\s/(etc|boot|usr|bin|sbin)\b""") to "system path modification",
        Regex("""\bjournalctl\b[^\n]*--vacuum""") to "log deletion"
    )

    private val longRunning = listOf(
        Regex("""\b(apt|apt-get|yum|dnf|pip3?|npm|bun)\b"""),
        Regex("""\b(ollama\s+pull|docker\s+(build|pull)|gradle|make|cmake)\b"""),
        Regex("""\b(backup|tar\s+-?c|zip\s+-r)\b""")
    )

    private val backupRecommended = listOf(
        Regex("""\b(rm|mv|sed\s+-i|truncate|>)\b"""),
        Regex("""\b(git\s+(reset|checkout|clean)|patch|apply)\b""")
    )

    fun segments(command: String): List<String> =
        command.replace("\r", "\n")
            .split(Regex("""\n|;|&&|\|\||\|"""))
            .map { it.trim() }
            .filter { it.isNotEmpty() }

    fun assess(command: String, role: Role): CommandAssessment {
        val trimmed = command.trim()
        if (trimmed.isEmpty()) {
            return CommandAssessment(trimmed, RiskLevel.SAFE, CommandDecision.DENY, listOf("Empty command"), DEFAULT_TIMEOUT, false)
        }
        if (trimmed.length > MAX_COMMAND_LENGTH) {
            return CommandAssessment(trimmed, RiskLevel.DESTRUCTIVE, CommandDecision.DENY, listOf("Command exceeds $MAX_COMMAND_LENGTH characters"), DEFAULT_TIMEOUT, false)
        }
        if (trimmed.contains('\u0000')) {
            return CommandAssessment(trimmed, RiskLevel.DESTRUCTIVE, CommandDecision.DENY, listOf("NUL byte in command"), DEFAULT_TIMEOUT, false)
        }

        val reasons = mutableListOf<String>()
        var risk = RiskLevel.SAFE
        val parts = segments(trimmed)

        if (Regex("""(?i)\|\s*(sudo\s+)?(ba|z|da|k)?sh\b""").containsMatchIn(trimmed)) {
            return CommandAssessment(trimmed, RiskLevel.DESTRUCTIVE, CommandDecision.DENY, listOf("remote script piped into a shell"), DEFAULT_TIMEOUT, false)
        }
        for ((pattern, reason) in catastrophic) {
            if (parts.any { pattern.containsMatchIn(it) } || pattern.containsMatchIn(trimmed)) {
                return CommandAssessment(trimmed, RiskLevel.DESTRUCTIVE, CommandDecision.DENY, listOf(reason), DEFAULT_TIMEOUT, false)
            }
        }
        for ((pattern, reason) in destructive) {
            if (parts.any { pattern.containsMatchIn(it) }) {
                reasons += reason
                risk = RiskLevel.DESTRUCTIVE
            }
        }
        if (risk != RiskLevel.DESTRUCTIVE) {
            for ((pattern, reason) in elevated) {
                if (parts.any { pattern.containsMatchIn(it) }) {
                    reasons += reason
                    risk = RiskLevel.ELEVATED
                }
            }
        }

        val needsBackup = risk != RiskLevel.SAFE || backupRecommended.any { p -> parts.any { p.containsMatchIn(it) } }
        val timeout = if (longRunning.any { p -> parts.any { p.containsMatchIn(it) } }) LONG_TIMEOUT else DEFAULT_TIMEOUT

        val decision = when {
            role == Role.OWNER && risk == RiskLevel.DESTRUCTIVE -> CommandDecision.REQUIRE_CONFIRMATION
            role == Role.OWNER -> CommandDecision.ALLOW
            role == Role.ADMIN && risk == RiskLevel.SAFE -> CommandDecision.ALLOW
            role == Role.ADMIN -> CommandDecision.DENY
            else -> CommandDecision.DENY
        }
        val finalReasons = when {
            decision == CommandDecision.DENY && role == Role.ADMIN && risk != RiskLevel.SAFE -> reasons + "Admin role may only run safe commands"
            decision == CommandDecision.DENY && role == Role.VIP -> listOf("VIP role has no SSH execution permission")
            reasons.isEmpty() -> listOf("No risky pattern detected")
            else -> reasons
        }
        return CommandAssessment(trimmed, risk, decision, finalReasons.distinct(), timeout, needsBackup)
    }

    /** Commands an owner must type the confirmation phrase for. */
    fun isHighRisk(assessment: CommandAssessment): Boolean =
        assessment.decision == CommandDecision.REQUIRE_CONFIRMATION || assessment.risk == RiskLevel.DESTRUCTIVE
}
