package com.ouruniverse.twohearts

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.ECGenParameterSpec

/**
 * Stable per-install device identity backed by Android Keystore.
 *
 * The private key is non-exportable. Only the public key may be registered
 * with the signed-in user's universe. This class does not create a network
 * listener or grant remote access by itself.
 */
internal object NativeDeviceIdentity {
    private const val KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "deyandary.remote.device.identity.v1"

    data class Identity(
        val publicKeyBase64: String,
        val fingerprint: String
    )

    @Synchronized
    fun getOrCreate(): Identity {
        val keyStore = loadKeyStore()
        if (!keyStore.containsAlias(KEY_ALIAS)) {
            val generator = KeyPairGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_EC,
                KEYSTORE
            )
            generator.initialize(
                KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY
                )
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                    .setDigests(KeyProperties.DIGEST_SHA256)
                    .setUserAuthenticationRequired(false)
                    .build()
            )
            generator.generateKeyPair()
        }

        val publicKey = keyStore.getCertificate(KEY_ALIAS)?.publicKey
            ?: error("Kunci publik perangkat tidak ditemukan.")
        val encoded = publicKey.encoded
        val fingerprintBytes = MessageDigest.getInstance("SHA-256").digest(encoded)
        val fingerprint = fingerprintBytes.joinToString(":") { "%02X".format(it) }
        val publicKeyBase64 = Base64.encodeToString(
            encoded,
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        )
        return Identity(publicKeyBase64, fingerprint)
    }

    @Synchronized
    fun sign(challenge: ByteArray): ByteArray {
        require(challenge.isNotEmpty()) { "Challenge pairing kosong." }
        val keyStore = loadKeyStore()
        val privateKey = keyStore.getKey(KEY_ALIAS, null)
            ?: error("Kunci privat perangkat belum dibuat.")
        return Signature.getInstance("SHA256withECDSA").run {
            initSign(privateKey as java.security.PrivateKey)
            update(challenge)
            sign()
        }
    }

    private fun loadKeyStore(): KeyStore =
        KeyStore.getInstance(KEYSTORE).apply { load(null) }
}
