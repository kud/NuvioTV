package com.nuvio.tv.ui.screens.player

import android.os.SystemClock
import android.util.Log
import com.nuvio.tv.data.local.InternalPlayerEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

private const val DEBRID_PROBE_TIMEOUT_SECONDS = 8L
private const val DEBRID_PROBE_MAX_HOPS = 4

private val debridProbeClient: OkHttpClient by lazy {
    PlayerPlaybackNetworking.playbackHttpClient.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .callTimeout(DEBRID_PROBE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .build()
}

/**
 * Asks the add-on where [url] leads, without following it to the debrid service and without
 * reading any body, with the stream's own request headers.
 */
internal suspend fun probeDebridPlaceholder(
    url: String,
    headers: Map<String, String>
): DebridProbeOutcome = runInterruptible(Dispatchers.IO) {
    val requestHeaders = PlayerMediaSourceFactory.sanitizeHeaders(headers)
        .filterKeys { !it.equals("Range", ignoreCase = true) }
    var currentUrl = url
    repeat(DEBRID_PROBE_MAX_HOPS) {
        val step = try {
            val builder = Request.Builder().url(currentUrl).get()
            requestHeaders.forEach { (key, value) -> builder.header(key, value) }
            if (requestHeaders.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
                builder.header("User-Agent", PlayerMediaSourceFactory.DEFAULT_USER_AGENT)
            }
            debridProbeClient.newCall(builder.build()).execute().use { response ->
                debridProbeStep(currentUrl, response.code, response.header("Location"))
            }
        } catch (e: Exception) {
            // A cancelled check lands here too; runInterruptible still ends it as cancelled.
            Log.d(PlayerRuntimeController.TAG, "Debrid link check failed: ${e.javaClass.simpleName}")
            return@runInterruptible DebridProbeOutcome.Unknown
        }
        when (step) {
            is DebridProbeStep.Done -> return@runInterruptible step.outcome
            is DebridProbeStep.Follow -> currentUrl = step.url
        }
    }
    DebridProbeOutcome.Unknown
}

/** The start that was held, so the wait can make it once the release is ready. */
internal data class DebridWaitRequest(
    val url: String,
    val headers: Map<String, String>,
    val overrideInternalPlayerEngine: InternalPlayerEngine?,
    val allowEngineFailover: Boolean,
    val startPaused: Boolean
)

/**
 * Checks a debrid resolve url before an engine opens it, so neither ExoPlayer nor mpv ever plays
 * the add-on's status clip. Only urls shaped like a resolve endpoint are checked, each once per
 * stream: a rebuild or a retry of a url that already passed opens it straight away.
 *
 * Returns the reason when the url lands on a status clip, otherwise `null`.
 */
internal suspend fun PlayerRuntimeController.findDebridPlaceholderBeforeStart(
    url: String,
    headers: Map<String, String>
): DebridPlaceholderReason? {
    if (url == debridPlaceholderCheckedUrl || !DebridPlaceholder.isResolveEndpoint(url)) return null
    val outcome = probeDebridPlaceholder(url, headers)
    if (outcome is DebridProbeOutcome.Placeholder) return outcome.reason
    debridPlaceholderCheckedUrl = url
    return null
}

/**
 * Holds playback on the debrid wait screen instead of playing a status clip. Nothing is playing
 * then, so nothing is scrobbled, saved, counted as watched or taken for the end of the episode;
 * the source fallback and the loading watchdogs are stood down too.
 */
internal fun PlayerRuntimeController.enterDebridWait(request: DebridWaitRequest, reason: DebridPlaceholderReason) {
    Log.i(PlayerRuntimeController.TAG, "Debrid add-on answered with its $reason clip, holding playback")
    sourceStartupTimeoutJob?.cancel()
    sourceStartupTimeoutJob = null
    startupLoadingReportJob?.cancel()
    startupLoadingReportJob = null
    cancelFirstFrameWatchdog()
    cancelStallWatchdog()

    val now = SystemClock.elapsedRealtime()
    val previous = _uiState.value.debridWait
    val sameStream = previous != null && debridWaitRequest?.url == request.url
    if (!sameStream) {
        debridWaitAttempts = 0
        debridWaitBudgetStartedAtMs = now
    }
    debridWaitRequest = request
    _uiState.update {
        it.copy(
            showLoadingOverlay = false,
            loadingIssueReportVisible = false,
            isBuffering = false,
            showControls = false,
            showPauseOverlay = false,
            debridWait = DebridWaitUiState(
                reason = reason,
                startedAtElapsedMs = if (sameStream) previous!!.startedAtElapsedMs else now
            )
        )
    }
    if (reason == DebridPlaceholderReason.DOWNLOADING && !isInBackground) {
        scheduleDebridWaitChecks(checkNow = false)
    } else {
        debridWaitJob?.cancel()
        debridWaitJob = null
    }
}

/**
 * Looks at the held link again on [DebridWaitRetryPolicy]'s schedule while the release is still
 * downloading, and starts it the moment the add-on stops answering with a status clip. Only one
 * schedule runs; it ends with the screen, a source switch or the app going to the background.
 */
internal fun PlayerRuntimeController.scheduleDebridWaitChecks(checkNow: Boolean) {
    debridWaitJob?.cancel()
    val request = debridWaitRequest ?: return
    debridWaitJob = scope.launch {
        var checkImmediately = checkNow
        while (true) {
            if (_uiState.value.debridWait == null) return@launch
            if (!checkImmediately) {
                val now = SystemClock.elapsedRealtime()
                val delayMs = debridWaitRetryPolicy.nextDelayMs(
                    attempt = debridWaitAttempts + 1,
                    elapsedMs = now - debridWaitBudgetStartedAtMs
                )
                if (delayMs == null) {
                    Log.i(PlayerRuntimeController.TAG, "Debrid release still not ready, checks stopped")
                    updateDebridWait { it.copy(nextCheckAtElapsedMs = null, isChecking = false, timedOut = true) }
                    return@launch
                }
                updateDebridWait { it.copy(nextCheckAtElapsedMs = now + delayMs, isChecking = false) }
                delay(delayMs)
            }
            checkImmediately = false
            updateDebridWait { it.copy(isChecking = true, nextCheckAtElapsedMs = null) }
            val outcome = probeDebridPlaceholder(request.url, request.headers)
            debridWaitAttempts++
            if (debridWaitRequest !== request) return@launch
            if (outcome is DebridProbeOutcome.Placeholder) {
                updateDebridWait { it.copy(reason = outcome.reason, isChecking = false, timedOut = false) }
                if (outcome.reason == DebridPlaceholderReason.DOWNLOADING) continue
                return@launch
            }
            // Ready, or the add-on no longer tells: open it as any other stream would be.
            startAfterDebridWait(request)
            return@launch
        }
    }
}

/** The wait screen's "Try again now": one check at once, and a fresh budget after a timeout. */
internal fun PlayerRuntimeController.retryDebridWaitNow() {
    val state = _uiState.value.debridWait ?: return
    if (debridWaitRequest == null) return
    if (state.timedOut) {
        debridWaitAttempts = 0
        debridWaitBudgetStartedAtMs = SystemClock.elapsedRealtime()
        updateDebridWait { it.copy(timedOut = false) }
    }
    scheduleDebridWaitChecks(checkNow = true)
}

/**
 * ExoPlayer reports where an open landed; a status clip there means the url was not shaped like a
 * resolve endpoint and slipped past the check, so the player is stopped before it shows anything.
 */
internal fun PlayerRuntimeController.holdPlaybackOnDebridPlaceholderRedirect(
    requestedUrl: String,
    reason: DebridPlaceholderReason
) {
    if (requestedUrl != currentStreamUrl || debridWaitRequest != null) return
    val request = DebridWaitRequest(
        url = currentStreamUrl,
        headers = currentHeaders,
        overrideInternalPlayerEngine = runtimeInternalPlayerEngineOverride,
        allowEngineFailover = true,
        startPaused = false
    )
    releasePlayer(flushPlaybackState = false)
    enterDebridWait(request, reason)
}

/** Stops the checks while the app is in the background; the wait screen stays. */
internal fun PlayerRuntimeController.pauseDebridWaitForLifecycle() {
    if (debridWaitJob == null) return
    debridWaitJob?.cancel()
    debridWaitJob = null
    updateDebridWait { it.copy(isChecking = false, nextCheckAtElapsedMs = null) }
}

/** Back in the foreground, a release that was downloading is looked at again straight away. */
internal fun PlayerRuntimeController.resumeDebridWaitForLifecycle() {
    val state = _uiState.value.debridWait ?: return
    if (debridWaitJob?.isActive == true) return
    if (state.reason == DebridPlaceholderReason.DOWNLOADING && !state.timedOut) {
        scheduleDebridWaitChecks(checkNow = true)
    }
}

/** Ends the wait without starting anything: the player is released or another source was picked. */
internal fun PlayerRuntimeController.cancelDebridWait() {
    debridWaitJob?.cancel()
    debridWaitJob = null
    if (debridWaitRequest == null && _uiState.value.debridWait == null) return
    debridWaitRequest = null
    _uiState.update { it.copy(debridWait = null) }
}

private fun PlayerRuntimeController.startAfterDebridWait(request: DebridWaitRequest) {
    Log.i(PlayerRuntimeController.TAG, "Debrid release is ready, starting playback")
    debridWaitJob = null
    debridWaitRequest = null
    debridPlaceholderCheckedUrl = request.url
    _uiState.update { it.copy(debridWait = null, showLoadingOverlay = it.loadingOverlayEnabled) }
    initializePlayer(
        url = request.url,
        headers = request.headers,
        overrideInternalPlayerEngine = request.overrideInternalPlayerEngine,
        allowEngineFailover = request.allowEngineFailover,
        startPaused = request.startPaused
    )
}

private inline fun PlayerRuntimeController.updateDebridWait(
    crossinline transform: (DebridWaitUiState) -> DebridWaitUiState
) {
    _uiState.update { state -> state.debridWait?.let { state.copy(debridWait = transform(it)) } ?: state }
}
