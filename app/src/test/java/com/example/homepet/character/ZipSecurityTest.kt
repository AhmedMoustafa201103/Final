package com.example.homepet.character

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File

class ZipSecurityTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun safeResolveRejectsUnsafeNames() {
        val root = tmp.newFolder()
        for (bad in listOf("../x.txt", "a/../../x", "/etc/passwd", "a\\b", "C:/x", ""))
            assertNull("should reject '$bad'", ZipSecurity.safeResolve(root, bad))
        assertNotNull(ZipSecurity.safeResolve(root, "animations/a/frame_001.png"))
    }

    @Test fun extractRejectsZipSlip() {
        val root = tmp.newFolder()
        val bytes = TestData.zip(mapOf("../evil.txt" to byteArrayOf(1)))
        assertThrows(ZipSecurity.ZipRejected::class.java) { ZipSecurity.extract(ByteArrayInputStream(bytes), File(root, "out")) }
        assertFalse(File(root, "evil.txt").exists())
    }

    @Test fun extractRejectsTooManyEntries() {
        val files = (0..ZipSecurity.MAX_ENTRIES).associate { "f$it.txt" to ByteArray(1) }
        assertThrows(ZipSecurity.ZipRejected::class.java) {
            ZipSecurity.extract(ByteArrayInputStream(TestData.zip(files)), tmp.newFolder())
        }
    }

    @Test fun extractsNormalPackage() {
        val out = tmp.newFolder()
        ZipSecurity.extract(ByteArrayInputStream(TestData.five().zip()), out)
        assertTrue(File(out, "character.json").isFile)
        assertTrue(File(out, "animations/a/frame_001.png").isFile)
    }
}
