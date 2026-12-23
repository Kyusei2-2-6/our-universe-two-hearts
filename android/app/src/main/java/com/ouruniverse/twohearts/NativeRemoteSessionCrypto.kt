package com.ouruniverse.twohearts

import android.util.Base64
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Cryptographic building blocks for the native peer session.
 *
 * This class deliberately does not perform signaling, trust activation, or networking.
 * Callers must authenticate a canonical transcript containing both long-term device
 * identities, both nonces, both ephemeral public keys, the session id, expiry, and roles.
 * A transport must additionally enforce monotonically increasing message sequence numbers
 * and reject replayed packets.
 */
internal object NativeRemoteSessionCrypto {
    private const val CURVE = "secp256r1"
    private const val HASH = "SHA-256"
    private const val HMAC = "HmacSHA256"
    private const val DOMAIN = "Deyandary/native-remote-session/v1"
    private const val AES_GCM_TAG_BITS = 128
    private const val GCM_NONCE_BYTES = 12
    private const val AES_KEY_BYTES = 32

    data class SessionKeys(
        /** Initiator -> responder key, independent from the reverse direction. */
        val initiatorToResponder: ByteArray,
        /** Responder -> initiator key, independent from the forward direction. */
        val responderToInitiator: ByteArray
    ) {
        fun sendKey(isInitiator: Boolean): ByteArray =
            if (isInitiator) initiatorToResponder.copyOf() else responderToInitiator.copyOf()

        fun receiveKey(isInitiator: Boolean): ByteArray =
            if (isInitiator) responderToInitiator.copyOf() else initiatorToResponder.copyOf()
    }

    data class SealedMessage(val nonce: ByteArray, val ciphertext: ByteArray)

    fun createEphemeralKeyPair(): KeyPair =
        KeyPairGenerator.getInstance("EC").apply {
            initialize(ECGenParameterSpec(CURVE))
        }.generateKeyPair()

    fun encodePublicKey(publicKey: java.security.PublicKey): String =
        Base64.encodeToString(
            publicKey.encoded,
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        )

    fun signTranscript(transcript: ByteArray): ByteArray {
        require(transcript.isNotEmpty()) { "Transcript pairing kosong." }
        return NativeDeviceIdentity.sign(transcript)
    }

    fun verifyIdentityProof(
        longTermPublicKeyBase64: String,
        transcript: ByteArray,
        signatureBytes: ByteArray
    ): Boolean {
        if (transcript.isEmpty() || signatureBytes.isEmpty()) return false
        return runCatching {
            val publicKeyBytes = Base64.decode(
                longTermPublicKeyBase64,
                Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
            )
            val publicKey = KeyFactory.getInstance("EC")
                .generatePublic(X509EncodedKeySpec(publicKeyBytes))
            Signature.getInstance("SHA256withECDSA").run {
                initVerify(publicKey)
                update(transcript)
                verify(signatureBytes)
            }
        }.getOrDefault(false)
    }

    /**
     * Derive directional AES-256 keys from ephemeral P-256 ECDH.
     * transcriptHash must be SHA-256 of the exact same canonical, signed transcript
     * on both peers. The ephemeral private key should be discarded after derivation.
     */
    fun deriveSessionKeys(
        localEphemeralPrivateKey: java.security.PrivateKey,
        peerEphemeralPublicKeyBase64: String,
        transcriptHash: ByteArray
    ): SessionKeys {
        require(transcriptHash.size == 32) { "Hash transcript harus SHA-256." }
        val peerBytes = Base64.decode(
            peerEphemeralPublicKeyBase64,
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        )
        val peerPublicKey = KeyFactory.getInstance("EC")
            .generatePublic(X509EncodedKeySpec(peerBytes))
        val sharedSecret = KeyAgreement.getInstance("ECDH").run {
            init(localEphemeralPrivateKey)
            doPhase(peerPublicKey, true)
            generateSecret()
        }

        return try {
            val salt = MessageDigest.getInstance(HASH).digest(
                DOMAIN.toByteArray(Charsets.UTF_8) + transcriptHash
            )
            val prk = hkdfExtract(salt, sharedSecret)
            SessionKeys(
                initiatorToResponder = hkdfExpand(
                    prk, "$DOMAIN/initiator-to-responder".toByteArray(Charsets.UTF_8), AES_KEY_BYTES
                ),
                responderToInitiator = hkdfExpand(
                    prk, "$DOMAIN/responder-to-initiator".toByteArray(Charsets.UTF_8), AES_KEY_BYTES
                )
            )
        } finally {
            sharedSecret.fill(0)
        }
    }

    fun encrypt(
        plaintext: ByteArray,
        key: ByteArray,
        transcriptHash: ByteArray
    ): SealedMessage {
        require(key.size == AES_KEY_BYTES) { "Kunci AES harus 256-bit." }
        require(transcriptHash.size == 32) { "Hash transcript harus SHA-256." }
        val nonce = ByteArray(GCM_NONCE_BYTES).also { java.security.SecureRandom().nextBytes(it) }
        val ciphertext = Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(AES_GCM_TAG_BITS, nonce))
            updateAAD(transcriptHash)
            doFinal(plaintext)
        }
        return SealedMessage(nonce, ciphertext)
    }

    /** Authentication failure throws; callers must close the session on failure. */
    fun decrypt(
        message: SealedMessage,
        key: ByteArray,
        transcriptHash: ByteArray
    ): ByteArray {
        require(key.size == AES_KEY_BYTES) { "Kunci AES harus 256-bit." }
        require(message.nonce.size == GCM_NONCE_BYTES) { "Nonce AES-GCM tidak valid." }
        require(transcriptHash.size == 32) { "Hash transcript harus SHA-256." }
        return Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(AES_GCM_TAG_BITS, message.nonce))
            updateAAD(transcriptHash)
            doFinal(message.ciphertext)
        }
    }

    private fun hkdfExtract(salt: ByteArray, inputKeyMaterial: ByteArray): ByteArray =
        Mac.getInstance(HMAC).run {
            init(SecretKeySpec(salt, HMAC))
            doFinal(inputKeyMaterial)
        }

    private fun hkdfExpand(prk: ByteArray, info: ByteArray, length: Int): ByteArray {
        require(length in 1..(255 * 32)) { "Panjang HKDF tidak valid." }
        val output = ByteArray(length)
        var previous = ByteArray(0)
        var offset = 0
        var counter = 1
        while (offset < length) {
            previous = Mac.getInstance(HMAC).run {
                init(SecretKeySpec(prk, HMAC))
                update(previous)
                update(info)
                update(counter.toByte())
                doFinal()
            }
            val count = minOf(previous.size, length - offset)
            previous.copyInto(output, offset, 0, count)
            offset += count
            counter++
        }
        previous.fill(0)
        return output
    }
}
