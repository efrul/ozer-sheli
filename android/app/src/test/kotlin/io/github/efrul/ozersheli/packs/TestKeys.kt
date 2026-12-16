package io.github.efrul.ozersheli.packs

import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64

/** Ed25519 keys made by the JDK at test time. No key is ever committed. */
internal object TestKeys {
    fun generate(): KeyPair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()

    /** The raw 32-byte public key: the end of its X.509 (SubjectPublicKeyInfo) encoding. */
    fun raw(pair: KeyPair): ByteArray = pair.public.encoded.let { it.copyOfRange(it.size - 32, it.size) }

    fun pem(pair: KeyPair): String = buildString {
        append("-----BEGIN PUBLIC KEY-----\n")
        append(Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(pair.public.encoded))
        append("\n-----END PUBLIC KEY-----\n")
    }

    fun sign(pair: KeyPair, message: ByteArray): ByteArray = Signature.getInstance("Ed25519").run {
        initSign(pair.private)
        update(message)
        sign()
    }
}
