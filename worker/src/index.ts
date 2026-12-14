import { constantTimeEqual, verifyPlayIntegrityToken } from "./playIntegrity";

export interface Env {
  // Public vars (from wrangler.jsonc)
  ANDROID_PACKAGE_NAME: string;
  ALLOW_DEBUG_AUTH: string;
  MAPBOX_TOKEN_TTL_SECONDS: string;
  WEATHER_CACHE_TTL_SECONDS: string;
  STREET_IMAGERY_CACHE_TTL_SECONDS?: string;

  // Encrypted Worker secrets (set via `wrangler secret put`)
  WEATHER_API_KEY: string;
  MAPBOX_USERNAME: string;
  MAPBOX_TOKENS_WRITE_SECRET: string;
  MAPILLARY_TOKEN?: string;

  // Optional dev secret (used ONLY when ALLOW_DEBUG_AUTH === "true")
  DEV_APP_SECRET?: string;

  // Production Play Integrity secrets (set when Helios is on Google Play Console)
  GOOGLE_PLAY_INTEGRITY_SA_JSON?: string;
  ANDROID_CERT_SHA256_DIGEST?: string;
}

const MAPBOX_PUBLIC_SCOPES = ["styles:read", "fonts:read", "styles:tiles"] as const;
const MAX_MAPBOX_TTL_SECONDS = 3600; // Mapbox hard limit for temporary tk.* tokens

function jsonResponse(
  body: unknown,
  status = 200,
  extraHeaders: Record<string, string> = {},
): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "X-Content-Type-Options": "nosniff",
      ...extraHeaders,
    },
  });
}

async function authorizeRequest(request: Request, env: Env): Promise<{ ok: boolean; status: number; error?: string }> {
  // 1. Optional debug-only auth for sideloaded local dev builds (disabled in prod via ALLOW_DEBUG_AUTH="false").
  if (env.ALLOW_DEBUG_AUTH === "true" && env.DEV_APP_SECRET) {
    const devSecret = request.headers.get("X-Helios-Dev-Secret")?.trim();
    if (devSecret && constantTimeEqual(devSecret, env.DEV_APP_SECRET)) {
      return { ok: true, status: 200 };
    }
  }

  // 2. Production platform attestation
  const platform = (request.headers.get("X-Helios-Platform") ?? "").toLowerCase();

  if (platform === "android") {
    if (!env.GOOGLE_PLAY_INTEGRITY_SA_JSON) {
      return {
        ok: false,
        status: 503,
        error: "Play Integrity verifier not configured on server yet",
      };
    }
    const integrityToken = request.headers.get("X-Helios-Integrity-Token")?.trim() ?? "";
    const nonce = request.headers.get("X-Helios-Nonce")?.trim() ?? "";
    const result = await verifyPlayIntegrityToken({
      integrityToken,
      expectedNonce: nonce,
      expectedPackageName: env.ANDROID_PACKAGE_NAME,
      serviceAccountJson: env.GOOGLE_PLAY_INTEGRITY_SA_JSON,
      expectedCertSha256Digest: env.ANDROID_CERT_SHA256_DIGEST,
    });
    if (!result.ok) {
      return { ok: false, status: 403, error: result.reason ?? "Integrity check failed" };
    }
    return { ok: true, status: 200 };
  }

  if (platform === "ios") {
    // Future iOS App Attest verification hook
    return { ok: false, status: 501, error: "iOS App Attest not enabled yet" };
  }

  return { ok: false, status: 401, error: "Unauthorized" };
}

