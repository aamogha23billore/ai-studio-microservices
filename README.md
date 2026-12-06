# AI Studio | Local Generative AI Microservices

**Private AI chat, document intelligence and asynchronous image generation — engineered for resource-constrained hardware.**

[![CI verification](https://img.shields.io/badge/CI-verified-brightgreen)](https://github.com/aamogha23billore/ai-studio-microservices/actions/runs/47625875599)
![Java](https://img.shields.io/badge/Java-21-ED8B00)
![Spring Boot](https://img.shields.io/badge/Spring_Boot-4.1.1-6DB33F)
![Kubernetes](https://img.shields.io/badge/Kubernetes-runtime_verified-326CE5)
![Valkey](https://img.shields.io/badge/Valkey-cache_verified-3074B5)
![React](https://img.shields.io/badge/React-18-61DAFB)

A resource-aware Java microservices platform combining local LLM inference, retrieval-augmented generation (RAG), event-driven image processing and secure, persistent user workspaces. Runs locally without paid AI APIs or cloud GPU dependencies.

## Engineering impact

| 64.7% lower process memory snapshot | 5/5 Kubernetes pods ready | 12/12 local integration tests passed | 420 cache evictions |
| :---: | :---: | :---: | :---: |
| 1,495 → 526.98 MB combined Java/Node memory | Verified local Chat Mode deployment | 5 repository security + 7 cache tests | 600 writes, 180 retained in isolated 8 MB cache |

Measurements are local development observations, not controlled production benchmarks. See [verification evidence](#observed-results-and-limitations) for methodology and scope.

## Contents

[Features](#highlights) · [Architecture](#architecture) · [Engineering design](#engineering-design) · [Technology stack](#technology-stack) · [Quick start](#windows-setup) · [Kubernetes](#kubernetes-chat-mode) · [API](#api-overview) · [Verification](#local-verification) · [Results](#observed-results-and-limitations) · [CI and security](#ci-and-security)

## Highlights

- Streaming multi-turn chat using Spring AI and Ollama, with persistent conversation history.
- PDF retrieval-augmented generation (RAG): PDFBox text extraction, local embeddings, PostgreSQL/pgvector hybrid retrieval and source excerpts.
- Asynchronous Stable Diffusion jobs using RabbitMQ, transactional outbox, bounded retries, dead-letter queue and idempotent completion.
- User-scoped image gallery with optional Valkey payload caching; PostgreSQL remains the source of truth.
- Keycloak OIDC authorization code with PKCE, JWT resource servers and owner-scoped database queries.
- Memory-aware native image admission, active-job restoration, progress reporting and separate chat/image operating modes.
- Multi-stage non-root Docker application images, locally validated Kubernetes Chat Mode, Prometheus/Grafana and pull-request/manual GitHub Actions CI.

## Architecture

```mermaid
flowchart LR
    UI["React / Vite / Node static server"] --> GW["Spring Cloud Gateway"]
    UI <-->|OIDC PKCE| KC["Keycloak"]
    GW --> TXT["AI Text Service"]
    GW --> IMG["Image Service"]
    TXT --> OL["Native Ollama"]
    TXT --> CHAT[("PostgreSQL + pgvector")]
    KC --> ID[("Identity database")]
    IMG --> DB[("Image database / outbox")]
    IMG --> MQ["RabbitMQ / DLQ"]
    MQ --> IMG
    IMG --> SD["Native stable-diffusion.cpp"]
    IMG --> CACHE["Valkey"]
    GW -. metrics .-> PROM["Prometheus"]
    TXT -. metrics .-> PROM
    IMG -. metrics .-> PROM
    PROM --> GRAF["Grafana"]
```

The diagram describes logical components across operating modes; the entire stack is not intended to run concurrently on a 16 GB laptop. Native inference remains outside Docker to retain access to the Windows inference runtime.

## Engineering design

### Document intelligence (RAG)

```mermaid
flowchart TD
    PDF["PDF upload"] --> Extract["PDFBox text extraction"]
    Extract --> Chunk["Bounded overlapping chunks"]
    Chunk --> Embed["Ollama embeddings"]
    Embed --> Store[("PostgreSQL / pgvector")]
    Question["User question"] --> Search["Owner-scoped hybrid retrieval"]
    Store --> Search
    Search --> Context["Ranked context and source excerpts"]
    Context --> Model["Local LLM"]
    Model --> Answer["Answer and source references"]
```

### Asynchronous image generation

```mermaid
sequenceDiagram
    participant UI as Client
    participant API as Image Service
    participant DB as PostgreSQL
    participant MQ as RabbitMQ
    participant W as Image Worker
    participant SD as Native inference
    UI->>API: Submit authenticated job
    API->>DB: Insert job and outbox atomically
    API-->>UI: 202 Accepted and job ID
    API->>MQ: Publish persistent outbox event
    MQ->>W: Deliver job
    W->>DB: Claim job
    W->>SD: Generate when memory admission allows
    SD-->>W: Image result
    W->>DB: Commit image and terminal job status
    UI->>API: Poll job status
    API-->>UI: Progress or completed image
```

### Deployment topology — Kubernetes Chat Mode

```mermaid
flowchart LR
    Browser["Browser on localhost"] -->|Port forward 3000| FE
    Browser -->|Port forward 8180| KC
    subgraph K["Docker Desktop Kubernetes · ai-studio-chat"]
        FE["Frontend"] --> GW["API Gateway"]
        GW --> TEXT["AI Text Service"]
        GW -. JWKS .-> KC["Keycloak"]
        TEXT --> PG["PostgreSQL StatefulSet"]
        KC --> PG
        PG --> PVC[("5 GiB persistent volume")]
    end
    TEXT --> OL["Native host Ollama"]
```

### Design decisions and trade-offs

| Decision | Reason / trade-off |
|---|---|
| Local inference | Avoid paid AI APIs; throughput depends on host hardware |
| Transactional outbox | Durable job submission across database and broker outages; eventual delivery requires a dispatcher |
| Single image consumer and memory admission | Protect limited host RAM; bounds parallel inference throughput |
| Owner-scoped cache-aside | Faster repeated payload access without trusting cache for authorization; PostgreSQL ownership lookup remains required |
| Separate chat/image modes | Reduce resource contention; the complete stack is not intended to run concurrently |
| StatefulSet and persistent volume | Preserve local database state across pod recreation; single-node storage is not high availability |
| Production frontend build and direct JVM execution | Remove development-server and Maven runtime overhead |

## Technology stack

| Layer | Technology |
|---|---|
| Frontend | React 18, Vite 7, Node.js 22, SSE |
| Backend | Java 21, Spring Boot 4.1.1, Spring AI 2.0.1 |
| Gateway | Spring Cloud Gateway / WebFlux |
| Identity | Keycloak, OAuth 2.0, OIDC, JWT, PKCE |
| Data | PostgreSQL 16, pgvector, JDBC |
| Messaging | RabbitMQ, transactional outbox, dead-letter queue |
| Cache | Valkey, bounded TTL and memory |
| Text inference | Ollama, Llama 3.2 1B, all-minilm embeddings |
| Image inference | stable-diffusion.cpp, SD 1.5 Q8_0 GGUF, Vulkan |
| Operations | Docker Compose, Kubernetes/Kustomize, PowerShell |
| Observability | Actuator, Micrometer, Prometheus, Grafana |
| CI | GitHub Actions, Maven tests, npm ci, image builds, Gitleaks |

## Repository layout

```text
backend/
  api-gateway/
  ai-text-service/
  image-service/
  SpringAiDemo/             # Original baseline retained during migration
frontend/
deployment/
  docker/                   # Infrastructure, apps and monitoring overlays
  kubernetes/chat/           # Isolated local Chat Mode
scripts/local/               # Startup, shutdown and verification
.github/workflows/ci.yml
```

## Windows setup

Clone the repository first:

```powershell
git clone https://github.com/aamogha23billore/ai-studio-microservices.git
cd ai-studio-microservices
```


Install Git, Java 21+, Maven, Node 22, Docker Desktop (WSL2), PowerShell and Ollama. From the repository root, create a private `deployment/docker/.env` containing independent strong values for `POSTGRES_PASSWORD`, `KEYCLOAK_DB_PASSWORD`, `CHAT_DB_PASSWORD`, `KEYCLOAK_ADMIN_PASSWORD`, and (for image mode) `IMAGE_DB_PASSWORD` and `RABBITMQ_PASSWORD`. Reuse existing database credentials when restarting persistent volumes. Never commit real secrets.

```powershell
cd frontend
npm ci
cd ..
ollama pull llama3.2:1b
ollama pull all-minilm
```

For native image mode, install the compatible Windows Vulkan build of [stable-diffusion.cpp](https://github.com/leejet/stable-diffusion.cpp) and the SD 1.5 Q8_0 GGUF model separately. Default locations under `$HOME/Desktop/local-image-test`:

- `stable-diffusion-cpp/sd-server.exe`
- `models/sd-v1-5-Q8_0.gguf`

Use `-ImageRoot` for a different installation directory and `-LowMemory` for VAE tiling. Model binaries are not included. Review model licenses before redistribution.

## Run locally

Choose one mode and stop the running stack before switching. Finish active requests before shutdown.

```powershell
# Native JVMs and local inference; Docker infrastructure
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/local/start-chat-mode.ps1

# Containerized chat with native Ollama
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/local/start-container-chat.ps1

# Optional monitoring (additional RAM required)
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/local/start-container-chat.ps1 -Monitoring

# Stop project-owned processes and containers; preserve data
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/local/stop-all.ps1

# Native image mode with memory admission guard
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/local/start-image-mode.ps1 -LowMemory
```

Open http://localhost:3000 and sign in or register. Keycloak is at http://localhost:8180. With monitoring enabled, Prometheus is at http://localhost:9090 and Grafana at http://localhost:3001 (admin password in ignored `.local-run/grafana-password`). Inactive service scrape targets may show DOWN by design. Management scrape endpoints require dedicated credentials and are not published to the host by Compose.

The container image worker is buildable but **not supported for runtime use until host-memory protection is implemented**. Do not start the image-app profile manually. Native Image Mode is the supported image workflow.

## Kubernetes Chat Mode

Local deployment on Docker Desktop Kubernetes with five workloads, internal ClusterIP services, Keycloak authentication, PostgreSQL StatefulSet and a 5 GiB persistent volume. Native Ollama remains on the host. Stop Compose/native application processes before starting Kubernetes. Build the local Chat Mode images first and select the docker-desktop context.

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/local/start-kubernetes-chat.ps1
```

The script reuses existing credentials, checks rollouts, PVC binding, service connectivity and anonymous request rejection, and establishes localhost port forwards. See [deployment instructions](deployment/kubernetes/README.md) for shutdown and database bootstrap recovery.

## API overview

Application requests require a bearer JWT. The frontend proxies API requests through the gateway.

| Method | Endpoint | Purpose |
|---|---|---|
| GET / POST | /api/conversations | List / create owned conversations |
| PATCH / DELETE | /api/conversations/{id} | Rename / delete |
| GET / POST | /api/conversations/{id}/messages | History / generate |
| POST | /api/conversations/{id}/messages/stream | SSE response |
| GET / POST | /api/documents | List / upload PDFs |
| GET | /ask-ai | Text generation |
| GET | /recipe-creator | Recipe generation |
| POST | /generate-image | Submit asynchronous generation (202) |
| GET | /api/images/jobs/{id} | Job status and progress |
| GET | /api/images/jobs/active | Restore active owned job |
| GET | /api/images/jobs/retryable | List retryable owned jobs |
| POST | /api/images/jobs/{id}/retry | Bounded retry |
| GET | /api/images | Paginated image gallery |
| GET | /api/images/{id}/content | PNG payload |
| DELETE | /api/images/{id} | Delete owned image |

## Reliability and resource design

Image submission and outbox insertion share a database transaction. A dispatcher publishes persistent messages with confirms and retries. The single consumer claims work, checks native Windows memory admission, polls the provider and saves the completed image transactionally. Terminal duplicates are ignored; a crash before recording the native inference ID can still require a manual retry. Failed jobs retain lineage and can be retried up to three times.

PDF ingestion is bounded (10 MiB, 100 pages); scanned PDFs without extractable text are unsupported. Retrieval combines lexical and vector ranking and supplies source excerpts. Generated answers are not guaranteed factual. Valkey uses a five-minute TTL, a 64 MB cache ceiling and best-effort fallback to PostgreSQL. Ownership is checked against PostgreSQL before serving cached data.

## Local verification

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/local/verify-all.ps1 -Mode Chat
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/local/verify-container-build.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/local/verify-kubernetes.ps1
```

Run image-specific verification in native Image Mode using `verify-all.ps1 -Mode Image` and `verify-security.ps1`. The repository integration tests use an isolated temporary database schema. See [Kubernetes instructions](deployment/kubernetes/README.md) for prerequisites and isolated persistent storage.

## Observed results and limitations

Local development hardware: Ryzen 7 5700U, integrated Radeon GPU, approximately 16 GB RAM.

| Measurement | Before | After |
|---|---:|---:|
| Java process memory snapshot | 1,235.25 MB | 472.91 MB |
| Frontend Node memory snapshot | 259.75 MB | 54.07 MB |
| Combined process memory snapshot | 1,495 MB | 526.98 MB |
| Reported Docker VM memory ceiling | 7.43 GiB | 2.84 GiB |

These are individual development snapshots, not controlled benchmarks; the Docker ceiling is not actual usage. The Java and frontend changes eliminated Maven runtime launchers and the development server from normal startup.

Verified locally: streaming chat, RAG persistence, native image generation, broker outage recovery, memory admission and retry recovery, five repository security integration tests, four application image builds, containerized Chat Mode and authenticated gateway/text Prometheus scraping.

### Kubernetes and cache verification

| Verification | Observed local result |
|---|---|
| Docker Desktop Kubernetes v1.34.1, kubeadm | Five of five pods ready |
| PostgreSQL persistent storage | 5 GiB hostpath PVC bound; same volume retained across StatefulSet restart |
| Service networking | Gateway, Keycloak and host Ollama connectivity passed |
| Authentication | Anonymous request rejected; registration, sign-in and chat confirmed manually |
| Persistence | Conversation history and chat confirmed after PostgreSQL pod recreation |
| Valkey integration | Seven tests passed against local PostgreSQL and Valkey |
| Cache behavior | Hit/miss, configured five-minute TTL, accelerated expiry, deletion eviction, ownership, stale entries, corrupted entries, simulated connection failure and disabled-cache fallback |
| Isolated memory pressure | 8 MB maxmemory, allkeys-lru; 600 successful writes, 420 evictions, 180 keys retained |

```powershell
# Stop other operating modes first; requires local Docker Compose credentials
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/local/verify-cache.ps1
# Disposable network-isolated Valkey container, independent of application cache
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/local/verify-cache-lru.ps1
```

These results are local functional checks, not production load benchmarks. The eviction test verifies eviction under the configured LRU policy, not exact eviction ordering. Full automated authenticated HTTP coverage, image metric runtime verification and independent Grafana dashboard rendering are outside the verified scope. No production deployment, horizontal scaling benchmark or availability guarantee is claimed.

## CI and security

Reviewed security-scan exceptions are limited to four historical fingerprints for non-secret internal gateway URLs; all other findings remain enforced.

The pull-request and manual GitHub Actions workflow audits history, tests backend modules, performs a clean frontend build, renders Kubernetes resources and builds Docker images on a standard public-repository runner. It does not publish images or provision cloud services. The [initial platform CI run](https://github.com/aamogha23billore/ai-studio-microservices/actions/runs/47231067482) and [Kubernetes/cache verification CI run](https://github.com/aamogha23billore/ai-studio-microservices/actions/runs/47625875599) passed, including full-history secret scanning, backend tests, frontend build, manifest and Compose validation, and four Docker image builds. Opt-in local integration tests and Kubernetes runtime checks are performed separately.

Keep `.env`, generated passwords, local logs, database backups and model binaries outside Git. If a secret was ever committed, revoke and rotate it even if it was subsequently removed. Keycloak runs in development mode; this setup is local-only and not hardened for internet exposure.

No paid inference API or cloud service is required. Existing hardware, electricity and internet costs are separate.
