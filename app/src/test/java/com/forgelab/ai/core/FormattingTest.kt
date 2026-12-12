package com.forgelab.ai.core

import com.forgelab.ai.monitoring.MetricParsers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FormattingTest {

    @Test
    fun `ansi strips escapes and parses colors`() {
        val raw = "\u001B[31mred\u001B[0m plain"
        assertEquals("red plain", Ansi.strip(raw))
        val spans = Ansi.parse(raw)
        assertEquals("red", spans[0].text)
        assertEquals(0xFFE06C75.toInt(), spans[0].fg)
        assertEquals(" plain", spans[1].text)
        assertNull(spans[1].fg)
    }

    @Test
    fun `ansi handles backspace and unknown sequences`() {
        assertEquals("ab", Ansi.strip("abc\u0008"))
        assertEquals("x", Ansi.strip("\u001B[2Kx"))
        assertEquals("t", Ansi.strip("\u001B]0;title\u0007t"))
    }

    @Test
    fun `cpu delta is computed from two samples`() {
        val first = MetricParsers.parseCpuSample("cpu  100 0 100 800 0 0 0 0 0 0")
        val second = MetricParsers.parseCpuSample("cpu  150 0 150 900 0 0 0 0 0 0")
        assertEquals(50.0, MetricParsers.cpuPercent(first, second)!!, 0.01)
        assertNull(MetricParsers.cpuPercent(null, second))
    }

    @Test
    fun `meminfo uses MemAvailable`() {
        val mem = MetricParsers.parseMemInfo(
            "MemTotal: 8000000 kB\nMemFree: 2000000 kB\nMemAvailable: 6000000 kB\nBuffers: 1000 kB\nCached: 500000 kB"
        )!!
        assertEquals(8_000_000L, mem.totalKb)
        assertEquals(2_000_000L, mem.usedKb)
        assertEquals(25.0, mem.percent, 0.01)
    }

    @Test
    fun `df parsing ignores tmpfs`() {
        val output = """
            Filesystem     1024-blocks    Used Available Capacity Mounted on
            /dev/sda1         40000000 20000000  18000000      53% /
            tmpfs               800000        0    800000       0% /dev/shm
        """.trimIndent()
        val disks = MetricParsers.parseDf(output)
        assertEquals(1, disks.size)
        assertEquals("/", disks[0].mount)
        assertEquals(53.0, disks[0].percent, 0.01)
    }

    @Test
    fun `netdev computes per second rates`() {
        val first = "Inter-|   Receive                                                |  Transmit\n" +
            " face |bytes    packets errs drop fifo frame compressed multicast|bytes    packets errs drop fifo colls carrier compressed\n" +
            "  eth0: 1000 10 0 0 0 0 0 0 2000 20 0 0 0 0 0 0\n"
        val second = "  eth0: 3048 20 0 0 0 0 0 0 4048 30 0 0 0 0 0 0\n"
        val nets = MetricParsers.parseNetDev(first, second, 2.0)
        assertEquals(1, nets.size)
        assertEquals(1024.0, nets[0].rxPerSec, 0.01)
        assertEquals(1024.0, nets[0].txPerSec, 0.01)
    }

    @Test
    fun `ollama model listing`() {
        val models = MetricParsers.parseOllamaModels(
            "NAME                    ID              SIZE      MODIFIED\n" +
                "qwen2.5:1.5b            65ec06548149    986 MB    2 days ago\n" +
                "qwen2.5-coder:3b        132a35c14a7c    1.9 GB    2 days ago"
        )
        assertEquals(2, models.size)
        assertEquals("qwen2.5:1.5b", models[0].name)
        assertEquals("986 MB", models[0].size)
    }

    @Test
    fun `systemd service listing`() {
        val services = MetricParsers.parseServices(
            "  ssh.service loaded active running OpenBSD Secure Shell server\n" +
                "  ollama.service loaded active running Ollama Service"
        )
        assertEquals(2, services.size)
        assertEquals("active", services[1].active)
    }

    @Test
    fun `human bytes formats units`() {
        assertEquals("512 B", MetricParsers.humanBytes(512.0))
        assertEquals("1.0 KB", MetricParsers.humanBytes(1024.0))
        assertEquals("1.5 MB", MetricParsers.humanBytes(1536.0 * 1024))
    }

    @Test
    fun `command extractor finds shell blocks only`() {
        val markdown = """
            Check the service first.

            ```bash
            # read status
            systemctl status ollama
            journalctl -u ollama -n 50
            ```

            ```python
            print("hi")
            ```
        """.trimIndent()
        val blocks = CommandExtractor.blocks(markdown)
        assertEquals(2, blocks.size)
        assertTrue(blocks[0].isShell)
        val commands = CommandExtractor.individualCommands(markdown)
        assertEquals(listOf("systemctl status ollama", "journalctl -u ollama -n 50"), commands)
        assertTrue(!CommandExtractor.stripFences(markdown).contains("```"))
    }

    @Test
    fun `shell quote escapes single quotes`() {
        assertEquals("'a b'", ShellQuote.quote("a b"))
        assertEquals("/opt/x", ShellQuote.quote("/opt/x"))
        assertEquals("'it'\\''s'", ShellQuote.quote("it's"))
    }
}
