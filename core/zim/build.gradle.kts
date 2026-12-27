plugins {
    alias(libs.plugins.kotlin.jvm)
    `java-test-fixtures` // ZimWriter, which the tests of the app write their files with too
}

// A reader of ZIM files (offline Wikipedia), in pure Kotlin. Decision: docs/adr/0023-own-zim-reader.md.
dependencies {
    implementation(libs.xz)
    // The code of zstd is native, and each platform packs it in another way: the app adds the .aar, with the libraries of
    // Android, and `ozer` and the tests add the .jar, with those of computers. So it is not passed on from here.
    compileOnly(libs.zstd.jni)
    testImplementation(libs.zstd.jni)
    testFixturesImplementation(libs.xz)
    testFixturesCompileOnly(libs.zstd.jni)
}
