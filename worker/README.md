# Helios Cloudflare Worker (`helios-api`)

Lightweight edge proxy & token minter shared by Helios Android and future iOS clients:

- `GET /health` — Public health check.
- `GET /v1/weather?lat=<lat>&lon=<lon>` — Proxies WeatherAPI.com using `WEATHER_API_KEY` (stored only in Cloudflare Secrets), merging today's observed past hours (`history.json`) with `forecast.json`, with 15-minute edge caching on a ~1.1 km coordinate grid.
- `POST /v1/mapbox-token` — Mints a 1-hour temporary Mapbox `tk.*` token scoped strictly to `styles:read`, `fonts:read`, `styles:tiles`.
- `GET /v1/street-imagery?lat=<lat>&lon=<lon>&radius=<m>` — Queries free open street imagery from **Panoramax** (no key required) and **Mapillary** (using `MAPILLARY_TOKEN` stored only in Cloudflare Secrets), prioritizing 360° equirectangular panoramas with 10-minute edge caching.

> **What is Wrangler?** `wrangler` is Cloudflare's official command-line tool for authenticating with Cloudflare (`npx wrangler login`), uploading encrypted Worker secrets (`npx wrangler secret put`), testing locally (`npx wrangler dev`), and publishing Worker code (`npx wrangler deploy` / `npm run deploy`). It is installed locally in `worker/node_modules` by `npm install`.

## First-Time Deploy

```bash
cd worker
npm install
npx wrangler login
```

Deploy first (this creates the `helios-api` Worker on Cloudflare and prints your `*.workers.dev` URL):
```bash
npm run deploy
```

Then upload your secrets one at a time directly to Cloudflare (never committed to Git):

```bash
npx wrangler secret put WEATHER_API_KEY
npx wrangler secret put MAPBOX_USERNAME
npx wrangler secret put MAPBOX_TOKENS_WRITE_SECRET
npx wrangler secret put MAPILLARY_TOKEN
npx wrangler secret put DEV_APP_SECRET
```

Tip — generate a strong random `DEV_APP_SECRET` locally:
```bash
openssl rand -hex 32
```

Add these two entries to your local `secrets.properties`:

```properties
CLOUDFLARE_WORKER_URL=https://helios-api.<your-subdomain>.workers.dev
CLOUDFLARE_DEV_APP_SECRET=<same random hex you uploaded as DEV_APP_SECRET>
```

> `CLOUDFLARE_DEV_APP_SECRET` is injected **only** into Android `debug` builds and is always empty (`""`) in `release` APKs.

## Switching to Production (Google Play Integrity)

Once `com.ephemeris.helios` is registered in Google Play Console (Internal Testing or Production):

1. Link your Google Cloud project (`Helios`) in Play Console → **App integrity** and enable **Play Integrity API** in GCP.
2. Create a Service Account in GCP with no extra IAM roles needed, download its JSON key, and upload it:
   ```bash
   npx wrangler secret put GOOGLE_PLAY_INTEGRITY_SA_JSON < service-account.json
   ```
   *(Optionally also upload your Play App Signing SHA-256 digest as `ANDROID_CERT_SHA256_DIGEST`.)*
3. Set `PLAY_CLOUD_PROJECT_NUMBER=<your_gcp_project_number>` in `secrets.properties`.
4. Set `"ALLOW_DEBUG_AUTH": "false"` in `wrangler.jsonc` and run `npm run deploy`.
