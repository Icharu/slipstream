# CI/CD Event Pipeline Dashboard

Real-time CI/CD observability: GitHub/GitLab webhooks are normalized into a
common event schema, streamed through Kafka, cached in Redis (live pipeline
state), persisted in Postgres (historical event store), and pushed to the
browser over SSE. DORA metrics are computed from the event history on demand
and on a schedule.

## Architecture

```mermaid
flowchart LR
    GH[GitHub webhooks] -->|"POST /webhooks/github<br/>HMAC X-Hub-Signature-256"| WH
    GL[GitLab webhooks] -->|"POST /webhooks/gitlab<br/>X-Gitlab-Token"| WH
    SIM[Webhook simulator<br/><i>profile: simulator</i>] -->|signed fake payloads| WH

    subgraph app [Spring Boot app :8090]
        WH[Webhook receiver<br/>signature check → normalize<br/>rate-limited] -->|produce| K
        C[Kafka consumer<br/>idempotent via Redis SETNX] --> R[(Redis<br/>pipeline:repo:branch, TTL)]
        C --> P[(Postgres<br/>ci_events, Flyway)]
        C --> SSE[SSE broadcaster]
        DORA[DORA service<br/>on demand + 15min snapshots] --> P
        API["/api/pipelines<br/>/api/metrics/dora<br/>/api/events/stream"]
        API --> R
        API --> DORA
        API --> SSE
    end

    K[["Kafka topic: ci-events<br/>(DLT: ci-events-dlt)"]] --> C
    K -. "poison messages after<br/>3 attempts" .-> DLT[[ci-events-dlt]]
    SSE -->|"text/event-stream"| UI[Dashboard<br/>static index.html]
    API --> UI
```

### Internal event schema

Every provider payload is normalized to:

```json
{
  "event_id":   "uuid",
  "delivery_id": "provider delivery id (dedupe key)",
  "provider":   "github | gitlab",
  "event_type": "push | pipeline_started | job_failed | deploy_succeeded | deploy_failed",
  "repo":       "org/repo",
  "branch":     "main",
  "commit_sha": "abc123…",
  "actor":      "alice",
  "timestamp":  "2026-07-04T12:00:00Z",
  "duration_ms": 270000
}
```

### Provider event mapping

| Internal type | GitHub | GitLab |
|---|---|---|
| `push` | `push` (branches only) | `Push Hook` |
| `pipeline_started` | `workflow_run` action=requested/in_progress | `Pipeline Hook` status=running/pending |
| `job_failed` | `workflow_run`/`workflow_job` conclusion=failure | `Pipeline Hook` status=failed, `Job Hook` build_status=failed |
| `deploy_succeeded` | `deployment_status` state=success | `Deployment Hook` status=success |
| `deploy_failed` | `deployment_status` state=failure/error | `Deployment Hook` status=failed |

## Running it

```bash
cp .env.example .env        # then edit the secrets
docker compose up --build -d
```

Open **http://localhost:8090** — with the default `SPRING_PROFILES_ACTIVE=docker,simulator`
the simulator starts posting signed fake GitHub/GitLab webhooks after ~8s and
the dashboard fills up on its own.

Host ports (offset to coexist with other stacks on this machine):

| Service | Host port |
|---|---|
| App / dashboard | 8090 |
| Kafka (EXTERNAL listener) | 9094 |
| Redis | 6380 |
| Postgres | 5433 |

### If `docker compose build` has no network (this machine's Docker Desktop quirk)

BuildKit DNS is broken on some Docker Desktop Linux setups. Build the jar on
the host and rebase onto a cached JRE image instead:

```bash
mvn -DskipTests package
docker build --pull=false -f Dockerfile.local -t ci-pipeline-dashboard-app .
docker compose up -d --no-build
```

(If compose still tries to build, tag the image as compose expects:
`docker tag ci-pipeline-dashboard-app ci-pipeline-dashboard-app:latest` and set
`image: ci-pipeline-dashboard-app` on the `app` service, or just run the app on
the host — next section.)

### Local dev (infra in Docker, app on host)

```bash
docker compose up -d kafka redis postgres
set -a; source .env; set +a
SPRING_PROFILES_ACTIVE=simulator mvn spring-boot:run
```

The default (no-profile) config already points at `localhost:9094 / 6380 / 5433`.

