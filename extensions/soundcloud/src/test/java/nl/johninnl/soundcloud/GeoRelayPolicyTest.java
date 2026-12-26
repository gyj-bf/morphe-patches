package nl.johninnl.soundcloud;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class GeoRelayPolicyTest {

    @Test
    public void relayHostAllowlistMatchesOnlySoundCloudHosts() {
        assertTrue(GeoRelayPolicy.isRelayHost("api-mobile.soundcloud.com"));
        assertTrue(GeoRelayPolicy.isRelayHost("API-V2.SOUNDCLOUD.COM"));
        assertTrue(GeoRelayPolicy.isRelayHost("graph.soundcloud.com"));
        assertTrue(GeoRelayPolicy.isRelayHost("va.sndcdn.com"));
        assertTrue(GeoRelayPolicy.isRelayHost("a.b.sndcdn.com"));
        assertTrue(GeoRelayPolicy.isRelayHost("license.media-streaming.soundcloud.cloud"));

        assertFalse(GeoRelayPolicy.isRelayHost("evilsoundcloud.com"));
        assertFalse(GeoRelayPolicy.isRelayHost("soundcloud.com.evil.com"));
        assertFalse(GeoRelayPolicy.isRelayHost("secure.soundcloud.com"));
        assertFalse(GeoRelayPolicy.isRelayHost("telemetry.soundcloud.com"));
        assertFalse(GeoRelayPolicy.isRelayHost("bad..host.sndcdn.com"));
        assertFalse(GeoRelayPolicy.isRelayHost(""));
        assertFalse(GeoRelayPolicy.isRelayHost(null));
    }

    @Test
    public void relayBaseValidationRequiresHttpsOrigin() {
        assertEquals("https://relay.example.workers.dev", GeoRelayPolicy.normalizeRelayBase(" https://relay.example.workers.dev/ "));
        assertEquals("https://relay.example.workers.dev", GeoRelayPolicy.normalizeRelayBase("https://relay.example.workers.dev"));
        assertEquals("https://relay.example.com:8443", GeoRelayPolicy.normalizeRelayBase("https://relay.example.com:8443/"));

        assertNull(GeoRelayPolicy.normalizeRelayBase("http://relay.example.com"));
        assertNull(GeoRelayPolicy.normalizeRelayBase("https://relay.example.com/path"));
        assertNull(GeoRelayPolicy.normalizeRelayBase("https://relay.example.com/?x=1"));
        assertNull(GeoRelayPolicy.normalizeRelayBase("https://user:pass@relay.example.com"));
        assertNull(GeoRelayPolicy.normalizeRelayBase("not a url"));
        assertNull(GeoRelayPolicy.normalizeRelayBase(""));
        assertNull(GeoRelayPolicy.normalizeRelayBase(null));
    }

    @Test
    public void buildRelayedUrlPreservesEncodedPathAndQuery() {
        String base = "https://relay.workers.dev";
        assertEquals(
                "https://relay.workers.dev/api-mobile.soundcloud.com/media/soundcloud:tracks:1/a%20b/stream/hls?client_id=x%2Fy&sig=1",
                GeoRelayPolicy.buildRelayedUrl(
                        base,
                        "https://api-mobile.soundcloud.com/media/soundcloud:tracks:1/a%20b/stream/hls?client_id=x%2Fy&sig=1"));
        assertEquals(
                "https://relay.workers.dev/va.sndcdn.com/audio/file.mp3",
                GeoRelayPolicy.buildRelayedUrl(base, "https://va.sndcdn.com/audio/file.mp3"));
        assertEquals(
                "https://relay.workers.dev/api-mobile.soundcloud.com/path?x=1",
                GeoRelayPolicy.buildRelayedUrl(base, "https://api-mobile.soundcloud.com/path?x=1#frag"));
    }

    @Test
    public void buildRelayedUrlSkipsNonRelayAndAlreadyRelayedHosts() {
        assertNull(GeoRelayPolicy.buildRelayedUrl(
                "https://relay.workers.dev",
                "https://example.com/song.mp3"));
        assertNull(GeoRelayPolicy.buildRelayedUrl(
                "https://relay.workers.dev",
                "https://relay.workers.dev/api-mobile.soundcloud.com/path"));
        assertNull(GeoRelayPolicy.buildRelayedUrl("not-a-url", "https://api-mobile.soundcloud.com/x"));
    }

    @Test
    public void geoBlockedDetectionRecognizesApiAndGraphqlMarkers() {
        assertTrue(GeoRelayPolicy.isGeoBlockedResponse(
                200,
                "application/json",
                "{\"blocked\":true,\"policy\":\"BLOCK\",\"snipped\":false}"));
        assertTrue(GeoRelayPolicy.isGeoBlockedResponse(
                200,
                "application/json",
                "{\"authorization\": {\"blocked\": true, \"policy\": \"BLOCK\"}}"));
        assertTrue(GeoRelayPolicy.isGeoBlockedResponse(
                200,
                "application/json",
                "{\"policy\":\"BLOCK\"}"));
        assertTrue(GeoRelayPolicy.isGeoBlockedResponse(
                403,
                "text/plain",
                "This track is not available in your country"));
        assertTrue(GeoRelayPolicy.isGeoBlockedResponse(451, "application/json", "{}"));
        assertTrue(GeoRelayPolicy.isGeoBlockedResponse(
                403,
                "application/json",
                "{\"error\":\"blocked in your region\"}"));
    }

    @Test
    public void geoBlockedDetectionIgnoresNormalResponses() {
        assertFalse(GeoRelayPolicy.isGeoBlockedResponse(
                200,
                "application/json",
                "{\"blocked\":false,\"policy\":\"MONETIZE\",\"snipped\":true}"));
        assertFalse(GeoRelayPolicy.isGeoBlockedResponse(
                200,
                "application/json",
                "{\"policy\":\"ALLOW\",\"blocked\":false,\"transcodings\":[]}"));
        assertFalse(GeoRelayPolicy.isGeoBlockedResponse(200, "application/json", "{\"title\":\"ok\"}"));
        assertFalse(GeoRelayPolicy.isGeoBlockedResponse(500, "text/plain", "internal error"));
        assertFalse(GeoRelayPolicy.isGeoBlockedResponse(403, "application/json", "{\"error\":\"forbidden\"}"));
        assertFalse(GeoRelayPolicy.isGeoBlockedResponse(200, "application/json", null));
    }

    @Test
    public void audioContentTypeDetectionSkipsStreamingBodies() {
        assertTrue(GeoRelayPolicy.isAudioContentType("audio/mpeg"));
        assertTrue(GeoRelayPolicy.isAudioContentType("audio/mp4"));
        assertTrue(GeoRelayPolicy.isAudioContentType("video/mp2t"));
        assertTrue(GeoRelayPolicy.isAudioContentType("application/octet-stream"));
        assertTrue(GeoRelayPolicy.isAudioContentType("application/vnd.apple.mpegurl"));
        assertTrue(GeoRelayPolicy.isAudioContentType("application/x-mpegurl"));

        assertFalse(GeoRelayPolicy.isAudioContentType("application/json"));
        assertFalse(GeoRelayPolicy.isAudioContentType("text/plain"));
        assertFalse(GeoRelayPolicy.isAudioContentType(null));
    }

    @Test
    public void streamGeoFailureCoversStreamEndpointsAndCdn() {
        assertTrue(GeoRelayPolicy.isStreamGeoFailure(403, "https://api-mobile.soundcloud.com/tracks/1/streams/hls?client_id=x"));
        assertTrue(GeoRelayPolicy.isStreamGeoFailure(404, "https://api-mobile.soundcloud.com/media/soundcloud:tracks:1/hash/stream/hls"));
        assertTrue(GeoRelayPolicy.isStreamGeoFailure(451, "https://api-v2.soundcloud.com/tracks/1/streams/https"));
        assertTrue(GeoRelayPolicy.isStreamGeoFailure(403, "https://cf-hls-media.sndcdn.com/playlist/abc.m3u8"));
        assertTrue(GeoRelayPolicy.isStreamGeoFailure(403, "https://va.sndcdn.com/audio/seg-1.m4s"));

        assertFalse(GeoRelayPolicy.isStreamGeoFailure(403, "https://graph.soundcloud.com/graphql"));
        assertFalse(GeoRelayPolicy.isStreamGeoFailure(403, "https://api-mobile.soundcloud.com/search/tracks?q=x"));
        assertFalse(GeoRelayPolicy.isStreamGeoFailure(200, "https://api-mobile.soundcloud.com/tracks/1/streams/hls"));
        assertFalse(GeoRelayPolicy.isStreamGeoFailure(403, "https://secure.soundcloud.com/login"));
        assertFalse(GeoRelayPolicy.isStreamGeoFailure(403, null));
    }

    @Test
    public void cacheKeyIgnoresQueryAndFragment() {
        assertEquals(
                "api-mobile.soundcloud.com/tracks/123/streams/hls",
                GeoRelayPolicy.cacheKeyOf("https://api-mobile.soundcloud.com/tracks/123/streams/hls?client_id=x#frag"));
        assertEquals(
                "api-mobile.soundcloud.com/",
                GeoRelayPolicy.cacheKeyOf("https://api-mobile.soundcloud.com?x=1"));
        assertNull(GeoRelayPolicy.cacheKeyOf("not-a-url"));
    }
}
