package io.github.efrul.ozersheli.packs

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.security.KeyPairGenerator
import java.util.Base64

class PackKeysTest {
    @Test
    fun `reads the raw key from a PEM public key`() {
        val keys = TestKeys.generate()
        assertArrayEquals(TestKeys.raw(keys), PackKeys.parsePem(TestKeys.pem(keys)))
        // CRLF line ends and surrounding blank lines, as an editor on Windows may leave them.
        assertArrayEquals(TestKeys.raw(keys), PackKeys.parsePem("\r\n" + TestKeys.pem(keys).replace("\n", "\r\n")))
    }

    @Test
    fun `refuses what is not an Ed25519 public key`() {
        val keys = TestKeys.generate()
        val privatePem = "-----BEGIN PRIVATE KEY-----\n" +
            Base64.getEncoder().encodeToString(keys.private.encoded) + "\n-----END PRIVATE KEY-----\n"
        assertNull(PackKeys.parsePem(privatePem))
        val rsa = KeyPairGenerator.getInstance("RSA").apply { initialize(1024) }.generateKeyPair()
        val rsaPem = "-----BEGIN PUBLIC KEY-----\n" +
            Base64.getEncoder().encodeToString(rsa.public.encoded) + "\n-----END PUBLIC KEY-----\n"
        assertNull(PackKeys.parsePem(rsaPem))
        assertNull(PackKeys.parsePem("-----BEGIN PUBLIC KEY-----\nnot base64!\n-----END PUBLIC KEY-----"))
        assertNull(PackKeys.parsePem(""))
    }

    @Test
    fun `a missing key means NO_KEY for signed packs and UNSIGNED for the rest`() {
        val keys = TestKeys.generate()
        val payload = "{}".toByteArray()
        val signature = TestKeys.sign(keys, payload)
        val withoutKey = PackVerifier(null)
        assertEquals(SignatureStatus.NO_KEY, withoutKey.check(payload, signature))
        assertEquals(SignatureStatus.UNSIGNED, withoutKey.check(payload, null))

        val withKey = PackVerifier(TestKeys.raw(keys))
        assertEquals(SignatureStatus.VERIFIED, withKey.check(payload, signature))
        assertEquals(
            SignatureStatus.VERIFIED,
            withKey.check(
                payload,
                Base64.getEncoder().encode(signature) + '\n'.code.toByte(),
            ),
        )
        assertEquals(SignatureStatus.INVALID, withKey.check("{ }".toByteArray(), signature))
        assertEquals(SignatureStatus.INVALID, withKey.check(payload, "garbage".toByteArray()))
        assertEquals(SignatureStatus.UNSIGNED, withKey.check(payload, null))
    }
}