async function handleWeather(request: Request, url: URL, env: Env, ctx: ExecutionContext): Promise<Response> {
  if (request.method !== "GET") {
    return jsonResponse({ error: "Method not allowed" }, 405, { Allow: "GET" });
  }

  const rawLat = url.searchParams.get("lat");
  const rawLon = url.searchParams.get("lon");
  const lat = rawLat !== null ? Number(rawLat) : NaN;
  const lon = rawLon !== null ? Number(rawLon) : NaN;

  if (!Number.isFinite(lat) || !Number.isFinite(lon) || lat < -90 || lat > 90 || lon < -180 || lon > 180) {
    return jsonResponse({ error: "Invalid lat/lon query parameters" }, 400);
  }

  if (!env.WEATHER_API_KEY) {
    return jsonResponse({ error: "WeatherAPI key not configured on server" }, 500);
  }

  // Round to 2 decimals (~1.1 km grid) so nearby requests share one Cloudflare edge cache entry.
  const gridLat = lat.toFixed(2);
  const gridLon = lon.toFixed(2);
  const ttlSeconds = Math.max(60, Math.min(3600, Number(env.WEATHER_CACHE_TTL_SECONDS) || 900));

  const cache = caches.default;
  const cacheKey = new Request(`${url.origin}/v1/weather?q=${gridLat},${gridLon}`, {
    method: "GET",
  });

  const cached = await cache.match(cacheKey);
  if (cached) {
    const hitHeaders = new Headers(cached.headers);
    hitHeaders.set("X-Helios-Cache", "HIT");
    return new Response(cached.body, {
      status: cached.status,
      headers: hitHeaders,
    });
  }

  const upstreamUrl =
    `https://api.weatherapi.com/v1/forecast.json` +
    `?key=${encodeURIComponent(env.WEATHER_API_KEY)}` +
    `&q=${encodeURIComponent(`${gridLat},${gridLon}`)}` +
    `&days=2&aqi=no&alerts=no`;

  const upstreamResp = await fetch(upstreamUrl, {
    method: "GET",
    headers: { Accept: "application/json" },
  });

  const bodyText = await upstreamResp.text();
  if (!upstreamResp.ok) {
    // Forward WeatherAPI error message without leaking the API key or upstream URL.
    let message = `WeatherAPI upstream error (${upstreamResp.status})`;
    try {
      const parsed = JSON.parse(bodyText) as { error?: { message?: string } };
      if (parsed.error?.message) {
        message = parsed.error.message;
      }
    } catch {
      // ignore non-JSON upstream error
    }
    return jsonResponse({ error: { message } }, upstreamResp.status, {
      "Cache-Control": "no-store",
    });
  }

  // Enrich today's elapsed hours with observed station data from WeatherAPI history.json,
  // while keeping forecast.json for the current & upcoming hours. Gracefully falls back to
  // forecast.json alone if history.json is unavailable or returns an error.
  let finalBodyText = bodyText;
  try {
    const forecastPayload = JSON.parse(bodyText) as {
      current?: { last_updated_epoch?: number };
      forecast?: {
        forecastday?: Array<{
          date?: string;
          hour?: Array<{ time?: string; time_epoch?: number; [key: string]: unknown }>;
        }>;
      };
    };

    const todayBlock = forecastPayload.forecast?.forecastday?.[0];
    const todayDate = todayBlock?.date;
    const todayHours = todayBlock?.hour;
    const currentEpoch = forecastPayload.current?.last_updated_epoch;

    // Only call history.json when today has at least one strictly elapsed hour (< now - 30m)
    const hasElapsedTodayHours =
      typeof todayDate === "string" &&
      /^\d{4}-\d{2}-\d{2}$/.test(todayDate) &&
      Array.isArray(todayHours) &&
      typeof currentEpoch === "number" &&
      todayHours.some((h) => typeof h.time_epoch === "number" && h.time_epoch < currentEpoch - 1800);

    if (hasElapsedTodayHours && todayDate && todayHours && typeof currentEpoch === "number") {
      const historyUrl =
        `https://api.weatherapi.com/v1/history.json` +
        `?key=${encodeURIComponent(env.WEATHER_API_KEY)}` +
        `&q=${encodeURIComponent(`${gridLat},${gridLon}`)}` +
        `&dt=${encodeURIComponent(todayDate)}`;

      const historyResp = await fetch(historyUrl, {
        method: "GET",
        headers: { Accept: "application/json" },
      });

      if (historyResp.ok) {
        const historyPayload = (await historyResp.json()) as {
          forecast?: {
            forecastday?: Array<{
              hour?: Array<{ time?: string; time_epoch?: number; [key: string]: unknown }>;
            }>;
          };
        };
        const historyHours = historyPayload.forecast?.forecastday?.[0]?.hour;
        if (Array.isArray(historyHours) && historyHours.length > 0) {
          const observedByTime = new Map<string, { time?: string; time_epoch?: number; [key: string]: unknown }>();
          for (const h of historyHours) {
            if (typeof h.time === "string") {
              observedByTime.set(h.time, h);
            }
          }
          let mergedAny = false;
          todayBlock.hour = todayHours.map((slot) => {
            if (
              typeof slot.time === "string" &&
              typeof slot.time_epoch === "number" &&
              slot.time_epoch < currentEpoch - 1800
            ) {
              const observed = observedByTime.get(slot.time);
              if (observed) {
                mergedAny = true;
                return observed;
              }
            }
            return slot;
          });
          if (mergedAny) {
            finalBodyText = JSON.stringify(forecastPayload);
          }
        }
      }
    }
  } catch {
    // Non-fatal: fall back cleanly to forecast.json payload
    finalBodyText = bodyText;
  }

  const response = new Response(finalBodyText, {
    status: 200,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": `public, max-age=${ttlSeconds}`,
      "X-Content-Type-Options": "nosniff",
      "X-Helios-Cache": "MISS",
    },
  });

  ctx.waitUntil(cache.put(cacheKey, response.clone()));
  return response;
}

