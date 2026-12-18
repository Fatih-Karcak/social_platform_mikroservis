# Engineering report: production hardening

Scope: the work on branch `claude/ecstatic-mccarthy-li3v4h` after PR #1's first commit (24cbb99). That covers commits d649086, 71ec7c1, 12074e1 and 6b056eb, and this report. Everything below was **executed** in this environment unless it is marked otherwise.

## 1. Verification evidence (what was actually run)

| Check | Result |
|---|---|
| `mvn -B clean verify` (full reactor, unit + Testcontainers IT against real PostgreSQL 17, MongoDB 8, Redis 7.4, Kafka 4, MinIO) | **BUILD SUCCESS: 97 tests, 0 failures** after the Spring Boot 4.0.11 / Cloud 2025.1.6 upgrade; plus 2 new gateway tests (api-gateway: 9 / 9) |
| Frontend `tsc`, `eslint`, `vitest` | clean / clean / **39 passed** |
| Playwright E2E + axe (WCAG 2.1 AA) against the full compose stack | **12 / 12 passed** (chromium plus a Pixel 7 smoke run) |
| k6 HTTP mix, 40 VUs, 60 s | 4,832 requests, **0 errors**, p95 18.1 ms, p99 128.9 ms |
| k6 chat, 50 pairs (100 WebSockets) | 5,900 sent = 5,900 received, **0 duplicates**, p95 76 ms, p99 113 ms |
| Outbox / consumer lag after load | 0 unpublished rows, 0 lag |
| `backup.sh` → `verify-backup.sh` | every table and collection count matched the manifest (20 entries) |
| `restore.sh --yes` on a disposable stack | data written after the backup was removed, a deleted MinIO object came back, counts matched the manifest, all services healthy afterwards |
| Production Dockerfile, all 7 Java images (seeded from a local Maven repository, see below) | built; images run healthy as the non-root `app` user |
| Playwright E2E on the production-built images (after all fixes below) | **12 / 12** in 4 consecutive runs, plus a run right after recreating the gateway. Earlier intermittent a11y failures were a real bug (A1), now fixed and covered |
| Gateway redeploy with a new IP | old nginx config: **502** until web restarts; fixed config: **201** (both measured) |
| gitleaks over the full git history | no leaks |
| Trivy config scan (Dockerfiles, compose) | 1 HIGH (DS002, web image USER) → fixed → **0** |
| `npm audit` (all deps) | 0 vulnerabilities |
| Trivy scans in GitHub CI | Dependency scan: 2 HIGH (pgjdbc, minio-java). Image scan: 4 CRITICAL in the gateway (Netty, Bouncy Castle, Spring Framework ×2). All fixed by upgrades (S8, S10); the CRITICAL fix still needs a green CI run to confirm |

## 2. Security findings and their regression tests

