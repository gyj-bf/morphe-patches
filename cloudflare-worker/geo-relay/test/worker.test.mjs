import test from "node:test";
import assert from "node:assert/strict";

import worker, {
  TOKEN_HEADER,
  hostAllowed,
  normalizeAllowedHosts,
  parseRelayTarget,
  rewriteLocation,
} from "../src/index.js";

const allowed = normalizeAllowedHosts(
  "api-mobile.soundcloud.com,api-v2.soundcloud.com,api.soundcloud.com,graph.soundcloud.com,sndcdn.com,soundcloud.cloud",
);
const allowedCsv = "api-mobile.soundcloud.com,api-v2.soundcloud.com,api.soundcloud.com,graph.soundcloud.com,sndcdn.com,soundcloud.cloud";

test("normalizeAllowedHosts falls back to defaults and trims entries", () => {
  assert.ok(normalizeAllowedHosts("").includes("api-mobile.soundcloud.com"));
  assert.deepEqual(normalizeAllowedHosts(" .sndcdn.com , Example.COM "), ["sndcdn.com", "example.com"]);
});

test("hostAllowed matches exact hosts and subdomains only", () => {
  assert.equal(hostAllowed("api-mobile.soundcloud.com", allowed), true);
  assert.equal(hostAllowed("va.sndcdn.com", allowed), true);
  assert.equal(hostAllowed("a.b.sndcdn.com", allowed), true);
  assert.equal(hostAllowed("license.media-streaming.soundcloud.cloud", allowed), true);
  assert.equal(hostAllowed("evilsoundcloud.com", allowed), false);
  assert.equal(hostAllowed("soundcloud.com.evil.com", allowed), false);
  assert.equal(hostAllowed("secure.soundcloud.com", allowed), false);
  assert.equal(hostAllowed("sndcdn.com", allowed), true);
  assert.equal(hostAllowed("", allowed), false);
  assert.equal(hostAllowed("bad..host.sndcdn.com", allowed), false);
});

test("parseRelayTarget extracts target host and preserves path/query", () => {
  const parsed = parseRelayTarget(
    "https://relay.workers.dev/api-mobile.soundcloud.com/tracks/123/streams/hls?client_id=a%20b&x=1",
    allowed,
  );
  assert.ok(parsed);
  assert.equal(parsed.targetHost, "api-mobile.soundcloud.com");
  assert.equal(
    parsed.targetUrl.toString(),
    "https://api-mobile.soundcloud.com/tracks/123/streams/hls?client_id=a%20b&x=1",
  );
});

test("parseRelayTarget rejects non-allowlisted hosts and malformed hosts", () => {
  assert.equal(parseRelayTarget("https://relay.workers.dev/secure.soundcloud.com/login", allowed), null);
  assert.equal(parseRelayTarget("https://relay.workers.dev/evil.com/path", allowed), null);
  assert.equal(parseRelayTarget("https://relay.workers.dev/", allowed), null);
  assert.equal(
    parseRelayTarget("https://relay.workers.dev/api-mobile.soundcloud.com", allowed)?.targetUrl.toString(),
    "https://api-mobile.soundcloud.com/",
  );
});

test("rewriteLocation rewrites allowlisted redirects only", () => {
  const target = new URL("https://api-mobile.soundcloud.com/media/x/stream/hls");
  assert.equal(
    rewriteLocation(
      "https://cf-hls-media.sndcdn.com/playlist/abc.m3u8?token=1",
      target,
      "https://relay.workers.dev",
      allowed,
    ),
    "https://relay.workers.dev/cf-hls-media.sndcdn.com/playlist/abc.m3u8?token=1",
  );
  assert.equal(
    rewriteLocation("/relative/path?q=1", target, "https://relay.workers.dev", allowed),
    "https://relay.workers.dev/api-mobile.soundcloud.com/relative/path?q=1",
  );
  assert.equal(rewriteLocation("https://secure.soundcloud.com/login", target, "https://relay.workers.dev", allowed), null);
  assert.equal(rewriteLocation(null, target, "https://relay.workers.dev", allowed), null);
});

