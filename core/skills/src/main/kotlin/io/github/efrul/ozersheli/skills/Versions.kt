package io.github.efrul.ozersheli.skills

import java.util.Properties

/** A Semantic Versioning 2.0 version. Build metadata is kept but ignored when comparing. */
data class SemVer(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val preRelease: List<String> = emptyList(),
    val build: String? = null,
) : Comparable<SemVer> {
    /** The same version without pre-release and build parts (`0.1.0-alpha.1` → `0.1.0`). */
    val release: SemVer get() = SemVer(major, minor, patch)

    override fun compareTo(other: SemVer): Int {
        compareValues(major, other.major).let { if (it != 0) return it }
        compareValues(minor, other.minor).let { if (it != 0) return it }
        compareValues(patch, other.patch).let { if (it != 0) return it }
        // A release is newer than any of its pre-releases.
        if (preRelease.isEmpty() && other.preRelease.isEmpty()) return 0
        if (preRelease.isEmpty()) return 1
        if (other.preRelease.isEmpty()) return -1
        for (i in 0 until minOf(preRelease.size, other.preRelease.size)) {
            val a = preRelease[i]
            val b = other.preRelease[i]
            val an = a.toLongOrNull()
            val bn = b.toLongOrNull()
            val cmp =
                when {
                    an != null && bn != null -> an.compareTo(bn)
                    an != null -> -1
                    bn != null -> 1
                    else -> a.compareTo(b)
                }
            if (cmp != 0) return cmp
        }
        return preRelease.size.compareTo(other.preRelease.size)
    }

    override fun toString(): String = buildString {
        append(major).append('.').append(minor).append('.').append(patch)
        if (preRelease.isNotEmpty()) append('-').append(preRelease.joinToString("."))
        if (build != null) append('+').append(build)
    }

    companion object {
        private const val PRE_RELEASE_PART = "(?:0|[1-9]\\d*|\\d*[a-zA-Z-][0-9a-zA-Z-]*)"
        private val PATTERN =
            Regex(
                "^(0|[1-9]\\d*)\\.(0|[1-9]\\d*)\\.(0|[1-9]\\d*)" +
                    "(?:-($PRE_RELEASE_PART(?:\\.$PRE_RELEASE_PART)*))?" +
                    "(?:\\+([0-9a-zA-Z-]+(?:\\.[0-9a-zA-Z-]+)*))?$",
            )

        /** Parses `1.2.3`, `1.2.3-beta.1+build.5`; null when not SemVer. */
        fun parse(text: String): SemVer? {
            val m = PATTERN.matchEntire(text.trim()) ?: return null
            val (major, minor, patch, pre, build) = m.destructured
            return runCatching {
                SemVer(
                    major.toInt(),
                    minor.toInt(),
                    patch.toInt(),
                    if (pre.isEmpty()) emptyList() else pre.split('.'),
                    build.ifEmpty {
                        null
                    },
                )
            }.getOrNull()
        }
    }
}

/**
 * A version range: space-separated comparators that must all hold, e.g. `>=0.1.0`, `>=0.2.0 <1.0.0`, `=1.2.3`, `*`.
 * Operators: `>=`, `>`, `<=`, `<`, `=` (a bare version means `=`).
 */
class VersionRange private constructor(val text: String, private val comparators: List<Pair<String, SemVer>>) {
    operator fun contains(version: SemVer): Boolean = comparators.all { (op, v) ->
        val c = version.compareTo(v)
        when (op) {
            ">=" -> c >= 0
            ">" -> c > 0
            "<=" -> c <= 0
            "<" -> c < 0
            else -> c == 0
        }
    }

    /**
     * The oldest release (no pre-release part) the range admits, or null when it admits none. Apps are matched by
     * their release version ([EngineVersion.isCompatible]), so this is the oldest app that loads a pack with this
     * range, and that the updater offers it to.
     */
    fun lowestRelease(): SemVer? {
        var lowest = SemVer(0, 0, 0)
        for ((op, version) in comparators) {
            val bound = when (op) {
                // A release at or above 0.2.0-beta.1 is at or above 0.2.0.
                ">=", "=" -> version.release

                // Above 0.1.0 comes 0.1.1; above 0.2.0-beta.1 comes 0.2.0.
                ">" -> when {
                    version.preRelease.isEmpty() -> SemVer(version.major, version.minor, version.patch + 1)
                    else -> version.release
                }

                else -> continue
            }
            if (bound > lowest) lowest = bound
        }
        return lowest.takeIf { it in this }
    }

    override fun toString(): String = text

    companion object {
        private val COMPARATOR = Regex("^(>=|<=|>|<|=)?\\s*(\\S+)$")

        /** Parses a range; null when any part is invalid. */
        fun parse(text: String): VersionRange? {
            val trimmed = text.trim()
            if (trimmed.isEmpty()) return null
            if (trimmed == "*") return VersionRange(trimmed, emptyList())
            val parts = trimmed.replace(Regex("(>=|<=|>|<|=)\\s+"), "$1").split(Regex("\\s+"))
            val comparators =
                parts.map { part ->
                    val m = COMPARATOR.matchEntire(part) ?: return null
                    val version = SemVer.parse(m.groupValues[2]) ?: return null
                    m.groupValues[1].ifEmpty { "=" } to version
                }
            return VersionRange(trimmed, comparators)
        }
    }
}

/** The version of this engine, from the VERSION file (core/skills/build.gradle.kts writes it into a resource). */
object EngineVersion {
    val current: String by lazy {
        runCatching {
            EngineVersion::class.java.getResourceAsStream("engine.properties")?.use { stream ->
                Properties().apply { load(stream) }.getProperty("version")
            }
        }.getOrNull()?.takeIf { SemVer.parse(it) != null } ?: "0.0.0"
    }

    val semVer: SemVer get() = SemVer.parse(current) ?: SemVer(0, 0, 0)

    /**
     * True when a pack declaring [range] can run on [engine]. Pre-release builds count as their release version, so
     * `0.1.0-alpha.1` satisfies `>=0.1.0`.
     */
    fun isCompatible(range: VersionRange, engine: SemVer = semVer): Boolean = engine.release in range
}
