package com.haut.assistant.campusnet

import android.util.Base64
import org.json.JSONObject
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** 深澜 srun 门户加密（与 tools/03-campus-net/tools/srun_crypto.js 对齐）。 */
object SrunCrypto {
    private const val DELTA = -0x61c88647 // 0x9E3779B9

    private fun bytesOf(s: String): ByteArray = ByteArray(s.length) { (s[it].code and 0xff).toByte() }

    private fun sencode(buf: ByteArray, withLen: Boolean): IntArray {
        val out = ArrayList<Int>()
        var i = 0
        while (i < buf.size) {
            var v = 0
            for (j in 0 until 4) if (i + j < buf.size) v = v or ((buf[i + j].toInt() and 0xff) shl (8 * j))
            out.add(v)
            i += 4
        }
        if (withLen) out.add(buf.size)
        return out.toIntArray()
    }

    private fun xencode(msg: String, key: String): ByteArray {
        if (msg.isEmpty()) return ByteArray(0)
        val v = sencode(bytesOf(msg), true)
        val kk = sencode(bytesOf(key), false).toMutableList()
        while (kk.size < 4) kk.add(0)
        val n = v.size - 1
        var z = v[n]
        var y = v[0]
        var sum = 0
        val q = 6 + 52 / (n + 1)
        repeat(q) {
            sum += DELTA
            val e = (sum ushr 2) and 3
            for (p in 0 until n) {
                y = v[p + 1]
                val m = ((z ushr 5) xor (y shl 2)) +
                    ((y ushr 3) xor (z shl 4) xor (sum xor y)) +
                    (kk[(p and 3) xor e] xor z)
                v[p] += m
                z = v[p]
            }
            y = v[0]
            val m2 = ((z ushr 5) xor (y shl 2)) +
                ((y ushr 3) xor (z shl 4) xor (sum xor y)) +
                (kk[(n and 3) xor e] xor z)
            v[n] += m2
            z = v[n]
        }
        val out = ByteArray(v.size * 4)
        for (i in v.indices) {
            val x = v[i]
            out[i * 4] = (x and 0xff).toByte()
            out[i * 4 + 1] = ((x ushr 8) and 0xff).toByte()
            out[i * 4 + 2] = ((x ushr 16) and 0xff).toByte()
            out[i * 4 + 3] = ((x ushr 24) and 0xff).toByte()
        }
        return out
    }

    private fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it.toInt() and 0xff) }

    fun md5hex(s: String): String = hex(MessageDigest.getInstance("MD5").digest(s.toByteArray(Charsets.UTF_8)))

    fun sha1hex(s: String): String = hex(MessageDigest.getInstance("SHA-1").digest(s.toByteArray(Charsets.UTF_8)))

    fun hmacMd5(msg: String, key: String): String {
        val mac = Mac.getInstance("HmacMD5")
        mac.init(SecretKeySpec(key.toByteArray(Charsets.UTF_8), "HmacMD5"))
        return hex(mac.doFinal(msg.toByteArray(Charsets.UTF_8)))
    }

    fun infoField(username: String, password: String, ip: String, acId: String, token: String): String {
        val json = JSONObject()
            .put("username", username)
            .put("password", password)
            .put("ip", ip)
            .put("acid", acId)
            .put("enc_ver", "srun_bx1")
            .toString()
        return "{SRBX1}" + Base64.encodeToString(xencode(json, token), Base64.NO_WRAP)
    }

    fun chkstr(token: String, username: String, hmd5: String, acId: String, ip: String, n: Int, type: Int, info: String): String =
        token + username + token + hmd5 + token + acId + token + ip + token + n + token + type + token + info
}
