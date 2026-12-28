package com.nuvio.tv.ui.screens.player

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Why a debrid add-on answered with one of its status clips instead of the release. */
enum class DebridPlaceholderReason {
    /** The debrid service is still fetching the release; the same link works once it is done. */
    DOWNLOADING,

    /** The account hit a download, traffic or active-torrent limit. */
    LIMIT,

    /** The debrid service refused the account, its key or its IP. */
    ACCESS,

    /** The release cannot be served: failed download, infringement, archive, unexpected error. */
    FAILED
}

/**
 * Recognises the pre-rendered status clips debrid add-ons redirect a player to when a link cannot
 * be served yet, so the player never plays them as the film.
 *
 * Torrentio answers its resolve url with a 302 to `<host>/videos/downloading_v3.mp4` while the
 * debrid service downloads an uncached release, and to a sibling clip for every other outcome.
 * MediaFusion and StremThru do the same under their own paths. Only those exact paths and names
 * match, so an ordinary file that happens to live under `/videos/` is never mistaken for one.
 * The `_vN` suffix is ignored because Torrentio bumps it whenever the clips are re-rendered.
 */
internal object DebridPlaceholder {

    // Torrentio (and its self-hosted forks): addon/crates/addon/src/providers/static_videos.rs.
    private val torrentioClips = mapOf(
        "downloading" to DebridPlaceholderReason.DOWNLOADING,
        "limits_exceeded" to DebridPlaceholderReason.LIMIT,
        "failed_access" to DebridPlaceholderReason.ACCESS,
        "blocked_access" to DebridPlaceholderReason.ACCESS,
        "download_failed" to DebridPlaceholderReason.FAILED,
        "failed_rar" to DebridPlaceholderReason.FAILED,
        "failed_too_big" to DebridPlaceholderReason.FAILED,
        "failed_opening" to DebridPlaceholderReason.FAILED,
        "failed_unexpected" to DebridPlaceholderReason.FAILED,
        "failed_infringement" to DebridPlaceholderReason.FAILED,
        "failed_unavailable" to DebridPlaceholderReason.FAILED
    )
    private val torrentioClipPattern = Regex("""/videos/([a-z_]+?)(?:_v\d+)?\.mp4$""")

    // MediaFusion: resources/exceptions. Any other clip there is an error of some kind.
    private val mediaFusionClips = mapOf(
        "torrent_downloading" to DebridPlaceholderReason.DOWNLOADING,
        "torrent_not_downloaded" to DebridPlaceholderReason.DOWNLOADING,
        "daily_download_limit" to DebridPlaceholderReason.LIMIT,
        "exceed_remote_traffic_limit" to DebridPlaceholderReason.LIMIT,
        "torrent_limit" to DebridPlaceholderReason.LIMIT,
        "too_many_requests" to DebridPlaceholderReason.LIMIT,
        "queue_full" to DebridPlaceholderReason.LIMIT,
        "not_enough_space" to DebridPlaceholderReason.LIMIT,
        "invalid_token" to DebridPlaceholderReason.ACCESS,
        "invalid_credentials" to DebridPlaceholderReason.ACCESS,
        "ip_not_allowed" to DebridPlaceholderReason.ACCESS,
        "need_premium" to DebridPlaceholderReason.ACCESS,
        "alldebrid_api_blocked" to DebridPlaceholderReason.ACCESS,
        "configure_debrid" to DebridPlaceholderReason.ACCESS
    )
    private val mediaFusionClipPattern = Regex("""/static/exceptions/([a-z0-9_\-]+)\.mp4$""")

    // StremThru: internal/store/video. "200" is a success clip and is left alone.
    private val stremThruClips = mapOf(
        "downloading" to DebridPlaceholderReason.DOWNLOADING,
        "store_limit_exceeded" to DebridPlaceholderReason.LIMIT,
        "content_proxy_limit_reached" to DebridPlaceholderReason.LIMIT,
        "429" to DebridPlaceholderReason.LIMIT,
        "401" to DebridPlaceholderReason.ACCESS,
        "403" to DebridPlaceholderReason.ACCESS,
        "payment_required" to DebridPlaceholderReason.ACCESS,
        "download_failed" to DebridPlaceholderReason.FAILED,
        "no_matching_file" to DebridPlaceholderReason.FAILED,
        "451" to DebridPlaceholderReason.FAILED,
        "500" to DebridPlaceholderReason.FAILED
    )
    private val stremThruClipPattern = Regex("""/v0/store/_/static/([a-z0-9_]+)\.mp4$""")

