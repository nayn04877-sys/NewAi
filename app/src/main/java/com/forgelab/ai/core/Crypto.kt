package com.forgelab.ai.core

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Android Keystore backed AES-256-GCM. Ciphertext format: base64(iv || ciphertext).
 * Keys never leave the keystore and are not backed up.
 */
class KeystoreCipher(private val alias: String = "forgelab.master.v1") {

    private val random = SecureRandom()

    private fun key(): SecretKey {
        val store = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getEntry(alias, null) as? java.security.KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    fun encrypt(plain: String): String {
        if (plain.isEmpty()) return ""
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(iv.size + ciphertext.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(ciphertext, 0, combined, iv.size, ciphertext.size)
        return java.util.Base64.getEncoder().encodeToString(combined)
    }

    fun decrypt(encoded: String): String {
        if (encoded.isEmpty()) return ""
        val combined = java.util.Base64.getDecoder().decode(encoded)
        require(combined.size > 12) { "Invalid ciphertext" }
        val iv = combined.copyOfRange(0, 12)
        val ciphertext = combined.copyOfRange(12, combined.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(ciphertext), Charsets.UTF_8)
    }
}

/** Argon2id password hashing (pure Java BouncyCastle, works on API 26+). */
object PasswordHasher {

    private const val ITERATIONS = 3
    private const val MEMORY_KIB = 32 * 1024
    private const val PARALLELISM = 2
    private const val HASH_LENGTH = 32
    private const val SALT_LENGTH = 16

    data class HashResult(val encoded: String, val saltBase64: String)

    fun hash(password: String, salt: ByteArray = randomBytes(SALT_LENGTH)): String {
        val params = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
            .withVersion(Argon2Parameters.ARGON2_VERSION_13)
            .withIterations(ITERATIONS)
            .withMemoryAsKB(MEMORY_KIB)
            .withParallelism(PARALLELISM)
            .withSalt(salt)
            .build()
        val generator = Argon2BytesGenerator().apply { init(params) }
        val out = ByteArray(HASH_LENGTH)
        generator.generateBytes(password.toCharArray(), out)
        return "$ARGON_PREFIX\$v=19\$m=$MEMORY_KIB,t=$ITERATIONS,p=$PARALLELISM" +
            "\$" + B64.encode(salt) + "\$" + B64.encode(out)
    }

    fun verify(password: String, encoded: String): Boolean {
        if (encoded.startsWith(ARGON_PREFIX)) {
            return try {
                val parts = encoded.split('$')
                if (parts.size != 6) return false
                val cost = parts[3].split(',')
                val memory = cost.firstOrNull { it.startsWith("m=") }?.removePrefix("m=")?.toIntOrNull() ?: MEMORY_KIB
                val iterations = cost.firstOrNull { it.startsWith("t=") }?.removePrefix("t=")?.toIntOrNull() ?: ITERATIONS
                val parallelism = cost.firstOrNull { it.startsWith("p=") }?.removePrefix("p=")?.toIntOrNull() ?: PARALLELISM
                val salt = B64.decode(parts[4])
                val expected = B64.decode(parts[5])
                val params = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
                    .withVersion(Argon2Parameters.ARGON2_VERSION_13)
                    .withIterations(iterations)
                    .withMemoryAsKB(memory)
                    .withParallelism(parallelism)
                    .withSalt(salt)
                    .build()
                val generator = Argon2BytesGenerator().apply { init(params) }
                val actual = ByteArray(expected.size)
                generator.generateBytes(password.toCharArray(), actual)
                MessageDigest.isEqual(actual, expected)
            } catch (_: Exception) {
                false
            }
        }
        return verifyLegacyPbkdf2(password, encoded)
    }

    fun needsRehash(encoded: String): Boolean = !encoded.startsWith(ARGON_PREFIX)

    private const val ARGON_PREFIX = "\$argon2id"

    private object B64 {
        private val encoder = java.util.Base64.getEncoder()
        private val decoder = java.util.Base64.getDecoder()
        fun encode(bytes: ByteArray): String = encoder.encodeToString(bytes)
        fun decode(value: String): ByteArray = decoder.decode(value)
    }

    private fun verifyLegacyPbkdf2(password: String, encoded: String): Boolean {
        return try {
            val parts = encoded.split('$')
            if (parts.size != 4 || parts[0] != "pbkdf2") return false
            val salt = B64.decode(parts[2])
            val expected = B64.decode(parts[3])
            val iterations = parts[1].toInt()
            val factory = javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            val spec = javax.crypto.spec.PBEKeySpec(password.toCharArray(), salt, iterations, expected.size * 8)
            val actual = factory.generateSecret(spec).encoded
            MessageDigest.isEqual(actual, expected)
        } catch (_: Exception) {
            false
        }
    }

    fun randomBytes(size: Int): ByteArray = ByteArray(size).also { SecureRandom().nextBytes(it) }

    fun sha256Hex(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray()).joinToString("") { "%02x".format(it) }

    fun randomToken(bytes: Int = 32): String = B64.encode(randomBytes(bytes))
}
