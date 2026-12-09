import { constantTimeEqual, verifyPlayIntegrityToken } from "./playIntegrity";

export interface Env {
  // Public vars (from wrangler.jsonc)
  ANDROID_PACKAGE_NAME: string;
  ALLOW_DEBUG_AUTH: string;
  MAPBOX_TOKEN_TTL_SECONDS: string;
  WEATHER_CACHE_TTL_SECONDS: string;

  // Encrypted Worker secrets (set via `wrangler secret put`)
  WEATHER_API_KEY: string;
  MAPBOX_USERNAME: string;
  MAPBOX_TOKENS_WRITE_SECRET: string;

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
  const cacheKey = new Request(`https://cache.helios.internal/v1/weather?q=${gridLat},${gridLon}`, {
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

export default {
  async fetch(request: Request, env: Env, ctx: ExecutionContext): Promise<Response> {
    const url = new URL(request.url);

    if (url.pathname === "/health" && request.method === "GET") {
      return jsonResponse({ ok: true, service: "helios-api" }, 200, {
        "Cache-Control": "no-store",
      });
    }

    if (url.pathname !== "/v1/weather" && url.pathname !== "/v1/mapbox-token") {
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

    return handleMapboxToken(request, env);
  },
} satisfies ExportedHandler<Env>;