    /** The reason behind [url] when it is one of the known status clips, otherwise `null`. */
    fun classify(url: String?): DebridPlaceholderReason? {
        val path = url?.toHttpUrlOrNull()?.encodedPath?.lowercase() ?: return null
        torrentioClipPattern.find(path)?.let { match ->
            torrentioClips[match.groupValues[1]]?.let { return it }
        }
        mediaFusionClipPattern.find(path)?.let { match ->
            return mediaFusionClips[match.groupValues[1]] ?: DebridPlaceholderReason.FAILED
        }
        stremThruClipPattern.find(path)?.let { match ->
            return stremThruClips[match.groupValues[1]]
        }
        return null
    }

    /**
     * True when [url] looks like an add-on endpoint that resolves a debrid link on request, the
     * only kind of url that can redirect to a status clip. Everything else plays without a check.
     */
    fun isResolveEndpoint(url: String?): Boolean {
        val segments = url?.toHttpUrlOrNull()?.pathSegments?.filter { it.isNotEmpty() } ?: return false
        // Torrentio: /resolve/{debrid}/{key}/{infoHash}/{entry}/{index}[/{filename}]
        val resolveIndex = segments.indexOf("resolve")
        if (resolveIndex >= 0 && segments.size - resolveIndex > MIN_RESOLVE_SEGMENTS) return true
        // MediaFusion: /streaming_provider/{secret}/playback/{provider}/{infoHash}...
        val providerIndex = segments.indexOfFirst { it == "streaming_provider" || it == "sp" }
        if (providerIndex >= 0 && segments.drop(providerIndex + 1).contains("playback")) return true
        // StremThru: /stremio/{addon}/{userData}/_/strem/...
        return segments.zipWithNext().any { (first, second) -> first == "_" && second == "strem" }
    }

    private const val MIN_RESOLVE_SEGMENTS = 4
}

/** What one look at a debrid resolve url found. */
internal sealed interface DebridProbeOutcome {
    /** The add-on redirected to one of its status clips. */
    data class Placeholder(val reason: DebridPlaceholderReason) : DebridProbeOutcome

    /** The add-on handed the link to another host (the debrid CDN) or served the file itself. */
    data object Playable : DebridProbeOutcome

    /** Nothing could be told: an error, a timeout, an add-on error code or too many hops. */
    data object Unknown : DebridProbeOutcome
}

internal sealed interface DebridProbeStep {
    data class Done(val outcome: DebridProbeOutcome) : DebridProbeStep
    data class Follow(val url: String) : DebridProbeStep
}

/**
 * Reads one response of the probe. Redirects are only followed while they stay on the add-on's
 * host: the first hop to another host is the debrid link itself, which is never opened here.
 */
internal fun debridProbeStep(requestUrl: String, statusCode: Int, location: String?): DebridProbeStep {
    val current = requestUrl.toHttpUrlOrNull()
        ?: return DebridProbeStep.Done(DebridProbeOutcome.Unknown)
    DebridPlaceholder.classify(requestUrl)?.let { reason ->
        return DebridProbeStep.Done(DebridProbeOutcome.Placeholder(reason))
    }
    return when (statusCode) {
        in 300..399 -> {
            val target = location?.takeIf { it.isNotBlank() }?.let { current.resolve(it) }
                ?: return DebridProbeStep.Done(DebridProbeOutcome.Unknown)
            val targetUrl = target.toString()
            val reason = DebridPlaceholder.classify(targetUrl)
            when {
                reason != null -> DebridProbeStep.Done(DebridProbeOutcome.Placeholder(reason))
                !target.host.equals(current.host, ignoreCase = true) ->
                    DebridProbeStep.Done(DebridProbeOutcome.Playable)
                else -> DebridProbeStep.Follow(targetUrl)
            }
        }
        in 200..299 -> DebridProbeStep.Done(DebridProbeOutcome.Playable)
        else -> DebridProbeStep.Done(DebridProbeOutcome.Unknown)
    }
}
