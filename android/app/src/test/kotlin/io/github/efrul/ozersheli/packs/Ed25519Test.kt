package io.github.efrul.ozersheli.packs

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger

class Ed25519Test {
    private fun hex(text: String): ByteArray = text.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    @Test
    fun `accepts the RFC 8032 test vectors`() {
        // RFC 8032 §7.1, TEST 1–3.
        assertTrue(
            Ed25519.verify(
                hex("d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a"),
                ByteArray(0),
                hex(
                    "e5564300c360ac729086e2cc806e828a84877f1eb8e5d974d873e065224901555fb8821590a33bacc61e39701cf9b46b" +
                        "d25bf5f0595bbe24655141438e7a100b",
                ),
            ),
        )
        assertTrue(
            Ed25519.verify(
                hex("3d4017c3e843895a92b70aa74d1b7ebc9c982ccf2ec4968cc0cd55f12af4660c"),
                hex("72"),
                hex(
                    "92a009a9f0d4cab8720e820b5f642540a2b27b5416503f8fb3762223ebdb69da085ac1e43e15996e458f3613d0f11d8c" +
                        "387b2eaeb4302aeeb00d291612bb0c00",
                ),
            ),
        )
        assertTrue(
            Ed25519.verify(
                hex("fc51cd8e6218a1a38da47ed00230f0580816ed13ba3303ac5deb911548908025"),
                hex("af82"),
                hex(
                    "6291d657deec24024827e69c3abe01a30ce548a284743a445e3680d7db5ac3ac18ff9b538d16f290ae67f760984dc659" +
                        "4a7c15e9716ed28dc027beceea1ec40a",
                ),
            ),
        )
    }

    @Test
    fun `verifies signatures made by the JDK and rejects any change`() {
        repeat(5) { round ->
            val keys = TestKeys.generate()
            val message = "{\"format\":\"ozer-pack/1\",\"id\":\"test.pack$round\"}".toByteArray()
            val signature = TestKeys.sign(keys, message)
            val public = TestKeys.raw(keys)
            assertTrue(Ed25519.verify(public, message, signature))

            val changedMessage = message.copyOf().also { it[it.size - 3] = 'X'.code.toByte() }
            assertFalse(Ed25519.verify(public, changedMessage, signature))

            for (index in listOf(0, 31, 32, 63)) {
                val changedSignature = signature.copyOf().also { it[index] = (it[index].toInt() xor 1).toByte() }
                assertFalse("signature byte $index flipped", Ed25519.verify(public, message, changedSignature))
            }
            assertFalse(Ed25519.verify(TestKeys.raw(TestKeys.generate()), message, signature))
        }
    }

    @Test
    fun `rejects malformed input without throwing`() {
        val keys = TestKeys.generate()
        val message = "pack".toByteArray()
        val signature = TestKeys.sign(keys, message)
        val public = TestKeys.raw(keys)
        assertFalse(Ed25519.verify(public.copyOf(31), message, signature))
        assertFalse(Ed25519.verify(public, message, signature.copyOf(63)))
        assertFalse(Ed25519.verify(ByteArray(32) { 0xFF.toByte() }, message, signature)) // y ≥ p: not a point
        assertFalse(Ed25519.verify(public, message, ByteArray(64)))
    }

    @Test
    fun `rejects S at or above the group order`() {
        val keys = TestKeys.generate()
        val message = "pack".toByteArray()
        val signature = TestKeys.sign(keys, message)
        // S + L is the same scalar mod L, so only the range check stops this malleated signature.
        val order = BigInteger.ONE.shiftLeft(252).add(BigInteger("27742317777372353535851937790883648493"))
        val s = BigInteger(1, signature.copyOfRange(32, 64).reversedArray())
        val bigger = s.add(order).toByteArray().reversedArray().copyOf(32)
        val malleated = signature.copyOfRange(0, 32) + bigger
        assertTrue(Ed25519.verify(TestKeys.raw(keys), message, signature))
        assertFalse(Ed25519.verify(TestKeys.raw(keys), message, malleated))
    }
}
