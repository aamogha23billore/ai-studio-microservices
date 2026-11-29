# Local development modes (Windows)

Run from the repository root, one mode at a time:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/local/start-chat-mode.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/local/status.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/local/stop-all.ps1 -QuitDocker
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/local/start-image-mode.ps1
```

Requires Docker Desktop, Maven, Java, Node/npm, installed frontend dependencies, deployment/docker/.env and previously downloaded models. Image mode defaults to Desktop/local-image-test (override with -ImageRoot). Chat mode does not start Image Studio inference; image mode does not start chat or recipe inference.

Stop finishes by stopping the Compose project without deleting volumes. It forcibly terminates tracked application process trees; finish active requests first. Manually launched services are not terminated, except the configured Ollama model is unloaded if Ollama is running. -QuitDocker requests desktop shutdown and may affect other Docker projects. No automatic WSL shutdown. Status checks listening ports, not application health. Startup failures may leave already launched services running; inspect windows and run stop-all before retrying. JVM heap targets require runtime verification.
