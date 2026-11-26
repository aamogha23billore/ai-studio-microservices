# Local identity and database infrastructure

This development-only Compose stack uses local PostgreSQL and Keycloak; no cloud accounts or paid APIs are needed. Both published ports bind to loopback. Keycloak uses development mode, HTTP and no SMTP; do not expose it publicly. Registration is enabled but email ownership is not verified. Password reset email is disabled.

Create an ignored .env from .env.example with four different strong passwords, then run docker compose up -d from this directory. Never share .env or docker compose config output. Keycloak admin console: http://localhost:8180/admin/ ; issuer: http://localhost:8180/realms/ai-studio ; public SPA client: ai-studio-web (authorization code + PKCE S256).

PostgreSQL exposes localhost:5433. Separate keycloak and ai_chat databases and roles use the same persistent server. The chat application has not yet been wired to its database. Realm import and database initialization happen on initial startup; existing persisted databases are not reinitialized by changing .env. Use docker compose stop to pause the stack; do not use down -v unless intentionally deleting all local data.

The React login integration, JWT enforcement, chat history schema and tests are pending. Runtime verification on the developer machine is required.
