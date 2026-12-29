package com.example.security

import android.util.Base64
import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

object PairingCodeGenerator {
    private val secureRandom = SecureRandom()

    fun generateSixDigitCode(): String {
        val number = secureRandom.nextInt(1_000_000)
        return number.toString().padStart(6, '0')
    }

    fun maskCode(code: String): String {
        if (code.length < 6) return "******"
        return "${code.take(2)}••${code.takeLast(2)}"
    }

    fun isValidFormat(code: String): Boolean {
        return code.length == 6 && code.all { it.isDigit() }
    }
}

/**
 * Provides ephemeral ECDH (secp256r1) key exchange and AES-256-GCM authenticated encryption
 * bound to a pairing code so signaling messages (SDP/ICE/control) remain confidential and
 * integrity-verified even on local Wi-Fi sockets.
 */
object SignalCrypto {
    private const val EC_CURVE = "secp256r1"
    private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128
    private const val GCM_IV_BYTES = 12
    private val secureRandom = SecureRandom()

    fun generateEphemeralKeyPair(): KeyPair {
        val generator = KeyPairGenerator.getInstance("EC")
        generator.initialize(ECGenParameterSpec(EC_CURVE), secureRandom)
        return generator.generateKeyPair()
    }

    fun encodePublicKey(publicKey: PublicKey): String {
        return Base64.encodeToString(publicKey.encoded, Base64.NO_WRAP)
    }

    fun decodePublicKey(base64: String): PublicKey {
        val bytes = Base64.decode(base64, Base64.NO_WRAP)
        val spec = X509EncodedKeySpec(bytes)
        return KeyFactory.getInstance("EC").generatePublic(spec)
    }

    fun deriveSharedAesKey(
        localKeyPair: KeyPair,
        remotePublicKey: PublicKey,
        pairingCode: String
    ): ByteArray {
        val agreement = KeyAgreement.getInstance("ECDH")
        agreement.init(localKeyPair.private)
        agreement.doPhase(remotePublicKey, true)
        val sharedSecret = agreement.generateSecret()

        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(pairingCode.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        val prk = mac.doFinal(sharedSecret)
        return MessageDigest.getInstance("SHA-256").digest(prk)
    }

    fun encrypt(plaintext: String, aesKey256: ByteArray): Pair<String, String> {
        val iv = ByteArray(GCM_IV_BYTES).also { secureRandom.nextBytes(it) }
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(aesKey256, "AES"),
            GCMParameterSpec(GCM_TAG_BITS, iv)
        )
        val cipherBytes = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(iv, Base64.NO_WRAP) to
            Base64.encodeToString(cipherBytes, Base64.NO_WRAP)
    }

    fun decrypt(ivBase64: String, cipherBase64: String, aesKey256: ByteArray): String {
        val iv = Base64.decode(ivBase64, Base64.NO_WRAP)
        val cipherBytes = Base64.decode(cipherBase64, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(aesKey256, "AES"),
            GCMParameterSpec(GCM_TAG_BITS, iv)
        )
        val plainBytes = cipher.doFinal(cipherBytes)
        return String(plainBytes, Charsets.UTF_8)
    }

    fun computeCodeProof(code: String, nonce: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(code.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        val digest = mac.doFinal(nonce.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(digest, Base64.NO_WRAP)
    }

    fun constantTimeEquals(a: String, b: String): Boolean {
        val aBytes = a.toByteArray(Charsets.UTF_8)
        val bBytes = b.toByteArray(Charsets.UTF_8)
        return MessageDigest.isEqual(aBytes, bBytes)
    }

    fun randomSessionId(): String {
        val bytes = ByteArray(16).also { secureRandom.nextBytes(it) }
        val bb = ByteBuffer.wrap(bytes)
        return "%016x%016x".format(bb.long, bb.long)
    }
}
