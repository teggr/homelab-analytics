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
export HOMELAB_PUBLIC_URL=https://<public-analytics-host>
java -jar backend/target/backend-0.1.0-SNAPSHOT.jar
```

No committed default credentials are used. If credentials are omitted, the application generates a temporary password and prints it once at startup.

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