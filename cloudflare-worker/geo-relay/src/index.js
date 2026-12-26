const DEFAULT_ALLOWED_HOSTS = [
  "api-mobile.soundcloud.com",
  "api-v2.soundcloud.com",
  "api.soundcloud.com",
  "graph.soundcloud.com",
  "sndcdn.com",
  "soundcloud.cloud",
];

export const TOKEN_HEADER = "X-Morphe-Relay-Token";

const STRIP_REQUEST_HEADERS = new Set([
  "host",
  "cf-connecting-ip",
  "cf-connecting-ipv6",
  "cf-ipcountry",
  "cf-ray",
  "cf-visitor",
  "cf-placement",
  "x-forwarded-for",
  "x-forwarded-host",
  "x-forwarded-proto",
  "x-real-ip",
  "true-client-ip",
  "forwarded",
  "via",
  "connection",
  "keep-alive",
  "proxy-connection",
  "te",
  "trailer",
  "transfer-encoding",
  "upgrade",
  "content-length",
  "accept-encoding",
]);

const STRIP_RESPONSE_HEADERS = new Set([
  "connection",
  "keep-alive",
  "proxy-authenticate",
  "proxy-authorization",
  "te",
  "trailer",
  "transfer-encoding",
  "upgrade",
]);

const REDIRECT_STATUSES = new Set([301, 302, 303, 307, 308]);
const NULL_BODY_STATUSES = new Set([101, 204, 205, 304]);
const HOST_RE = /^[a-z0-9.-]+$/i;

export function normalizeAllowedHosts(value) {
  const raw = value && String(value).trim().length > 0 ? String(value) : DEFAULT_ALLOWED_HOSTS.join(",");
  return raw
    .split(",")
    .map((entry) => entry.trim().toLowerCase().replace(/^\.+/, "").replace(/\.+$/, ""))
    .filter(Boolean);
}

export function hostAllowed(host, allowedHosts) {
  if (!host) return false;
  const lower = String(host).toLowerCase();
  if (!HOST_RE.test(lower) || lower.startsWith(".") || lower.endsWith(".") || lower.includes("..")) {
    return false;
  }
  for (const entry of allowedHosts) {
    if (lower === entry || lower.endsWith("." + entry)) return true;
  }
  return false;
}

export function parseRelayTarget(requestUrl, allowedHosts) {
  const incoming = new URL(requestUrl);
  const pathname = incoming.pathname;
  if (!pathname.startsWith("/")) return null;
  const slashAfterHost = pathname.indexOf("/", 1);
  const hostSegment = slashAfterHost === -1 ? pathname.slice(1) : pathname.slice(1, slashAfterHost);
  const restPath = slashAfterHost === -1 ? "/" : pathname.slice(slashAfterHost);
  let targetHost;
  try {
    targetHost = decodeURIComponent(hostSegment).toLowerCase();
  } catch {
    return null;
  }
  if (!hostAllowed(targetHost, allowedHosts)) return null;
  const target = new URL(`https://${targetHost}${restPath}${incoming.search}`);
  return {
    incomingOrigin: incoming.origin,
    targetHost,
    targetUrl: target,
  };
}

export function rewriteLocation(location, targetUrl, incomingOrigin, allowedHosts) {
  if (!location) return null;
  try {
    const resolved = new URL(location, targetUrl);
    if (!hostAllowed(resolved.hostname, allowedHosts)) return null;
    return `${incomingOrigin}/${resolved.hostname}${resolved.pathname}${resolved.search}`;
  } catch {
    return null;
  }
}

function stripCookieDomain(cookie) {
  return cookie.replace(/;\s*domain=[^;]*/gi, "");
}

function buildResponseHeaders(upstreamHeaders) {
  const headers = new Headers();
  for (const [name, value] of upstreamHeaders) {
    const lower = name.toLowerCase();
    if (STRIP_RESPONSE_HEADERS.has(lower)) continue;
    if (lower === "set-cookie") continue;
    headers.append(name, value);
  }
  const cookies =
    typeof upstreamHeaders.getSetCookie === "function"
      ? upstreamHeaders.getSetCookie()
      : [];
  for (const cookie of cookies) {
    headers.append("set-cookie", stripCookieDomain(cookie));
  }
  return headers;
}

function jsonResponse(status, payload) {
  return new Response(JSON.stringify(payload), {
    status,
    headers: {
      "content-type": "application/json; charset=utf-8",
      "cache-control": "no-store",
    },
  });
}