test("worker rejects wrong relay token and non-allowlisted hosts", async () => {
  const env = { RELAY_TOKEN: "secret", ALLOWED_HOSTS: allowedCsv };
  const badToken = await worker.fetch(
    new Request("https://relay.workers.dev/api-mobile.soundcloud.com/tracks/1", {
      headers: { [TOKEN_HEADER]: "wrong" },
    }),
    env,
  );
  assert.equal(badToken.status, 403);
  assert.equal((await badToken.json()).error, "relay_token_rejected");

  const badHost = await worker.fetch(
    new Request("https://relay.workers.dev/secure.soundcloud.com/login", {
      headers: { [TOKEN_HEADER]: "secret" },
    }),
    env,
  );
  assert.equal(badHost.status, 400);
  assert.equal((await badHost.json()).error, "host_not_allowed");
});

test("worker forwards allowlisted requests without client IP or token headers", async () => {
  const originalFetch = globalThis.fetch;
  let capturedUrl = null;
  let capturedInit = null;
  globalThis.fetch = async (url, init) => {
    capturedUrl = String(url);
    capturedInit = init;
    const headers = new Headers();
    headers.set("content-type", "application/json");
    headers.append("set-cookie", "sid=abc; Domain=.soundcloud.com; Path=/; Secure");
    return new Response('{"ok":true}', { status: 200, headers });
  };
  try {
    const env = { RELAY_TOKEN: "secret", ALLOWED_HOSTS: allowedCsv };
    const response = await worker.fetch(
      new Request("https://relay.workers.dev/api-mobile.soundcloud.com/tracks/1/streams/hls?client_id=x", {
        headers: {
          [TOKEN_HEADER]: "secret",
          "CF-Connecting-IP": "1.2.3.4",
          "X-Forwarded-For": "1.2.3.4",
          "X-Real-IP": "1.2.3.4",
          "X-SoundCloud-Client-Id": "client",
          Authorization: "OAuth token",
        },
      }),
      env,
    );
    assert.equal(response.status, 200);
    assert.equal(await response.text(), '{"ok":true}');
    assert.equal(capturedUrl, "https://api-mobile.soundcloud.com/tracks/1/streams/hls?client_id=x");
    assert.equal(capturedInit.method, "GET");
    assert.equal(capturedInit.redirect, "manual");
    const headers = capturedInit.headers;
    assert.equal(headers.has(TOKEN_HEADER.toLowerCase()), false);
    assert.equal(headers.has("cf-connecting-ip"), false);
    assert.equal(headers.has("x-forwarded-for"), false);
    assert.equal(headers.has("x-real-ip"), false);
    assert.equal(headers.has("host"), false);
    assert.equal(headers.get("x-soundcloud-client-id"), "client");
    assert.equal(headers.get("authorization"), "OAuth token");
    assert.equal(headers.get("accept-encoding"), "identity");
    assert.equal(response.headers.get("set-cookie"), "sid=abc; Path=/; Secure");
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("worker rewrites upstream redirects back through the relay", async () => {
  const originalFetch = globalThis.fetch;
  globalThis.fetch = async () =>
    new Response(null, {
      status: 302,
      headers: { location: "https://cf-hls-media.sndcdn.com/playlist/abc.m3u8?token=1" },
    });
  try {
    const env = { RELAY_TOKEN: "secret", ALLOWED_HOSTS: allowedCsv };
    const response = await worker.fetch(
      new Request("https://relay.workers.dev/api-mobile.soundcloud.com/media/x/stream/hls", {
        headers: { [TOKEN_HEADER]: "secret" },
      }),
      env,
    );
    assert.equal(response.status, 302);
    assert.equal(
      response.headers.get("location"),
      "https://relay.workers.dev/cf-hls-media.sndcdn.com/playlist/abc.m3u8?token=1",
    );
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("worker forwards POST bodies (GraphQL) unchanged", async () => {
  const originalFetch = globalThis.fetch;
  let capturedUrl = null;
  let capturedInit = null;
  globalThis.fetch = async (url, init) => {
    capturedUrl = String(url);
    capturedInit = init;
    return new Response('{"data":{}}', { status: 200, headers: { "content-type": "application/json" } });
  };
  try {
    const env = { RELAY_TOKEN: "secret", ALLOWED_HOSTS: allowedCsv };
    const graphqlBody = '{"query":"query Track($urn: String!) { track(urn: $urn) { urn } }","variables":{"urn":"soundcloud:tracks:1"}}';
    const response = await worker.fetch(
      new Request("https://relay.workers.dev/graph.soundcloud.com/graphql", {
        method: "POST",
        headers: {
          [TOKEN_HEADER]: "secret",
          "content-type": "application/json",
          "x-soundcloud-client-id": "client",
        },
        body: graphqlBody,
      }),
      env,
    );
    assert.equal(response.status, 200);
    assert.equal(capturedUrl, "https://graph.soundcloud.com/graphql");
    assert.equal(capturedInit.method, "POST");
    assert.equal(new TextDecoder().decode(capturedInit.body), graphqlBody);
    assert.equal(capturedInit.headers.get("content-type"), "application/json");
    assert.equal(capturedInit.headers.has("content-length"), false);
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("worker /__geo returns compact egress geo and enforces the token", async () => {
  const originalFetch = globalThis.fetch;
  const calls = [];
  globalThis.fetch = async (url) => {
    calls.push(String(url));
    return new Response(
      JSON.stringify({
        ip: "172.71.190.239",
        city: "Ashburn",
        region: "Virginia",
        country: "US",
        org: "AS13335 Cloudflare, Inc.",
      }),
      { status: 200, headers: { "content-type": "application/json" } },
    );
  };
  try {
    const env = { RELAY_TOKEN: "secret", ALLOWED_HOSTS: allowedCsv };
    const ok = await worker.fetch(
      new Request("https://relay.workers.dev/__geo", { headers: { [TOKEN_HEADER]: "secret" } }),
      env,
    );
    assert.equal(ok.status, 200);
    assert.deepEqual(await ok.json(), {
      country: "US",
      ip: "172.71.190.239",
      city: "Ashburn",
      region: "Virginia",
    });
    assert.deepEqual(calls, ["https://ipinfo.io/json"]);

    const denied = await worker.fetch(new Request("https://relay.workers.dev/__geo"), env);
    assert.equal(denied.status, 403);
    assert.deepEqual(await denied.json(), { error: "relay_token_rejected" });
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("worker /__geo falls back to geojs and reports lookup failures compactly", async () => {
  const originalFetch = globalThis.fetch;
  try {
    globalThis.fetch = async (url) => {
      if (String(url).includes("ipinfo.io")) {
        return new Response("rate limited", { status: 429 });
      }
      return new Response(
        JSON.stringify({ country: "US", ip: "2a06:98c0:3600::103", name: "United States" }),
        { status: 200, headers: { "content-type": "application/json" } },
      );
    };
    const env = { RELAY_TOKEN: "secret", ALLOWED_HOSTS: allowedCsv };
    const ok = await worker.fetch(
      new Request("https://relay.workers.dev/__geo", { headers: { [TOKEN_HEADER]: "secret" } }),
      env,
    );
    assert.equal(ok.status, 200);
    assert.deepEqual(await ok.json(), { country: "US", ip: "2a06:98c0:3600::103" });

    globalThis.fetch = async () => new Response("upstream error", { status: 500 });
    const failed = await worker.fetch(
      new Request("https://relay.workers.dev/__geo", { headers: { [TOKEN_HEADER]: "secret" } }),
      env,
    );
    assert.equal(failed.status, 502);
    assert.deepEqual(await failed.json(), { error: "geo_lookup_failed" });
  } finally {
    globalThis.fetch = originalFetch;
  }
});
