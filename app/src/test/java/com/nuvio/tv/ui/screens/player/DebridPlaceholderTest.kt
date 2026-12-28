package com.nuvio.tv.ui.screens.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DebridPlaceholderTest {

    @Test
    fun `every torrentio clip is classified whatever its version suffix`() {
        val expected = mapOf(
            "downloading_v3" to DebridPlaceholderReason.DOWNLOADING,
            "downloading_v2" to DebridPlaceholderReason.DOWNLOADING,
            "downloading" to DebridPlaceholderReason.DOWNLOADING,
            "limits_exceeded_v2" to DebridPlaceholderReason.LIMIT,
            "failed_access_v3" to DebridPlaceholderReason.ACCESS,
            "blocked_access_v2" to DebridPlaceholderReason.ACCESS,
            "download_failed_v3" to DebridPlaceholderReason.FAILED,
            "failed_rar_v3" to DebridPlaceholderReason.FAILED,
            "failed_too_big_v2" to DebridPlaceholderReason.FAILED,
            "failed_opening_v3" to DebridPlaceholderReason.FAILED,
            "failed_unexpected_v3" to DebridPlaceholderReason.FAILED,
            "failed_infringement_v3" to DebridPlaceholderReason.FAILED,
            "failed_unavailable_v1" to DebridPlaceholderReason.FAILED
        )
        expected.forEach { (name, reason) ->
            assertEquals(name, reason, DebridPlaceholder.classify("https://torrentio.strem.fun/videos/$name.mp4"))
        }
    }

    @Test
    fun `a self-hosted torrentio and upper case paths are recognised`() {
        assertEquals(
            DebridPlaceholderReason.DOWNLOADING,
            DebridPlaceholder.classify("http://192.168.1.20:7000/videos/Downloading_V3.mp4?x=1")
        )
    }

    @Test
    fun `an unknown file under videos is left alone`() {
        assertNull(DebridPlaceholder.classify("https://torrentio.strem.fun/videos/trailer.mp4"))
        assertNull(DebridPlaceholder.classify("https://cdn.example.com/videos/Movie.2024.1080p.mp4"))
        assertNull(DebridPlaceholder.classify("https://torrentio.strem.fun/videos/downloading_v3.mkv"))
    }

    @Test
    fun `ordinary debrid links and garbage are not placeholders`() {
        assertNull(DebridPlaceholder.classify("https://download.real-debrid.com/d/ABC123/Movie.mkv"))
        assertNull(DebridPlaceholder.classify("not a url"))
        assertNull(DebridPlaceholder.classify(""))
        assertNull(DebridPlaceholder.classify(null))
    }

    @Test
    fun `mediafusion clips are classified and unknown ones count as failures`() {
        val host = "https://mediafusion.elfhosted.com/static/exceptions"
        assertEquals(DebridPlaceholderReason.DOWNLOADING, DebridPlaceholder.classify("$host/torrent_downloading.mp4"))
        assertEquals(DebridPlaceholderReason.LIMIT, DebridPlaceholder.classify("$host/daily_download_limit.mp4"))
        assertEquals(DebridPlaceholderReason.ACCESS, DebridPlaceholder.classify("$host/ip_not_allowed.mp4"))
        assertEquals(DebridPlaceholderReason.FAILED, DebridPlaceholder.classify("$host/something_new.mp4"))
    }

    @Test
    fun `stremthru clips are classified and its success clip is ignored`() {
        val host = "https://stremthru.13377001.xyz/v0/store/_/static"
        assertEquals(DebridPlaceholderReason.DOWNLOADING, DebridPlaceholder.classify("$host/downloading.mp4"))
        assertEquals(DebridPlaceholderReason.LIMIT, DebridPlaceholder.classify("$host/429.mp4"))
        assertEquals(DebridPlaceholderReason.ACCESS, DebridPlaceholder.classify("$host/401.mp4"))
        assertEquals(DebridPlaceholderReason.FAILED, DebridPlaceholder.classify("$host/no_matching_file.mp4"))
        assertNull(DebridPlaceholder.classify("$host/200.mp4"))
    }

    @Test
    fun `resolve endpoints of the known add-ons are recognised`() {
        assertTrue(
            DebridPlaceholder.isResolveEndpoint(
                "https://torrentio.strem.fun/resolve/realdebrid/KEY/0123456789abcdef0123456789abcdef01234567/null/0/Movie.mkv"
            )
        )
        assertTrue(
            DebridPlaceholder.isResolveEndpoint(
                "https://torrentio.strem.fun/resolve/alldebrid/KEY/0123456789abcdef0123456789abcdef01234567/1/2"
            )
        )
        assertTrue(
            DebridPlaceholder.isResolveEndpoint(
                "https://mediafusion.elfhosted.com/streaming_provider/SECRET/playback/realdebrid/0123abcd"
            )
        )
        assertTrue(
            DebridPlaceholder.isResolveEndpoint(
                "https://stremthru.13377001.xyz/stremio/torz/USERDATA/_/strem/0123abcd/1/Movie.mkv"
            )
        )
    }

    @Test
    fun `direct links and short paths are not resolve endpoints`() {
        assertFalse(DebridPlaceholder.isResolveEndpoint("https://download.real-debrid.com/d/ABC123/Movie.mkv"))
        assertFalse(DebridPlaceholder.isResolveEndpoint("https://example.com/resolve/a/b"))
        assertFalse(DebridPlaceholder.isResolveEndpoint("https://example.com/streaming_provider/SECRET/stream"))
        assertFalse(DebridPlaceholder.isResolveEndpoint("magnet:?xt=urn:btih:0123"))
        assertFalse(DebridPlaceholder.isResolveEndpoint(null))
    }
}
