package com.mathmaster.engine

import java.math.BigInteger

/**
 * Minimal ASN.1 DER reader for the RSA key containers a phone actually sees:
 *
 *  * `BEGIN PUBLIC KEY`        — SubjectPublicKeyInfo (modulus inside a BIT STRING)
 *  * `BEGIN RSA PUBLIC KEY`    — PKCS#1 RSAPublicKey
 *  * `BEGIN PRIVATE KEY`       — PKCS#8 PrivateKeyInfo (RSAPrivateKey in an OCTET STRING)
 *  * `BEGIN RSA PRIVATE KEY`   — PKCS#1 RSAPrivateKey
 *
 * Only the public modulus and exponent leave the parser: the lab factorises the
 * modulus, and nothing secret is ever stored or logged.
 */
object Pem {

    data class RsaKey(
        val modulus: BigInteger,
        val exponent: BigInteger,
        val container: String
    )

    fun parse(text: String): RsaKey? {
        val der = decodeDer(text) ?: return null
        return parseDer(der)
    }

    fun parseDer(der: ByteArray): RsaKey? {
        val top = sequence(der, 0) ?: return null
        val children = children(der, top)
        if (children.isEmpty()) return null
        // 1. PKCS#1 public key: SEQUENCE { INTEGER n, INTEGER e }
        //    PKCS#1 private key: SEQUENCE { INTEGER 0, INTEGER n, INTEGER e, ... }
        if (children.size >= 2 && children[0].tag == 0x02 && children[1].tag == 0x02) {
            if (children.size >= 3 && children[2].tag == 0x02) {
                val n = integer(der, children[1])
                val e = integer(der, children[2])
                if (n != null && e != null && n.bitLength() > 64) {
                    return RsaKey(n, e, "PKCS#1 RSAPrivateKey")
                }
            }
            val first = integer(der, children[0])
            val second = integer(der, children[1])
            if (first != null && second != null) {
                return RsaKey(first, second, "PKCS#1 RSAPublicKey")
            }
        }
        // 2. SubjectPublicKeyInfo: SEQUENCE { AlgId, BIT STRING }
        if (children.size >= 2 && children[0].tag == 0x30 && children[1].tag == 0x03) {
            val bit = der.copyOfRange(children[1].start + 1, children[1].start + children[1].length)
            val inner = sequence(bit, 0)
            if (inner != null) {
                val fields = children(bit, inner)
                if (fields.size >= 2) {
                    val n = integer(bit, fields[0])
                    val e = integer(bit, fields[1])
                    if (n != null && e != null) return RsaKey(n, e, "SubjectPublicKeyInfo")
                }
            }
        }
        // 3. PKCS#8: SEQUENCE { INTEGER, AlgId, OCTET STRING }
        if (children.size >= 3 && children[0].tag == 0x02 && children[2].tag == 0x04) {
            val inner = der.copyOfRange(children[2].start, children[2].start + children[2].length)
            val seq = sequence(inner, 0)
            if (seq != null) {
                val fields = children(inner, seq)
                if (fields.size >= 3) {
                    val n = integer(inner, fields[1])
                    val e = integer(inner, fields[2])
                    if (n != null && e != null) return RsaKey(n, e, "PKCS#8 PrivateKeyInfo")
                }
            }
        }
        return null
    }

    // ---------------------------------------------------------------- DER bits

    private class Node(val tag: Int, val start: Int, val length: Int)

    private fun sequence(data: ByteArray, offset: Int): Node? {
        val node = read(data, offset) ?: return null
        return if (node.tag == 0x30) node else null
    }

    private fun read(data: ByteArray, offset: Int): Node? {
        if (offset + 2 > data.size) return null
        val tag = data[offset].toInt() and 0xFF
        var index = offset + 1
        var length = data[index].toInt() and 0xFF
        index++
        if (length and 0x80 != 0) {
            val bytes = length and 0x7F
            if (bytes == 0 || bytes > 4 || index + bytes > data.size) return null
            length = 0
            repeat(bytes) {
                length = (length shl 8) or (data[index].toInt() and 0xFF)
                index++
            }
        }
        if (index + length > data.size) return null
        return Node(tag, index, length)
    }

    private fun children(data: ByteArray, parent: Node): List<Node> {
        val out = ArrayList<Node>()
        var cursor = parent.start
        val end = parent.start + parent.length
        while (cursor < end) {
            val node = read(data, cursor) ?: break
            out.add(node)
            cursor = node.start + node.length
        }
        return out
    }

    private fun integer(data: ByteArray, node: Node): BigInteger? {
        if (node.tag != 0x02 || node.length == 0) return null
        return BigInteger(data.copyOfRange(node.start, node.start + node.length))
    }

    // --------------------------------------------------------------- base64

    private const val ALPHABET =
        "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    /** Decodes the body of a PEM block, or a bare base64 string. */
    fun decodeDer(text: String): ByteArray? {
        val body = StringBuilder()
        var inside = false
        var sawHeader = false
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.startsWith("-----BEGIN")) {
                inside = true
                sawHeader = true
                continue
            }
            if (line.startsWith("-----END")) {
                inside = false
                continue
            }
            if (sawHeader && !inside) continue
            if (line.isEmpty()) continue
            if (!sawHeader && line.any { it == ':' }) continue
            body.append(line)
        }
        val cleaned = body.toString().filter { it in ALPHABET || it == '=' }
        if (cleaned.length < 8) return null
        return base64(cleaned)
    }

    fun base64(text: String): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        var buffer = 0
        var bits = 0
        for (ch in text) {
            if (ch == '=') break
            val value = ALPHABET.indexOf(ch)
            if (value < 0) return null
            buffer = (buffer shl 6) or value
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out.write((buffer shr bits) and 0xFF)
            }
        }
        return out.toByteArray()
    }
}
