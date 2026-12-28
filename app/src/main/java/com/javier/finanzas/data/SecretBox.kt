package com.javier.finanzas.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Cifra el token de GitHub y la frase antes de guardarlos. La clave vive en el almacén seguro de Android
 * (Keystore): no se puede sacar del móvil ni entra en las copias de seguridad.
 */
class SecretBox(private val key: () -> SecretKey = ::deviceKey) {

    fun seal(plain: String): String {
        val c = Cipher.getInstance(ALGO).apply { init(Cipher.ENCRYPT_MODE, key()) }
        val e = Base64.getEncoder()
        return e.encodeToString(c.iv) + ":" + e.encodeToString(c.doFinal(plain.toByteArray()))
    }

    /** null si no se puede abrir (otro móvil, dato dañado). */
    fun open(sealed: String): String? = runCatching {
        val (iv, ct) = sealed.split(":").map { Base64.getDecoder().decode(it) }
        val c = Cipher.getInstance(ALGO).apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv)) }
        String(c.doFinal(ct))
    }.getOrNull()

    companion object {
        private const val ALGO = "AES/GCM/NoPadding"
        private const val ALIAS = "finanzas-secretos"

        private fun deviceKey(): SecretKey {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
            return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
                init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
            }.generateKey()
        }
    }
}
