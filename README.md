# Homelab Analytics

A lightweight, self-hosted analytics application with a plain-JavaScript tracker and a Spring Boot backend.

## Build

Requires Java 21+.

```sh
./mvnw verify
java -jar backend/target/backend-0.1.0-SNAPSHOT.jar
```

Set environment credentials before starting:

```sh
export HOMELAB_ADMIN_USERNAME=admin
export HOMELAB_ADMIN_PASSWORD='replace-with-a-long-random-password'
export HOMELAB_DATA_DIR=/var/lib/homelab-analytics
export HOMELAB_SECURE_COOKIE=true
export HOMELAB_TRUSTED_PROXIES='<reverse proxy address regex>'
export HOMELAB_PUBLIC_URL=https://<public-analytics-host>
java -jar backend/target/backend-0.1.0-SNAPSHOT.jar
```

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

`.github/workflows/ci.yml` runs on every pull request and push to `main`: `./mvnw -B verify`, then `browser-smoke/smoke.mjs`. The smoke starts the built `backend/target/backend-0.1.0-SNAPSHOT.jar` on local ports with throwaway credentials and data directory, serves a local test site, and drives headless Chromium (Playwright). It verifies that an approved origin (`localhost`) collects and the dashboard count updates, and that an unconfigured origin (`127.0.0.1`, no CORS grant, POST 403), an unknown key, an excluded path, Do Not Track and bot user agents are not counted. No production credentials or external services are used. Run locally after `./mvnw verify`:

```sh
cd browser-smoke && npm ci && npx playwright install --with-deps chromium && npm test
```

Make the `Build, test and browser smoke` check required in branch protection to block merging.