async function handleMapboxToken(request: Request, env: Env): Promise<Response> {
  if (request.method !== "POST") {
    return jsonResponse({ error: "Method not allowed" }, 405, { Allow: "POST" });
  }

  if (!env.MAPBOX_USERNAME || !env.MAPBOX_TOKENS_WRITE_SECRET) {
    return jsonResponse({ error: "Mapbox token minter not configured on server" }, 500);
  }

  const requestedTtl = Number(env.MAPBOX_TOKEN_TTL_SECONDS) || MAX_MAPBOX_TTL_SECONDS;
  const ttlSeconds = Math.max(300, Math.min(MAX_MAPBOX_TTL_SECONDS, requestedTtl));
  const expiresAtMs = Date.now() + ttlSeconds * 1000;
  const expiresIso = new Date(expiresAtMs).toISOString();

  const mapboxUrl =
    `https://api.mapbox.com/tokens/v2/${encodeURIComponent(env.MAPBOX_USERNAME)}` +
    `?access_token=${encodeURIComponent(env.MAPBOX_TOKENS_WRITE_SECRET)}`;

  const mapboxResp = await fetch(mapboxUrl, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      Accept: "application/json",
    },
    body: JSON.stringify({
      expires: expiresIso,
      scopes: MAPBOX_PUBLIC_SCOPES,
    }),
  });

  if (!mapboxResp.ok) {
    const errText = await mapboxResp.text().catch(() => "");
    console.error("Mapbox token mint failed:", mapboxResp.status, errText);
    return jsonResponse(
      { error: `Failed to mint Mapbox temporary token (${mapboxResp.status})` },
      502,
      { "Cache-Control": "no-store" },
    );
  }

  const data = (await mapboxResp.json()) as { token?: string };
  if (!data.token) {
    return jsonResponse({ error: "Mapbox returned empty token" }, 502, {
      "Cache-Control": "no-store",
    });
  }

  return jsonResponse(
    {
      token: data.token,
      expiresAtEpochMs: expiresAtMs,
    },
    200,
    { "Cache-Control": "no-store" },
  );
}

interface StreetImageryItem {
  provider: "panoramax" | "mapillary";
  id: string;
  lat: number;
  lon: number;
  distanceMeters: number;
  headingDeg: number | null;
  isPano: boolean;
  imageUrl: string;
  thumbUrl: string | null;
  capturedAt: string | null;
  attribution: string;
}

type ImagerySourceStatus = "ok" | "empty" | "unconfigured" | "error";

function haversineMeters(lat1: number, lon1: number, lat2: number, lon2: number): number {
  const r = 6371000;
  const toRad = Math.PI / 180;
  const dLat = (lat2 - lat1) * toRad;
  const dLon = (lon2 - lon1) * toRad;
  const a =
    Math.sin(dLat / 2) * Math.sin(dLat / 2) +
    Math.cos(lat1 * toRad) * Math.cos(lat2 * toRad) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
  return 2 * r * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
}

function normalizeHeading(value: unknown): number | null {
  if (typeof value !== "number" || !Number.isFinite(value)) return null;
  return ((value % 360) + 360) % 360;
}

