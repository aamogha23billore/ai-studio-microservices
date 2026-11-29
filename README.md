# AI Studio — Local Generative AI Platform

Java/Spring Boot and React microservices with local AI inference, Keycloak authentication and PostgreSQL conversation storage.

## Implemented and locally exercised

- API gateway, separate text and image services, JWT authentication.
- Ollama chat and recipe generation; conversation history, rename/delete, streaming responses and browser cancellation.
- Stable Diffusion 1.5 Q4_0 via stable-diffusion.cpp local HTTP server, image preview and PNG download.
- Docker Compose infrastructure (PostgreSQL and Keycloak), custom login theme.
- Memory-aware Windows startup scripts (added; runtime verification pending).

## Local setup

Requires Java 21+, Maven, Node/npm, Docker Desktop with WSL2, Ollama with llama3.2:1b, and configured deployment/docker/.env (see the project examples). Image mode additionally requires the Vulkan stable-diffusion.cpp server and SD 1.5 GGUF model under Desktop/local-image-test (or pass -ModelRoot).

Install frontend dependencies with npm install in frontend. From the repository root in PowerShell:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\start-chat-mode.ps1
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\start-image-mode.ps1
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\status.ps1
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\stop-all.ps1 -QuitDocker
```

Run one mode at a time; switching stops script-managed process trees. Stop manually launched services first. Both modes use http://localhost:3000 and shared Docker infrastructure. Chat and recipes are unavailable in image mode; image generation is unavailable in chat mode. Logs and process metadata are in ignored .local-run/. Startup readiness checks are not a full functional test. Stop retains database volumes; -QuitDocker also requests Docker Desktop shutdown, which can affect unrelated Docker projects. Scripts do not shut down unrelated WSL distributions.

All inference is local; no paid API required. Never commit credentials or model binaries. JVM heap settings are starting points, not total process memory limits.

## Roadmap

Persistent image history, document RAG/pgvector, asynchronous jobs, caching, automated tests, containerization of application services, local Kubernetes, CI/CD and observability. Cloud deployment is not verified and is not required for local use.
