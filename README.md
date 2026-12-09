# Helios

## Getting Started

This repository includes external Git submodules (such as [GeoidHeight4J](https://github.com/Aknbb/geoidheight4j) for geoid altitude corrections).

### Clone with Submodules

To clone the repository along with its submodules:

```bash
git clone --recurse-submodules https://github.com/Val0rous/Helios.git
```

### If You Already Cloned Without Submodules

Initialize and pull the submodules from the project root:

```bash
git submodule update --init --recursive
```

### Optional Git Convenience Settings

To automatically update initialized submodules on future `git pull` / `git checkout` commands:

```bash
git config --global submodule.recurse true
```

To add a shorthand alias for recursive clones on your machine:

```bash
git config --global alias.cloner "clone --recurse-submodules"
```

### Updating Submodules

To pull the latest commit from a tracked submodule and record it in this repository:

```bash
git submodule update --remote app/src/main/java/geoidheight4j
git add app/src/main/java/geoidheight4j
git commit -m "Update geoidheight4j submodule"
```

## Cloudflare Worker (`worker/`)

Helios uses a Cloudflare Worker (`worker/`) to proxy WeatherAPI requests (stitching today's observed `history.json` hours with `forecast.json`, cached at the edge) and mint short-lived Mapbox temporary tokens.

**Wrangler** (`npx wrangler`) is Cloudflare's official CLI tool for developing, managing encrypted secrets (`wrangler secret put`), and deploying Workers to your Cloudflare account. It is installed locally as a dev dependency inside `worker/` (via `npm install`), and `npm run deploy` simply runs `wrangler deploy` under the hood.

After making any changes inside `worker/`, deploy manually from the `worker/` directory:

```bash
cd worker
npm run typecheck
npm run deploy   # runs `wrangler deploy`
```

See [`worker/README.md`](worker/README.md) for first-time setup (`npx wrangler login`), uploading Cloudflare secrets, and enabling Google Play Integrity for production.

## Local Secret Scanning (`gitleaks`)

This repository includes a `pre-commit` hook in `.githooks/pre-commit` powered by `gitleaks` (configured via `.gitleaks.toml`) to prevent secrets from being committed.

On a fresh clone, install `gitleaks` and activate the hook once:

```bash
brew install gitleaks
git config core.hooksPath .githooks
```