async function queryPanoramax(
  lat: number,
  lon: number,
  radiusMeters: number,
): Promise<{ status: ImagerySourceStatus; items: StreetImageryItem[] }> {
  const endpoint =
    `https://api.panoramax.xyz/api/search` +
    `?place_position=${encodeURIComponent(`${lon.toFixed(6)},${lat.toFixed(6)}`)}` +
    `&place_distance=0-${Math.round(radiusMeters)}` +
    `&limit=8`;

  const resp = await fetch(endpoint, {
    method: "GET",
    headers: {
      Accept: "application/geo+json, application/json",
      "User-Agent": "Helios-API/1.0 (+https://valorous.dev)",
    },
  });

  if (!resp.ok) {
    console.error("Panoramax search failed:", resp.status);
    return { status: "error", items: [] };
  }

  const payload = (await resp.json()) as {
    features?: Array<{
      id?: string;
      geometry?: { coordinates?: [number, number] };
      properties?: {
        datetime?: string;
        "view:azimuth"?: number;
        "pers:interior_orientation"?: { field_of_view?: number };
        "geovisio:image_type"?: string;
        "geovisio:producer"?: string;
      };
      assets?: {
        hd?: { href?: string };
        sd?: { href?: string };
        thumb?: { href?: string };
      };
    }>;
  };

  const features = Array.isArray(payload.features) ? payload.features : [];
  const items: StreetImageryItem[] = [];

  for (const feat of features) {
    const coords = feat.geometry?.coordinates;
    if (!Array.isArray(coords) || coords.length < 2) continue;
    const itemLon = Number(coords[0]);
    const itemLat = Number(coords[1]);
    if (!Number.isFinite(itemLat) || !Number.isFinite(itemLon)) continue;

    const imageUrl = feat.assets?.hd?.href ?? feat.assets?.sd?.href ?? "";
    if (!imageUrl) continue;

    const fov = feat.properties?.["pers:interior_orientation"]?.field_of_view;
    const isPano =
      feat.properties?.["geovisio:image_type"] === "equirectangular" ||
      (typeof fov === "number" && fov >= 300);
    const producer = feat.properties?.["geovisio:producer"]?.trim();
    const attribution = producer
      ? `© ${producer} via Panoramax`
      : "© Panoramax contributors";

    items.push({
      provider: "panoramax",
      id: String(feat.id ?? ""),
      lat: itemLat,
      lon: itemLon,
      distanceMeters: Math.round(haversineMeters(lat, lon, itemLat, itemLon) * 10) / 10,
      headingDeg: normalizeHeading(feat.properties?.["view:azimuth"]),
      isPano,
      imageUrl,
      thumbUrl: feat.assets?.thumb?.href ?? feat.assets?.sd?.href ?? null,
      capturedAt: typeof feat.properties?.datetime === "string" ? feat.properties.datetime : null,
      attribution,
    });
  }

  return { status: items.length > 0 ? "ok" : "empty", items };
}

