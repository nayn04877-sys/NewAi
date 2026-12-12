package com.forgelab.ai.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PathGuardTest {

    @Test
    fun `normalizes dot segments`() {
        assertEquals("/opt/app", PathGuard.normalizeOrThrow("/opt/./app"))
        assertEquals("/opt/app", PathGuard.normalizeOrThrow("/opt/x/../app"))
        assertEquals("/", PathGuard.normalizeOrThrow("/"))
        assertEquals("/opt", PathGuard.normalizeOrThrow("/opt/"))
    }

    @Test
    fun `rejects traversal above root and relative paths`() {
        assertTrue(PathGuard.normalize("/..") is PathGuard.Result.Invalid)
        assertTrue(PathGuard.normalize("../etc") is PathGuard.Result.Invalid)
        assertTrue(PathGuard.normalize("opt/app") is PathGuard.Result.Invalid)
        assertTrue(PathGuard.normalize("/a/\u0000b") is PathGuard.Result.Invalid)
        assertTrue(PathGuard.normalize("/a\\b") is PathGuard.Result.Invalid)
        assertTrue(PathGuard.normalize("") is PathGuard.Result.Invalid)
    }

    @Test
    fun `scope check blocks escapes`() {
        val roots = listOf("/opt", "/var/www")
        assertTrue(PathGuard.isWithin("/opt/app/config.yml", roots))
        assertTrue(PathGuard.isWithin("/var/www", roots))
        assertFalse(PathGuard.isWithin("/etc/passwd", roots))
        assertFalse(PathGuard.isWithin("/optx/app", roots))
        assertTrue(PathGuard.isWithin("/anything", listOf("/")))
    }

    @Test(expected = SecurityException::class)
    fun `requireWithin throws outside scope`() {
        PathGuard.requireWithin("/etc/shadow", listOf("/opt"))
    }

    @Test
    fun `join refuses separators and traversal`() {
        assertEquals("/opt/app/x.txt", PathGuard.join("/opt/app", "x.txt"))
        listOf("../etc", "a/b", "a\\b").forEach { bad ->
            val threw = runCatching { PathGuard.join("/opt", bad) }.isFailure
            assertTrue("expected rejection for $bad", threw)
        }
    }

    @Test
    fun `archive entries cannot escape target`() {
        assertTrue(PathGuard.safeArchiveEntry("app/main.py", "/opt/restore"))
        assertFalse(PathGuard.safeArchiveEntry("../../etc/passwd", "/opt/restore"))
        assertFalse(PathGuard.safeArchiveEntry("/etc/passwd", "/opt/restore"))
        assertFalse(PathGuard.safeArchiveEntry("a/../../b", "/opt/restore"))
    }

    @Test
    fun `unsafe listing is reported`() {
        val unsafe = PathGuard.validateArchiveListing(
            listOf("ok/file.txt", "../evil", "/abs/evil"),
            "/opt/restore"
        )
        assertEquals(listOf("../evil", "/abs/evil"), unsafe)
    }
}
