# SoundCloud Geo Relay Worker

[![Deploy to Cloudflare](https://deploy.workers.cloudflare.com/button)](https://deploy.workers.cloudflare.com/?url=https://github.com/gyj-bf/morphe-patches/tree/main/cloudflare-worker/geo-relay)

Cloudflare Worker reverse relay for the `Bypass regional restrictions` Morphe patch.
The patched SoundCloud app sends normal traffic directly to SoundCloud and only replays
requests whose response is geo-blocked through this Worker, so the Worker receives very
few requests compared with a full proxy.

## How it works

- Worker URL format: `https://<worker-host>/<target-host><original-path>?<original-query>`
  - Example: `https://soundcloud-geo-relay.example.workers.dev/api-mobile.soundcloud.com/tracks/123?client_id=...`
- Only allowlisted SoundCloud hosts are accepted (`api-mobile.soundcloud.com`, `api-v2.soundcloud.com`,
  `api.soundcloud.com`, `graph.soundcloud.com`, `*.sndcdn.com`, `*.soundcloud.cloud` by default).
- Optional shared token is checked against the `X-Morphe-Relay-Token` request header.
- Client IP headers (`CF-Connecting-IP`, `X-Forwarded-For`, `X-Real-IP`, `Forwarded`, ...) are stripped
  before the upstream fetch, so SoundCloud sees the Worker's egress IP.
- Redirects to allowlisted hosts are rewritten back through the Worker.
- `Set-Cookie` headers have their `Domain=` attribute removed so cookies stay bound to the Worker host
  and are forwarded back to SoundCloud on subsequent requests.
- `/__geo` returns compact egress geo JSON for verification, for example
  `{"country":"US","ip":"172.71.190.239","city":"Ashburn","region":"Virginia"}` (looks up
  `ipinfo.io/json` with `get.geojs.io` fallback). It requires the same token when `RELAY_TOKEN`
  is configured. Use it together with the `cf-placement` response header (`remote-IAD` when
  placement is US East).

## One-click deploy (Deploy to Cloudflare button)

Click the **Deploy to Cloudflare** badge above. Cloudflare clones this repository's
`cloudflare-worker/geo-relay` subdirectory into your own GitHub account, shows a setup page
(Worker name, required bindings), and deploys it with Workers Builds.

- The repository must be public and the Worker files must be pushed to the branch used in the badge
  URL (`main` by default). If you push to another branch or fork, update the URL inside `/tree/<branch>/...`.
- The setup page should prompt for the `RELAY_TOKEN` secret (from `.dev.vars.example`). Generate a
  value with `openssl rand -hex 32` and keep it for the in-app **Regional relay** dialog.
- If an older flow does not prompt for the secret, set it afterwards in the Cloudflare dashboard
  under the Worker's **Settings → Variables and Secrets**, or run
  `npx wrangler@latest secret put RELAY_TOKEN` from this folder.
- After deployment, verify with `curl -i -H "X-Morphe-Relay-Token: <token>" https://<worker-url>/__geo`
  as described below.

## Manual deploy (Wrangler CLI)

Requirements: a Cloudflare account (the free Workers plan is enough for light personal use) and Node.js
for `npx wrangler`.

```bash
cd cloudflare-worker/geo-relay
npx wrangler@latest login
npx wrangler@latest secret put RELAY_TOKEN     # paste a long random token, e.g. `openssl rand -hex 24`
npx wrangler@latest deploy
```

`wrangler deploy` prints the Worker URL, usually
`https://soundcloud-geo-relay.<your-subdomain>.workers.dev`. Enter that URL (and the token you set)
in the SoundCloud app: open any track's `⋮` menu → **Regional relay**, or tap the **SoundCloud relay**
Quick Settings tile.

## Verify egress location

Placement is set in `wrangler.jsonc` to `aws:us-east-1`, which runs the Worker in the Cloudflare
data center closest to US East. Verify the actual egress country after deploying:

```bash
curl -i -H "X-Morphe-Relay-Token: <token>" https://<worker-host>/__geo
```

The JSON should show `"country":"US"` (for example
`{"country":"US","ip":"172.71.190.239","city":"Ashburn","region":"Virginia"}`), and the response
headers should include `cf-placement: remote-...` showing the execution data center. Also verify a
relayed API request:

```bash
curl -i -H "X-Morphe-Relay-Token: <token>" \
  "https://<worker-host>/api-mobile.soundcloud.com/search/tracks?q=test&limit=1&client_id=<client_id>"
```

## Changing the egress region

Some tracks may be blocked in one country but available in another. Edit `placement.region` in
`wrangler.jsonc` (for example `aws:us-west-2`, `gcp:us-east4`, `azure:eastus`), run
`npx wrangler@latest deploy`, then update the Worker URL in the app if you deploy a separate Worker.
`cf-placement` shows where the Worker executed and `/__geo` shows the egress IP and country.

## Limits and notes

- Cloudflare Workers Free includes 100,000 requests per day. Because the app only replays blocked
  responses, normal browsing and playback do not consume quota unless the audio CDN itself blocks
  the requests and each HLS segment is replayed.
- Audio streaming through Workers is subject to Cloudflare's service terms; use only for personal
  access to content already available to you in the Worker's region.
- The Worker is not an open proxy: only allowlisted SoundCloud hosts are forwarded. Keep
  `RELAY_TOKEN` secret and set it in production.
- The URL protocol is a simple path-prefixed reverse relay. A normal HTTPS reverse proxy (Caddy,
  nginx on a VPS in an allowed country) can implement the same format, and the app only needs its
  base URL changed.

## Tests

The pure helper functions can be tested with Node's built-in test runner:

```bash
node --test cloudflare-worker/geo-relay/test
```
