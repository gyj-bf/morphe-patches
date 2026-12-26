package nl.johninnl.soundcloud;

import android.content.Context;

import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;

import okhttp3.Interceptor;
import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

public final class GeoRelayInterceptor implements Interceptor {

    private static final int MAX_BLOCKED_CACHE = 192;
    private static volatile Method peekBodyMethod;

    private final Map<String, Boolean> blockedCache = new LinkedHashMap<String, Boolean>(
            MAX_BLOCKED_CACHE, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
            return size() > MAX_BLOCKED_CACHE;
        }
    };

    @Override
    public Response intercept(Chain chain) {
        Request request = chain.n();
        Context ctx = GeoRelay.appContext();
        if (ctx == null || !GeoRelay.isEnabled(ctx)) return chain.a(request);
        String base = GeoRelayPolicy.normalizeRelayBase(GeoRelay.getRelayUrl(ctx));
        if (base == null) return chain.a(request);

        String originalUrl = request.a == null ? null : request.a.toString();
        String host = GeoRelayPolicy.hostOf(originalUrl);
        if (!GeoRelayPolicy.isRelayHost(host)) return chain.a(request);
        String baseHost = GeoRelayPolicy.hostOf(base);
        if (baseHost != null && host.equalsIgnoreCase(baseHost)) return chain.a(request);

        String method = request.b;
        boolean cacheable = "GET".equalsIgnoreCase(method);
        String cacheKey = cacheable ? GeoRelayPolicy.cacheKeyOf(originalUrl) : null;
        if (cacheKey != null && isCachedBlocked(cacheKey)) {
            return proceedRelayed(chain, request, base, ctx, originalUrl);
        }

        Response direct = chain.a(request);
        try {
            int code = direct.d;
            String contentType = contentTypeOf(direct);
            if (code >= 200 && code < 300 && GeoRelayPolicy.isAudioContentType(contentType)) {
                return direct;
            }
            String snippet = peekBody(direct, GeoRelayPolicy.MAX_PEEK_BYTES);
            if (!GeoRelayPolicy.isGeoBlockedResponse(code, contentType, snippet)
                    && !GeoRelayPolicy.isStreamGeoFailure(code, originalUrl)) {
                return direct;
            }
        } catch (Throwable ignored) {
            return direct;
        }

        try {
            direct.close();
        } catch (Throwable ignored) {
        }
        if (cacheKey != null) markBlocked(cacheKey);
        return proceedRelayed(chain, request, base, ctx, originalUrl);
    }

    private static Response proceedRelayed(
            Chain chain, Request request, String base, Context ctx, String originalUrl) {
        String relayedUrl = GeoRelayPolicy.buildRelayedUrl(base, originalUrl);
        if (relayedUrl == null) return chain.a(request);
        Request.Builder builder = request.b();
        builder.h(relayedUrl);
        String token = GeoRelay.getToken(ctx);
        if (token != null && !token.isEmpty()) {
            builder.a(GeoRelayPolicy.TOKEN_HEADER, token);
        }
        return chain.a(new Request(builder));
    }

    private boolean isCachedBlocked(String key) {
        synchronized (blockedCache) {
            return blockedCache.containsKey(key);
        }
    }

    private void markBlocked(String key) {
        synchronized (blockedCache) {
            blockedCache.put(key, Boolean.TRUE);
        }
    }

    private static String contentTypeOf(Response response) {
        try {
            ResponseBody body = response.g;
            if (body == null) return null;
            MediaType type = body.contentType();
            return type == null ? null : type.toString();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String peekBody(Response response, long limit) {
        try {
            if (response == null || response.g == null) return null;
            Method method = peekBodyMethod;
            if (method == null) {
                method = Response.class.getMethod("e", long.class);
                peekBodyMethod = method;
            }
            Object peeked = method.invoke(response, limit);
            if (peeked instanceof ResponseBody) {
                return ((ResponseBody) peeked).string();
            }
        } catch (Throwable ignored) {
        }
        return null;
    }
}
