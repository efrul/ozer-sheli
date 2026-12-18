package io.github.efrul.ozersheli.platform

import org.json.JSONObject

/** What Moovidos answered a query, or why there is no answer. */
sealed interface TransitAnswer {
    /** The `data` object of a successful answer. */
    data class Ok(val data: JSONObject) : TransitAnswer

    /**
     * [error] is Moovidos's own (`denied`, `not_found`, `to_not_found`, `not_ready`, `rate_limited`…), or one of the
     * channel's: [AppQueryChannel.NOT_INSTALLED], [AppQueryChannel.NOT_SUPPORTED] and [AppQueryChannel.TIMEOUT].
     */
    data class Failed(val error: String) : TransitAnswer
}

/** Public transport data from Moovidos, offline: the phone's app, or a fake in tests. */
interface TransitApi {
    /** Whether Moovidos answered before, so the user has approved the assistant there and no dialog will show. */
    val approved: Boolean

    suspend fun query(query: JSONObject): TransitAnswer
}

/**
 * Moovidos through the inter-app query contract ([AppQueryChannel]): Moovidos implemented it first (its interface
 * version 1), with queries for stops, lines, nearby stops, routes and the lines' call center. The first time, Moovidos
 * asks the user whether to give the assistant its data, and remembers.
 */
class MoovidosApi(private val apps: AppQueries) : TransitApi {
    override val approved: Boolean get() = apps.approved(PACKAGE)

    override suspend fun query(query: JSONObject): TransitAnswer = when (val answer = apps.query(PACKAGE, query)) {
        is AppAnswer.Ok -> TransitAnswer.Ok(answer.data)
        is AppAnswer.Failed -> TransitAnswer.Failed(answer.error)
    }

    companion object {
        const val PACKAGE = "ari.moovidos.com"

        /** An answer's text as [TransitAnswer] (see [AppQueryChannel.parse]). */
        fun parse(text: String?): TransitAnswer = when (val answer = AppQueryChannel.parse(text)) {
            is AppAnswer.Ok -> TransitAnswer.Ok(answer.data)
            is AppAnswer.Failed -> TransitAnswer.Failed(answer.error)
        }
    }
}
