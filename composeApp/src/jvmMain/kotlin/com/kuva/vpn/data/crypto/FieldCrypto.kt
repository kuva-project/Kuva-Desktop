package com.kuva.vpn.data.crypto

import android.content.Context
import android.util.Base64
import java.io.File
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

// DESKTOP FieldCrypto: Android Keystore is unavailable — the AES-256 key
// lives in a 0600 file under filesDir (per-machine secret). Same GCM
// ciphertext format as Android (iv||ct, base64 NO_WRAP) so exports stay
// structurally identical.
@Singleton
class FieldCrypto @Inject constructor(private val context: Context) {

    private val key: SecretKey by lazy { loadOrCreateKey() }

    private fun keyFile(): File = File(context.filesDir, ".kuva.key")

    private fun loadOrCreateKey(): SecretKey {
        val f = keyFile()
        if (f.exists()) {
            val raw = java.util.Base64.getDecoder().decode(f.readText().trim())
            return javax.crypto.spec.SecretKeySpec(raw, "AES")
        }
        val kg = KeyGenerator.getInstance("AES")
        kg.init(256)
        val k = kg.generateKey()
        f.parentFile.mkdirs()
        f.writeText(java.util.Base64.getEncoder().encodeToString(k.encoded))
        return k
    }

    fun encrypt(plain: String?): String? {
        val v = plain ?: return null
        if (v.isEmpty()) return ""
        val iv = ByteArray(12)
        SecureRandom().nextBytes(iv)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        val ct = c.doFinal(v.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(iv + ct, Base64.NO_WRAP)
    }

    fun decrypt(encoded: String?): String? {
        val v = encoded ?: return null
        if (v.isEmpty()) return ""
        return try {
            val all = Base64.decode(v, Base64.NO_WRAP)
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, all.copyOfRange(0, 12)))
            String(c.doFinal(all.copyOfRange(12, all.size)), Charsets.UTF_8)
        } catch (_: Exception) { null }
    }
}
