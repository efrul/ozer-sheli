package io.github.efrul.ozersheli.skills

import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.time.LocalDateTime
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.isDirectory
import kotlin.io.path.name

/** A written `.ozpack`. */
data class OzpackResult(val path: Path, val sha256: String, val size: Long, val signed: Boolean)

/**
 * Writes `.ozpack` archives: the pack directory zipped, plus the canonical `pack.json` and, when signed, `SIGNATURE`.
 * Archives are reproducible: entries are sorted and carry a fixed timestamp.
 */
object Ozpack {
    private val FIXED_TIME: LocalDateTime = LocalDateTime.of(1980, 1, 1, 0, 0)
    private val EXCLUDED_NAMES = setOf(PackLoader.PACK_JSON, PackLoader.SIGNATURE)
    private val EXCLUDED_DIRS = setOf("build", "dist")

    fun fileName(pack: Pack): String = "${pack.id}-${pack.version}.${PackLoader.OZPACK_EXTENSION}"

    /**
     * Packs [loaded] (a directory or a single manifest file) into `<outDir>/<id>-<version>.ozpack`.
     * Throws [IllegalArgumentException] when the pack was not loaded or has no canonical JSON.
     */
    fun write(loaded: LoadedPack, outDir: Path, signingKey: PrivateKey? = null): OzpackResult {
        val pack = requireNotNull(loaded.pack) { "the pack could not be loaded" }
        val canonical = requireNotNull(loaded.canonicalJson) { "the pack has schema errors" }
        val files = LinkedHashMap<String, ByteArray>()
        val sourcePath = Path.of(loaded.origin.location)
        when (loaded.origin.kind) {
            PackFileKind.DIRECTORY -> collect(sourcePath, files)
            PackFileKind.YAML -> files[PackLoader.PACK_YAML] = Files.readAllBytes(sourcePath)
            PackFileKind.JSON -> Unit
            PackFileKind.OZPACK -> throw IllegalArgumentException("${loaded.origin.location} is already an .ozpack")
        }
        val json = canonical.toByteArray(Charsets.UTF_8)
        files[PackLoader.PACK_JSON] = json
        if (signingKey != null) {
            files[PackLoader.SIGNATURE] = Base64.getEncoder().encode(PackSigning.sign(json, signingKey))
        }
        val bytes = zip(files)
        Files.createDirectories(outDir)
        val out = outDir.resolve(fileName(pack))
        Files.write(out, bytes)
        return OzpackResult(out, sha256(bytes), bytes.size.toLong(), signingKey != null)
    }

    /** Builds a reproducible zip from file contents keyed by relative path. */
    fun zip(files: Map<String, ByteArray>): ByteArray {
        val buffer = ByteArrayOutputStream()
        ZipOutputStream(buffer).use { zip ->
            for (name in files.keys.sorted()) {
                val entry = ZipEntry(name)
                entry.timeLocal = FIXED_TIME
                zip.putNextEntry(entry)
                zip.write(files.getValue(name))
                zip.closeEntry()
            }
        }
        return buffer.toByteArray()
    }

    fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") {
        "%02x".format(it)
    }

    private fun collect(dir: Path, into: MutableMap<String, ByteArray>) {
        Files.walk(dir).use { stream ->
            stream.sorted().toList().forEach { file ->
                if (file.isDirectory()) return@forEach
                val relative = dir.relativize(file)
                val parts = relative.map { it.name }
                val skip =
                    parts.any { it.startsWith(".") } ||
                        parts.dropLast(1).any { it in EXCLUDED_DIRS } ||
                        (parts.size == 1 && parts[0] in EXCLUDED_NAMES) ||
                        file.name.endsWith(".${PackLoader.OZPACK_EXTENSION}")
                if (!skip) into[parts.joinToString("/")] = Files.readAllBytes(file)
            }
        }
    }
}

enum class SignatureStatus {
    /** Signed by one of the trusted keys. */
    VALID,

    /** Signed, but not by a trusted key, or the content changed. */
    INVALID,

    /** No signature. */
    UNSIGNED,

    /** Ed25519 is not available on this platform (Android before 13); treat like an unsigned pack. */
    UNVERIFIED,
}