function tokenMatches(request, env) {
  const expected = env && env.RELAY_TOKEN ? String(env.RELAY_TOKEN) : "";
  if (expected.length === 0) return true;
  const actual = request.headers.get(TOKEN_HEADER);
  return actual !== null && actual === expected;
}

async function fetchGeoJson(url) {
  try {
    const response = await fetch(url, {
      headers: {
        "User-Agent": "morphe-geo-relay-verify/1.0",
        Accept: "application/json",
        "Accept-Encoding": "identity",
      },
    });
    if (!response.ok) return null;
    return await response.json();
  } catch (error) {
    return null;
  }
}

async function lookupEgressGeo() {
  const ipinfo = await fetchGeoJson("https://ipinfo.io/json");
  if (ipinfo && typeof ipinfo.country === "string" && ipinfo.country
      && typeof ipinfo.ip === "string" && ipinfo.ip) {
    const result = { country: ipinfo.country.toUpperCase(), ip: ipinfo.ip };
    if (typeof ipinfo.city === "string" && ipinfo.city) result.city = ipinfo.city;
    if (typeof ipinfo.region === "string" && ipinfo.region) result.region = ipinfo.region;
    return result;
  }
  const geojs = await fetchGeoJson("https://get.geojs.io/v1/ip/country.json");
  if (geojs && typeof geojs.country === "string" && geojs.country) {
    const result = { country: geojs.country.toUpperCase() };
    if (typeof geojs.ip === "string" && geojs.ip) result.ip = geojs.ip;
    return result;
  }
  return null;
}

async function handleGeo(request, env) {
  if (!tokenMatches(request, env)) {
    return jsonResponse(403, { error: "relay_token_rejected" });
  }
  const geo = await lookupEgressGeo();
  if (!geo) {
    return jsonResponse(502, { error: "geo_lookup_failed" });
  }
  return jsonResponse(200, geo);
}

async function handleRelay(request, env) {
  if (!tokenMatches(request, env)) {
    return jsonResponse(403, { error: "relay_token_rejected" });
  }
  const allowedHosts = normalizeAllowedHosts(env && env.ALLOWED_HOSTS);
  const parsed = parseRelayTarget(request.url, allowedHosts);
  if (!parsed) {
    return jsonResponse(400, { error: "host_not_allowed" });
  }
  const target = parsed.targetUrl;

  const headers = new Headers();
  for (const [name, value] of request.headers) {
    const lower = name.toLowerCase();
    if (STRIP_REQUEST_HEADERS.has(lower)) continue;
    if (lower === TOKEN_HEADER.toLowerCase()) continue;
    if (lower.startsWith("cf-")) continue;
    headers.append(name, value);
  }
  headers.set("accept-encoding", "identity");

  const hasBody = request.method !== "GET" && request.method !== "HEAD";
  let requestBody;
  if (hasBody) {
    const lengthHeader = request.headers.get("content-length");
    const length = lengthHeader ? Number(lengthHeader) : 0;
    requestBody = length > 5 * 1024 * 1024 ? request.body : await request.arrayBuffer();
  }
  let upstream;
  try {
    upstream = await fetch(target.toString(), {
      method: request.method,
      headers,
      body: hasBody ? requestBody : undefined,
      redirect: "manual",
    });
  } catch (error) {
    return jsonResponse(502, { error: "upstream_fetch_failed" });
  }

  if (REDIRECT_STATUSES.has(upstream.status)) {
    const location = upstream.headers.get("location");
    const rewritten = rewriteLocation(location, target, parsed.incomingOrigin, allowedHosts);
    if (rewritten) {
      const responseHeaders = buildResponseHeaders(upstream.headers);
      responseHeaders.set("location", rewritten);
      const noBody = request.method === "HEAD" || NULL_BODY_STATUSES.has(upstream.status);
      return new Response(noBody ? null : upstream.body, {
        status: upstream.status,
        statusText: upstream.statusText,
        headers: responseHeaders,
      });
    }
  }

  const responseHeaders = buildResponseHeaders(upstream.headers);
  const noBody = request.method === "HEAD" || NULL_BODY_STATUSES.has(upstream.status);
  return new Response(noBody ? null : upstream.body, {
    status: upstream.status,
    statusText: upstream.statusText,
    headers: responseHeaders,
  });
}

export default {
  async fetch(request, env) {
    try {
      const url = new URL(request.url);
      if (url.pathname === "/__geo") {
        return await handleGeo(request, env);
      }
      return await handleRelay(request, env);
    } catch (error) {
      return jsonResponse(500, { error: "relay_internal_error" });
    }
  },
};
