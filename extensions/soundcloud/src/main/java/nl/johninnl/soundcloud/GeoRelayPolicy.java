package nl.johninnl.soundcloud;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class GeoRelayPolicy {

    public static final String PREFS = "morphe_geo_relay";
    public static final String KEY_ENABLED = "enabled";
    public static final String KEY_URL = "url";
    public static final String KEY_TOKEN = "token";
    public static final String TOKEN_HEADER = "X-Morphe-Relay-Token";
    public static final long MAX_PEEK_BYTES = 2_000_000L;

    private static final Set<String> ALLOWED_HOSTS = Collections.unmodifiableSet(new LinkedHashSet<>(Arrays.asList(
            "api-mobile.soundcloud.com",
            "api-v2.soundcloud.com",
            "api.soundcloud.com",
            "graph.soundcloud.com",
            "sndcdn.com",
            "soundcloud.cloud"
    )));

    private GeoRelayPolicy() {
    }

    public static Set<String> allowedHosts() {
        return ALLOWED_HOSTS;
    }

    public static boolean isRelayHost(String host) {
        if (host == null) return false;
        String h = host.trim().toLowerCase(Locale.US);
        if (h.isEmpty() || h.startsWith(".") || h.endsWith(".") || h.contains("..")) return false;
        for (String allowed : ALLOWED_HOSTS) {
            if (h.equals(allowed) || h.endsWith("." + allowed)) return true;
        }
        return false;
    }

    public static String hostOf(String url) {
        if (url == null) return null;
        String s = url.trim();
        int schemeIdx = s.indexOf("://");
        if (schemeIdx <= 0) return null;
        int start = schemeIdx + 3;
        int end = s.length();
        for (int i = start; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '/' || c == '?' || c == '#') {
                end = i;
                break;
            }
        }
        String authority = s.substring(start, end);
        int at = authority.lastIndexOf('@');
        if (at >= 0) authority = authority.substring(at + 1);
        if (authority.isEmpty() || authority.startsWith("[")) return null;
        int colon = authority.indexOf(':');
        if (colon >= 0) authority = authority.substring(0, colon);
        authority = authority.toLowerCase(Locale.US);
        return authority.isEmpty() ? null : authority;
    }

    public static String normalizeRelayBase(String url) {
        if (url == null) return null;
        String s = url.trim();
        if (s.isEmpty()) return null;
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        try {
            java.net.URI uri = new java.net.URI(s);
            if (!"https".equalsIgnoreCase(uri.getScheme())) return null;
            if (uri.getRawUserInfo() != null) return null;
            if (uri.getRawQuery() != null || uri.getRawFragment() != null) return null;
            String path = uri.getRawPath();
            if (path != null && !path.isEmpty() && !"/".equals(path)) return null;
            String host = uri.getHost();
            if (host == null || host.isEmpty()) return null;
            host = host.toLowerCase(Locale.US);
            if (host.startsWith(".") || host.endsWith(".") || host.contains("..")) return null;
            int port = uri.getPort();
            return port == -1 || port == 443 ? "https://" + host : "https://" + host + ":" + port;
        } catch (Exception e) {
            return null;
        }
    }

    public static boolean isValidRelayBase(String url) {
        return normalizeRelayBase(url) != null;
    }

    public static String buildRelayedUrl(String relayBase, String originalUrl) {
        String base = normalizeRelayBase(relayBase);
        if (base == null || originalUrl == null) return null;
        String u = originalUrl.trim();
        int schemeIdx = u.indexOf("://");
        if (schemeIdx <= 0) return null;
        String scheme = u.substring(0, schemeIdx).toLowerCase(Locale.US);
        if (!"https".equals(scheme) && !"http".equals(scheme)) return null;
        int authStart = schemeIdx + 3;
        int pathStart = u.length();
        for (int i = authStart; i < u.length(); i++) {
            char c = u.charAt(i);
            if (c == '/' || c == '?' || c == '#') {
                pathStart = i;
                break;
            }
        }
        String host = hostOf(u);
        if (host == null || !isRelayHost(host)) return null;
        String baseHost = hostOf(base);
        if (baseHost != null && host.equalsIgnoreCase(baseHost)) return null;
        int hash = u.indexOf('#', pathStart);
        if (hash >= 0) u = u.substring(0, hash);
        String rest = u.substring(pathStart);
        if (rest.isEmpty()) {
            rest = "/";
        } else if (rest.charAt(0) == '?') {
            rest = "/" + rest;
        }
        return base + "/" + host + rest;
    }

    public static boolean isAudioContentType(String contentType) {
        if (contentType == null) return false;
        String ct = contentType.toLowerCase(Locale.US);
        return ct.startsWith("audio/")
                || ct.startsWith("video/")
                || ct.contains("octet-stream")
                || ct.contains("mpegurl")
                || ct.contains("mp4")
                || ct.contains("mpeg")
                || ct.contains("ogg")
                || ct.contains("flac")
                || ct.contains("webm");
    }

    public static boolean isGeoBlockedResponse(int status, String contentType, String body) {
        if (status == 451) return true;
        if (body == null || body.isEmpty()) return false;
        boolean keyInterest = body.contains("\"blocked\"")
                || body.contains("\"policy\"")
                || body.contains("blocked")
                || body.contains("policy")
                || body.contains("BLOCK");
        if (keyInterest) {
            String compact = compactWhitespace(body);
            if (compact.contains("\"blocked\":true") || compact.contains("\"policy\":\"BLOCK\"")) {
                return true;
            }
        }
        String lower = body.toLowerCase(Locale.US);
        if (lower.contains("not available in your country")
                || lower.contains("not available in your region")
                || lower.contains("not available in your")
                || lower.contains("unavailable in your country")
                || lower.contains("unavailable in your region")
                || lower.contains("geo_blocked")
                || lower.contains("geo-blocked")
                || lower.contains("territory_block")) {
            return true;
        }
        return status == 403
                && (lower.contains("country")
                || lower.contains("region")
                || lower.contains("territory")
                || lower.contains("geoblock"));
    }

    public static boolean isStreamGeoFailure(int status, String url) {
        if (status != 403 && status != 404 && status != 451) return false;
        if (url == null) return false;
        String host = hostOf(url);
        if (host == null) return false;
        if (host.equals("sndcdn.com") || host.endsWith(".sndcdn.com")) return true;
        if (!isRelayHost(host)) return false;
        int schemeIdx = url.indexOf("://");
        int pathStart = url.length();
        for (int i = schemeIdx + 3; i < url.length(); i++) {
            char c = url.charAt(i);
            if (c == '/' || c == '?' || c == '#') {
                pathStart = i;
                break;
            }
        }
        int end = url.length();
        int q = url.indexOf('?', pathStart);
        if (q >= 0) end = q;
        String path = url.substring(pathStart, end).toLowerCase(Locale.US);
        return path.contains("/streams/")
                || path.contains("/stream/")
                || path.contains("/media/")
                || path.contains("/snippet/");
    }

    public static String cacheKeyOf(String url) {
        if (url == null) return null;
        String host = hostOf(url);
        if (host == null) return null;
        int schemeIdx = url.indexOf("://");
        int pathStart = url.length();
        for (int i = schemeIdx + 3; i < url.length(); i++) {
            char c = url.charAt(i);
            if (c == '/' || c == '?' || c == '#') {
                pathStart = i;
                break;
            }
        }
        int end = url.length();
        int hash = url.indexOf('#', pathStart);
        if (hash >= 0) end = hash;
        int q = url.indexOf('?', pathStart);
        if (q >= 0 && q < end) end = q;
        String path = url.substring(pathStart, end);
        if (path.isEmpty()) path = "/";
        return host + path;
    }

    private static String compactWhitespace(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == ' ' || c == '\t' || c == '\r' || c == '\n') continue;
            sb.append(c);
        }
        return sb.toString();
    }
}
