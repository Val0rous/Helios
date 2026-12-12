# Helios — Agent & Architecture Guide

## Project Guardrails
- **Never read, open, or edit `secrets.properties`.**
- Run unit tests and debug assembly after changes: `./gradlew :app:testDebugUnitTest :app:assembleDebug`.
- Deploy Cloudflare Worker changes manually from `worker/`: `npm run typecheck && npm run deploy`.

---

## Migrating ShadeMap to Self-Hosted Planetary Maps on Cloudflare R2

ShadeMap is intentionally split into **map-SDK-agnostic core engines** and **thin Mapbox adapters** so Helios can migrate off Mapbox (`android-ndk27`) to a self-hosted planetary stack (**Cloudflare R2 + PMTiles + MapLibre Native Android**) with minimal rewrite.

### 1. What Transfers Unchanged (Do NOT Rewrite)
Keep these files intact — they have zero Mapbox rendering dependencies:
- **`app/src/main/java/com/ephemeris/helios/ui/composables/maps/ShadeMapLighting.kt`**
  - Unified altitude-driven lighting keyframes (`ShadeMapLighting.evaluate`).
- **`app/src/main/java/com/ephemeris/helios/ui/composables/maps/BuildingShadow3DMesh.kt`**
  - `TerrainElevationSampler`, `PolygonTriangulator2D` (concave + courtyard holes), `BuildingMeshBuilder` (exact Web Mercator tangent metric space + pitched/diagonal roofs), and `ShadowProjectionMath` (64-bit double Mercator MVP + texel-snapped orthographic sun frustum).
- **`app/src/main/java/com/ephemeris/helios/ui/composables/maps/GlBuildingShadowRenderer.kt`**
  - Pure OpenGL ES 3.0 two-pass shadow-mapped 3D building renderer (`2048×2048` `GL_DEPTH_COMPONENT24` hardware PCF + `64×64` `GL_R8` mountain/valley shadow texture + full GL state save/restore).
- **`app/src/main/java/com/ephemeris/helios/ui/composables/maps/TerrainShadowEngine.kt`** (`TerrainShadowMath`, `DemTileDiskCache`, `TerrainShadowEngine`)
  - Curved-Earth 2×2 sun-quadrant terrain shadow solver, coarse horizon seeding, RAM/disk DEM caches, and bilinear `sampleCachedElevationMeters` / `sampleCachedTerrainShadow`.

---

### 2. Cloudflare R2 Assets & Worker Setup (`worker/`)
1. **Planet Vector Tiles (`planet.pmtiles`)**
   - Build from OSM / Overture Maps (e.g. Protomaps / Planetiler) into a single `.pmtiles` archive uploaded to an R2 bucket.
   - **Preserve building & roof attributes** in the `building` layer so `BuildingMeshBuilder` automatically renders real 3D diagonal/pitched roofs with shadows:
     - `height`, `min_height`
     - `roof:shape` (or `roof_shape`: `gabled`, `hipped`, `pyramidal`, `skillion`)
     - `roof:height` (or `roof_height`)
     - `roof:direction` (or `roof_direction`)
2. **Planet Elevation DEM Tiles (`dem.pmtiles` or `{z}/{x}/{y}.png`)**
   - Encode Copernicus GLO-30 / Mapzen DEM as **Terrarium RGB** (`(R*256 + G + B/256) - 32768`, 256×256 PNG or WebP) so `TerrainShadowMath.decodeTerrariumElevation` works without changing the decoder.
   - Upload to R2 (either raw `{z}/{x}/{y}.png` tiles or a `dem.pmtiles` archive served via Worker tile endpoint).
3. **Style JSON, Glyphs, and Sprites**
   - Host an Outdoors/Topographic MapLibre style JSON, PBF font glyphs, and sprite sheets in the same R2 bucket (or bundle the base style JSON in `app/src/main/res/raw/`).
4. **Cloudflare Worker (`worker/src/index.ts` & `worker/wrangler.jsonc`)**
   - Bind the R2 bucket in `wrangler.jsonc` (`r2_buckets`).
   - Serve tiles/PMTiles with HTTP `Range` support, immutable edge caching (`Cache-Control: public, max-age=86400`), and the existing `authorizeRequest` check (Play Integrity / App Attest) or signed edge URLs.
   - Once Mapbox is fully removed, retire `POST /v1/mapbox-token`, `MAPBOX_USERNAME`, `MAPBOX_TOKENS_WRITE_SECRET`, and `MAPBOX_TOKEN_TTL_SECONDS`.

---

### 3. Android SDK & Adapter Swap (`app/`)