## Pointing a real GitHub repo at it

1. Expose the local app with a tunnel, e.g. cloudflared:
   ```bash
   cloudflared tunnel --url http://localhost:8090
   # → https://random-words.trycloudflare.com
   ```
2. GitHub repo → **Settings → Webhooks → Add webhook**
   - Payload URL: `https://random-words.trycloudflare.com/webhooks/github`
   - Content type: `application/json`
   - Secret: the value of `GITHUB_WEBHOOK_SECRET` in your `.env`
   - Events: *Pushes*, *Workflow runs*, *Workflow jobs*, *Deployment statuses*
3. GitLab: **Settings → Webhooks**, URL `…/webhooks/gitlab`, Secret token =
   `GITLAB_WEBHOOK_TOKEN`, enable *Push*, *Pipeline*, *Job* and *Deployment* events.

Unsigned or wrongly signed deliveries get `401` and are never processed.

## The simulator

Enabled by the `simulator` Spring profile (default in `.env`). Every 4s it
advances one of six fake repo/branch pipelines through
`push → pipeline_started → (deploy_succeeded | deploy_failed | job_failed)`,
POSTing **realistic raw provider payloads with valid signatures** to the app's
own webhook endpoints — so the full path (auth → normalize → Kafka → consumer
→ Redis/Postgres → SSE) is exercised, not shortcut. Push timestamps are
backdated a few minutes so Lead Time gets realistic samples, and a failed
deploy biases the next cycle toward success so MTTR converges.

Disable it by removing `simulator` from `SPRING_PROFILES_ACTIVE`.

## API

| Endpoint | Description |
|---|---|
| `GET /api/pipelines` | Live repo/branch states from Redis |
| `GET /api/metrics/dora?window=7d\|30d` | DORA metrics computed from Postgres |
| `GET /api/events/stream` | SSE feed (`event: pipeline-update`) |
| `POST /webhooks/github` | GitHub receiver (HMAC-SHA256, rate-limited) |
| `POST /webhooks/gitlab` | GitLab receiver (token, rate-limited) |
| `GET /actuator/health` | Liveness/readiness probes |

### DORA definitions used

- **Deployment Frequency** — `deploy_succeeded` count / window days.
- **Lead Time for Changes** — earliest `push` of a commit SHA in a repo → its
  `deploy_succeeded` (median + average reported).
- **Change Failure Rate** — `deploy_failed / (deploy_failed + deploy_succeeded)`.
- **MTTR** — per repo/branch, consecutive failed deploys form one incident
  starting at the first failure; recovery is the next `deploy_succeeded`.

Snapshots of both windows are stored in `dora_snapshots` every 15 minutes.

## Reliability & security notes

- **Idempotent consumer**: Redis `SETNX dedupe:{delivery_id}:{event_type}`
  (24h TTL) skips webhook redeliveries and Kafka reprocessing; the dedupe key
  is rolled back if processing fails so retries aren't lost. Postgres
  `UNIQUE(event_id) … ON CONFLICT DO NOTHING` is the backstop.
- **Dead-letter topic**: 3 delivery attempts (1s back-off), then the record —
  including undeserializable poison payloads — is published to `ci-events-dlt`.
- **OWASP API security**: signatures validated constant-time *before* any
  parsing and fail closed when no secret is configured; strict input
  validation on `window`; 1MB payload cap (413); per-IP token-bucket rate
  limit on `/webhooks/*` (429, in-memory — swap for Redis when scaling out);
  no secrets in code or git (`.env` only, `.env.example` is the template).

## Tests

```bash
mvn test
```

- Unit: payload normalization (GitHub + GitLab), signature validation, DORA
  calculations — no Docker needed.
- Integration (`EventFlowIntegrationTest`, Testcontainers — auto-skipped
  without Docker): signed webhook → Kafka → Redis + Postgres → REST, plus
  duplicate-delivery idempotency and 401/400 rejection paths.

On this machine Testcontainers needs the Docker Desktop workarounds already in
place: `~/.testcontainers.properties` (`docker.host=…/desktop/docker.sock`),
`~/.docker-java.properties` (`api.version=1.44`), and the surefire env
`TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock` (set in `pom.xml`).
If ITs report "Skipped … could not find a valid Docker environment", check those.
