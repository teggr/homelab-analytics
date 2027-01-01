# Homelab Analytics

A lightweight, self-hosted analytics application with a plain-JavaScript tracker and a Spring Boot backend.

## Build

Requires Java 25+. Docker is required to build the image. Maven tags it
`teggr/homelab-analytics:<project.version>` during the package phase.

```sh
./mvnw verify
VERSION=$(./mvnw -q -DforceStdout help:evaluate -Dexpression=project.version)
java -jar "backend/target/backend-${VERSION}.jar"
```

For tests without Docker, use `./mvnw -Ddocker.skip=true verify`.

Set environment credentials before starting:

```sh
export HOMELAB_ADMIN_USERNAME=admin
export HOMELAB_ADMIN_PASSWORD='replace-with-a-long-random-password'
export HOMELAB_DATA_DIR=/var/lib/homelab-analytics
export HOMELAB_SECURE_COOKIE=true
export HOMELAB_TRUSTED_PROXIES='<reverse proxy address regex>'
export HOMELAB_PUBLIC_URL=https://<public-analytics-host>
java -jar "backend/target/backend-${VERSION}.jar"
```

## Release and deploy

The manually triggered **Release and deploy** GitHub Actions workflow follows
Yorkshire Golf's versioning pattern: remove `-SNAPSHOT` from all Maven modules,
build and test the versioned Docker image, push it to Docker Hub, deploy that
version with deploy4j, tag the release, then commit and push the next snapshot
version. Run it on `main` after CI passes. It needs permission to push commits
and tags to `main`.

Configure GitHub Actions secrets `DOCKER_USERNAME`, `DOCKER_PASSWORD`,
`PRIVATE_KEY` (the SSH private key), `HOMELAB_ADMIN_USERNAME`,
`HOMELAB_ADMIN_PASSWORD`, and `HOMELAB_H2_PASSWORD`; set
`PRIVATE_KEY_PASSPHRASE` if needed. The deployment config must be tracked and
configured before running the workflow. See [docs/DEPLOYMENT.md](docs/DEPLOYMENT.md)
for host prerequisites, database compatibility, and rollback limitations.

The equivalent manual release commands, from the repository root, are:

```sh
./mvnw versions:set -DremoveSnapshot=true -DprocessAllModules=true -DgenerateBackupPoms=false
./mvnw clean verify
./mvnw -pl backend docker:push
deploy4j deploy --version=<release-version>
./mvnw versions:set -DnextSnapshot=true -DprocessAllModules=true -DgenerateBackupPoms=false
```

Log in to Docker Hub before pushing. For manual releases, commit and tag the
release version, then commit the next snapshot version. If deployment or the
final push fails, inspect the published image, deployed version and remote
branch/tag state before retrying.

## Access control and limits

- **One owner account.** `HOMELAB_ADMIN_USERNAME` and `HOMELAB_ADMIN_PASSWORD` are required; the application refuses to start without them. There are no default or generated credentials and no signup; everything except `/tracker.js`, `/api/collect`, `/login` and static assets requires login.
- **Collection limits** (per client IP): request body at most `HOMELAB_COLLECT_MAX_BYTES` (default 32768, 413 above); at most `HOMELAB_COLLECT_RATE_PER_MINUTE` POSTs per minute (default 120, 429 with `Retry-After` above).
- **Login throttle** (per client IP): after `HOMELAB_LOGIN_MAX_FAILURES` failed logins (default 5) within `HOMELAB_LOGIN_WINDOW_MINUTES` (default 15) the IP gets 429 for `HOMELAB_LOGIN_LOCKOUT_MINUTES` (default 15), including with the correct password. State is in memory and resets on restart.
- **Allowed origins** are not configured here: a site's canonical hostname and aliases (edited in the dashboard, no redeploy) are the approved origins for collection.

### Proxy trust

Limits and throttling key on the connecting client IP. `X-Forwarded-For`/`X-Forwarded-Proto` are honored **only** when the TCP peer matches `HOMELAB_TRUSTED_PROXIES` (a Java regex of proxy addresses, e.g. `172\.18\.0\.2` for the reverse proxy's address on the shared Docker network). The default trusts loopback only, and any forwarded header from other peers is ignored, so clients cannot spoof their IP. Behind a reverse proxy you must set `HOMELAB_TRUSTED_PROXIES` to the proxy's address or subnet; otherwise every client appears as the proxy and shares one rate limit and one login throttle. Keep port 8080 reachable only from the proxy.

Open `http://127.0.0.1:8080/login` locally or the HTTPS address of the deployment.

## Container deployment

A `Dockerfile` and `compose.yaml` (Traefik labels, persistent `/data`) are provided; see [docs/DEPLOYMENT.md](docs/DEPLOYMENT.md).

## Install the tracker

Set `HOMELAB_PUBLIC_URL` to the public origin of this deployment (for example `https://<public-analytics-host>`, no path). It is independent of each site's hostname and aliases. If it is missing or invalid, the site edit page shows an error instead of an install snippet.

Create a website in the private dashboard; its edit page shows the snippet with the site's exact public key:

```html
<script async src="${HOMELAB_PUBLIC_URL}/tracker.js"
        data-site="PUBLIC_SITE_KEY"></script>
```

Collection (`/api/collect`) accepts browser requests only from a site's canonical hostname or approved aliases (http/https origins). Preflight is answered only for origins configured on some site, non-preflight POSTs are origin-checked against the site named by the key (403 otherwise), and no wildcard CORS is sent.

The tracker sends no cookies or persistent browser identifiers and honors Do Not Track.

## Operations

- H2 file database: `${HOMELAB_DATA_DIR}/analytics`
- Retention: pageviews older than 366 days are removed nightly
- Deployment mode: persistent single-instance H2; do not point multiple instances at the same database
- Configure access logs not to record request bodies or full URLs
- Behind TLS, set `HOMELAB_SECURE_COOKIE=true`
- Country is approximate and derived from a browser timezone mapping
- The headline metric is pageviews: every actual page load (direct, referred, internal navigation, reload) counts once. It is not unique visitors or sessions
- The Referrals list covers only page loads that arrive from outside the site

## Browser verification

The server-rendered dashboard can be checked at `/login`, `/`, and `/sites/{id}`.

## CI and browser smoke

`.github/workflows/ci.yml` runs on every pull request and push to `main`: `./mvnw -B -Ddocker.skip=true verify`, then `browser-smoke/smoke.mjs`. The smoke starts the built versioned JAR on local ports with throwaway credentials and data directory, serves a local test site, and drives headless Chromium (Playwright). It verifies that an approved origin (`localhost`) collects and the dashboard count updates, and that an unconfigured origin (`127.0.0.1`, no CORS grant, POST 403), an unknown key, an excluded path, Do Not Track and bot user agents are not counted. No production credentials or external services are used. Run locally after Maven verification:

```sh
VERSION=$(./mvnw -q -DforceStdout help:evaluate -Dexpression=project.version)
cd browser-smoke && npm ci && npx playwright install --with-deps chromium
SMOKE_JAR="../backend/target/backend-${VERSION}.jar" npm test
```

Make the `Build, test and browser smoke` check required in branch protection to block merging.

`.github/workflows/dependency-review.yml` also runs on every pull request and uses GitHub's dependency review action to fail PRs that introduce dependencies with known vulnerabilities (it compares the PR's manifests against the base branch using the repository dependency graph).
