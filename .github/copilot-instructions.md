# Copilot instructions

This is the canonical GitHub Copilot instruction file for this repository. Keep it short and update it when the build or layout changes.

## Project

Homelab Analytics is a lightweight, self-hosted, privacy-friendly web analytics app: a plain-JavaScript tracker plus a Spring Boot backend with a server-rendered dashboard. See `README.md` for operations and `docs/FEATURES.md` for the feature ledger.

## Stack and layout

- Java 21, Maven multi-module reactor (`tracker`, `backend`), Maven wrapper `./mvnw`.
- `backend/`: Spring Boot 3.5.x (web, Thymeleaf, Security, Data JPA, validation), file-backed H2. Code in `backend/src/main/java/dev/homelab/analytics`, templates and static assets in `backend/src/main/resources`.
- `tracker/`: `src/main/resources/tracker.js`, plain JS with no dependencies. The backend build copies it into its static resources.

## Build and test

- `./mvnw verify` builds both modules, runs tests and builds the version-tagged Docker image. Use `./mvnw -Ddocker.skip=true verify` without Docker.
- Run the versioned `backend/target/backend-<version>.jar` (credentials via `HOMELAB_ADMIN_USERNAME`, `HOMELAB_ADMIN_PASSWORD`, `HOMELAB_DATA_DIR`, `HOMELAB_SECURE_COOKIE`; see README).
- CI (`.github/workflows/ci.yml`, runs on pull requests and `main`): `./mvnw -B -Ddocker.skip=true verify`, then the real-browser smoke in `browser-smoke/` (Playwright + Chromium against the current versioned backend JAR). No linters are configured.
- `.github/workflows/release-and-deploy.yml` manually releases on `main`, builds and pushes a versioned image, deploys it, tags it and advances the Maven snapshot.

## Conventions

- Never commit credentials; no default credentials are used.
- Preserve the privacy behavior: the tracker sends no cookies or persistent identifiers, honors Do Not Track, and stays small (the feature ledger requires gzip below 5 KiB).
- The deployment model is a single instance on a persistent H2 file; don't assume multiple instances share the database.
- Update `README.md` and `docs/FEATURES.md` when behavior changes.
