package com.forgelab.ai.ssh

import com.forgelab.ai.core.KeystoreCipher
import com.forgelab.ai.data.db.ServerEntity
import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.ChannelShell
import com.jcraft.jsch.HostKey
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import com.jcraft.jsch.UIKeyboardInteractive
import com.jcraft.jsch.UserInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.Base64
import java.util.Properties

data class ConnectOutcome(val fingerprint: String, val newlyPinned: Boolean)

data class ExecResult(
    val stdout: String,
    val stderr: String,
    val exitCode: Int,
    val durationMs: Long,
    val truncated: Boolean,
    val timedOut: Boolean
) {
    val combined: String
        get() = buildString {
            append(stdout)
            if (stderr.isNotBlank()) {
                if (isNotEmpty()) append('\n')
                append(stderr)
            }
        }.trim()
}

data class RemoteEntry(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val size: Long,
    val permissions: Int,
    val modifiedAt: Long
) {
    val modeString: String
        get() {
            val chars = CharArray(10) { '-' }
            if (isDirectory) chars[0] = 'd'
            val bits = intArrayOf(256, 128, 64, 32, 16, 8, 4, 2, 1)
            val marks = "rwxrwxrwx"
            bits.forEachIndexed { index, bit -> if (permissions and bit != 0) chars[index + 1] = marks[index] }
            return String(chars)
        }
}

class SshException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Single reusable SSH connection per server. Every channel is opened on demand and
 * closed deterministically; no credentials are logged.
 */
class SshManager(private val cipher: KeystoreCipher) {

    private val lock = Mutex()
    private var session: Session? = null
    private var sessionKey: String? = null

    fun isConnected(serverId: Long): Boolean = session?.isConnected == true && sessionKey?.startsWith("$serverId:") == true

    suspend fun connect(server: ServerEntity): ConnectOutcome = withContext(Dispatchers.IO) {
        lock.withLock { connectLocked(server) }
    }

    private suspend fun connectLocked(server: ServerEntity): ConnectOutcome {
        return run {
            session?.takeIf { it.isConnected && sessionKey?.startsWith("${server.id}:") == true }?.let {
                val fp = it.hostKey?.let { key -> fingerprint(Base64.getDecoder().decode(key.key)) } ?: ""
                return ConnectOutcome(fp, server.hostKeyFingerprint == null)
            }
            disconnectInternal()
            val jsch = JSch()
            val password = cipher.decrypt(server.encryptedPassword)
            if (password.isEmpty()) throw SshException("No SSH password stored for ${server.name}")
            val pinning = PinningHostKeyRepository(server.hostKeyFingerprint)
            jsch.hostKeyRepository = pinning
            val newSession = jsch.getSession(server.username, server.host, server.port)
            newSession.setConfig("StrictHostKeyChecking", "yes")
            newSession.setConfig("PreferredAuthentications", "password,keyboard-interactive")
            newSession.setConfig("server_host_key", "ssh-ed25519,ecdsa-sha2-nistp256,rsa-sha2-512,rsa-sha2-256,ssh-rsa")
            newSession.setPassword(password)
            newSession.setUserInfo(object : UserInfo, UIKeyboardInteractive {
                override fun getPassphrase(): String? = null
                override fun getPassword(): String = password
                override fun promptPassword(message: String?): Boolean = true
                override fun promptPassphrase(message: String?): Boolean = false
                override fun promptYesNo(message: String?): Boolean = true
                override fun showMessage(message: String?) = Unit
                override fun promptKeyboardInteractive(
                    destination: String?, name: String?, instruction: String?, prompt: Array<String>?, echo: BooleanArray?
                ): Array<String> = Array(prompt?.size ?: 0) { password }
            })
            newSession.setTimeout(20_000)
            try {
                newSession.connect(20_000)
            } catch (e: Exception) {
                throw SshException(friendlyError(e), e)
            }
            val seen = pinning.seen ?: newSession.hostKey?.let { fingerprint(Base64.getDecoder().decode(it.key)) }
                ?: throw SshException("Server did not present a host key")
            if (session?.isConnected == true) session?.disconnect()
            session = newSession
            sessionKey = "${server.id}:${server.host}:${server.port}"
            return ConnectOutcome(seen, server.hostKeyFingerprint == null)
        }
    }

    suspend fun disconnect() = withContext(Dispatchers.IO) {
        lock.withLock { disconnectInternal() }
    }

    private fun disconnectInternal() {
        runCatching { session?.disconnect() }
        session = null
        sessionKey = null
    }

