# Single-instance H2 deployment

Contract: one application container in steady state (two only during a brief upgrade overlap), one file-backed H2 database in a persistent host directory, and public HTTPS terminated by Traefik. The Compose deployment uses the existing external proxy; the deploy4j configuration reuses the same host and Traefik settings as Yorkshire Golf. Target host name: `analytics.rebelcraft.dev`. No other database is used.

## Artifact

`Dockerfile` is a multi-stage build (`eclipse-temurin:21-jdk` runs `./mvnw package`, `eclipse-temurin:21-jre` runs the JAR as non-root uid 10001). The image holds no data or secrets; the H2 files live in `/data`.

Maven's package phase builds `teggr/homelab-analytics:<project.version>`; the
manually triggered release workflow pushes that exact tag and passes the same
version to deploy4j. See [README.md](../README.md#release-and-deploy) for the
release steps and required GitHub Actions secrets. Docker can also build a
local image directly:

```sh
docker build -t homelab-analytics:<version> .
```

## Configuration

`compose.yaml` fails fast when a required value is unset. Supply them via the environment or an untracked `.env`; never commit them.

| Variable | Purpose |
|---|---|
| `HOMELAB_ADMIN_USERNAME`, `HOMELAB_ADMIN_PASSWORD` | Dashboard credentials |
| `HOMELAB_H2_PASSWORD` | Password for the H2 database user (required; see Upgrades) |
| `HOMELAB_DATA_HOST_DIR` | Persistent host directory mounted at `/data`; must be writable by uid 10001 |
| `TRAEFIK_NETWORK` | Existing external Docker network Traefik shares with containers |
| `TRAEFIK_ENTRYPOINT` | Traefik HTTPS entrypoint name |
| `TRAEFIK_CERTRESOLVER` | Traefik certificate resolver name |
| `HOMELAB_IMAGE` | Optional image tag (default `homelab-analytics:local`) |

The image sets `HOMELAB_DATA_DIR=/data` and `HOMELAB_SECURE_COOKIE=true`. `HOMELAB_H2_OPTIONS` (compose sets `AUTO_SERVER=TRUE`; the application default is `DB_CLOSE_ON_EXIT=FALSE`) is appended to the H2 JDBC URL; H2 rejects `AUTO_SERVER` together with `DB_CLOSE_ON_EXIT=FALSE`. DNS for `analytics.rebelcraft.dev` and the certificate resolver are owned outside this repository.

## deploy4j scaffold

`config/deploy.yml` targets the same server, root SSH account, Docker Hub registry, and deploy4j-managed Traefik/Let's Encrypt setup as `teggr/yorkshire-golf`. The analytics service has its own image, hostname, health check, and persistent data directory. DNS for `analytics.rebelcraft.dev` must point to that server, and inbound ports 80 and 443 must be available.

Copy `.deploy4j/secrets.example` to `.deploy4j/secrets` and fill in the Docker Hub credentials, SSH key path/passphrase, and application credentials. `.deploy4j/secrets` is ignored by Git. Before running `deploy4j setup`, replace `HOMELAB_TRUSTED_PROXIES` with a Java regex matching the managed Traefik container's IP, and create `/homelab-analytics` on the server with write access for container uid 10001. Traefik's ACME state is persisted at `/etc/deploy4j/letsencrypt`. This scaffold does not run setup or deploy the application.

The deploy4j labels override its generated `homelab-analytics-web` router and service rather than creating a second pair. This avoids an ambiguous service assignment and restricts the router to the analytics hostname. If the app cannot write its data directory, it will remain unhealthy, so Traefik will not activate the router or request its certificate.

## Proxy

The app listens on plain HTTP 8080 and honors `X-Forwarded-*` headers (`server.forward-headers-strategy=framework`), which Traefik sets. Only Traefik should reach port 8080: the compose file publishes no host port. Do not enable access logs that record request bodies or full URLs.

## Health checks

`/actuator/health/readiness` and `/actuator/health/liveness` are public, return only `{"status":"UP"}` (no details), and include the database check. The image `HEALTHCHECK` uses readiness. No other actuator endpoint is exposed.

## Upgrades (temporary overlap and rolling handoff)

The steady state is one container. During an upgrade two containers briefly share the same data directory using H2 `AUTO_SERVER`: the first process to open the database becomes its server (it writes `analytics.lock.db` with its container IP and port), later processes connect to it over TCP. Both containers must therefore be on a common Docker network (the Traefik network in `compose.yaml`).

Procedure (new project name per release so the old container is left untouched):

1. Build or pull the new image.
2. `docker compose -p homelab-analytics-<new> up -d` starts the new container beside the old one on the same `/data`.
3. Wait until the new container is `healthy` (readiness) and, once Traefik has picked it up, it serves traffic alongside the old one. Traefik's Docker provider skips containers whose health check is not passing (not verified here).
4. `docker compose -p homelab-analytics-<old> down` stops the old container (30 s grace). Rollback is the same procedure with the previous image.

Verified locally with two containers on one Docker network (see below): the second container starts and turns healthy while the first runs; both accept writes; stopping the first (the H2 server owner) leaves the second healthy and writing without errors or lost requests; a third container started afterwards also joins; all rows from every phase persist.

Constraints and risks:

- **First enablement needs one stop/start.** A database opened by a process without `AUTO_SERVER` is locked exclusively; the currently running image must be replaced by an `AUTO_SERVER` image with a stop/start before overlap works. Older images (without this change) cannot overlap.
- **Same H2 version in overlapping containers.** Do not overlap releases that change the H2 version (Spring Boot upgrade); use stop/start for those.
- **The H2 TCP port is open to the shared network.** Any container on the Traefik network can reach it, so `HOMELAB_H2_PASSWORD` is mandatory. A database created earlier with the empty password must be changed once, while the app is stopped (`ALTER USER SA SET PASSWORD '...'`), before enabling overlap. The password is stored only in the environment/untracked `.env`.
- **Handoff relies on H2 client reconnect.** No request failures occurred in the local test (150 collection requests during the handoff), but an in-flight request at the moment of the switch could fail; the tracker drops it.
- **Schema compatibility.** Hibernate `ddl-auto=update` only adds objects. Keep changes additive (new nullable or defaulted columns; no drops, renames or new NOT NULL columns without defaults) so the old image keeps working during overlap and rollback. Locally, adding a nullable column and a `NOT NULL DEFAULT` column under a running old container left old and new inserts working.
- **Traefik behavior not verified.** Two projects publish the same router/service labels; they should merge into one load-balanced service, but this has not been tested against the real Traefik.
- Only the brief overlap uses two containers; do not leave both running.

## Persistence and retention

Redeploys keep the `${HOMELAB_DATA_HOST_DIR}` contents (`analytics.mv.db`). Pageviews older than 366 days are deleted nightly at 03:15 Europe/London; `RetentionServiceTest` verifies old rows are deleted and recent ones kept.

Backup and restore are out of scope here and not implemented.

## Verified locally

Image builds; container reaches `healthy`; `/actuator/env` stays protected. With `AUTO_SERVER=TRUE` on a user-defined Docker network: second container joins and is healthy while the first runs; writes via both; first container stopped, second remains healthy and writes (0 failures in 150 requests during handoff); third container joins afterwards; all rows persisted; additive schema changes tolerated by old and new; the H2 port rejects a blank password when `HOMELAB_H2_PASSWORD` is set (and accepted a blank one when it was not). Without `AUTO_SERVER`, a second container exits on the H2 lock.

On 2026-12-29, the deploy4j app was healthy on the VPS, HTTP redirected to HTTPS, and the login page returned 200 with a trusted Let's Encrypt certificate. Production Traefik routing during overlap and proxy trust configuration remain unverified.
