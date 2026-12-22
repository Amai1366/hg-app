package com.hebeu.jw.data.remote

import java.math.BigInteger
import java.security.SecureRandom
import java.util.Base64

/**
 * 正方教务登录密码加密：RSA / PKCS#1 v1.5 (type 2 padding) + Base64。
 * 与网页端 jsbn 的 rsaKey.encrypt + hex2b64 行为一致。
 */
object RsaCrypto {
    private val random = SecureRandom()

    fun encrypt(password: String, modulusB64: String, exponentB64: String): String {
        val n = BigInteger(1, decodeB64(modulusB64))
        val e = BigInteger(1, decodeB64(exponentB64))
        val k = (n.bitLength() + 7) / 8
        val msg = password.toByteArray(Charsets.UTF_8)
        require(msg.size <= k - 11) { "密码过长，无法用当前公钥加密" }

        val psLen = k - msg.size - 3
        val ps = ByteArray(psLen)
        var filled = 0
        while (filled < psLen) {
            val b = random.nextInt(255) + 1 // 1..255，保证非零
            ps[filled++] = b.toByte()
        }

        val em = ByteArray(k)
        em[0] = 0x00
        em[1] = 0x02
        System.arraycopy(ps, 0, em, 2, psLen)
        em[2 + psLen] = 0x00
        System.arraycopy(msg, 0, em, 3 + psLen, msg.size)

        val c = BigInteger(1, em).modPow(e, n)
        val raw = c.toByteArray()
        val out = ByteArray(k)
        val len = minOf(raw.size, k)
        System.arraycopy(raw, raw.size - len, out, k - len, len)
        return Base64.getEncoder().encodeToString(out)
    }

    fun decodeB64(s: String): ByteArray {
        var t = s.trim().replace("\\/", "/").replace("\n", "").replace("\r", "").replace(" ", "")
        while (t.length % 4 != 0) t += "="
        return Base64.getDecoder().decode(t)
    }

    fun modulusBits(modulusB64: String): Int = try {
        BigInteger(1, decodeB64(modulusB64)).bitLength()
    } catch (_: Exception) {
        0
    }
}
