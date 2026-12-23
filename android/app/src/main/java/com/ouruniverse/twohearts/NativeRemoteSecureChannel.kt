package com.ouruniverse.twohearts

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

/**
 * Authenticated, replay-resistant framing for an already authenticated peer transport.
 *
 * The caller must construct this only after both device identity proofs have succeeded
 * and both peers have derived the same directional ECDH session keys. This class does
 * not open sockets or perform signaling; it protects ordered payloads carried by a
 * future WebRTC DataChannel (or another reliable ordered transport).
 */
internal class NativeRemoteSecureChannel(
    sessionKeys: NativeRemoteSessionCrypto.SessionKeys,
    transcriptHash: ByteArray,
    private val isInitiator: Boolean
) : AutoCloseable {
    private val sendKey = sessionKeys.sendKey(isInitiator)
    private val receiveKey = sessionKeys.receiveKey(isInitiator)
    private val aadPrefix = transcriptHash.copyOf()
    private var nextSendSequence = 0L
    private var nextReceiveSequence = 0L
    private var closed = false

    init {
        require(transcriptHash.size == HASH_BYTES) { "Hash transcript harus SHA-256." }
        require(sendKey.size == AES_KEY_BYTES && receiveKey.size == AES_KEY_BYTES) {
            "Kunci sesi AES-256 tidak valid."
        }
    }

    @Synchronized
    fun seal(plaintext: ByteArray): ByteArray {
        checkOpen()
        require(plaintext.size <= MAX_PLAINTEXT_BYTES) { "Pesan melebihi batas 1 MiB." }
        check(nextSendSequence < Long.MAX_VALUE) { "Nomor urut pesan habis." }

        val sequence = nextSendSequence
        val sequenceBytes = ByteBuffer.allocate(Long.SIZE_BYTES).order(ByteOrder.BIG_ENDIAN)
            .putLong(sequence).array()
        val aad = aadPrefix + sequenceBytes
        val aadDigest = aadHash(aad)
        val sealed = NativeRemoteSessionCrypto.encrypt(plaintext, sendKey, aadDigest)
        try {
            val frame = ByteBuffer.allocate(HEADER_BYTES + sealed.nonce.size + sealed.ciphertext.size)
                .order(ByteOrder.BIG_ENDIAN)
                .put(MAGIC)
                .putLong(sequence)
                .put(sealed.nonce)
                .putInt(sealed.ciphertext.size)
                .put(sealed.ciphertext)
                .array()
            nextSendSequence++
            return frame
        } finally {
            sequenceBytes.fill(0)
            aad.fill(0)
            aadDigest.fill(0)
            sealed.nonce.fill(0)
            sealed.ciphertext.fill(0)
        }
    }

    /**
     * Rolls back the most recent send sequence when the transport rejected the frame
     * before enqueueing it. Callers must serialize seal/send/rollback as one operation.
     */
    @Synchronized
    fun rollbackLastSeal() {
        checkOpen()
        check(nextSendSequence > 0L) { "Tidak ada frame terkirim yang dapat dibatalkan." }
        nextSendSequence -= 1L
    }

    @Synchronized
    fun open(frame: ByteArray): ByteArray {
        checkOpen()
        require(frame.size in MIN_FRAME_BYTES..MAX_FRAME_BYTES) { "Frame remote tidak valid." }
        val buffer = ByteBuffer.wrap(frame).order(ByteOrder.BIG_ENDIAN)
        val magic = ByteArray(MAGIC.size).also(buffer::get)
        require(magic.contentEquals(MAGIC)) { "Versi frame remote tidak dikenal." }

        val sequence = buffer.long
        require(sequence == nextReceiveSequence) {
            if (sequence < nextReceiveSequence) "Pesan remote terduplikasi (replay ditolak)."
            else "Urutan pesan remote tidak valid; sesi harus dibangun ulang."
        }

        val nonce = ByteArray(NONCE_BYTES).also(buffer::get)
        val ciphertextLength = buffer.int
        require(ciphertextLength >= GCM_TAG_BYTES && ciphertextLength == buffer.remaining()) {
            "Panjang payload remote tidak valid."
        }
        val ciphertext = ByteArray(ciphertextLength).also(buffer::get)
        val sequenceBytes = ByteBuffer.allocate(Long.SIZE_BYTES).order(ByteOrder.BIG_ENDIAN)
            .putLong(sequence).array()
        val aad = aadPrefix + sequenceBytes
        val aadDigest = aadHash(aad)
        try {
            val plaintext = NativeRemoteSessionCrypto.decrypt(
                NativeRemoteSessionCrypto.SealedMessage(nonce, ciphertext),
                receiveKey,
                aadDigest
            )
            nextReceiveSequence++
            return plaintext
        } finally {
            nonce.fill(0)
            ciphertext.fill(0)
            sequenceBytes.fill(0)
            aad.fill(0)
            aadDigest.fill(0)
        }
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        sendKey.fill(0)
        receiveKey.fill(0)
        aadPrefix.fill(0)
    }

    private fun checkOpen() {
        check(!closed) { "Kanal aman sudah ditutup." }
    }

    private fun aadHash(aad: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(aad)

    private companion object {
        const val HASH_BYTES = 32
        const val AES_KEY_BYTES = 32
        const val NONCE_BYTES = 12
        const val GCM_TAG_BYTES = 16
        const val MAX_PLAINTEXT_BYTES = 1024 * 1024
        const val HEADER_BYTES = 4 + Long.SIZE_BYTES + NONCE_BYTES + Int.SIZE_BYTES
        const val MIN_FRAME_BYTES = HEADER_BYTES + GCM_TAG_BYTES
        const val MAX_FRAME_BYTES = HEADER_BYTES + MAX_PLAINTEXT_BYTES + GCM_TAG_BYTES
        val MAGIC = byteArrayOf(0x44, 0x59, 0x52, 0x01) // "DYR" + protocol v1
    }
}