    suspend fun exec(server: ServerEntity, command: String, timeoutSeconds: Int = 60, maxOutputBytes: Int = 256 * 1024): ExecResult =
        withContext(Dispatchers.IO) {
            ensureSession(server)
            val started = System.currentTimeMillis()
            val channel = (requireSession().openChannel("exec") as ChannelExec).apply {
                setCommand(command)
                setInputStream(null)
            }
            val stdout = ByteArrayOutputStream()
            val stderr = ByteArrayOutputStream()
            channel.setErrStream(stderr)
            var truncated = false
            var timedOut = false
            try {
                channel.connect(15_000)
                val input: InputStream = channel.inputStream
                val deadline = started + timeoutSeconds * 1000L
                val buffer = ByteArray(8192)
                while (true) {
                    while (input.available() > 0) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        if (stdout.size() + read > maxOutputBytes) {
                            val remaining = maxOutputBytes - stdout.size()
                            if (remaining > 0) stdout.write(buffer, 0, remaining)
                            truncated = true
                        } else {
                            stdout.write(buffer, 0, read)
                        }
                    }
                    if (channel.isClosed) break
                    if (System.currentTimeMillis() > deadline) {
                        timedOut = true
                        runCatching { channel.disconnect() }
                        break
                    }
                    delay(20)
                }
                val exit = if (timedOut) -1 else channel.exitStatus
                ExecResult(
                    stdout = stdout.toString(Charsets.UTF_8.name()),
                    stderr = stderr.toString(Charsets.UTF_8.name()).let { if (timedOut) it + "\n[timeout after ${timeoutSeconds}s]" else it },
                    exitCode = exit,
                    durationMs = System.currentTimeMillis() - started,
                    truncated = truncated,
                    timedOut = timedOut
                )
            } catch (e: Exception) {
                throw SshException("Command failed: ${friendlyError(e)}", e)
            } finally {
                runCatching { channel.disconnect() }
            }
        }

    suspend fun <T> withSftp(server: ServerEntity, block: suspend (ChannelSftp) -> T): T = withContext(Dispatchers.IO) {
        ensureSession(server)
        val channel = requireSession().openChannel("sftp") as ChannelSftp
        try {
            channel.connect(15_000)
            block(channel)
        } catch (e: Exception) {
            throw SshException("SFTP error: ${friendlyError(e)}", e)
        } finally {
            runCatching { channel.disconnect() }
        }
    }

    suspend fun list(server: ServerEntity, path: String): List<RemoteEntry> = withSftp(server) { sftp ->
        @Suppress("UNCHECKED_CAST")
        val entries = sftp.ls(path).toList().filterIsInstance<ChannelSftp.LsEntry>()
        entries.filter { it.filename != "." && it.filename != ".." }.map { entry ->
            RemoteEntry(
                name = entry.filename,
                path = if (path == "/") "/${entry.filename}" else "$path/${entry.filename}",
                isDirectory = entry.attrs.isDir,
                size = entry.attrs.size,
                permissions = entry.attrs.permissions,
                modifiedAt = entry.attrs.mTime.toLong() * 1000L
            )
        }.sortedWith(compareByDescending<RemoteEntry> { it.isDirectory }.thenBy { it.name.lowercase() })
    }

    suspend fun stat(server: ServerEntity, path: String): RemoteEntry? = withSftp(server) { sftp ->
        val attrs = sftp.stat(path)
        RemoteEntry(
            name = path.substringAfterLast('/'),
            path = path,
            isDirectory = attrs.isDir,
            size = attrs.size,
            permissions = attrs.permissions,
            modifiedAt = attrs.mTime.toLong() * 1000L
        )
    }

    suspend fun readText(server: ServerEntity, path: String, maxBytes: Int = 512 * 1024): String = withSftp(server) { sftp ->
        val attrs = sftp.stat(path)
        if (attrs.size > maxBytes) throw SshException("File is too large to preview (${attrs.size} bytes, limit $maxBytes)")
        sftp.get(path).use { it.readBytes().toString(Charsets.UTF_8) }
    }

    /** Writes through a temporary file then renames, preserving the original permissions. */
    suspend fun writeText(server: ServerEntity, path: String, content: String, makeBackup: Boolean = true): Unit = withSftp(server) { sftp ->
        val existingMode = runCatching { sftp.stat(path).permissions }.getOrNull()
        if (makeBackup) {
            val backupPath = "$path.forgelab.bak"
            runCatching {
                sftp.get(path).use { input ->
                    sftp.put(input, backupPath)
                }
                existingMode?.let { runCatching { sftp.chmod(it, backupPath) } }
            }
        }
        val tmp = "$path.forgelab.tmp"
        sftp.put(ByteArrayInputStream(content.toByteArray(Charsets.UTF_8)), tmp)
        if (existingMode != null) runCatching { sftp.chmod(existingMode, tmp) }
        runCatching { sftp.rm(path) }
        sftp.rename(tmp, path)
    }

    suspend fun upload(server: ServerEntity, path: String, input: InputStream, size: Long): Unit = withSftp(server) { sftp ->
        sftp.put(input, path, ChannelSftp.OVERWRITE)
        if (size > 0) runCatching { sftp.chmod(0b110100100, path) } // 0644
    }

    suspend fun download(server: ServerEntity, path: String): ByteArray = withSftp(server) { sftp ->
        sftp.get(path).use { it.readBytes() }
    }

    suspend fun mkdir(server: ServerEntity, path: String): Unit = withSftp(server) { it.mkdir(path) }

    suspend fun rename(server: ServerEntity, from: String, to: String): Unit = withSftp(server) { it.rename(from, to) }

    suspend fun deleteFile(server: ServerEntity, path: String): Unit = withSftp(server) { it.rm(path) }

    suspend fun deleteDirectory(server: ServerEntity, path: String): Unit = withSftp(server) { sftp ->
        // Recursive delete is done by the caller after explicit confirmation.
        sftp.rmdir(path)
    }

    suspend fun chmod(server: ServerEntity, path: String, mode: Int): Unit = withSftp(server) { it.chmod(mode, path) }

    suspend fun openShell(server: ServerEntity, cols: Int = 120, rows: Int = 32): ShellHandle = withContext(Dispatchers.IO) {
        ensureSession(server)
        val channel = requireSession().openChannel("shell") as ChannelShell
        channel.setPty(true)
        channel.setPtyType("xterm-256color", cols, rows, 0, 0)
        channel.connect(15_000)
        ShellHandle(channel)
    }

    suspend fun startLocalForward(server: ServerEntity, localPort: Int, remoteHost: String = "127.0.0.1", remotePort: Int): Int = withContext(Dispatchers.IO) {
        ensureSession(server)
        val bound = requireSession().setPortForwardingL("127.0.0.1", localPort, remoteHost, remotePort)
        bound
    }

    suspend fun stopLocalForward(localPort: Int) = withContext(Dispatchers.IO) {
        runCatching { requireSession().delPortForwardingL(localPort) }
    }

    private suspend fun ensureSession(server: ServerEntity) {
        val current = session
        if (current != null && current.isConnected && sessionKey?.startsWith("${server.id}:") == true) return
        lock.withLock {
            val again = session
            if (again != null && again.isConnected && sessionKey?.startsWith("${server.id}:") == true) return
            connectLocked(server)
        }
    }

    private fun requireSession(): Session = session?.takeIf { it.isConnected }
        ?: throw SshException("SSH session is not connected")

    private fun friendlyError(error: Throwable): String {
        val message = error.message ?: error.javaClass.simpleName
        return when {
            message.contains("Auth fail", true) -> "Authentication failed. Check the SSH username and password."
            message.contains("UnknownHost", true) -> "Host not found. Check the host name or IP address."
            message.contains("Connection refused", true) -> "Connection refused. Check the SSH port and server firewall."
            message.contains("timeout", true) -> "Connection timed out."
            message.contains("HostKey", true) -> message
            else -> message
        }
    }

    fun fingerprint(key: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(key)
        return "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(digest)
    }

    private class PinningHostKeyRepository(private val expected: String?) : HostKeyRepository {
        var seen: String? = null
        override fun check(host: String, key: ByteArray): Int = evaluate(key)
        private fun evaluate(key: ByteArray): Int {
            val digest = MessageDigest.getInstance("SHA-256").digest(key)
            val fp = "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(digest)
            seen = fp
            return if (expected == null || expected.isBlank() || expected == fp) HostKeyRepository.OK else HostKeyRepository.CHANGED
        }
        override fun getKnownHostsRepositoryID(): String = "forgelab-pinning"
        override fun getHostKey(): Array<HostKey> = emptyArray()
        override fun getHostKey(host: String?, type: String?): Array<HostKey> = emptyArray()
        override fun add(hostkey: HostKey?, ui: com.jcraft.jsch.UserInfo?) = Unit
        override fun remove(host: String?, type: String?) = Unit
        override fun remove(host: String?, type: String?, key: ByteArray?) = Unit
    }
}

class ShellHandle(private val channel: ChannelShell) {

    val input: OutputStream get() = channel.outputStream
    val output: InputStream get() = channel.inputStream
    val isConnected: Boolean get() = channel.isConnected

    fun resize(cols: Int, rows: Int) {
        runCatching { channel.setPtySize(cols, rows, 0, 0) }
    }

    fun close() {
        runCatching { channel.disconnect() }
    }

    suspend fun pump(onText: (String) -> Unit, onClosed: () -> Unit) = withContext(Dispatchers.IO) {
        try {
            val buffer = ByteArray(4096)
            val stream = output
            while (channel.isConnected) {
                val available = stream.available()
                if (available > 0) {
                    val read = stream.read(buffer, 0, minOf(available, buffer.size))
                    if (read > 0) onText(String(buffer, 0, read, Charsets.UTF_8))
                } else {
                    delay(30)
                    if (channel.isClosed) break
                }
            }
        } catch (_: Exception) {
            // Channel closed.
        } finally {
            onClosed()
        }
    }
}
