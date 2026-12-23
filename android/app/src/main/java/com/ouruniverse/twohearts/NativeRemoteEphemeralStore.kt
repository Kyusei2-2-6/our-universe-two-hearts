package com.ouruniverse.twohearts

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyStore
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Persists pairing ephemeral keypairs encrypted by a non-exportable Android Keystore key.
 * The ephemeral private key is never written to preferences in plaintext.
 */
internal object NativeRemoteEphemeralStore {
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "deyandary.remote.ephemeral.wrap.v1"
    private const val PREFS_NAME = "deyandary_remote_ephemeral_v1"
    private const val IV_BYTES = 12
    private const val GCM_TAG_BITS = 128
    private const val MAX_KEY_BYTES = 4096

    fun save(context: Context, sessionId: String, keyPair: KeyPair) {
        require(sessionId.isNotBlank()) { "ID sesi pairing kosong." }
        val publicBytes = keyPair.public.encoded
        val privateBytes = keyPair.private.encoded
            ?: error("Kunci privat sementara tidak dapat dienkripsi.")
        require(publicBytes.size in 1..MAX_KEY_BYTES && privateBytes.size in 1..MAX_KEY_BYTES) {
            "Ukuran kunci sementara tidak valid."
        }

        val plaintext = ByteBuffer.allocate(8 + publicBytes.size + privateBytes.size)
            .putInt(publicBytes.size)
            .put(publicBytes)
            .putInt(privateBytes.size)
            .put(privateBytes)
            .array()
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, wrappingKey())
            cipher.updateAAD(sessionId.toByteArray(Charsets.UTF_8))
            val ciphertext = cipher.doFinal(plaintext)
            val packed = cipher.iv + ciphertext
            val encoded = Base64.encodeToString(packed, Base64.NO_WRAP)
            check(context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putString(sessionId, encoded).commit()) {
                "Kunci sesi terenkripsi tidak dapat disimpan."
            }
            packed.fill(0)
            ciphertext.fill(0)
        } finally {
            plaintext.fill(0)
            privateBytes.fill(0)
        }
    }

    fun load(context: Context, sessionId: String): KeyPair? {
        if (sessionId.isBlank()) return null
        val encoded = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(sessionId, null) ?: return null
        return runCatching {
            val packed = Base64.decode(encoded, Base64.NO_WRAP)
            require(packed.size > IV_BYTES + 16) { "Data kunci sementara rusak." }
            val iv = packed.copyOfRange(0, IV_BYTES)
            val ciphertext = packed.copyOfRange(IV_BYTES, packed.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, wrappingKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.updateAAD(sessionId.toByteArray(Charsets.UTF_8))
            val plaintext = cipher.doFinal(ciphertext)
            try {
                val buffer = ByteBuffer.wrap(plaintext)
                val publicLength = buffer.int
                require(publicLength in 1..MAX_KEY_BYTES && publicLength <= buffer.remaining() - 4)
                val publicBytes = ByteArray(publicLength).also(buffer::get)
                val privateLength = buffer.int
                require(privateLength in 1..MAX_KEY_BYTES && privateLength == buffer.remaining())
                val privateBytes = ByteArray(privateLength).also(buffer::get)
                try {
                    val factory = KeyFactory.getInstance("EC")
                    KeyPair(
                        factory.generatePublic(X509EncodedKeySpec(publicBytes)),
                        factory.generatePrivate(PKCS8EncodedKeySpec(privateBytes))
                    )
                } finally {
                    privateBytes.fill(0)
                }
            } finally {
                plaintext.fill(0)
                packed.fill(0)
                ciphertext.fill(0)
                iv.fill(0)
            }
        }.getOrElse {
            remove(context, sessionId)
            null
        }
    }

    fun remove(context: Context, sessionId: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().remove(sessionId).apply()
    }

    private fun wrappingKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }
}
