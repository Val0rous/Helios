/**
 * Google Play Integrity API server-side token decoder & verifier for Cloudflare Workers.
 *
 * Uses native Web Crypto (`crypto.subtle` RSASSA-PKCS1-v1_5 + SHA-256) with zero npm dependencies.
 * Requires the `GOOGLE_PLAY_INTEGRITY_SA_JSON` Worker secret (a Google Cloud Service Account JSON
 * from the GCP project linked to Google Play Console, with Play Integrity API enabled).
 */

interface ServiceAccountKey {
  client_email: string;
  private_key: string;
  token_uri?: string;
}

interface PlayIntegrityDecodeResponse {
  tokenPayloadExternal?: {
    requestDetails?: {
      requestPackageName?: string;
      timestampMillis?: string;
      nonce?: string;
    };
    appIntegrity?: {
      appRecognitionVerdict?: string;
      packageName?: string;
      certificateSha256Digest?: string[];
      versionCode?: string;
    };
    deviceIntegrity?: {
      deviceRecognitionVerdict?: string[];
    };
  };
}

export interface IntegrityCheckResult {
  ok: boolean;
  reason?: string;
}

const PLAY_INTEGRITY_SCOPE = "https://www.googleapis.com/auth/playintegrity";
const MAX_TOKEN_AGE_MS = 2 * 60 * 1000; // 2-minute anti-replay window

// Cached OAuth2 access token within the Worker isolate (refreshed 5 min before expiry).
let cachedAccessToken: { token: string; expiresAtMs: number } | null = null;

function base64UrlEncodeBytes(bytes: Uint8Array): string {
  let binary = "";
  for (let i = 0; i < bytes.length; i++) {
    binary += String.fromCharCode(bytes[i]);
  }
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

function base64UrlEncodeJson(obj: unknown): string {
  return base64UrlEncodeBytes(new TextEncoder().encode(JSON.stringify(obj)));
}

function pemToArrayBuffer(pem: string): ArrayBuffer {
  const b64 = pem
    .replace(/-----BEGIN PRIVATE KEY-----/g, "")
    .replace(/-----END PRIVATE KEY-----/g, "")
    .replace(/\s+/g, "");
  const raw = atob(b64);
  const bytes = new Uint8Array(raw.length);
  for (let i = 0; i < raw.length; i++) {
    bytes[i] = raw.charCodeAt(i);
  }
  return bytes.buffer;
}

export function constantTimeEqual(a: string, b: string): boolean {
  const aBytes = new TextEncoder().encode(a);
  const bBytes = new TextEncoder().encode(b);
  if (aBytes.length !== bBytes.length) {
    return false;
  }
  let diff = 0;
  for (let i = 0; i < aBytes.length; i++) {
    diff |= aBytes[i] ^ bBytes[i];
  }
  return diff === 0;
}

async function getGoogleAccessToken(saJson: string): Promise<string> {
  const nowMs = Date.now();
  if (cachedAccessToken && cachedAccessToken.expiresAtMs - 5 * 60 * 1000 > nowMs) {
    return cachedAccessToken.token;
  }

  const sa = JSON.parse(saJson) as ServiceAccountKey;
  const tokenUri = sa.token_uri || "https://oauth2.googleapis.com/token";
  const iat = Math.floor(nowMs / 1000);
  const exp = iat + 3600;

  const header = base64UrlEncodeJson({ alg: "RS256", typ: "JWT" });
  const claimSet = base64UrlEncodeJson({
    iss: sa.client_email,
    scope: PLAY_INTEGRITY_SCOPE,
    aud: tokenUri,
    iat,
    exp,
  });
  const unsignedJwt = `${header}.${claimSet}`;

  const cryptoKey = await crypto.subtle.importKey(
    "pkcs8",
    pemToArrayBuffer(sa.private_key),
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
    false,
    ["sign"],
  );

  const signature = await crypto.subtle.sign(
    "RSASSA-PKCS1-v1_5",
    cryptoKey,
    new TextEncoder().encode(unsignedJwt),
  );

  const assertion = `${unsignedJwt}.${base64UrlEncodeBytes(new Uint8Array(signature))}`;

  const tokenResp = await fetch(tokenUri, {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
      assertion,
    }),
  });

  if (!tokenResp.ok) {
    throw new Error(`Google OAuth token exchange failed (${tokenResp.status})`);
  }

  const tokenData = (await tokenResp.json()) as { access_token: string; expires_in?: number };
  cachedAccessToken = {
    token: tokenData.access_token,
    expiresAtMs: nowMs + (tokenData.expires_in ?? 3600) * 1000,
  };
  return cachedAccessToken.token;
}

export async function verifyPlayIntegrityToken(params: {
  integrityToken: string;
  expectedNonce: string;
  expectedPackageName: string;
  serviceAccountJson: string;
  expectedCertSha256Digest?: string;
}): Promise<IntegrityCheckResult> {
  const {
    integrityToken,
    expectedNonce,
    expectedPackageName,
    serviceAccountJson,
    expectedCertSha256Digest,
  } = params;

  if (!integrityToken || !expectedNonce) {
    return { ok: false, reason: "Missing Play Integrity token or nonce" };
  }

  let accessToken: string;
  try {
    accessToken = await getGoogleAccessToken(serviceAccountJson);
  } catch (err) {
    return { ok: false, reason: err instanceof Error ? err.message : "OAuth error" };
  }

  const decodeUrl = `https://playintegrity.googleapis.com/v1/${encodeURIComponent(expectedPackageName)}:decodeIntegrityToken`;
  const resp = await fetch(decodeUrl, {
    method: "POST",
    headers: {
      Authorization: `Bearer ${accessToken}`,
      "Content-Type": "application/json",
    },
    body: JSON.stringify({ integrity_token: integrityToken }),
  });

  if (!resp.ok) {
    return { ok: false, reason: `Play Integrity decode failed (${resp.status})` };
  }

  const decoded = (await resp.json()) as PlayIntegrityDecodeResponse;
  const payload = decoded.tokenPayloadExternal;
  if (!payload) {
    return { ok: false, reason: "Empty Play Integrity payload" };
  }

  const reqDetails = payload.requestDetails;
  if (reqDetails?.requestPackageName !== expectedPackageName) {
    return { ok: false, reason: "Package name mismatch" };
  }

  if (!reqDetails.nonce || !constantTimeEqual(reqDetails.nonce, expectedNonce)) {
    return { ok: false, reason: "Nonce mismatch" };
  }

  const tokenTs = Number(reqDetails.timestampMillis);
  if (!Number.isFinite(tokenTs) || Math.abs(Date.now() - tokenTs) > MAX_TOKEN_AGE_MS) {
    return { ok: false, reason: "Integrity token expired" };
  }

  const appIntegrity = payload.appIntegrity;
  if (appIntegrity?.appRecognitionVerdict !== "PLAY_RECOGNIZED") {
    return { ok: false, reason: "App not Play-recognized" };
  }

  if (expectedCertSha256Digest) {
    const digests = appIntegrity.certificateSha256Digest ?? [];
    if (!digests.includes(expectedCertSha256Digest)) {
      return { ok: false, reason: "Signing certificate mismatch" };
    }
  }

  const deviceVerdicts = payload.deviceIntegrity?.deviceRecognitionVerdict ?? [];
  if (!deviceVerdicts.includes("MEETS_DEVICE_INTEGRITY")) {
    return { ok: false, reason: "Device failed integrity check" };
  }

  return { ok: true };
}
