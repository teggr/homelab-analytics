# Feature ledger

| Feature | Status | Criteria | Evidence |
|---|---|---|---|
| Maven reactor, wrapper, executable JAR | built / verified | Exactly tracker and backend modules; `./mvnw verify` succeeds | Maven package and verify |
| Plain JavaScript tracker | built / verified | Plain JS, gzip below 5 KiB, DNT and bot guards | `tracker.js` gzip 978 bytes |
| Persistent H2 site/pageview model | built / verified | File-backed H2 and single-instance persistence | Application smoke test |
| Private login, logout and CSRF | built / verified | Required environment credentials (startup fails without them), single owner, no signup, form login, mutation CSRF | `AccessControlTest` |
| Collection and login limits | built / verified | 32 KiB body, 120 requests/min/IP, 5 failed logins/15 min then 15 min throttle (configurable); forwarded headers only from trusted proxies | `ClientLimitsTest`, `AccessControlTest`, `ProxyTrustTest` |
| Public collection endpoint | built / verified | Site/origin/DNT/bot validation | Live 204 test collection |
| Pageview metric | built / verified | Every page load counts as a pageview (direct, referred, internal, reload); no visitor/session claim; no historical import | `AnalyticsServiceTest`, `PageviewMetricTest` |
| 30-day overview and domain detail | built / verified | Real aggregates and SVG chart UI | Browser smoke test |
| Referral, page, device, browser, country lists | built / verified | Database aggregates and percentage breakdown | Browser detail smoke test |
| Retention | built / verified | 366-day cutoff | `RetentionServiceTest` |
| Single-instance container deployment | built / partly verified | Dockerfile, Traefik compose, health checks, persistent H2 `/data`, AUTO_SERVER overlap/handoff verified locally; deploy4j HTTPS login verified, production overlap not verified | `docs/DEPLOYMENT.md` |
| No-cookie privacy behavior | built | No cookies, storage or raw identifiers in tracker | Tracker source |
| Documentation and operation notes | built | Build, install, privacy and backup limitations | README |
| Blocking CI and real-browser collection smoke | built / verified | PR CI runs Maven verify and a Chromium smoke against the built jar: allowed-origin collection and dashboard update, rejected origin, DNT, bot and excluded-path controls | `.github/workflows/ci.yml`, `browser-smoke/smoke.mjs` |
| Dependency review on pull requests | built / verified | PRs that add or update dependencies with known vulnerabilities fail the dependency review check (public repo, dependency graph enabled) | `.github/workflows/dependency-review.yml` |
| Versioned release and deployment | built / not yet verified in production | Maven builds a version-tagged Docker image; manual workflow pushes, deploys, tags and advances the snapshot version | `.github/workflows/release-and-deploy.yml` |
| Noscript tracking | deferred | Later Milestone 2 | Not implemented |
| Email reports | deferred | Later Milestone 3; recipient policy required | Not implemented |
