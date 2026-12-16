package io.github.efrul.ozersheli.updates

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

/** Why a download was refused. Every failure deletes the partial file. */
enum class DownloadFailure {
    NETWORK,

    /** 404, or 401/403: the file is gone, or needs a login (a private repository). */
    NOT_FOUND,
    HTTP,

    /** More or fewer bytes than the feed promised. */
    SIZE_MISMATCH,
    SHA256_MISMATCH,
}

sealed interface DownloadResult {
    data class Done(val file: File) : DownloadResult

    data class Failed(val reason: DownloadFailure, val code: Int? = null) : DownloadResult
}

/**
 * Downloads a release file into a target file, checking its size and SHA-256 as it streams (docs/platform/updates.md
 * §5-§6): a file larger than promised is cut off at once, and only a complete, matching file is renamed into place.
 */
class Downloader(private val http: HttpClient, private val userAgent: () -> String) {
    fun download(
        url: String,
        size: Long,
        sha256: String,
        target: File,
        onProgress: (Float) -> Unit = {},
    ): DownloadResult {
        val expected = Digests.normalize(sha256) ?: return DownloadResult.Failed(DownloadFailure.SHA256_MISMATCH)
        if (size < 1) return DownloadResult.Failed(DownloadFailure.SIZE_MISMATCH)
        target.parentFile?.mkdirs()
        val partial = File(target.path + ".part")
        partial.delete()
        val failure = try {
            http.get(HttpRequest(url, UpdateRequests.headers(userAgent()))).use { response ->
                when {
                    response.code == 404 || response.code == 401 || response.code == 403 ->
                        DownloadResult.Failed(DownloadFailure.NOT_FOUND, response.code)

                    response.code != 200 || response.body == null ->
                        DownloadResult.Failed(DownloadFailure.HTTP, response.code)

                    else -> copy(response.body, partial, size, expected, onProgress)
                }
            }
        } catch (_: IOException) {
            DownloadResult.Failed(DownloadFailure.NETWORK)
        }
        if (failure != null) {
            partial.delete()
            return failure
        }
        target.delete()
        if (!partial.renameTo(target)) {
            partial.delete()
            return DownloadResult.Failed(DownloadFailure.NETWORK)
        }
        return DownloadResult.Done(target)
    }

    /** Null when the copy is complete and matches; otherwise the failure. */
    private fun copy(
        input: InputStream,
        partial: File,
        size: Long,
        expected: String,
        onProgress: (Float) -> Unit,
    ): DownloadResult.Failed? {
        val digest = MessageDigest.getInstance("SHA-256")
        var written = 0L
        var reported = -1
        partial.outputStream().use { output ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                written += read
                if (written > size) return DownloadResult.Failed(DownloadFailure.SIZE_MISMATCH)
                digest.update(buffer, 0, read)
                output.write(buffer, 0, read)
                val percent = (written * 100 / size).toInt()
                if (percent != reported) {
                    reported = percent
                    onProgress(percent / 100f)
                }
            }
        }
        return when {
            written != size -> DownloadResult.Failed(DownloadFailure.SIZE_MISMATCH)
            Digests.hex(digest.digest()) != expected -> DownloadResult.Failed(DownloadFailure.SHA256_MISMATCH)
            else -> null
        }
    }

    companion object {
        /** SHA-256 of a file on disk, for re-checking a downloaded APK before it is installed. */
        fun sha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                }
            }
            return Digests.hex(digest.digest())
        }
    }
}
