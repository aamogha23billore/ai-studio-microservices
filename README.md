# AI Studio — Local Generative AI Platform

A Java microservices application for private, local AI chat, recipe generation and image synthesis. AI Studio combines authenticated streaming conversations, persistent user-specific history and GPU-capable image inference with a React workspace and memory-aware development automation.

## Features

- **AI Chat:** Ollama-powered multi-turn conversations, real-time SSE streaming, browser-side stop generation and response copying.
- **Conversation management:** PostgreSQL persistence, search by title, rename/delete and JWT-subject-based ownership.
- **Image Studio:** local Stable Diffusion inference through a Spring Boot adapter, image preview and PNG download.
- **Recipe Lab:** ingredient-based recipe generation using the local text model.
- **Identity:** Keycloak registration and login, OAuth 2.0/OIDC authorization code flow with PKCE, JWT resource-server validation and a custom login theme.
- **Local operations:** Docker Compose for identity and storage, PowerShell lifecycle scripts, service readiness checks, port conflict detection and per-service logs.
- **Resource-aware execution:** separate chat and image modes, bounded JVM heaps, idle model unloading configuration and single-request image concurrency.

## Architecture

```mermaid
flowchart LR
    UI["React workspace :3000"] --> GW["Spring Cloud Gateway :8095"]
    UI <-->|OIDC / PKCE| KC["Keycloak :8180"]
    GW -->|JWT / SSE| TXT["AI Text Service :9091"]
    GW -->|JWT / PNG| IMG["Image Service :9092"]
    TXT --> OL["Ollama :11434"]
    TXT --> CHAT[("PostgreSQL / ai_chat")]
    KC --> ID[("PostgreSQL / keycloak")]
    IMG --> SD["stable-diffusion.cpp :7860"]
    SD --> GPU["Vulkan / CPU"]
    GW -. validates JWT .-> KC
```

Text and image inference are intentionally run in separate modes on memory-constrained development hardware. PostgreSQL hosts separate databases and roles for Keycloak and chat data. The image provider is bound to the local machine; no paid inference API is required.

## Technology stack

| Layer | Technology |
|---|---|
| Frontend | React, JavaScript, CSS, Keycloak JS |
| Backend | Java 21, Spring Boot 4.1.1, Spring AI 2.0.1 |
| Gateway | Spring Cloud Gateway, WebFlux |
| Authentication | Keycloak, OAuth 2.0, OpenID Connect, JWT, PKCE |
| Persistence | PostgreSQL 16, JDBC, transactional message storage |
| Text inference | Ollama, Llama 3.2 1B |
| Image inference | stable-diffusion.cpp, Stable Diffusion 1.5 Q4_0, Vulkan |
| Infrastructure | Docker Compose, Windows PowerShell, WSL2 |

## Repository layout

```text
backend/
  api-gateway/
  ai-text-service/
  image-service/
  SpringAiDemo/          # Original baseline, retained during migration
frontend/                # React workspace
deployment/docker/       # PostgreSQL, Keycloak, realm and theme
scripts/local/           # Start, stop and status scripts
```

## Local setup (Windows)

