# Local Kubernetes Chat Mode

Runtime-verified local-only deployment for Docker Desktop Kubernetes. This is not a cloud deployment or a production configuration.

## Prerequisites
- Docker Desktop Kubernetes enabled, kubectl context docker-desktop, and a default dynamic storage class.
- Local images ai-studio-api-gateway:latest, ai-studio-ai-text-service:latest, ai-studio-frontend:latest built for Chat Mode and visible to the Kubernetes node. If pods report ErrImageNeverPull, the local image store is not shared; resolve that before proceeding.
- Native Ollama reachable at host.docker.internal:11434 from a pod. Do not expose unauthenticated inference to the LAN.
- Stop the existing application and Compose infrastructure before running the Kubernetes version. The 3 GiB WSL memory cap may be insufficient for Kubernetes overhead; manifest resource limits are not measured consumption.

## Automated startup

From the repository root, after stopping Compose/native applications:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/local/start-kubernetes-chat.ps1
```

The script creates or reuses local credentials, deploys the workloads, verifies connectivity and starts localhost-only port forwards. Register a new account; Compose identities and data are separate.

## Render without deploying
From repository root:
```powershell
kubectl kustomize deployment/kubernetes/chat
```

The manifests deliberately contain no Secret values. The following manual setup is for an isolated local development cluster only. Generate four independent random passwords and keep them in a private local env file outside the repository with these names: POSTGRES_PASSWORD, KEYCLOAK_DB_PASSWORD, CHAT_DB_PASSWORD, KEYCLOAK_ADMIN_PASSWORD. Use plain KEY=value lines. Reuse the same file for the lifetime of this separate PostgreSQL volume. Do not share or commit it.

```powershell
kubectl config current-context
# Continue only if the output is docker-desktop.
kubectl apply -f deployment/kubernetes/chat/namespace.yaml
kubectl -n ai-studio-chat create secret generic ai-studio-secrets --from-env-file="$HOME/ai-studio-k8s.env"
kubectl apply -k deployment/kubernetes/chat
kubectl -n ai-studio-chat get pods,pvc,svc
```

Initial PostgreSQL bootstrapping creates the chat and Keycloak databases and enables pgvector. Keycloak uses its default theme and imports the same public PKCE client settings. Existing Docker Compose users, conversations, images and documents are not imported. Restart failed pods if dependencies were not ready; inspect logs locally without sharing secrets.

Use two separate PowerShell windows for localhost-only port forwarding:
```powershell
kubectl -n ai-studio-chat port-forward svc/keycloak 8180:8080 --address 127.0.0.1
kubectl -n ai-studio-chat port-forward svc/frontend 3000:3000 --address 127.0.0.1
```
Open http://localhost:3000, register a test account, and test chat and document retrieval.

## Stop without deleting persistent data
Close the port forwards and scale application workloads down:
```powershell
kubectl -n ai-studio-chat scale deployment --all --replicas=0
kubectl -n ai-studio-chat scale statefulset postgres --replicas=0
```
Reapply Kustomize to restore replicas. Do not delete the namespace or PVC unless you explicitly intend to remove the separate Kubernetes database.

## Bootstrap recovery

If initial PostgreSQL setup was interrupted, preserve the PVC and existing Secret. Ensure the shell script uses LF line endings (enforced by repository .gitattributes), apply the manifests and run the idempotent bootstrap explicitly:

```powershell
kubectl --context docker-desktop apply -k deployment/kubernetes/chat
kubectl --context docker-desktop -n ai-studio-chat rollout status statefulset/postgres --timeout=180s
kubectl --context docker-desktop -n ai-studio-chat exec postgres-0 -- sh /docker-entrypoint-initdb.d/01-init.sh
```

After successful initialization, restart the Keycloak and text deployments. The bootstrap creates missing roles/databases and does not rotate existing credentials.

## Verified runtime

Docker Desktop Kubernetes v1.34.1, single-node kubeadm: five ready pods, bound 5 GiB hostpath PVC, gateway/Keycloak/Ollama connectivity, anonymous request rejection, manual registration and authenticated chat. Conversation history and continued chat were confirmed after PostgreSQL pod recreation with the original PVC.

## Limitations
Only Chat Mode is included. The image worker is intentionally excluded until a host memory guard is available in Kubernetes. Resource consumption varies by host; the verified local runtime is not a production benchmark. No EKS, paid infrastructure, public ingress or external load balancer is configured. Secrets are Kubernetes Secrets, not an encrypted external secret manager. No production availability claims.
