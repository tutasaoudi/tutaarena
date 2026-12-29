package com.tuta.mgzguard.core

import java.io.BufferedOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.SecureRandom
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec

/**
 * Builds archives. With a password the result is a `.mgz` container
 * (AES-256-CTR + HMAC-SHA256), without a password it is a plain `.zip` that any
 * desktop tool can open — compression still applies in both cases.
 */
object MgzPacker {

    /** One file to add: display name, size (for progress) and a stream factory. */
    class Source(
        val name: String,
        val size: Long,
        val open: () -> InputStream,
    )

    class Options(
        val level: Int = 6,
        val password: CharArray? = null,
        val iterations: Int = MgzFormat.DEFAULT_ITERATIONS,
        val progressEvery: Long = 256L * 1024,
    ) {
        init {
            require(level in 0..9) { "compression level must be 0..9" }
        }
    }

    class Result(
        val entryCount: Int,
        val inputBytes: Long,
        val outputBytes: Long,
        val encrypted: Boolean,
        val sha256: String,
    )

    private val random = SecureRandom()

    /**
     * @param onProgress `(processedInputBytes, totalInputBytes)` — called at most
     *   every [Options.progressEvery] bytes, always once at the start and once at
     *   the end.
     */
    fun pack(
        sources: List<Source>,
        output: OutputStream,
        options: Options,
        onProgress: (Long, Long) -> Unit = { _, _ -> },
    ): Result {
        if (sources.isEmpty()) throw IOException("no files selected")
        val totalInput = sources.fold(0L) { acc, source -> acc + maxOf(0L, source.size) }
        onProgress(0L, totalInput)

        val counting = CountingOutputStream(output)
        val (digesting, digest) = digesting(counting)
        val buffered = BufferedOutputStream(digesting, 128 * 1024)
        var processed = 0L
        var lastReport = 0L

        val names = uniqueNames(sources.map { it.name })
        val password = options.password

        try {
            val zipStream: OutputStream
            val mac: javax.crypto.Mac?
            if (password == null || password.isEmpty()) {
                zipStream = buffered
                mac = null
            } else {
                val header = MgzHeader(
                    kdfIterations = options.iterations,
                    salt = ByteArray(MgzFormat.SALT_SIZE).also { random.nextBytes(it) },
                    iv = ByteArray(MgzFormat.IV_SIZE).also { random.nextBytes(it) },
                )
                val encoded = header.encode()
                buffered.write(encoded)
                val keys = MgzKeys.derive(password, header.salt, header.kdfIterations)
                val cipher = Cipher.getInstance("AES/CTR/NoPadding").apply {
                    init(Cipher.ENCRYPT_MODE, MgzKeys.cipherKey(keys.encryption), IvParameterSpec(header.iv))
                }
                val macInstance = MgzKeys.macInstance(keys.mac).apply { update(encoded) }
                mac = macInstance
                zipStream = EncryptingOutputStream(buffered, cipher, macInstance) { }
            }

            val zip = ZipOutputStream(zipStream, Charsets.UTF_8).apply {
                setLevel(options.level.coerceIn(0, 9))
            }
            val buffer = ByteArray(256 * 1024)
            sources.forEachIndexed { index, source ->
                val entry = ZipEntry(names[index])
                entry.time = System.currentTimeMillis()
                zip.putNextEntry(entry)
                source.open().use { input ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        if (read == 0) continue
                        zip.write(buffer, 0, read)
                        processed += read
                        if (processed - lastReport >= options.progressEvery) {
                            lastReport = processed
                            onProgress(minOf(processed, totalInput), totalInput)
                        }
                    }
                }
                zip.closeEntry()
            }
            zip.finish()
            zip.flush()
            onProgress(totalInput, totalInput)

            if (mac != null) {
                buffered.write(mac.doFinal())
            }
            buffered.flush()
        } finally {
            // Flush what we have; a failure here must not hide the real error.
            try {
                buffered.flush()
            } catch (_: IOException) {
                // ignored: the caller deletes the incomplete archive
            }
        }

        val sha = digest.digest().joinToString("") { String.format(Locale.US, "%02x", it) }
        return Result(
            entryCount = sources.size,
            inputBytes = processed,
            outputBytes = counting.count,
            encrypted = mac != null,
            sha256 = sha,
        )
    }

    /** Keeps `report.pdf` and `report.pdf` apart as `report.pdf` / `report (2).pdf`. */
    internal fun uniqueNames(rawNames: List<String>): List<String> {
        val seen = mutableSetOf<String>()
        return rawNames.map { raw ->
            var candidate = sanitizeEntryName(raw)
            if (!seen.add(candidate)) {
                val dot = candidate.lastIndexOf('.')
                val base = if (dot > 0) candidate.substring(0, dot) else candidate
                val extension = if (dot > 0) candidate.substring(dot) else ""
                var counter = 2
                var next = "$base ($counter)$extension"
                while (!seen.add(next)) {
                    counter++
                    next = "$base ($counter)$extension"
                }
                candidate = next
            }
            candidate
        }
    }

    internal fun sanitizeEntryName(raw: String): String {
        val cleaned = raw
            .replace('\\', '_')
            .replace('/', '_')
            .replace("\u0000", "")
            .trim()
        return when {
            cleaned.isEmpty() -> "file"
            cleaned == "." || cleaned == ".." -> "file"
            else -> cleaned
        }
    }
}
