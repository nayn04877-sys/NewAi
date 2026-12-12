package com.forgelab.ai.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SecretAndEnvTest {

    @Test
    fun `masks key values while keeping the key name`() {
        val text = """
            DATABASE_URL=postgresql://forge:s3cret@db:5432/forge
            AI_API_KEY=sk-abcdefghijklmnop1234567890
            NORMAL=hello
        """.trimIndent()
        val masked = SecretRedactor.redact(text)
        assertFalse(masked.contains("s3cret"))
        assertFalse(masked.contains("sk-abcdefghijklmnop1234567890"))
        assertTrue(masked.contains("AI_API_KEY"))
        assertTrue(masked.contains("NORMAL=hello"))
    }

    @Test
    fun `masks telegram aws github and pem`() {
        val text = """
            bot 123456789:AAHdqTcvCH1vGWJxfSeofSAs0K5PALDsaw
            AKIAIOSFODNN7EXAMPLE
            ghp_0123456789abcdefghijABCDEFGHIJ012345
            -----BEGIN RSA PRIVATE KEY-----
            MIIEowIBAAKCAQEA
            -----END RSA PRIVATE KEY-----
        """.trimIndent()
        val masked = SecretRedactor.redact(text)
        assertFalse(masked.contains("AAHdqTcvCH1vGWJxfSeofSAs0K5PALDsaw"))
        assertFalse(masked.contains("AKIAIOSFODNN7EXAMPLE"))
        assertFalse(masked.contains("ghp_0123456789abcdefghijABCDEFGHIJ012345"))
        assertFalse(masked.contains("MIIEowIBAAKCAQEA"))
    }

    @Test
    fun `detects secret kinds`() {
        val text = """
            # comment
            API_KEY=1234567890abcdef
            BOT_TOKEN=123456789:AAHdqTcvCH1vGWJxfSeofSAs0K5PALDsaw
            DB_PASSWORD=hunter2hunter2
        """.trimIndent()
        val detected = SecretRedactor.detect(text)
        assertEquals(3, detected.size)
        assertEquals(SecretKind.API_KEY, detected[0].kind)
        assertEquals(SecretKind.TELEGRAM_TOKEN, detected[1].kind)
        assertEquals(SecretKind.PASSWORD, detected[2].kind)
        assertTrue(detected.none { it.masked.contains("hunter2hunter2") })
    }

    @Test
    fun `maskValue keeps only a small prefix and suffix`() {
        assertEquals("abc" + "•".repeat(7) + "yz", SecretRedactor.maskValue("abcdefghijklmnopqrstuvwxyz").take(3) + "•".repeat(7) + "yz")
        assertTrue(SecretRedactor.maskValue("abcd").all { it == '•' })
    }

    @Test
    fun `dotenv preserves unrelated lines and comments`() {
        val original = """
            # ForgeLab AI API
            HOST=127.0.0.1
            PORT=8000

            # secrets
            API_KEY="old-value-1234"
            KEEP_ME=1
        """.trimIndent()
        val updated = DotEnv.setValue(original, "API_KEY", "new-value-9999")
        assertTrue(updated.contains("# ForgeLab AI API"))
        assertTrue(updated.contains("HOST=127.0.0.1"))
        assertTrue(updated.contains("KEEP_ME=1"))
        assertTrue(updated.contains("PORT=8000"))
        assertFalse(updated.contains("old-value-1234"))
        assertEquals("new-value-9999", DotEnv.entries(updated)["API_KEY"])
    }

    @Test
    fun `dotenv appends missing key and quotes spaces`() {
        val updated = DotEnv.setValue("A=1", "MOTD", "hello world")
        assertEquals("1", DotEnv.entries(updated)["A"])
        assertEquals("hello world", DotEnv.entries(updated)["MOTD"])
        assertTrue(updated.contains("MOTD=\"hello world\""))
    }

    @Test
    fun `dotenv rejects newline injection and bad keys`() {
        assertTrue(runCatching { DotEnv.setValue("A=1", "B", "x\ny") }.isFailure)
        assertTrue(runCatching { DotEnv.setValue("A=1", "BAD KEY", "x") }.isFailure)
    }

    @Test
    fun `dotenv remove keeps other keys`() {
        val out = DotEnv.removeValue("A=1\nB=2\nC=3", "B")
        assertEquals(setOf("A", "C"), DotEnv.entries(out).keys)
    }

    @Test
    fun `known values are redacted in ai context`() {
        val secret = "supersecretvalue"
        val context = "config: $secret and API_KEY=$secret"
        val redacted = SecretRedactor.redactKnownValues(context, listOf(secret))
        assertFalse(redacted.contains(secret))
        assertNotEquals(context, redacted)
    }
}
