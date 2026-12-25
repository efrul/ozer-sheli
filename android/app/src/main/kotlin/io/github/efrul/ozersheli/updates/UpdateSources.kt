package io.github.efrul.ozersheli.updates

import io.github.efrul.ozersheli.data.prefs.UpdateChannel
import java.net.URI
import java.net.URISyntaxException

/**
 * Where `update.json` comes from (docs/platform/updates.md §2). The files are read straight from the release download
 * URLs: never through `api.github.com` (60 requests an hour, and it is not needed), and never over plain HTTP.
 */
object UpdateSources {
    /** The code of the app, and its releases. */
    const val REPOSITORY = "https://github.com/efrul/ozer-sheli"

    /** The stable channel: the latest final release. */
    const val STABLE_URL = "$REPOSITORY/releases/latest/download/update.json"

    /** The beta channel: the rolling `channel-beta` release, which every newer release refreshes (release.yml). */
    const val BETA_URL = "$REPOSITORY/releases/download/channel-beta/update.json"

    /** In a custom source, replaced by `stable` or `beta`: `https://mirror.example.org/ozer/{channel}/update.json`. */
    const val CHANNEL_PLACEHOLDER = "{channel}"

    private const val GITHUB_API_HOST = "api.github.com"
    private const val GITHUB_HOST = "github.com"

    /**
     * The channel a build follows until the user picks one (docs/platform/updates.md §2): a pre-release such as
     * `0.2.0-beta.1` follows beta, where the next pre-release comes; a final release, or a name that does not read,
     * follows stable. Pre-releases are published to the beta channel only, so on stable a beta would find nothing.
     */
    fun defaultChannel(versionName: String): UpdateChannel =
        if (SemVer.parse(versionName)?.preRelease.isNullOrEmpty()) UpdateChannel.STABLE else UpdateChannel.BETA

    /** The feed URL for [channel], or [customSource] (with [CHANNEL_PLACEHOLDER] filled in) when one is set. */
    fun feedUrl(channel: UpdateChannel, customSource: String?): String {
        val custom = customSource?.trim()?.takeIf { it.isNotEmpty() }
        return custom?.replace(CHANNEL_PLACEHOLDER, channel.name.lowercase())
            ?: when (channel) {
                UpdateChannel.STABLE -> STABLE_URL
                UpdateChannel.BETA -> BETA_URL
            }
    }

    /** True when the updater may fetch [url]: an absolute `https://` URL with a host, and not the GitHub API. */
    fun isAllowed(url: String): Boolean {
        val uri = parse(url) ?: return false
        val host = uri.host?.lowercase() ?: return false
        return uri.scheme.equals("https", ignoreCase = true) && host.isNotEmpty() && host != GITHUB_API_HOST &&
            uri.userInfo == null
    }

    /**
     * True for github.com URLs. While the repository is private, GitHub answers 404 for its release files without a
     * login, so a 404 there gets the "private repository" explanation (docs/platform/updates.md §2).
     */
    fun isGitHub(url: String): Boolean = parse(url)?.host?.lowercase() == GITHUB_HOST

    private fun parse(url: String): URI? = try {
        URI(url.trim())
    } catch (_: URISyntaxException) {
        null
    }
}
