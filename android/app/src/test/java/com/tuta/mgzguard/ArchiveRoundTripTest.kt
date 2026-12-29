package com.tuta.mgzguard

import com.tuta.mgzguard.core.ArchiveAuthenticationException
import com.tuta.mgzguard.core.MgzFormat
import com.tuta.mgzguard.core.MgzHeader
import com.tuta.mgzguard.core.MgzPacker
import com.tuta.mgzguard.core.MgzUnpacker
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.Random
import java.util.zip.ZipInputStream

class ArchiveRoundTripTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun source(name: String, bytes: ByteArray) = MgzPacker.Source(name, bytes.size.toLong()) {
        ByteArrayInputStream(bytes)
    }

    private fun unpackAll(archive: ByteArray, password: CharArray?): Map<String, ByteArray> {
        val extracted = linkedMapOf<String, ByteArray>()
        MgzUnpacker.unpack(
            input = ByteArrayInputStream(archive),
            password = password,
            tempDir = temp.root,
            sink = { name, _ ->
                val buffer = ByteArrayOutputStream()
                object : OutputStream() {
                    override fun write(b: Int) = buffer.write(b)
                    override fun write(b: ByteArray, off: Int, len: Int) = buffer.write(b, off, len)
                    override fun close() {
                        extracted[name] = buffer.toByteArray()
                    }
                }
            },
        )
        return extracted
    }

    private fun pack(sources: List<MgzPacker.Source>, password: CharArray?, level: Int = 6): ByteArray {
        val out = ByteArrayOutputStream()
        MgzPacker.pack(sources, out, MgzPacker.Options(level = level, password = password))
        return out.toByteArray()
    }

    @Test
    fun plainArchiveIsAStandardZip() {
        val payload = "hello zip".toByteArray()
        val archive = pack(listOf(source("hello.txt", payload)), password = null)
        assertTrue(MgzFormat.isZip(archive))

        // Any ZIP reader can open it, not only our own code.
        ZipInputStream(ByteArrayInputStream(archive)).use { zip ->
            val entry = zip.nextEntry ?: error("no entry")
            assertEquals("hello.txt", entry.name)
            assertArrayEquals(payload, zip.readBytes())
        }
        val extracted = unpackAll(archive, password = null)
        assertArrayEquals(payload, extracted["hello.txt"])
    }

    @Test
    fun encryptedArchiveRoundTripsAndHidesThePayload() {
        val secret = "بيانات سرية للغاية".toByteArray()
        val archive = pack(listOf(source("secret.txt", secret)), password = "s3cret-passphrase".toCharArray())

        assertTrue(MgzFormat.isMgz(archive))
        assertFalse(archive.toString(Charsets.ISO_8859_1).contains("secret.txt"))

        val extracted = unpackAll(archive, "s3cret-passphrase".toCharArray())
        assertArrayEquals(secret, extracted["secret.txt"])
    }

    @Test
    fun headerCarriesTheKdfParameters() {
        val archive = pack(listOf(source("a.txt", "a".toByteArray())), password = "passphrase!".toCharArray())
        val header = MgzHeader.parse(archive.copyOf(MgzFormat.HEADER_SIZE))
        assertEquals(MgzFormat.VERSION, header.version)
        assertTrue(header.encrypted)
        assertEquals(MgzFormat.DEFAULT_ITERATIONS, header.kdfIterations)
        assertEquals(MgzFormat.SALT_SIZE, header.salt.size)
    }

    @Test
    fun saltAndIvAreFreshForEveryArchive() {
        val password = "same-password".toCharArray()
        val first = MgzHeader.parse(pack(listOf(source("a", "x".toByteArray())), password).copyOf(MgzFormat.HEADER_SIZE))
        val second = MgzHeader.parse(pack(listOf(source("a", "x".toByteArray())), password).copyOf(MgzFormat.HEADER_SIZE))
        assertFalse(first.salt.contentEquals(second.salt))
        assertFalse(first.iv.contentEquals(second.iv))
    }

    @Test
    fun wrongPasswordIsRejectedBeforeAnyPlaintext() {
        val archive = pack(listOf(source("a.txt", "content".toByteArray())), password = "correct-horse".toCharArray())
        var sinkCalls = 0
        try {
            MgzUnpacker.unpack(
                input = ByteArrayInputStream(archive),
                password = "wrong-horse".toCharArray(),
                tempDir = temp.root,
                sink = { _, _ ->
                    sinkCalls++
                    ByteArrayOutputStream()
                },
            )
            fail("expected the archive to be rejected")
        } catch (expected: ArchiveAuthenticationException) {
            assertEquals(0, sinkCalls)
        }
    }

    @Test
    fun missingPasswordIsReported() {
        val archive = pack(listOf(source("a.txt", "content".toByteArray())), password = "correct-horse".toCharArray())
        try {
            unpackAll(archive, password = null)
            fail("expected an error")
        } catch (expected: ArchiveAuthenticationException) {
            assertTrue(expected.message!!.contains("password"))
        }
    }

    @Test
    fun flippedCiphertextByteIsDetected() {
        val archive = pack(listOf(source("a.txt", "content".toByteArray())), password = "correct-horse".toCharArray())
        val tampered = archive.copyOf()
        val index = MgzFormat.HEADER_SIZE + 5
        tampered[index] = (tampered[index].toInt() xor 0x01).toByte()
        try {
            unpackAll(tampered, "correct-horse".toCharArray())
            fail("tampering must be detected")
        } catch (expected: ArchiveAuthenticationException) {
            // expected
        }
    }

    @Test
    fun truncatedArchiveIsDetected() {
        val archive = pack(listOf(source("a.txt", "content".toByteArray())), password = "correct-horse".toCharArray())
        val truncated = archive.copyOf(archive.size - 4)
        try {
            unpackAll(truncated, "correct-horse".toCharArray())
            fail("truncation must be detected")
        } catch (expected: IOException) {
            // expected
        }
    }

    @Test
    fun corruptedHeaderCrcIsDetected() {
        val archive = pack(listOf(source("a.txt", "content".toByteArray())), password = "correct-horse".toCharArray())
        archive[20] = (archive[20].toInt() xor 0x7F).toByte()
        try {
            unpackAll(archive, "correct-horse".toCharArray())
            fail("a corrupted header must be rejected")
        } catch (expected: IOException) {
            // expected
        }
    }

    @Test
    fun compressionShrinksRepetitiveData() {
        val payload = ByteArray(512 * 1024) { (it % 7).toByte() }
        val archive = pack(listOf(source("repeat.bin", payload)), password = null, level = 9)
        assertTrue("archive should be much smaller: ${archive.size}", archive.size < payload.size / 4)
        assertArrayEquals(payload, unpackAll(archive, null)["repeat.bin"])
    }

    @Test
    fun incompressibleDataSurvivesAllLevels() {
        val payload = ByteArray(64 * 1024).also { Random(7).nextBytes(it) }
        for (level in intArrayOf(0, 1, 6, 9)) {
            val archive = pack(listOf(source("random.bin", payload)), password = "passphrase".toCharArray(), level = level)
            assertArrayEquals("level $level", payload, unpackAll(archive, "passphrase".toCharArray())["random.bin"])
        }
    }

    @Test
    fun duplicateAndUnicodeNamesStayDistinct() {
        val a = "مرحبا.txt".toByteArray()
        val b = "world.txt".toByteArray()
        val archive = pack(
            listOf(source("ملف.txt", a), source("ملف.txt", b), source("../evil.sh", "x".toByteArray())),
            password = null,
        )
        val extracted = unpackAll(archive, null)
        assertEquals(setOf("ملف.txt", "ملف (2).txt", ".._evil.sh"), extracted.keys)
        assertArrayEquals(a, extracted["ملف.txt"])
        assertArrayEquals(b, extracted["ملف (2).txt"])
    }

    @Test
    fun uniqueNamesHandlesRepeatedExtensions() {
        val names = MgzPacker.uniqueNames(listOf("a.txt", "a.txt", "a.txt"))
        assertEquals(listOf("a.txt", "a (2).txt", "a (3).txt"), names)
        assertEquals(listOf("noext", "noext (2)"), MgzPacker.uniqueNames(listOf("noext", "noext")))
    }

    @Test
    fun emptyFileIsPreserved() {
        val archive = pack(listOf(source("empty.bin", ByteArray(0))), password = "passphrase".toCharArray())
        val extracted = unpackAll(archive, "passphrase".toCharArray())
        assertEquals(1, extracted.size)
        assertEquals(0, extracted["empty.bin"]!!.size)
    }

    @Test
    fun progressNeverExceedsTheTotal() {
        val payload = ByteArray(300 * 1024).also { Random(11).nextBytes(it) }
        var lastDone = -1L
        val out = ByteArrayOutputStream()
        MgzPacker.pack(
            sources = listOf(source("big.bin", payload)),
            output = out,
            options = MgzPacker.Options(password = "passphrase"),
            onProgress = { done, total ->
                assertTrue("done=$done total=$total", done <= total)
                assertTrue(done >= lastDone)
                lastDone = done
            },
        )
        assertEquals("big.bin", unpackAll(out.toByteArray(), "passphrase".toCharArray()).keys.first())
    }

    @Test
    fun unsupportedFileIsRejected() {
        try {
            MgzUnpacker.unpack(
                input = ByteArrayInputStream("not an archive".toByteArray()),
                password = null,
                tempDir = temp.root,
                sink = { _, _ -> ByteArrayOutputStream() },
            )
            fail("expected an error")
        } catch (expected: IOException) {
            assertTrue(expected.message!!.contains("unsupported"))
        }
    }

    @Test
    fun packAndUnpackThroughRealFiles() {
        val payload = "file based round trip".repeat(100).toByteArray()
        val archiveFile = File(temp.root, "out.mgz")
        archiveFile.outputStream().use { out ->
            MgzPacker.pack(
                listOf(source("doc.txt", payload)),
                out,
                MgzPacker.Options(password = "passphrase"),
            )
        }
        assertTrue(MgzUnpacker.inspect(archiveFile).encrypted)
        assertTrue(archiveFile.length() > MgzFormat.MIN_OVERHEAD.toLong())
        val extracted = unpackAll(archiveFile.readBytes(), "passphrase".toCharArray())
        assertArrayEquals(payload, extracted["doc.txt"])
    }
}
