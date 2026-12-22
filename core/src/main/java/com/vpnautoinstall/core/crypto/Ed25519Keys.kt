package com.vpnautoinstall.core.crypto

import com.vpnautoinstall.core.model.SecretString
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import org.bouncycastle.crypto.util.OpenSSHPrivateKeyUtil

/** Private keys are 32-byte seeds, not expanded secrets or PEM files. */
object Ed25519Keys {
    private val random = SecureRandom()
    private const val ALGORITHM = "ssh-ed25519"

    class KeyPair internal constructor(val privateKey: ByteArray, val publicKey: ByteArray)

    fun generateKeyPair(): KeyPair {
        val key = Ed25519PrivateKeyParameters(random)
        return KeyPair(key.encoded, key.generatePublicKey().encoded)
    }

    private fun privateKey(seed: ByteArray): Ed25519PrivateKeyParameters {
        require(seed.size == Ed25519PrivateKeyParameters.KEY_SIZE)
        return Ed25519PrivateKeyParameters(seed, 0)
    }

    fun publicKey(seed: ByteArray): ByteArray = privateKey(seed).generatePublicKey().encoded

    /** Two SSH binary strings: uint32 length (network byte order) followed by bytes. */
    fun publicKeyBlob(publicKey: ByteArray): ByteArray {
        require(publicKey.size == Ed25519PublicKeyParameters.KEY_SIZE)
        val name = ALGORITHM.toByteArray(Charsets.US_ASCII)
        return ByteBuffer.allocate(8 + name.size + publicKey.size)
            .putInt(name.size).put(name)
            .putInt(publicKey.size).put(publicKey)
            .array()
    }

    fun openSshPublicKey(publicKey: ByteArray): String =
        "$ALGORITHM ${Base64.getEncoder().encodeToString(publicKeyBlob(publicKey))}"

    fun openSshPrivateKey(seed: ByteArray): SecretString {
        val encoded = OpenSSHPrivateKeyUtil.encodePrivateKey(privateKey(seed))
        return try {
            val pem = Base64.getMimeEncoder(70, byteArrayOf(10)).encodeToString(encoded)
            SecretString("-----BEGIN OPENSSH PRIVATE KEY-----\n$pem\n-----END OPENSSH PRIVATE KEY-----\n")
        } finally {
            encoded.fill(0)
        }
    }

    fun fingerprint(publicKey: ByteArray): String = sha256Fingerprint(publicKeyBlob(publicKey))

    /** JSch already supplies the complete SSH wire blob, including its algorithm. */
    fun sha256Fingerprint(keyBytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(keyBytes)
        return "SHA256:${Base64.getEncoder().withoutPadding().encodeToString(digest)}"
    }

    fun sign(seed: ByteArray, message: ByteArray): ByteArray = Ed25519Signer().run {
        init(true, privateKey(seed))
        update(message, 0, message.size)
        generateSignature()
    }

    fun verify(publicKey: ByteArray, message: ByteArray, signature: ByteArray): Boolean {
        if (publicKey.size != Ed25519PublicKeyParameters.KEY_SIZE ||
            signature.size != Ed25519PrivateKeyParameters.SIGNATURE_SIZE
        ) return false
        return try {
            Ed25519Signer().run {
                init(false, Ed25519PublicKeyParameters(publicKey, 0))
                update(message, 0, message.size)
                verifySignature(signature)
            }
        } catch (_: IllegalArgumentException) {
            false // BC rejects malformed encodings during public-key construction.
        }
    }
}
