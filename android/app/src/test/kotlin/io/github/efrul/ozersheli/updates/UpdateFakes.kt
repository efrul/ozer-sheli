package io.github.efrul.ozersheli.updates

import io.github.efrul.ozersheli.data.prefs.UpdateMode
import java.io.File

internal const val PACKAGE = "io.github.efrul.ozersheli"

/** A server: answers by URL, and records every request with its headers. Unknown URLs get 404. */
internal class FakeHttp : HttpClient {
    val requests = mutableListOf<HttpRequest>()
    private val routes = mutableMapOf<String, (HttpRequest) -> HttpResponse>()

    val urls: List<String> get() = requests.map { it.url }

    fun on(url: String, respond: (HttpRequest) -> HttpResponse) {
        routes[url] = respond
    }

    /** Serves [body]; with an [etag], a request that sends it back gets 304. */
    fun serve(url: String, body: ByteArray, etag: String? = null) = on(url) { request ->
        if (etag != null && request.headers["If-None-Match"] == etag) {
            HttpResponse(304, mapOf("ETag" to etag), null)
        } else {
            HttpResponse(200, etag?.let { mapOf("ETag" to it) }.orEmpty(), body.inputStream())
        }
    }

    fun status(url: String, code: Int) = on(url) { HttpResponse(code, emptyMap(), null) }

    fun offline(url: String) = on(url) { throw java.io.IOException("no route to host") }

    override fun get(request: HttpRequest): HttpResponse {
        requests += request
        return routes[request.url]?.invoke(request) ?: HttpResponse(404, emptyMap(), null)
    }
}

/** The installed app: 0.1.0 (final), signed with the fixture's certificate, installed by itself, Android 14. */
internal class FakeApp(
    override val versionName: String = "0.1.0",
    override val versionCode: Long = 10099,
    override val sdkInt: Int = 34,
    override val targetSdk: Int = 36,
    var signerDigests: Set<String> = setOf(Fixtures.SIGNER),
    var installerInfo: InstallerInfo? = InstallerInfo(PACKAGE, "עוזר שלי", systemApp = false),
    var unknownSources: Boolean = true,
    var withoutUserAction: Boolean = true,
) : InstalledApp {
    override val packageName: String = PACKAGE

    override fun signers(): Set<String> = signerDigests

    override fun installer(): InstallerInfo? = installerInfo

    override fun canRequestPackageInstalls(): Boolean = unknownSources

    override fun mayUpdateWithoutUserAction(): Boolean = withoutUserAction
}

internal class FakeInstaller : AppInstallBackend {
    data class Call(
        val file: File,
        val version: String,
        val versionCode: Long,
        val silent: Boolean,
        val interactive: Boolean,
    )

    val calls = mutableListOf<Call>()

    override fun install(apk: File, version: String, versionCode: Long, silent: Boolean, interactive: Boolean) {
        check(apk.isFile) { "installing a file that is not there" }
        calls += Call(apk, version, versionCode, silent, interactive)
    }
}

internal class FakeNotifier : UpdateNotifier {
    val posted = mutableListOf<String>()

    override fun appAvailable(version: String) {
        posted += "available $version"
    }

    override fun appReadyToInstall(version: String) {
        posted += "ready $version"
    }

    override fun appRejected(version: String) {
        posted += "rejected $version"
    }

    override fun appInstallFailed(version: String) {
        posted += "failed $version"
    }

    override fun packsAvailable(count: Int) {
        posted += "packs $count"
    }

    override fun packsUpdated(names: List<String>) {
        posted += "updated ${names.joinToString()}"
    }

    override fun cancelApp() {
        posted += "cancel"
    }
}

internal class FakeScheduler : UpdateScheduler {
    /** Written from the manager's own coroutines ([UpdateManager.start]), read by the test. */
    val modes: MutableList<UpdateMode> = java.util.concurrent.CopyOnWriteArrayList()

    @Volatile
    var waitingForWifi = 0

    override fun schedule(mode: UpdateMode) {
        modes += mode
    }

    override fun downloadWhenUnmetered() {
        waitingForWifi++
    }
}

internal class FakeNetwork(var unmetered: Boolean = true) : NetworkStatus {
    override fun isUnmetered(): Boolean = unmetered
}
