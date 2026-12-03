FROM node:22-alpine AS build
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci
COPY . .
ARG VITE_AI_STUDIO_MODE=chat
ARG VITE_KEYCLOAK_URL=http://localhost:8180
ENV VITE_AI_STUDIO_MODE=$VITE_AI_STUDIO_MODE VITE_KEYCLOAK_URL=$VITE_KEYCLOAK_URL
RUN npm run build
FROM node:22-alpine
WORKDIR /app
COPY --from=build /app/dist ./dist
COPY server.mjs .
USER node
ENV FRONTEND_HOST=0.0.0.0
EXPOSE 3000
CMD ["node","server.mjs"]