| # | Finding | Severity | Fix | Regression test |
|---|---|---|---|---|
| S1 | Any authenticated STOMP client could SEND directly to broker destinations (`/user/{id}/queue/...`, `/topic/...`), which allowed **forged messages and notifications to be injected into other users' sessions**. Confirmed by code reading; the old images were not exploited live. | High | `StompAuthChannelInterceptor`: SEND only to `/app/**` (notification-service: none at all), SUBSCRIBE only to `/user/queue/**` | `ChatWebSocketIT.cannotInjectFramesIntoAnotherUsersQueue`, `cannotSubscribeToAnotherUsersQueueOrBroadcastTopics`, `NotificationFlowIT` |
| S2 | An already-open WebSocket kept receiving private messages after token expiry or `logout-all` | Medium | Outbound channel guard closes the session with `SESSION_EXPIRED` on the next push. The revocation check is throttled to once per 15 s per session. | `ChatWebSocketIT.listeningSessionIsClosedAfterLogoutAll` (verified to **fail** with the guard removed), 3 unit tests |
| S3 | A single HS256 secret was shared by every service, so any service could mint tokens | Medium | ES256: the private key lives only in user-service; others verify with public keys; `kid` rotation | `JwtVerifierTest` (10) |
| S4 | Access tokens survived `logout-all` and refresh-token reuse until expiry | Medium | Redis `revoked-before` watermark checked by every service | `UserServiceIT` refresh reuse and logout-all |
| S5 | Events published fire-and-forget after commit could be lost on a crash | Medium (integrity) | Transactional outbox in all producers | `UserServiceIT`, `FeedServiceIT`, `MessagingServiceIT.relayPublishes…` |
| S6 | A poison Kafka record blocked its partition forever | Medium (availability) | Exponential backoff → `<topic>.DLT` | `NotificationFlowIT`, `FeedServiceIT` poison tests |
| S7 | Web image did not declare a non-root USER (the base was already uid 101) | Low | `USER 101` | Trivy config in CI |
| S8 | Vulnerable dependencies: pgjdbc SCRAM-SHA-256-PLUS downgrade (MITM), minio-java XML tag value substitution | High | pgjdbc 42.7.12, minio 8.6.0 | Trivy fs scan gates CI |
| S9 | nginx resolved the gateway once at startup, so every gateway redeploy gave 502s until web restarted | Medium (availability) | `resolver` + `resolve` upstream (nginx ≥ 1.27.3) | Measured manually (above); not automated |
| S10 | 4 CRITICAL CVEs in the gateway image: Netty SNI routing bypass (CVE-2026-75595), Bouncy Castle name-constraints bypass (CVE-2026-8763), Spring WebFlux SSE stream corruption and header-predicate bypass (CVE-2026-47890/47892) | Critical | Spring Boot 4.0.7 → 4.0.11, Spring Cloud 2025.1.2 → 2025.1.6 (Netty 4.2.22, BC 1.85.2, Spring 7.0.12, pgjdbc 42.7.15) | Trivy image scan gates CI |
| S11 | After the upgrade, the gateway's new WebSocket origin check rejected every real-time connection (403) behind nginx, because Host ≠ Origin. Setting no allowlist is not safe either: the check exists to stop cross-site WebSocket hijacking | High (availability) | `spring.cloud.gateway.server.webflux.websocket.allowed-origins` = the CORS origin list | `WebSocketOriginPolicyTest`: allowed origin passes, foreign origin gets 403; verified to **fail** without the setting |
| S12 | Web image CVEs. On nginx 1.27 (Alpine 3.21): 3 CRITICAL (brotli, OpenSSL). The newest official nginx 1.30 image still had 5 CRITICAL (brotli, plus nginx CVE-2026-113425/121810/123007/123633, fixed in 1.30.7), because the patched versions existed only in Alpine's repository | Critical | Web image built on `alpine:3.24` with Alpine's nginx package plus `apk upgrade`, so OS and nginx patches are current at every build; still non-root (`nginx` user). Mainline 1.31.7 was rejected: it passes Trivy only on version number and was built the same day as 1.30.6, so it most likely lacks the fixes | Trivy image scan in CI. The config layout was tested here non-root (12/12 E2E). The Alpine package build itself can only run in CI, since the Alpine repository is blocked here |
| A1 | Accessibility: a message bubble in the "sending…" state was rendered at 60 % opacity, so its text failed WCAG AA contrast. It showed up only when the server echo was slow, so the a11y test failed intermittently | Medium (a11y) | Pending state shown by its text label only, without opacity | `a11y.spec.ts` now audits the pending state deterministically (send frame dropped, REST held); verified to **fail** on the old bundle |

Earlier fixes from 24cbb99 (IDOR in notifications, unauthenticated messaging endpoints, a shared cache leaking per-user data, upload hardening, timing-safe login) remain covered by the IDOR E2E test and `MessagingServiceIT.outsiderCannotReadWriteOrProbeConversation`.

## 3. Completed

