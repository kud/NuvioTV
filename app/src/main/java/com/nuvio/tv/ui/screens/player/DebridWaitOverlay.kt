package com.nuvio.tv.ui.screens.player

import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.nuvio.tv.R
import com.nuvio.tv.ui.components.LoadingIndicator
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.delay

/**
 * Shown instead of a debrid add-on's status clip: what the debrid service is doing with the
 * release, how long the wait has lasted and when the link is looked at again. Back leaves the
 * player as usual; the screen's keys never reach the player.
 */
@Composable
internal fun DebridWaitOverlay(
    state: DebridWaitUiState,
    backdropUrl: String?,
    maxWaitMinutes: Int,
    onRetry: () -> Unit,
    onPickSource: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val waiting = state.reason == DebridPlaceholderReason.DOWNLOADING
    val retryFocusRequester = remember { FocusRequester() }
    val sourceFocusRequester = remember { FocusRequester() }
    // While the release is downloading, retrying is what the user came back for; otherwise the
    // only way forward is another source.
    val targetFocusRequester = if (waiting) retryFocusRequester else sourceFocusRequester

    var buttonsPlaced by remember { mutableStateOf(false) }
    var retryFocused by remember { mutableStateOf(false) }
    var sourceFocused by remember { mutableStateOf(false) }
    val hasOverlayFocus = retryFocused || sourceFocused

    LaunchedEffect(buttonsPlaced, waiting) {
        if (!buttonsPlaced) return@LaunchedEffect
        if (hasOverlayFocus) return@LaunchedEffect
        val focused = targetFocusRequester.requestFocusAfterFrames(frames = 0)
        if (!focused) {
            targetFocusRequester.requestFocusAfterFrames(frames = 2)
        }
    }

    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = SystemClock.elapsedRealtime()
            delay(1_000L)
        }
    }

    val backdropRequest = remember(context, backdropUrl) {
        backdropUrl?.takeIf { it.isNotBlank() }?.let { url ->
            ImageRequest.Builder(context)
                .data(url)
                .crossfade(true)
                .build()
        }
    }
    val overlayBrush = remember {
        Brush.verticalGradient(
            colorStops = arrayOf(
                0f to Color(0xB3000000),
                0.5f to Color(0xD9000000),
                1f to Color(0xF2000000)
            )
        )
    }

    val title = stringResource(
        when (state.reason) {
            DebridPlaceholderReason.DOWNLOADING -> R.string.player_debrid_wait_downloading_title
            DebridPlaceholderReason.LIMIT -> R.string.player_debrid_wait_limit_title
            DebridPlaceholderReason.ACCESS -> R.string.player_debrid_wait_access_title
            DebridPlaceholderReason.FAILED -> R.string.player_debrid_wait_failed_title
        }
    )
    val message = stringResource(
        when (state.reason) {
            DebridPlaceholderReason.DOWNLOADING -> R.string.player_debrid_wait_downloading_message
            DebridPlaceholderReason.LIMIT -> R.string.player_debrid_wait_limit_message
            DebridPlaceholderReason.ACCESS -> R.string.player_debrid_wait_access_message
            DebridPlaceholderReason.FAILED -> R.string.player_debrid_wait_failed_message
        }
    )
    val elapsed = stringResource(
        R.string.player_debrid_wait_elapsed,
        formatDebridWaitDuration(now - state.startedAtElapsedMs)
    )
    val status = when {
        !waiting -> null
        state.timedOut -> stringResource(R.string.player_debrid_wait_timed_out, maxWaitMinutes)
        state.isChecking -> stringResource(R.string.player_debrid_wait_checking)
        state.nextCheckAtElapsedMs != null -> stringResource(
            R.string.player_debrid_wait_next_check,
            formatDebridWaitDuration(state.nextCheckAtElapsedMs - now)
        )
        else -> null
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .onPreviewKeyEvent { event ->
                if (event.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                val isDirection = when (event.nativeKeyEvent.keyCode) {
                    KeyEvent.KEYCODE_DPAD_UP,
                    KeyEvent.KEYCODE_DPAD_DOWN,
                    KeyEvent.KEYCODE_DPAD_LEFT,
                    KeyEvent.KEYCODE_DPAD_RIGHT -> true
                    else -> false
                }
                if (!isDirection || hasOverlayFocus) return@onPreviewKeyEvent false
                runCatching { targetFocusRequester.requestFocus() }.isSuccess
            }
    ) {
        if (backdropRequest != null) {
            AsyncImage(
                model = backdropRequest,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopEnd
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(overlayBrush)
        )

        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .widthIn(max = 720.dp)
                .padding(horizontal = NuvioTheme.spacing.xxl)
                .focusGroup(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.lg)
        ) {
            if (waiting && !state.timedOut) {
                LoadingIndicator(modifier = Modifier.size(56.dp))
            }

            Text(
                text = title,
                style = MaterialTheme.typography.headlineMedium,
                color = Color.White,
                textAlign = TextAlign.Center
            )

            Text(
                text = message,
                style = MaterialTheme.typography.bodyLarge,
                color = Color.White.copy(alpha = 0.7f),
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            )

            Text(
                text = if (status != null) "$elapsed  ·  $status" else elapsed,
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.5f),
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(NuvioTheme.spacing.md))

            Row(
                horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.lg),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PlayerOverlayButton(
                    text = stringResource(R.string.player_debrid_wait_try_again),
                    onClick = onRetry,
                    primary = waiting,
                    modifier = Modifier
                        .focusRequester(retryFocusRequester)
                        .onPlaced { buttonsPlaced = true }
                        .onFocusChanged { retryFocused = it.isFocused }
                        .focusProperties { end = sourceFocusRequester }
                )
                PlayerOverlayButton(
                    text = stringResource(R.string.player_debrid_wait_pick_source),
                    onClick = onPickSource,
                    primary = !waiting,
                    modifier = Modifier
                        .focusRequester(sourceFocusRequester)
                        .onPlaced { buttonsPlaced = true }
                        .onFocusChanged { sourceFocused = it.isFocused }
                        .focusProperties { start = retryFocusRequester }
                )
            }
        }
    }
}

/** `m:ss`, or `h:mm:ss` past an hour; never negative. */
internal fun formatDebridWaitDuration(durationMs: Long): String {
    val totalSeconds = (durationMs.coerceAtLeast(0L) + 999L) / 1_000L
    val hours = totalSeconds / 3_600L
    val minutes = (totalSeconds % 3_600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%d:%02d".format(minutes, seconds)
    }
}