async function queryMapillary(
  lat: number,
  lon: number,
  radiusMeters: number,
  token: string | undefined,
): Promise<{ status: ImagerySourceStatus; items: StreetImageryItem[] }> {
  if (!token || !token.trim()) {
    return { status: "unconfigured", items: [] };
  }

  // Clamp bbox strictly under Mapillary's 0.01° × 0.01° maximum query area
  const dLat = Math.min(0.0045, radiusMeters / 111_132.92);
  const cosLat = Math.max(0.1, Math.cos((lat * Math.PI) / 180));
  const dLon = Math.min(0.0045, radiusMeters / (111_132.92 * cosLat));
  const bbox = `${(lon - dLon).toFixed(6)},${(lat - dLat).toFixed(6)},${(lon + dLon).toFixed(6)},${(lat + dLat).toFixed(6)}`;

  const endpoint =
    `https://graph.mapillary.com/images` +
    `?fields=id,is_pano,computed_compass_angle,compass_angle,computed_geometry,captured_at,thumb_2048_url,thumb_1024_url` +
    `&bbox=${encodeURIComponent(bbox)}` +
    `&limit=12`;

  const resp = await fetch(endpoint, {
    method: "GET",
    headers: {
      Accept: "application/json",
      Authorization: `OAuth ${token.trim()}`,
    },
  });

  if (!resp.ok) {
    console.error("Mapillary search failed:", resp.status);
    return { status: "error", items: [] };
  }

  const payload = (await resp.json()) as {
    data?: Array<{
      id?: string;
      is_pano?: boolean;
      computed_compass_angle?: number;
      compass_angle?: number;
      computed_geometry?: { coordinates?: [number, number] };
      captured_at?: number;
      thumb_2048_url?: string;
      thumb_1024_url?: string;
    }>;
  };

  const rows = Array.isArray(payload.data) ? payload.data : [];
  const items: StreetImageryItem[] = [];

  for (const row of rows) {
    const coords = row.computed_geometry?.coordinates;
    if (!Array.isArray(coords) || coords.length < 2) continue;
    const itemLon = Number(coords[0]);
    const itemLat = Number(coords[1]);
    if (!Number.isFinite(itemLat) || !Number.isFinite(itemLon)) continue;

    const imageUrl = row.thumb_2048_url ?? row.thumb_1024_url ?? "";
    if (!imageUrl) continue;

    const dist = haversineMeters(lat, lon, itemLat, itemLon);
    if (dist > radiusMeters * 1.35) continue;

    items.push({
      provider: "mapillary",
      id: String(row.id ?? ""),
      lat: itemLat,
      lon: itemLon,
      distanceMeters: Math.round(dist * 10) / 10,
      headingDeg: normalizeHeading(row.computed_compass_angle ?? row.compass_angle),
      isPano: Boolean(row.is_pano),
      imageUrl,
      thumbUrl: row.thumb_1024_url ?? row.thumb_2048_url ?? null,
      capturedAt:
        typeof row.captured_at === "number" && Number.isFinite(row.captured_at)
          ? new Date(row.captured_at).toISOString()
          : null,
      attribution: "© Mapillary contributors (CC-BY-SA)",
    });
  }

  return { status: items.length > 0 ? "ok" : "empty", items };
}

function preferredAutoProviderForLocation(lat: number, lon: number): "panoramax" | "mapillary" {
  // Panoramax has dense IGN + OSM 360° coverage across France, Benelux, Switzerland & French DOMs
  const inFranceCore = lat >= 41.3 && lat <= 51.5 && lon >= -5.5 && lon <= 10.5;
  const inFrenchAntilles = lat >= 14.3 && lat <= 16.6 && lon >= -61.9 && lon <= -60.7;
  const inReunion = lat >= -21.5 && lat <= -20.8 && lon >= 55.1 && lon <= 55.9;
  const inMayotte = lat >= -13.1 && lat <= -12.6 && lon >= 44.9 && lon <= 45.4;
  const inFrenchGuiana = lat >= 2.0 && lat <= 5.9 && lon >= -54.7 && lon <= -51.5;

  if (inFranceCore || inFrenchAntilles || inReunion || inMayotte || inFrenchGuiana) {
    return "panoramax";
  }
  return "mapillary";
}

function compareStreetCandidates(
  a: StreetImageryItem,
  b: StreetImageryItem,
  preferredProvider: "panoramax" | "mapillary",
): number {
  // 1. Always prefer 360° equirectangular panoramas over flat directional frames
  if (a.isPano !== b.isPano) return a.isPano ? -1 : 1;
  // 2. Within 35m distance tolerance, prefer the regionally strongest provider for Auto mode
  if (a.provider !== b.provider && Math.abs(a.distanceMeters - b.distanceMeters) <= 35) {
    if (a.provider === preferredProvider) return -1;
    if (b.provider === preferredProvider) return 1;
  }
  // 3. Otherwise pick the closest capture
  if (a.distanceMeters !== b.distanceMeters) {
    return a.distanceMeters - b.distanceMeters;
  }
  if (a.provider !== b.provider) {
    return a.provider === preferredProvider ? -1 : 1;
  }
  return 0;
}

