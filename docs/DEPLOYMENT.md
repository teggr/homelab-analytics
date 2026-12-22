# Single-instance H2 deployment

Contract: exactly one application container, one file-backed H2 database in a persistent host directory, public HTTPS terminated by the existing Traefik proxy. Target host name: `analytics.rebelcraft.dev` (same VPS as Yorkshire Golf). No other database is used.

## Artifact

`Dockerfile` is a multi-stage build (`eclipse-temurin:21-jdk` runs `./mvnw package`, `eclipse-temurin:21-jre` runs the JAR as non-root uid 10001). The image holds no data or secrets; the H2 files live in `/data`.

```sh
docker build -t homelab-analytics:<version> .
```

## Configuration

`compose.yaml` fails fast when a required value is unset. Supply them via the environment or an untracked `.env`; never commit them.

| Variable | Purpose |
|---|---|
| `HOMELAB_ADMIN_USERNAME`, `HOMELAB_ADMIN_PASSWORD` | Dashboard credentials |
| `HOMELAB_DATA_HOST_DIR` | Persistent host directory mounted at `/data`; must be writable by uid 10001 |
| `TRAEFIK_NETWORK` | Existing external Docker network Traefik shares with containers |
| `TRAEFIK_ENTRYPOINT` | Traefik HTTPS entrypoint name |
| `TRAEFIK_CERTRESOLVER` | Traefik certificate resolver name |
| `HOMELAB_IMAGE` | Optional image tag (default `homelab-analytics:local`) |

The image sets `HOMELAB_DATA_DIR=/data` and `HOMELAB_SECURE_COOKIE=true`. DNS for `analytics.rebelcraft.dev` and the certificate resolver are owned outside this repository.

## Proxy

The app listens on plain HTTP 8080 and honors `X-Forwarded-*` headers (`server.forward-headers-strategy=framework`), which Traefik sets. Only Traefik should reach port 8080: the compose file publishes no host port. Do not enable access logs that record request bodies or full URLs.

## Health checks

`/actuator/health/readiness` and `/actuator/health/liveness` are public, return only `{"status":"UP"}` (no details), and include the database check. The image `HEALTHCHECK` uses readiness. No other actuator endpoint is exposed.

## Upgrades

H2 allows a single writer: a second container on the same data directory fails to start ("Database may be already in use") and exits without touching data. So:

1. Build or pull the new image.
2. `docker compose up -d` recreates the container: the old one gets a 30 s graceful stop (clean H2 close), then the new one starts on the same `/data`. Expect a brief gap; the tracker simply drops those pageviews.
3. Confirm `docker compose ps` shows `healthy`.

Overlap (starting the new container before the old one stops) is not supported for the same data directory; if it is attempted the new container exits harmlessly and the old one keeps serving. Rollback is the same procedure with the previous image tag.

Schema is managed by Hibernate `ddl-auto=update`, which only adds tables/columns/indexes. Keep future schema changes additive (new nullable or defaulted columns, no drops or renames) so the previous image still runs against the upgraded files during rollback.

## Persistence and retention

Redeploys keep the `${HOMELAB_DATA_HOST_DIR}` contents (`analytics.mv.db`). Pageviews older than 366 days are deleted nightly at 03:15 Europe/London; `RetentionServiceTest` verifies old rows are deleted and recent ones kept.

Backup and restore are out of scope here and not implemented.

## Verified locally

Image builds; container reaches `healthy`; `/actuator/env` stays protected; a second container on the same data directory exits on the H2 lock; the database file persists across container replacement. Not verified (needs owner/infra): Traefik routing, DNS and TLS for `analytics.rebelcraft.dev`, and the real VPS data directory.
