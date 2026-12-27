package io.github.efrul.ozersheli.ui.about

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import io.github.efrul.ozersheli.R

/**
 * Something that others made and that is in the app: what it is used for, who made it, and its license, of which [text]
 * is the full text, a file in `assets/licenses`. Whoever gets the app gets the licenses with it, and with no network.
 * [note] is what else has to be said of it.
 *
 * THIRD_PARTY_NOTICES.md has a row for each, by the same [name], and `LicensesTest` compares the two.
 */
@Immutable
data class Component(
    val name: String,
    val by: String,
    @StringRes val use: Int,
    val license: String,
    val text: String,
    val site: String,
    @StringRes val note: Int? = null,
)

/** The components of the app, in groups with a title. */
internal val COMPONENTS: List<Pair<Int, List<Component>>> = listOf(
    R.string.licenses_libraries to listOf(
        apache(
            "AndroidX, Jetpack Compose, Material 3",
            "The Android Open Source Project",
            R.string.licenses_use_androidx,
            "https://developer.android.com/jetpack/androidx",
        ),
        apache(
            "Kotlin, kotlinx.coroutines, kotlinx.serialization, AtomicFU",
            "JetBrains",
            R.string.licenses_use_kotlin,
            "https://kotlinlang.org",
        ),
        Component(
            name = "KosherJava Zmanim",
            by = "Copyright © 2004-2026 Eliyahu Hershfeld",
            use = R.string.licenses_use_zmanim,
            license = "GNU LGPL 2.1",
            text = "lgpl-2.1.txt",
            site = "https://github.com/KosherJava/zmanim",
            note = R.string.licenses_note_zmanim,
        ),
        Component(
            name = "zstd-jni",
            by = "Copyright (c) 2015-present, Luben Karavelov",
            use = R.string.licenses_use_zim,
            license = "BSD 2-Clause",
            text = "bsd-zstd-jni.txt",
            site = "https://github.com/luben/zstd-jni",
        ),
        Component(
            name = "Zstandard",
            by = "Copyright (c) Meta Platforms, Inc. and affiliates",
            use = R.string.licenses_use_zim,
            license = "BSD 3-Clause",
            text = "bsd-zstd.txt",
            site = "https://github.com/facebook/zstd",
        ),
        Component(
            name = "XZ for Java",
            by = "The XZ for Java authors and contributors",
            use = R.string.licenses_use_zim,
            license = "BSD Zero Clause",
            text = "0bsd-xz.txt",
            site = "https://github.com/tukaani-project/xz-java",
        ),
        Component(
            name = "MaterialKolor",
            by = "Copyright © 2026 Jordon de Hoog",
            use = R.string.licenses_use_colors,
            license = "MIT",
            text = "mit-materialkolor.txt",
            site = "https://github.com/jordond/MaterialKolor",
        ),
        apache(
            "Material Color Utilities",
            "Google",
            R.string.licenses_use_colors,
            "https://github.com/material-foundation/material-color-utilities",
        ),
        apache("kaml", "Charles Korn", R.string.licenses_use_packs, "https://github.com/charleskorn/kaml"),
        apache(
            "SnakeYAML Engine KMP",
            "Andrey Somov, Piotr Krzemiński",
            R.string.licenses_use_packs,
            "https://github.com/krzema12/snakeyaml-engine-kmp",
        ),
        apache("Okio", "Square", R.string.licenses_use_packs, "https://github.com/square/okio"),
        apache(
            "UrlEncoder",
            "Geert Bevin, Erik C. Thauvin",
            R.string.licenses_use_packs,
            "https://github.com/ethauvin/urlencoder",
        ),
        apache(
            "Guava ListenableFuture, JSpecify, JetBrains Annotations, Poko Annotations",
            "Google, JSpecify, JetBrains, Drew Hamilton",
            R.string.licenses_use_annotations,
            "https://github.com/google/guava",
        ),
    ),
    R.string.licenses_looks to listOf(
        font("Heebo", "The Heebo Project Authors", "https://github.com/OdedEzer/heebo"),
        font("Rubik", "The Rubik Project Authors", "https://github.com/googlefonts/rubik"),
        font("Assistant", "The Assistant Project Authors", "https://github.com/hafontia/Assistant"),
        apache("Material Symbols", "Google", R.string.licenses_use_icons, "https://fonts.google.com/icons"),
    ),
    R.string.licenses_data to listOf(
        Component(
            name = "GeoNames",
            by = "geonames.org",
            use = R.string.licenses_use_places,
            license = "CC BY 4.0",
            text = "cc-by-geonames.txt",
            site = "https://www.geonames.org",
        ),
        Component(
            name = "MASSIVE",
            by = "Amazon",
            use = R.string.licenses_use_requests,
            license = "CC BY 4.0",
            text = "cc-by-massive.txt",
            site = "https://github.com/alexa/massive",
        ),
    ),
)

private fun apache(name: String, by: String, @StringRes use: Int, site: String) =
    Component(name, by, use, "Apache License 2.0", "apache-2.0.txt", site)

private fun font(name: String, by: String, site: String) = Component(
    name = name,
    by = by,
    use = R.string.licenses_use_font,
    license = "SIL Open Font License 1.1",
    text = "ofl-${name.lowercase()}.txt",
    site = site,
)