async function handleStreetImagery(
  request: Request,
  url: URL,
  env: Env,
  ctx: ExecutionContext,
): Promise<Response> {
  if (request.method !== "GET") {
    return jsonResponse({ error: "Method not allowed" }, 405, { Allow: "GET" });
  }

  const rawLat = url.searchParams.get("lat");
  const rawLon = url.searchParams.get("lon");
  const rawRadius = url.searchParams.get("radius");
  const lat = rawLat !== null ? Number(rawLat) : NaN;
  const lon = rawLon !== null ? Number(rawLon) : NaN;
  const radius = Math.max(25, Math.min(500, rawRadius !== null && Number.isFinite(Number(rawRadius)) ? Number(rawRadius) : 150));

  if (!Number.isFinite(lat) || !Number.isFinite(lon) || lat < -90 || lat > 90 || lon < -180 || lon > 180) {
    return jsonResponse({ error: "Invalid lat/lon query parameters" }, 400);
  }

  // Round to 4 decimals (~11 m) for short edge caching while keeping signed CDN URLs fresh
  const gridLat = lat.toFixed(4);
  const gridLon = lon.toFixed(4);
  const roundedRadius = Math.round(radius / 25) * 25;
  const ttlSeconds = Math.max(60, Math.min(900, Number(env.STREET_IMAGERY_CACHE_TTL_SECONDS) || 600));

  const cache = caches.default;
  const cacheKey = new Request(
    `${url.origin}/v1/street-imagery?v=2&q=${gridLat},${gridLon}&r=${roundedRadius}`,
    { method: "GET" },
  );

  const cached = await cache.match(cacheKey);
  if (cached) {
    const hitHeaders = new Headers(cached.headers);
    hitHeaders.set("X-Helios-Cache", "HIT");
    return new Response(cached.body, {
      status: cached.status,
      headers: hitHeaders,
    });
  }

  const [panoramaxSettled, mapillarySettled] = await Promise.allSettled([
    queryPanoramax(lat, lon, roundedRadius),
    queryMapillary(lat, lon, roundedRadius, env.MAPILLARY_TOKEN),
  ]);

  const panoramaxResult =
    panoramaxSettled.status === "fulfilled"
      ? panoramaxSettled.value
      : { status: "error" as ImagerySourceStatus, items: [] };
  const mapillaryResult =
    mapillarySettled.status === "fulfilled"
      ? mapillarySettled.value
      : { status: "error" as ImagerySourceStatus, items: [] };

  const preferredProvider = preferredAutoProviderForLocation(lat, lon);
  const perProviderSort = (a: StreetImageryItem, b: StreetImageryItem): number => {
    if (a.isPano !== b.isPano) return a.isPano ? -1 : 1;
    return a.distanceMeters - b.distanceMeters;
  };

  // Preserve top 6 candidates per provider so users can always switch between Panoramax & Mapillary
  const topPanoramax = [...panoramaxResult.items].sort(perProviderSort).slice(0, 6);
  const topMapillary = [...mapillaryResult.items].sort(perProviderSort).slice(0, 6);
  const topCandidates = [...topPanoramax, ...topMapillary].sort((a, b) =>
    compareStreetCandidates(a, b, preferredProvider),
  );

  const body = {
    best: topCandidates[0] ?? null,
    candidates: topCandidates,
    sources: {
      panoramax: panoramaxResult.status,
      mapillary: mapillaryResult.status,
    },
  };

  const response = jsonResponse(body, 200, {
    "Cache-Control": `public, max-age=${ttlSeconds}`,
    "X-Helios-Cache": "MISS",
  });

  // Only cache when at least one upstream succeeded (avoid caching transient outages)
  if (panoramaxResult.status !== "error" || mapillaryResult.status !== "error") {
    ctx.waitUntil(cache.put(cacheKey, response.clone()));
  }
  return response;
}

export default {
  async fetch(request: Request, env: Env, ctx: ExecutionContext): Promise<Response> {
    const url = new URL(request.url);

    if (url.pathname === "/health" && request.method === "GET") {
      return jsonResponse({ ok: true, service: "helios-api" }, 200, {
        "Cache-Control": "no-store",
      });
    }

    if (
      url.pathname !== "/v1/weather" &&
      url.pathname !== "/v1/mapbox-token" &&
      url.pathname !== "/v1/street-imagery"
    ) {
      return jsonResponse({ error: "Not found" }, 404);
    }

    const auth = await authorizeRequest(request, env);
    if (!auth.ok) {
      return jsonResponse({ error: auth.error ?? "Unauthorized" }, auth.status, {
        "Cache-Control": "no-store",
      });
    }

    if (url.pathname === "/v1/weather") {
      return handleWeather(request, url, env, ctx);
    }

    if (url.pathname === "/v1/street-imagery") {
      return handleStreetImagery(request, url, env, ctx);
    }

    return handleMapboxToken(request, env);
  },
} satisfies ExportedHandler<Env>;
