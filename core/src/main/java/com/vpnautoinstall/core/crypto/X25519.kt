package com.vpnautoinstall.core.crypto

import java.security.SecureRandom
import org.bouncycastle.math.ec.rfc7748.X25519 as BcX25519

/** Raw RFC 7748 keys, in little-endian wire order. The caller owns the returned arrays. */
object X25519 {
    private val random = SecureRandom()

    class KeyPair internal constructor(val privateKey: ByteArray, val publicKey: ByteArray)

    fun generateKeyPair(): KeyPair {
        val privateKey = ByteArray(BcX25519.SCALAR_SIZE)
        BcX25519.generatePrivateKey(random, privateKey)
        return KeyPair(privateKey, publicKey(privateKey))
    }

    fun publicKey(privateKey: ByteArray): ByteArray {
        require(privateKey.size == BcX25519.SCALAR_SIZE)
        return ByteArray(BcX25519.POINT_SIZE).also {
            BcX25519.generatePublicKey(privateKey, 0, it, 0)
        }
    }

    fun sharedSecret(privateKey: ByteArray, peerPublicKey: ByteArray): ByteArray {
        require(privateKey.size == BcX25519.SCALAR_SIZE && peerPublicKey.size == BcX25519.POINT_SIZE)
        val secret = ByteArray(BcX25519.POINT_SIZE)
        require(BcX25519.calculateAgreement(privateKey, 0, peerPublicKey, 0, secret, 0)) {
            "Invalid X25519 peer key"
        }
        return secret
    }
}