Prerequisites: Java 21+, Maven, Node.js/npm, Docker Desktop with WSL2, Git and Ollama. For image mode, install the Windows Vulkan build of [stable-diffusion.cpp](https://github.com/leejet/stable-diffusion.cpp) and a compatible SD 1.5 GGUF model.

1. Clone the repository (access required if private).
2. Configure `deployment/docker/.env` with distinct values for `POSTGRES_PASSWORD`, `KEYCLOAK_DB_PASSWORD`, `CHAT_DB_PASSWORD` and `KEYCLOAK_ADMIN_PASSWORD`. Keep this file private. For existing installations retain existing database passwords.
3. Install frontend dependencies:

```powershell
cd frontend
npm install
cd ..
ollama pull llama3.2:1b
```

For image mode, the default paths are:

```text
%USERPROFILE%/Desktop/local-image-test/stable-diffusion-cpp/sd-server.exe
%USERPROFILE%/Desktop/local-image-test/models/sd-v1-5-Q4_0.gguf
```

Use `-ImageRoot` to override the image installation directory. The server uses 256×256 output, 10 steps and idle weight unloading by default. Models are downloaded separately and are not committed to this repository.

## Run the application

From the repository root in PowerShell:

```powershell
# Start chat and recipe mode
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/local/start-chat-mode.ps1

# Inspect listening ports and available RAM
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/local/status.ps1

# Finish active requests, then stop before switching modes
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/local/stop-all.ps1 -QuitDocker

# Start image mode
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/local/start-image-mode.ps1
```

Open http://localhost:3000 and register or sign in. The Keycloak admin console is at http://localhost:8180/admin/. Existing realms may require selecting the **ai-studio** login theme manually.

Chat mode does not start image inference; image mode does not start chat or recipe inference. Stop manually launched services before using the lifecycle scripts. Logs and process metadata are stored in ignored `.local-run/`. Shutdown preserves database volumes, but forcibly terminates script-managed process trees; finish requests first. The optional `-QuitDocker` affects other Docker projects. See [local operations documentation](scripts/local/README.md).

## API overview

All application endpoints below require a valid bearer JWT. Requests go through the gateway at port 8095.

| Method | Endpoint | Purpose |
|---|---|---|
| GET | /api/conversations | List owned conversations |
| POST | /api/conversations | Create conversation |
| GET | /api/conversations/{id}/messages | Retrieve owned message history |
| POST | /api/conversations/{id}/messages | Generate and save a reply |
| POST | /api/conversations/{id}/messages/stream | Stream reply via SSE |
| PATCH | /api/conversations/{id} | Rename conversation |
| DELETE | /api/conversations/{id} | Delete conversation and messages |
| GET | /ask-ai | Text generation |
| GET | /recipe-creator | Recipe generation |
| POST | /generate-image | Return generated PNG |

Streaming exchanges are saved transactionally upon successful completion. Browser cancellation does not guarantee that a response already completing on the server will be discarded. Context uses recent stored messages rather than an unlimited conversation window.

## Local validation and resource tuning

Exercised on Windows with AMD Ryzen 7 5700U, integrated Radeon graphics and approximately 16 GB RAM:

- Registration/login, conversation creation, history recovery, account separation, rename/delete.
- Streaming chat and image generation through the frontend; PNG download.
- Automated chat/image startup (listening-port verification) and chat shutdown.
- WSL2 memory ceiling configured to 3 GiB; Docker reported approximately 2.84 GiB available inside the VM.
- Gateway and image service JVM heap targets of 256 MiB; text service and Keycloak targets of 512 MiB.

These settings are development tuning values, not production capacity benchmarks or total process-memory limits. A full stress test, automated security suite and production deployment have not been completed. Keycloak runs in development mode.

## Memory and Docker optimization

Designed for a resource-constrained 16 GB Windows laptop, the platform separates text and image inference to avoid loading both models simultaneously.

| Optimization | Before | After |
|---|---|---|
| Docker / WSL2 reported memory ceiling | 7.43 GiB | 2.84 GiB (approximately 62% lower) |
| Keycloak maximum Java heap | 768 MiB | 512 MiB |
| WSL2 configuration | Default allocation | 3 GiB RAM, 4 virtual CPUs, 2 GiB swap; gradual memory reclamation configured |
| Application lifecycle | Manual service startup | Automated chat/image modes, status and shutdown |

Additional resource-management measures:

- Bounded Spring Boot JVM heaps: gateway and image service 256 MiB each, text service 512 MiB.
- Quantized local models: Llama 3.2 1B and Stable Diffusion 1.5 Q4_0; Vulkan-capable image inference.
- Ollama idle keep-alive configured to 60 seconds; explicit model unloading on mode changes and shutdown.
- Stable Diffusion weight residency and staging TTLs configured to 60 and 30 seconds respectively; one concurrent image request and 256×256 generation defaults.
- Docker Compose readiness checks, persistent PostgreSQL volumes, and isolated database roles; stopped unrelated containers during local testing.
- PowerShell port-conflict checks, per-service logs and tracked process-tree cleanup.

Observed local measurements (individual snapshots, not controlled benchmarks): 3.06 GiB free RAM in chat mode, 2.65 GiB in image mode, and 5.90 GiB after automated chat shutdown (2.84 GiB more than the chat-mode snapshot). The approximately 62% figure refers to the reported Docker memory ceiling, not actual application RAM consumption or inference speed. Automated image startup was verified by listening ports; isolated end-to-end image generation and download were also tested.

## Roadmap

- Persistent image history and user-scoped media storage.
- PDF document ingestion, RAG and pgvector semantic search.
- Asynchronous jobs, caching and stronger cancellation semantics.
- Automated integration/security tests and observability.
- Application containerization, local Kubernetes manifests and CI/CD.

## Security and cost

Keep credentials, local configuration, generated data and model binaries out of version control. Local inference needs no paid API or cloud GPU. Download, electricity and existing hardware costs are separate. Review the licenses of third-party models and dependencies before redistribution. This project is locally exercised, not a verified production or cloud deployment.