**Messaging (critical path).** Atomic per-conversation `seq`; idempotent send by `clientMessageId`, with a WebSocket send that falls back to REST using the same id; monotonic read/delivered watermarks with ✓/✓✓ ticks; unread computed as `lastMessageSeq − readSeq` (no counter drift); keyset conversation paging; a race-free direct-conversation open; a rate limit shared across REST and WS; Redis pub/sub fanout across instances.

**Lossless sync.** The load test showed 138 out-of-order frames out of 5,900, so the client no longer trusts the live stream. It tracks a server-verified contiguous watermark, detects gaps and fills them over REST, and catches up on reconnect. E2E proves this: the dropped-frame test fails without gap detection and passes with it. Details are in `docs/messaging.md`.

**Eventing.** Outbox with a single active relay (advisory lock, or a lease for Mongo), DLT, idempotent consumers, a compacted `user.registered`, and an ordered `user.follows`.

**Frontend.** Error boundaries at app and route level, plus stale-bundle detection; token refresh before WS connect; recovery from `SESSION_EXPIRED`; failed-send retry; real axe violations fixed (label-in-name, 3 contrast issues).

**DevOps.**
- Reproducible reactor Docker build: root context, layered, non-root, healthchecks.
- ECS JSON logs; `generate-env.sh`.
- Backup, verify and restore scripts, all tested.
- CI:
  - per-module `verify`;
  - gitleaks;
  - Trivy fs, config and image scans pinned by digest;
  - E2E on production Dockerfiles;
  - a backup + verify drill.
- Runbooks: `docs/operations.md` (deploy, rollback, expand-only migrations, key rotation, DLT, monitoring).

## 4. Partial: done, but not fully verified here

- **CI on GitHub:** backend, frontend and security jobs pass. At the time of writing, the e2e job has not yet passed on GitHub; it has to be green on the PR before it counts.
- **Docker builds and Maven Central.** Inside Docker builds, Central refused bulk downloads, both from this sandbox and from GitHub's shared runner IPs (first 429, then 404). `docker/service.Dockerfile` therefore accepts an optional `m2-seed` build context. CI resolves dependencies on the runner, with the same cache the backend jobs use, and seeds the builds with that repository. Without a seed the Dockerfile still resolves from Central as before. The seeded path was verified here; the unseeded path was not, since Central is unreachable from this sandbox.
- **The web image was not rebuilt here** (npm is unreachable from Docker builds in this sandbox). The nginx fix was verified by loading the new config into the running web container.
- **Trivy dependency (CVE) scan:** it couldn't run in this sandbox (its database host is blocked). On GitHub, the dependency scan found 2 HIGH issues (S8) and the image scan 4 CRITICAL issues (S10), all fixed by upgrades.
- **The load numbers come from one shared 4-vCPU host** running both the stack and k6. They are a baseline, not a capacity figure. Multi-instance fanout is implemented but was not load-tested with two instances.

## 5. Known limitations (documented, not fixed)

- The unread badge sums only the conversation pages already loaded.
- A failed insert can leave a `seq` hole. It causes no data loss, but unread can be inflated by the hole count.
- DLT replay is manual (`docs/operations.md`). It is safe because consumers are idempotent.
- GitHub Actions are pinned by tag, not commit SHA. Scanner images are pinned by digest.
- Redis is not backed up. Losing it forgets `logout-all` revocations for at most one access-token lifetime (15 min).

## 6. Recommendations (next steps, by value)

1. Push and run CI, then triage anything Trivy reports on Maven dependencies.
2. Add a server-side total unread count (one aggregate endpoint), which removes the badge limitation.
3. Pin GitHub Actions to commit SHAs (Dependabot can keep them current).
4. Add Prometheus alerts for outbox age, DLT writes, consumer lag and the 5xx rate (metrics are already exposed).
5. Run a two-instance messaging test, plus a soak test for memory and connection leaks.
6. Build the missing product security features: email verification, password reset, 2FA/passkeys, blocking and reporting.
