package com.tuta.mgzguard.core

import java.io.IOException
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** 64 bytes of key material: 32 for AES-256-CTR and 32 for HMAC-SHA256. */
class ArchiveKeys(val encryption: ByteArray, val mac: ByteArray) {
    init {
        require(encryption.size == 32 && mac.size == 32) { "archive keys must be 32 bytes each" }
    }
}

object MgzKeys {
    private const val KEY_BYTES = 64
    private const val ALGORITHM = "PBKDF2WithHmacSHA256"

    /**
     * PBKDF2-HMAC-SHA256 with a 512-bit output: the first 32 bytes encrypt, the
     * last 32 bytes authenticate (separate keys, never reused).
     */
    fun derive(password: CharArray, salt: ByteArray, iterations: Int): ArchiveKeys {
        if (password.isEmpty()) throw IOException("password must not be empty")
        if (iterations < MgzFormat.MIN_ITERATIONS) {
            throw IOException("refusing a KDF below ${MgzFormat.MIN_ITERATIONS} iterations")
        }
        val spec = PBEKeySpec(password, salt, iterations, KEY_BYTES * 8)
        val raw: ByteArray = try {
            val factory = SecretKeyFactory.getInstance(ALGORITHM)
            factory.generateSecret(spec).encoded
        } catch (error: Exception) {
            throw IOException("this device cannot derive PBKDF2-HMAC-SHA256 keys", error)
        } finally {
            spec.clearPassword()
        }
        if (raw.size < KEY_BYTES) {
            throw IOException("KDF returned ${raw.size} bytes, expected $KEY_BYTES")
        }
        return ArchiveKeys(
            encryption = raw.copyOfRange(0, 32),
            mac = raw.copyOfRange(32, 64),
        )
    }

    fun macInstance(key: ByteArray): Mac =
        Mac.getInstance("HmacSHA256").also { it.init(SecretKeySpec(key, "HmacSHA256")) }

    fun cipherKey(key: ByteArray): SecretKeySpec = SecretKeySpec(key, "AES")
}
