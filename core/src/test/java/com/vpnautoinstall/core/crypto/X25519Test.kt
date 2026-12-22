package com.vpnautoinstall.core.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class X25519Test {
    private fun hex(value: String) = value.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    @Test fun rfc7748Section61() {
        val alice = hex("77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a")
        val bob = hex("5dab087e624a8a4b79e17f8b83800ee66f3bb1292618b6fd1c2f8b27ff88e0eb")
        val alicePublic = hex("8520f0098930a754748b7ddcb43ef75a0dbf3a0d26381af4eba4a98eaa9b4e6a")
        val bobPublic = hex("de9edb7d7b7dc1b4d35b61c2ece435373f8343c85b78674dadfc7e146f882b4f")
        val shared = hex("4a5d9d5ba4ce2de1728e3bf480350f25e07e21c947d19e3376f09b3c1e161742")
        assertArrayEquals(alicePublic, X25519.publicKey(alice))
        assertArrayEquals(bobPublic, X25519.publicKey(bob))
        assertArrayEquals(shared, X25519.sharedSecret(alice, bobPublic))
        assertArrayEquals(shared, X25519.sharedSecret(bob, alicePublic))
    }

    @Test fun generatedPairsAgree() {
        val a = X25519.generateKeyPair()
        val b = X25519.generateKeyPair()
        assertFalse(a.publicKey.contentEquals(b.publicKey))
        assertArrayEquals(a.publicKey, X25519.publicKey(a.privateKey))
        assertArrayEquals(
            X25519.sharedSecret(a.privateKey, b.publicKey),
            X25519.sharedSecret(b.privateKey, a.publicKey),
        )
    }

    @Test fun rejectsInvalidLengthsAndAllZeroAgreement() {
        val key = X25519.generateKeyPair()
        assertThrows(IllegalArgumentException::class.java) { X25519.publicKey(ByteArray(31)) }
        assertThrows(IllegalArgumentException::class.java) { X25519.sharedSecret(key.privateKey, ByteArray(32)) }
    }
}
