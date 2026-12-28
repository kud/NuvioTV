package com.nuvio.tv.ui.screens.player

import org.junit.Assert.assertEquals
import org.junit.Test

class DebridProbeStepTest {

    private val resolveUrl =
        "https://torrentio.strem.fun/resolve/realdebrid/KEY/0123456789abcdef0123456789abcdef01234567/null/0/Movie.mkv"

    @Test
    fun `a redirect to the downloading clip is a placeholder`() {
        assertEquals(
            DebridProbeStep.Done(DebridProbeOutcome.Placeholder(DebridPlaceholderReason.DOWNLOADING)),
            debridProbeStep(resolveUrl, 302, "https://torrentio.strem.fun/videos/downloading_v3.mp4")
        )
    }

    @Test
    fun `a relative redirect to a clip is resolved against the add-on`() {
        assertEquals(
            DebridProbeStep.Done(DebridProbeOutcome.Placeholder(DebridPlaceholderReason.LIMIT)),
            debridProbeStep(resolveUrl, 302, "/videos/limits_exceeded_v2.mp4")
        )
    }

    @Test
    fun `a redirect to another host is the debrid link and is never opened`() {
        assertEquals(
            DebridProbeStep.Done(DebridProbeOutcome.Playable),
            debridProbeStep(resolveUrl, 302, "https://download.real-debrid.com/d/ABC123/Movie.mkv")
        )
    }

    @Test
    fun `a redirect on the same host is followed`() {
        assertEquals(
            DebridProbeStep.Follow("https://torrentio.strem.fun/resolve/other"),
            debridProbeStep(resolveUrl, 307, "/resolve/other")
        )
    }

    @Test
    fun `a file served directly is playable`() {
        assertEquals(DebridProbeStep.Done(DebridProbeOutcome.Playable), debridProbeStep(resolveUrl, 200, null))
        assertEquals(DebridProbeStep.Done(DebridProbeOutcome.Playable), debridProbeStep(resolveUrl, 206, null))
    }

    @Test
    fun `errors and redirects without a location tell nothing`() {
        assertEquals(DebridProbeStep.Done(DebridProbeOutcome.Unknown), debridProbeStep(resolveUrl, 404, null))
        assertEquals(DebridProbeStep.Done(DebridProbeOutcome.Unknown), debridProbeStep(resolveUrl, 500, null))
        assertEquals(DebridProbeStep.Done(DebridProbeOutcome.Unknown), debridProbeStep(resolveUrl, 302, null))
        assertEquals(DebridProbeStep.Done(DebridProbeOutcome.Unknown), debridProbeStep(resolveUrl, 302, " "))
        assertEquals(DebridProbeStep.Done(DebridProbeOutcome.Unknown), debridProbeStep("not a url", 302, "/x"))
    }

    @Test
    fun `a hop that landed on a clip itself is a placeholder`() {
        assertEquals(
            DebridProbeStep.Done(DebridProbeOutcome.Placeholder(DebridPlaceholderReason.FAILED)),
            debridProbeStep("https://torrentio.strem.fun/videos/failed_rar_v3.mp4", 200, null)
        )
    }
}