1. **Dependencies (`gradle/libs.versions.toml`, `app/build.gradle.kts`, `settings.gradle.kts`)**
   - Replace `mapbox-compose` / `mapbox-core` (`com.mapbox.maps:android-ndk27`) with **MapLibre Native Android** (use the **OpenGL ES** backend so `GlBuildingShadowRenderer` works directly on the active GLES 3.0 context).
   - Remove the Mapbox Maven repository and `MAPBOX_DOWNLOADS_TOKEN` from `settings.gradle.kts` / `app/build.gradle.kts`.
   - Remove `MapboxTokenRepository.kt` (and its Koin binding) once no screen needs Mapbox tokens.

2. **Point Terrain DEM & Elevation Engines to R2**
   - **`TerrainShadowEngine.kt`**:
     - Swap `TerrainShadowEngine.DEFAULT_TERRARIUM_URL_BUILDER` to your R2 / Worker Terrarium tile URL (`https://<worker-or-cdn>/dem/{z}/{x}/{y}.png`).
     - Replace `TerrainShadowTileProvider` (which currently wraps `CanonicalTileID` / `com.mapbox.maps.Image`) with a MapLibre custom raster / tile source adapter calling the same `engine.renderShadowRgba(...)`.
   - **`app/src/main/java/com/ephemeris/helios/utils/location/MapboxElevationEngine.kt`**:
     - Replace the Mapbox `mapbox.terrain-rgb` tile fetch with your R2 Terrarium tile endpoint (or reuse `TerrainShadowEngine.sampleCachedElevationMeters`), keeping Open-Meteo as fallback.

3. **Adapt Building Footprint Parsing (`BuildingShadowEngine.kt`)**
   - Update `BuildingShadowRenderer.parseFeatures(...)` input parameter from Mapbox `QueriedSourceFeature` to MapLibre GeoJSON `Feature` (matching your R2 PMTiles `building` source-layer name and property keys: `height`, `min_height`, `roof:shape`, `roof:height`, `roof:direction`).
   - Keep `BuildingShadowMath` and `BuildingShadowRenderer` for draped ground shadows (`ImageSource` / `RasterLayer` beneath the 3D building layer), or move ground shadow reception into a terrain-mesh shader pass later if desired.

4. **Replace `MapboxBuildingShadowLayerHost.kt` with a MapLibre Custom Layer Adapter**
   - `MapboxBuildingShadowLayerHost.kt` is the **only** file tied to `com.mapbox.maps.CustomLayerHost`.
   - On MapLibre Native Android, bridge `mbgl::style::CustomLayerHost` (thin C++/JNI shim or MapLibre's Kotlin GL custom-layer hook) to call the exact same lifecycle methods on `GlBuildingShadowRenderer`:
     - `initialize()`, `render(...)`, `contextLost()`, `deinitialize()`.
   - Verify the coordinate convention of MapLibre's `CustomLayerRenderParameters` projection matrix:
     - `ShadowProjectionMath.computeMercatorModelMatrix` currently targets **world pixels** `[0, 512 * 2^zoom]` for X/Y and **meters** for Z. If your MapLibre version supplies a normalized `[0, 1]` Mercator matrix or different Z units, adjust only `computeMercatorModelMatrix`.
   - For terrain base heights (`TerrainElevationSampler`), sample your R2 `TerrainShadowEngine.sampleCachedElevationMeters(lng, lat) * terrainExaggeration` directly (or combine with MapLibre's terrain elevation API if available) so buildings never float on hillsides.
   - Keep `terrainExaggeration` in sync with MapLibre's `setTerrain` exaggeration value.

5. **Update `FullscreenShadeMap.kt`**
   - Replace `MapboxMap` / `MapEffect` with MapLibre's `MapView` Compose wrapper.
   - Preserve the exact style layer stack order:
     1. Base vector map (from R2 PMTiles) + 3D `raster-dem` terrain (from R2 Terrarium)
     2. `hillshadeLayer` (keep `hillshadeExaggeration <= 0.46`)
     3. Curved-Earth terrain cast shadows (`TerrainShadowEngine`)
     4. Ground building cast shadows (`BuildingShadowRenderer`)
     5. Keep-alive low-opacity building fill layer (ensures vector tiles decode the `building` layer at `z >= 13.5` for `querySourceFeatures`)
     6. Custom GLES 3.0 3D shadow-mapped building layer (`GlBuildingShadowRenderer`)
   - Call MapLibre's `triggerRepaint()` whenever `currentSolarPosition`, building footprints, or terrain shadow tiles update.

---

### 4. Verification Checklist After R2 Cutover
- Confirm `z >= 13.5` buildings align pixel-for-pixel with streets and ground shadows across low and high latitudes (e.g., 44°N Forlì and 69°N Tromsø).
- Confirm diagonal/pitched roofs render with sloped normals and cast/receive shadows when `roof:shape` + `roof:height` tags are present in R2 PMTiles.
- Confirm buildings inside mountain valleys darken cohesively when `TERRAIN_SHADOW_LAYER_ID` covers them.
- Confirm zero Mapbox dependencies, tokens, or Maven URLs remain in `gradle/`, `app/`, or `worker/`.
