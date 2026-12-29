package com.calculatorvault.app.security

import com.calculatorvault.app.core.SensitiveBuffer
import com.calculatorvault.app.core.VaultError
import com.calculatorvault.app.core.VaultResult
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Standard cryptographic primitives only — no custom algorithms.
 * - AES-256-GCM (12-byte random IV, 128-bit authentication tag)
 * - PBKDF2WithHmacSHA256 for PIN key derivation
 * - HKDF-SHA256 (RFC 5869) for domain-separated subkey derivation
 * - Chunked streaming AES-256-GCM ("CVF1") for large files with unique per-chunk nonces
 *   and AAD binding header + fileId + chunkIndex + isFinalFlag.
 */
object CryptoEngine {
    const val AES_KEY_SIZE_BYTES = 32
    const val GCM_IV_SIZE_BYTES = 12
    const val GCM_TAG_BITS = 128
    const val GCM_TAG_BYTES = GCM_TAG_BITS / 8
    const val FILE_ID_SIZE_BYTES = 16
    const val DEFAULT_CHUNK_SIZE_BYTES = 64 * 1024
    const val MIN_CHUNK_SIZE_BYTES = 1024
    const val MAX_CHUNK_SIZE_BYTES = 1024 * 1024
    const val DEFAULT_PBKDF2_ITERATIONS = 210_000
    const val SALT_SIZE_BYTES = 32
    const val FORMAT_VERSION: Byte = 1

    const val ENCRYPTION_SCHEME_CHUNKED = "CVF1-AES256GCM-CHUNKED"
    const val ENCRYPTION_SCHEME_SINGLE = "CVE1-AES256GCM"

    private val SINGLE_MAGIC = byteArrayOf('C'.code.toByte(), 'V'.code.toByte(), 'E'.code.toByte(), '1'.code.toByte())
    private val STREAM_MAGIC = byteArrayOf('C'.code.toByte(), 'V'.code.toByte(), 'F'.code.toByte(), '1'.code.toByte())
    private val STREAM_HEADER_SIZE = 4 + 1 + 4 + GCM_IV_SIZE_BYTES + FILE_ID_SIZE_BYTES // 37 bytes
    private val EMPTY_BYTES = ByteArray(0)
    private val secureRandom = SecureRandom()

    fun generateRandomBytes(size: Int): ByteArray {
        require(size > 0) { "Random byte count must be positive" }
        return ByteArray(size).also { secureRandom.nextBytes(it) }
    }

    fun derivePinKey(
        pin: CharArray,
        salt: ByteArray,
        iterations: Int = DEFAULT_PBKDF2_ITERATIONS,
    ): VaultResult<ByteArray> {
        if (pin.isEmpty() || salt.size < 16 || iterations < 10_000) {
            return VaultResult.Failure(VaultError.EncryptionError("Invalid key derivation parameters."))
        }
        val spec = PBEKeySpec(pin, salt.copyOf(), iterations, AES_KEY_SIZE_BYTES * 8)
        return try {
            val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            val key = factory.generateSecret(spec).encoded
            if (key.size != AES_KEY_SIZE_BYTES) {
                SensitiveBuffer.clear(key)
                VaultResult.Failure(VaultError.EncryptionError("Derived key has unexpected length."))
            } else {
                VaultResult.Success(key)
            }
        } catch (e: GeneralSecurityException) {
            VaultResult.Failure(VaultError.EncryptionError("Key derivation failed.", e))
        } finally {
            spec.clearPassword()
        }
    }

