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

## Install the tracker

Create a website in the private dashboard, then install:

```html
<script async src="https://analytics.example.com/tracker.js"
        data-site="PUBLIC_SITE_KEY"></script>
```

The tracker sends no cookies or persistent browser identifiers and honors Do Not Track.

## Operations

- H2 file database: `${HOMELAB_DATA_DIR}/analytics`
- Retention: pageviews older than 366 days are removed nightly
- Deployment mode: persistent single-instance H2; do not point multiple instances at the same database
- Configure access logs not to record request bodies or full URLs
- Behind TLS, set `HOMELAB_SECURE_COOKIE=true`
- Country is approximate and derived from a browser timezone mapping
- Visitors are estimated arrival pageviews, not exact people

## Browser verification

The server-rendered dashboard can be checked at `/login`, `/`, and `/sites/{id}`.