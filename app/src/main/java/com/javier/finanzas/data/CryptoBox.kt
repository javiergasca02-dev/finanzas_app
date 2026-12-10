package com.javier.finanzas.data

import android.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * AES-256-GCM con clave derivada por PBKDF2-SHA256. Mismo formato que backend/finanzas/crypto.py,
 * así el repositorio público solo guarda datos cifrados.
 */
object CryptoBox {
    private const val ITER = 200_000
    private val keyCache = ConcurrentHashMap<String, ByteArray>()

    private fun derive(pass: String, salt: ByteArray, iter: Int): ByteArray {
        val k = pass + "|" + Base64.encodeToString(salt, Base64.NO_WRAP) + "|" + iter
        return keyCache.getOrPut(k) {
            val f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            f.generateSecret(PBEKeySpec(pass.toCharArray(), salt, iter, 256)).encoded
        }
    }

    fun encrypt(plain: String, pass: String): String {
        val rnd = SecureRandom()
        val salt = ByteArray(16).also { rnd.nextBytes(it) }
        val iv = ByteArray(12).also { rnd.nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(derive(pass, salt, ITER), "AES"), GCMParameterSpec(128, iv))
        val ct = c.doFinal(plain.toByteArray(Charsets.UTF_8))
        val env: JsonObject = buildJsonObject {
            put("v", 1)
            put("kdf", "PBKDF2-SHA256")
            put("iter", ITER)
            put("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            put("iv", Base64.encodeToString(iv, Base64.NO_WRAP))
            put("ct", Base64.encodeToString(ct, Base64.NO_WRAP))
        }
        return env.toString()
    }

    fun decrypt(envelope: String, pass: String): String {
        val o = Json.parseToJsonElement(envelope).jsonObject
        val salt = Base64.decode(o["salt"]!!.jsonPrimitive.content, Base64.DEFAULT)
        val iv = Base64.decode(o["iv"]!!.jsonPrimitive.content, Base64.DEFAULT)
        val ct = Base64.decode(o["ct"]!!.jsonPrimitive.content, Base64.DEFAULT)
        val iter = o["iter"]?.jsonPrimitive?.int ?: ITER
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(derive(pass, salt, iter), "AES"), GCMParameterSpec(128, iv))
        return String(c.doFinal(ct), Charsets.UTF_8)
    }
}