    /**
     * RFC 5869 HKDF-SHA256 Extract + Expand.
     */
    fun hkdfSha256(
        ikm: ByteArray,
        salt: ByteArray? = null,
        info: ByteArray,
        outputLength: Int = AES_KEY_SIZE_BYTES,
    ): ByteArray {
        require(outputLength in 1..(255 * 32)) { "Invalid HKDF output length" }
        val effectiveSalt = if (salt == null || salt.isEmpty()) ByteArray(32) else salt
        val prk = hmacSha256(effectiveSalt, ikm)
        val okm = ByteArray(outputLength)
        var t = EMPTY_BYTES
        var offset = 0
        var counter = 1
        try {
            while (offset < outputLength) {
                val input = ByteArray(t.size + info.size + 1)
                System.arraycopy(t, 0, input, 0, t.size)
                System.arraycopy(info, 0, input, t.size, info.size)
                input[input.size - 1] = counter.toByte()
                val nextT = hmacSha256(prk, input)
                SensitiveBuffer.clear(input)
                SensitiveBuffer.clear(t)
                t = nextT
                val toCopy = minOf(t.size, outputLength - offset)
                System.arraycopy(t, 0, okm, offset, toCopy)
                offset += toCopy
                counter++
            }
            return okm
        } finally {
            SensitiveBuffer.clear(prk)
            SensitiveBuffer.clear(t)
        }
    }

