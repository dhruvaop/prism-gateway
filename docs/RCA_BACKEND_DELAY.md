# Root cause analysis: backend delay on the Render gateway

Date: 2026-11-30
Service: `https://prism-gateway-ny8u.onrender.com`
Scope: delayed responses after idle periods and slower live chat requests on the free-tier deployment.

## Summary

The dominant delay was the Render Free dyno waking after inactivity. The first
request after an idle period waits for the container to start, and Spring Boot
then takes about 55–60 seconds to become ready on the free container; the
datasource connection to Nile PostgreSQL adds roughly 12 seconds during that
boot. A separate live chat request took about 5417 ms at the upstream provider,
which contributes to chat latency but is not the main cause of the long
first-request delay.

## Impact

- The first user request after idle can wait for dyno wake-up and application
  startup instead of being served immediately.
- Chat requests include upstream provider time on top of gateway processing.
- Deployments can appear slow even when the application is healthy, because
  readiness is only reached after the JVM and database connection are ready.

## Timeline and evidence

| Phase | Evidence | Observation |
|---|---|---|
| Idle period | Render Free behaviour documented in `docs/FREE_DEPLOYMENT.md` | Free web services sleep after inactivity; the first request after idle waits for wake-up. |
| Application boot | Render startup log | `Started PrismApplication in 55.602 seconds`. |
| Datasource connect | Same boot log | Connection to Nile PostgreSQL took roughly 12 seconds during startup. |
| Live chat | One observed upstream chat request | About 5417 ms; upstream latency is a secondary contributor. |
| Post-deploy validation | HTTP checks after deploy | `/health`, `/v1/chat/completions`, and the frontend all returned 200; `database=postgresql`, `tenants=11`, Flyway disabled (`SPRING_FLYWAY_ENABLED=false`). |

## Root causes

### Primary

Render Free spin-down plus cold application start. After idle, the first
request pays for dyno wake-up, a Spring Boot startup of about 55–60 seconds,
and a Nile PostgreSQL connection of roughly 12 seconds during boot. No request
can be served until that work completes.

### Contributing

- Upstream provider latency: one live chat request took about 5417 ms. This
  affects chat responses after the gateway is warm, not the idle wake-up path.
- Free-tier container resources are small, so JVM startup is slower than on a
  larger or always-on host.

## Corrective actions already implemented

- **Manual Nile migrations with Flyway disabled.** Flyway cannot run on Nile,
  so schema changes are applied manually and Flyway is disabled with
  `SPRING_FLYWAY_ENABLED=false`. The deployed service reports
  `database=postgresql` and `tenants=11`.
- **Reliable builds.** The Maven Central mirror and retry on transient Central
  429 responses make Render Docker builds dependable; these were build-time
  reliability fixes, not runtime latency fixes.
- **Shared admission state.** Rate-limit and budget admission state is shared,
  and failover happens before streaming bytes are sent, so restarts and
  failovers do not produce inconsistent admission decisions.
- **Keep-alive cron.** `.github/workflows/keep-alive.yml` pings `/health` every
  five minutes with `workflow_dispatch` for manual runs. It reduces
  idle-triggered cold starts. It cannot eliminate boot time if Render restarts
  the dyno: a restart or redeploy still pays the ~55–60s Spring Boot cost.

## Preventive actions and monitoring

- Keep the five-minute `/health` ping enabled; treat a non-2xx status from the
  workflow as an alert signal. GitHub Actions schedules are best-effort and can
  be delayed under platform load.
- Watch Render logs for `Started PrismApplication in ...` to measure cold-boot
  duration and for datasource connection timing at startup.
- Track `/health` status, gateway response times, upstream chat latency, and
  provider fallback headers separately so boot delay is not confused with
  provider delay.
- Record Render restart and deploy events; expect a cold start after each.

## Validation plan

1. Let the service idle, then time a `GET /health`: expect one cold start in
   the ~55–60s range, ending in HTTP 200 with `database=postgresql`.
2. Confirm a subsequent health check within the five-minute ping window is
   fast and that the workflow run logged HTTP 200.
3. Send a chat request and record total latency alongside upstream latency;
   confirm the ~5417 ms class of upstream delay is reported separately.
4. After a deploy or Render restart, repeat the checks: expect the ~55–60s
   Spring Boot cost again, then verify `/health`, `/v1/chat/completions`, and
   the frontend return 200 with `tenants=11`.
5. Compare cold-start and warm-request latency over several days, and confirm
   the keep-alive runs remain green without logging response bodies.

## Residual risk

- The keep-alive cannot eliminate boot time if Render restarts the dyno. A
  redeploy, platform maintenance, or process restart still incurs the
  ~55–60s Spring Boot startup and the ~12s datasource connection.
- Because Flyway cannot run on Nile, schema changes remain a manual step and
  require care to avoid drift between code and the live schema.
- GitHub Actions cron is best-effort, and upstream provider latency is variable;
  neither is a latency guarantee.
- For a strict latency SLO, use an always-on host instead of Render Free; see
  the Oracle Cloud Always Free option in `docs/FREE_DEPLOYMENT.md`.
