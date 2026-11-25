# AI Studio — Cloud-Native Generative AI Platform

A Java and React AI application being evolved into a cloud-native platform.

## Status

The existing application supports chat, recipe generation and image generation through an external Cloudflare Worker. Source import is pending. Microservices, RAG, Docker, Kubernetes and CI/CD are planned, not yet implemented or verified.

## Roadmap

- Secure configuration and import existing source.
- Extract text and image services and API gateway.
- Add authentication, conversation persistence, streaming and document RAG.
- Add asynchronous image jobs, Redis and object storage.
- Containerize and verify local Kubernetes deployment.
- Add automated tests, monitoring and CI/CD.
- Evaluate AWS deployment and Terraform.

## Configuration

See `.env.example` for variable names. Set values in your environment before running the application; never commit real credentials. Rotate previously exposed API keys. The external AI providers and model configuration still require live verification.