    private fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data)
    }

    fun encryptBytes(
        plaintext: ByteArray,
        key: ByteArray,
        aad: ByteArray = EMPTY_BYTES,
    ): VaultResult<ByteArray> {
        if (key.size != AES_KEY_SIZE_BYTES) {
            return VaultResult.Failure(VaultError.EncryptionError("Invalid AES-256 key length."))
        }
        val iv = generateRandomBytes(GCM_IV_SIZE_BYTES)
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
            if (aad.isNotEmpty()) {
                cipher.updateAAD(aad)
            }
            val ciphertext = cipher.doFinal(plaintext)
            val out = ByteArrayOutputStream(SINGLE_MAGIC.size + 1 + iv.size + ciphertext.size)
            out.write(SINGLE_MAGIC)
            out.write(FORMAT_VERSION.toInt())
            out.write(iv)
            out.write(ciphertext)
            VaultResult.Success(out.toByteArray())
        } catch (e: GeneralSecurityException) {
            VaultResult.Failure(VaultError.EncryptionError("Failed to encrypt payload.", e))
        }
    }

    fun decryptBytes(
        blob: ByteArray,
        key: ByteArray,
        aad: ByteArray = EMPTY_BYTES,
    ): VaultResult<ByteArray> {
        if (key.size != AES_KEY_SIZE_BYTES) {
            return VaultResult.Failure(VaultError.DecryptionError("Invalid AES-256 key length."))
        }
        val minSize = SINGLE_MAGIC.size + 1 + GCM_IV_SIZE_BYTES + GCM_TAG_BYTES
        if (blob.size < minSize) {
            return VaultResult.Failure(VaultError.DecryptionError("Encrypted payload is truncated or invalid."))
        }
        for (i in SINGLE_MAGIC.indices) {
            if (blob[i] != SINGLE_MAGIC[i]) {
                return VaultResult.Failure(VaultError.DecryptionError("Unrecognized encrypted payload header."))
            }
        }
        val version = blob[SINGLE_MAGIC.size]
        if (version != FORMAT_VERSION) {
            return VaultResult.Failure(VaultError.DecryptionError("Unsupported encrypted payload version: $version"))
        }
        val ivStart = SINGLE_MAGIC.size + 1
        val iv = blob.copyOfRange(ivStart, ivStart + GCM_IV_SIZE_BYTES)
        val ciphertextStart = ivStart + GCM_IV_SIZE_BYTES
        val ciphertext = blob.copyOfRange(ciphertextStart, blob.size)
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
            if (aad.isNotEmpty()) {
                cipher.updateAAD(aad)
            }
            VaultResult.Success(cipher.doFinal(ciphertext))
        } catch (e: AEADBadTagException) {
            VaultResult.Failure(VaultError.DecryptionError("Authentication check failed. Wrong key or tampered data.", e))
        } catch (e: GeneralSecurityException) {
            VaultResult.Failure(VaultError.DecryptionError("Failed to decrypt payload.", e))
        }
    }

    /**
     * Encrypts a stream of arbitrary length into chunked AES-256-GCM without loading the whole
     * input into memory. Returns the total plaintext byte count written.
     */
    fun encryptStream(
        input: InputStream,
        output: OutputStream,
        key: ByteArray,
        fileId: ByteArray,
        chunkSize: Int = DEFAULT_CHUNK_SIZE_BYTES,
    ): VaultResult<Long> {
        if (key.size != AES_KEY_SIZE_BYTES) {
            return VaultResult.Failure(VaultError.EncryptionError("Invalid AES-256 key length."))
        }
        if (fileId.size != FILE_ID_SIZE_BYTES) {
            return VaultResult.Failure(VaultError.EncryptionError("Invalid file identifier length."))
        }
        if (chunkSize !in MIN_CHUNK_SIZE_BYTES..MAX_CHUNK_SIZE_BYTES) {
            return VaultResult.Failure(VaultError.EncryptionError("Invalid chunk size."))
        }

        val baseNonce = generateRandomBytes(GCM_IV_SIZE_BYTES)
        val header = buildStreamHeader(chunkSize, baseNonce, fileId)
        val secretKey = SecretKeySpec(key, "AES")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val buffer = ByteArray(chunkSize)
        val dataOut = DataOutputStream(output)

        var totalPlainBytes = 0L
        var chunkIndex = 0L
        var pendingByte: Int? = null

        return try {
            dataOut.write(header)

            var hasLookahead = true
            pendingByte = input.read().let { if (it == -1) null else it }

            while (hasLookahead) {
                var filled = 0
                if (pendingByte != null) {
                    buffer[0] = pendingByte.toByte()
                    filled = 1
                    pendingByte = null
                }
                while (filled < chunkSize) {
                    val read = input.read(buffer, filled, chunkSize - filled)
                    if (read == -1) break
                    filled += read
                }
                val next = input.read()
                val isFinal = next == -1
                if (!isFinal) {
                    pendingByte = next
                } else {
                    hasLookahead = false
                }

                val nonce = deriveChunkNonce(baseNonce, chunkIndex)
                val aad = buildChunkAad(header, chunkIndex, isFinal)
                cipher.init(Cipher.ENCRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, nonce))
                cipher.updateAAD(aad)
                val encrypted = cipher.doFinal(buffer, 0, filled)

                dataOut.writeByte(if (isFinal) 1 else 0)
                dataOut.writeInt(encrypted.size)
                dataOut.write(encrypted)

                totalPlainBytes += filled
                chunkIndex++
            }
            dataOut.flush()
            VaultResult.Success(totalPlainBytes)
        } catch (e: GeneralSecurityException) {
            VaultResult.Failure(VaultError.EncryptionError("Stream encryption failed.", e))
        } catch (e: IOException) {
            VaultResult.Failure(VaultError.StorageError("Failed while writing encrypted file.", e))
        } finally {
            SensitiveBuffer.clear(buffer)
            SensitiveBuffer.clear(baseNonce)
        }
    }

    /**
     * Decrypts a chunked AES-256-GCM stream, authenticating every chunk before emitting it and
     * enforcing exact fileId match, chunk ordering, final chunk marker, and no trailing bytes.
     */
    fun decryptStream(
        input: InputStream,
        output: OutputStream,
        key: ByteArray,
        expectedFileId: ByteArray,
    ): VaultResult<Long> {
        if (key.size != AES_KEY_SIZE_BYTES) {
            return VaultResult.Failure(VaultError.DecryptionError("Invalid AES-256 key length."))
        }
        if (expectedFileId.size != FILE_ID_SIZE_BYTES) {
            return VaultResult.Failure(VaultError.DecryptionError("Invalid file identifier length."))
        }

        val dataIn = DataInputStream(input)
        val header = ByteArray(STREAM_HEADER_SIZE)
        return try {
            dataIn.readFully(header)
            val parsed = parseAndValidateHeader(header, expectedFileId)
                ?: return VaultResult.Failure(VaultError.DecryptionError("File header is corrupted or mismatched."))

            val secretKey = SecretKeySpec(key, "AES")
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            var totalPlainBytes = 0L
            var chunkIndex = 0L
            var sawFinal = false

            while (!sawFinal) {
                val finalByte = dataIn.read()
                if (finalByte == -1) {
                    return VaultResult.Failure(VaultError.DecryptionError("Encrypted file ended unexpectedly (truncated)."))
                }
                if (finalByte != 0 && finalByte != 1) {
                    return VaultResult.Failure(VaultError.DecryptionError("Corrupted chunk flag detected."))
                }
                val isFinal = finalByte == 1
                val cipherLen = dataIn.readInt()
                val maxCipherLen = parsed.chunkSize + GCM_TAG_BYTES
                if (cipherLen < GCM_TAG_BYTES || cipherLen > maxCipherLen) {
                    return VaultResult.Failure(VaultError.DecryptionError("Invalid encrypted chunk size."))
                }
                val cipherBuf = ByteArray(cipherLen)
                dataIn.readFully(cipherBuf)

                val nonce = deriveChunkNonce(parsed.baseNonce, chunkIndex)
                val aad = buildChunkAad(header, chunkIndex, isFinal)
                cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, nonce))
                cipher.updateAAD(aad)
                val plainChunk = cipher.doFinal(cipherBuf)
                try {
                    output.write(plainChunk)
                    totalPlainBytes += plainChunk.size
                } finally {
                    SensitiveBuffer.clear(plainChunk)
                }

                sawFinal = isFinal
                chunkIndex++
            }

            if (dataIn.read() != -1) {
                return VaultResult.Failure(VaultError.DecryptionError("Unexpected trailing data after final chunk."))
            }
            output.flush()
            VaultResult.Success(totalPlainBytes)
        } catch (e: AEADBadTagException) {
            VaultResult.Failure(VaultError.DecryptionError("File authentication failed. Wrong key or corrupted file.", e))
        } catch (e: EOFException) {
            VaultResult.Failure(VaultError.DecryptionError("Encrypted file is truncated.", e))
        } catch (e: GeneralSecurityException) {
            VaultResult.Failure(VaultError.DecryptionError("Stream decryption failed.", e))
        } catch (e: IOException) {
            VaultResult.Failure(VaultError.StorageError("Failed while reading encrypted file.", e))
        }
    }

    private fun buildStreamHeader(chunkSize: Int, baseNonce: ByteArray, fileId: ByteArray): ByteArray {
        return ByteBuffer.allocate(STREAM_HEADER_SIZE)
            .put(STREAM_MAGIC)
            .put(FORMAT_VERSION)
            .putInt(chunkSize)
            .put(baseNonce)
            .put(fileId)
            .array()
    }

    private data class StreamHeader(val chunkSize: Int, val baseNonce: ByteArray)

    private fun parseAndValidateHeader(header: ByteArray, expectedFileId: ByteArray): StreamHeader? {
        for (i in STREAM_MAGIC.indices) {
            if (header[i] != STREAM_MAGIC[i]) return null
        }
        val buf = ByteBuffer.wrap(header)
        buf.position(STREAM_MAGIC.size)
        val version = buf.get()
        if (version != FORMAT_VERSION) return null
        val chunkSize = buf.int
        if (chunkSize !in MIN_CHUNK_SIZE_BYTES..MAX_CHUNK_SIZE_BYTES) return null
        val baseNonce = ByteArray(GCM_IV_SIZE_BYTES)
        buf.get(baseNonce)
        val fileId = ByteArray(FILE_ID_SIZE_BYTES)
        buf.get(fileId)
        if (!SensitiveBuffer.constantTimeEquals(fileId, expectedFileId)) return null
        return StreamHeader(chunkSize, baseNonce)
    }

    private fun deriveChunkNonce(baseNonce: ByteArray, chunkIndex: Long): ByteArray {
        val nonce = baseNonce.copyOf()
        val indexBytes = ByteBuffer.allocate(8).putLong(chunkIndex).array()
        for (i in 0 until 8) {
            nonce[4 + i] = (nonce[4 + i].toInt() xor indexBytes[i].toInt()).toByte()
        }
        return nonce
    }

    private fun buildChunkAad(header: ByteArray, chunkIndex: Long, isFinal: Boolean): ByteArray {
        return ByteBuffer.allocate(header.size + 8 + 1)
            .put(header)
            .putLong(chunkIndex)
            .put(if (isFinal) 1.toByte() else 0.toByte())
            .array()
    }
}
