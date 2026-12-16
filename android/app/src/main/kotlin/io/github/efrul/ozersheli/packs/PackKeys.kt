package io.github.efrul.ozersheli.packs

import android.content.res.AssetManager
import android.util.Log
import java.io.FileNotFoundException
import java.util.Base64

/**
 * The project's public key for official skill packs (docs/skills-system/security.md, "חתימות"): an Ed25519 public key
 * in PEM (SubjectPublicKeyInfo) at `assets/keys/packs.pub`, written by `tools/release/make-keys.sh`.
 *
 * The file may be missing (local builds, and releases until the owner creates the key). Then nothing breaks: built-in
 * packs come from the APK and need no signature, and imported packs are reported as "cannot verify".
 */
object PackKeys {
    const val ASSET_PATH = "keys/packs.pub"
    private const val TAG = "PackKeys"

    /** DER prefix of an Ed25519 SubjectPublicKeyInfo (RFC 8410): SEQUENCE { SEQUENCE { OID 1.3.101.112 }, BIT STRING }. */
    private val ED25519_SPKI_PREFIX = byteArrayOf(
        0x30, 0x2a, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x70, 0x03, 0x21, 0x00,
    )

    /** The raw 32-byte key from the APK's assets, or null when the file is missing or not an Ed25519 public key. */
    fun load(assets: AssetManager): ByteArray? {
        val text = try {
            assets.open(ASSET_PATH).use { it.readBytes().toString(Charsets.US_ASCII) }
        } catch (_: FileNotFoundException) {
            return null
        }
        return parsePem(text).also { key ->
            if (key ==
                null
            ) {
                Log.w(TAG, "$ASSET_PATH is not an Ed25519 public key in PEM; pack signatures cannot be checked")
            }
        }
    }

    /** The raw 32-byte Ed25519 key in a `-----BEGIN PUBLIC KEY-----` PEM, or null. */
    fun parsePem(pem: String): ByteArray? {
        val lines = pem.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        val begin = lines.indexOf("-----BEGIN PUBLIC KEY-----")
        val end = lines.indexOf("-----END PUBLIC KEY-----")
        if (begin < 0 || end <= begin) return null
        val der = try {
            Base64.getMimeDecoder().decode(lines.subList(begin + 1, end).joinToString(""))
        } catch (_: IllegalArgumentException) {
            return null
        }
        val size = ED25519_SPKI_PREFIX.size + Ed25519.PUBLIC_KEY_SIZE
        if (der.size != size ||
            !der.copyOfRange(0, ED25519_SPKI_PREFIX.size).contentEquals(ED25519_SPKI_PREFIX)
        ) {
            return null
        }
        return der.copyOfRange(ED25519_SPKI_PREFIX.size, size)
    }
}

/** What the app could say about a pack's signature. */
enum class SignatureStatus {
    /** Signed with the project's key: an official pack. */
    VERIFIED,

    /** No `SIGNATURE` in the pack (local builds, third-party packs, a bare pack.yaml or pack.json). */
    UNSIGNED,

    /** The pack is signed, but this build of the app has no key to check it with. */
    NO_KEY,

    /** The signature does not match: the pack was changed after signing, or signed with another key. Not installable. */
    INVALID,
}

/** Checks `SIGNATURE` against `pack.json` (docs/skills-system/pack-format.md §1) with the key from [PackKeys]. */
class PackVerifier(private val publicKey: ByteArray?) {
    val hasKey: Boolean get() = publicKey != null

    /**
     * [signature] is the `SIGNATURE` entry as stored: the 64 raw signature bytes, or their base64 text. A missing
     * signature is [SignatureStatus.UNSIGNED] whether or not this build has a key.
     */
    fun check(payload: ByteArray, signature: ByteArray?): SignatureStatus {
        if (signature == null) return SignatureStatus.UNSIGNED
        val key = publicKey ?: return SignatureStatus.NO_KEY
        val raw = decodeSignature(signature) ?: return SignatureStatus.INVALID
        return if (Ed25519.verify(key, payload, raw)) SignatureStatus.VERIFIED else SignatureStatus.INVALID
    }

    companion object {
        fun decodeSignature(bytes: ByteArray): ByteArray? {
            if (bytes.size == Ed25519.SIGNATURE_SIZE) return bytes
            val text = bytes.toString(Charsets.US_ASCII).trim()
            val decoded = runCatching { Base64.getDecoder().decode(text) }
                .recoverCatching { Base64.getUrlDecoder().decode(text) }
                .getOrNull()
            return decoded?.takeIf { it.size == Ed25519.SIGNATURE_SIZE }
        }
    }
}