/**
 * Ed25519 signatures over the canonical `pack.json` (docs/skills-system/security.md), through `java.security`.
 *
 * Key formats: PEM (`PRIVATE KEY` PKCS#8, `PUBLIC KEY` X.509), Base64 of those DER encodings, or Base64 of the raw
 * 32-byte key. `SIGNATURE` files hold the Base64 of the 64-byte signature.
 */
object PackSigning {
    const val ALGORITHM = "Ed25519"
    private val PKCS8_PREFIX = hex("302e020100300506032b657004220420")
    private val X509_PREFIX = hex("302a300506032b6570032100")

    /** True when this platform provides Ed25519. */
    val isSupported: Boolean by lazy {
        runCatching {
            Signature.getInstance(ALGORITHM)
            KeyFactory.getInstance(ALGORITHM)
        }.isSuccess
    }

    fun generateKeyPair(): KeyPair = KeyPairGenerator.getInstance(ALGORITHM).generateKeyPair()

    fun sign(data: ByteArray, key: PrivateKey): ByteArray = Signature.getInstance(ALGORITHM).run {
        initSign(key)
        update(data)
        sign()
    }

    /** Checks [signature] over [data]; never throws. */
    fun verify(data: ByteArray, signature: ByteArray, key: PublicKey): SignatureStatus {
        if (!isSupported) return SignatureStatus.UNVERIFIED
        return try {
            val ok =
                Signature.getInstance(ALGORITHM).run {
                    initVerify(key)
                    update(data)
                    verify(signature)
                }
            if (ok) SignatureStatus.VALID else SignatureStatus.INVALID
        } catch (e: java.security.NoSuchAlgorithmException) {
            SignatureStatus.UNVERIFIED
        } catch (e: GeneralSecurityException) {
            SignatureStatus.INVALID
        }
    }

    /** Checks a loaded `.ozpack` against trusted keys ([SignatureStatus.VALID] if any key verifies). */
    fun verify(pack: LoadedPack, trustedKeys: Collection<PublicKey>): SignatureStatus {
        val signature = pack.signature ?: return SignatureStatus.UNSIGNED
        val data = pack.signedBytes ?: return SignatureStatus.INVALID
        if (!isSupported) return SignatureStatus.UNVERIFIED
        return if (trustedKeys.any {
                verify(data, signature, it) == SignatureStatus.VALID
            }
        ) {
            SignatureStatus.VALID
        } else {
            SignatureStatus.INVALID
        }
    }

    /** Reads a private key file: PEM, Base64 DER or Base64 raw 32-byte seed. */
    fun parsePrivateKey(text: String): PrivateKey {
        val der = decodeKeyText(text, "PRIVATE KEY")
        val pkcs8 = if (der.size == 32) PKCS8_PREFIX + der else der
        return KeyFactory.getInstance(ALGORITHM).generatePrivate(PKCS8EncodedKeySpec(pkcs8))
    }

    /** Reads a public key: PEM, Base64 DER or Base64 raw 32 bytes. */
    fun parsePublicKey(text: String): PublicKey {
        val der = decodeKeyText(text, "PUBLIC KEY")
        val x509 = if (der.size == 32) X509_PREFIX + der else der
        return KeyFactory.getInstance(ALGORITHM).generatePublic(X509EncodedKeySpec(x509))
    }

    /** Base64 of the raw 32-byte public key (the form to embed in the app). */
    fun encodePublicKey(key: PublicKey): String =
        Base64.getEncoder().encodeToString(key.encoded.takeLast(32).toByteArray())

    /** PEM (PKCS#8) of a private key, for key files. */
    fun encodePrivateKeyPem(key: PrivateKey): String =
        "-----BEGIN PRIVATE KEY-----\n" + Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(key.encoded) +
            "\n-----END PRIVATE KEY-----\n"

    private fun decodeKeyText(text: String, label: String): ByteArray {
        val body =
            text
                .replace("-----BEGIN $label-----", "")
                .replace("-----END $label-----", "")
                .filterNot { it.isWhitespace() }
        return try {
            Base64.getDecoder().decode(body)
        } catch (e: IllegalArgumentException) {
            throw IllegalArgumentException("the key is not PEM or Base64", e)
        }
    }

    private fun hex(text: String): ByteArray = ByteArray(text.length / 2) { i ->
        text.substring(i * 2, i * 2 + 2).toInt(16).toByte()
    }
}
