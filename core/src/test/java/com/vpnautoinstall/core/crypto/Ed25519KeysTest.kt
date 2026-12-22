package com.vpnautoinstall.core.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Ed25519KeysTest {
    private fun hex(value: String) = value.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    private val seed = hex("9d61b19deffd5a60ba844af492ec2cc44449c5697b326919703bac031cae7f60")
    private val publicKey = hex("d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a")

    @Test fun sshUsesLengthPrefixedBlobAndUnpaddedFingerprintOfBlob() {
        assertEquals(
            "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAINdamAGCsQq31Uv+08lkBzoO4XLz2qYjJa8CGmj3B1Ea",
            Ed25519Keys.openSshPublicKey(publicKey),
        )
        assertEquals(
            "SHA256:bbXpuKG6zhzdmnxq256TlqzFBzRl2f6OOg722cYNbU8",
            Ed25519Keys.fingerprint(publicKey),
        )
    }

    @Test fun rfc8032EmptyMessage() {
        assertArrayEquals(publicKey, Ed25519Keys.publicKey(seed))
        val signature = hex(
            "e5564300c360ac729086e2cc806e828a84877f1eb8e5d974d873e06522490155" +
                "5fb8821590a33bacc61e39701cf9b46bd25bf5f0595bbe24655141438e7a100b",
        )
        assertArrayEquals(signature, Ed25519Keys.sign(seed, byteArrayOf()))
        assertTrue(Ed25519Keys.verify(publicKey, byteArrayOf(), signature))
    }

    @Test fun generatedPairSignsAndRejectsChangedMessageSignatureOrKey() {
        val pair = Ed25519Keys.generateKeyPair()
        val message = "roundtrip".toByteArray()
        val signature = Ed25519Keys.sign(pair.privateKey, message)
        assertTrue(Ed25519Keys.verify(pair.publicKey, message, signature))
        assertFalse(Ed25519Keys.verify(pair.publicKey, message + 1, signature))
        assertFalse(Ed25519Keys.verify(publicKey, message, signature))
        signature[0] = signature[0].inc()
        assertFalse(Ed25519Keys.verify(pair.publicKey, message, signature))
        assertFalse(Ed25519Keys.verify(pair.publicKey, message, signature.copyOf(63)))
    }
}
