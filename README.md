<p align="left">
  <img src="https://img.shields.io/badge/Backend-Spring Boot-4169E1?style=for-the-badge&logo=spring&logoColor=white" alt="Spring Boot" />
  <img src="https://img.shields.io/badge/Database-PostgreSQL-4169E1?style=for-the-badge&logo=postgresql&logoColor=white" alt="PostgreSQL" />
  <img src="https://img.shields.io/badge/Cache-Redis-DC382D?style=for-the-badge&logo=redis&logoColor=white" alt="Redis" />
  <img src="https://img.shields.io/badge/Proxy-Nginx-009639?style=for-the-badge&logo=nginx&logoColor=white" alt="Nginx" />
    <img src="https://img.shields.io/badge/Orchestration-Kubernetes-009639?style=for-the-badge&logo=kubernetes&logoColor=white" alt="Kubernetes" />
</p>

# URL Shortener

A URL shortener with an Angular web interface, a Spring Boot REST API, and a standalone Kotlin MCP adapter. Keycloak handles sign-in and registration; authenticated users can create, list, retrieve, and delete their own links. Short links redirect publicly without signing in.

## Components

| Component | Technology | Purpose |
| --- | --- | --- |
| Web application | Angular 21, TypeScript | Sign-in and link management |
| API | Java 21, Spring Boot 3.3, Spring Security | URL storage, ownership checks, and redirects |
| Identity provider | Keycloak | OpenID Connect login and access tokens |
| Database | PostgreSQL | Users and URL mappings |
| Cache | Redis | URL lookup caching |
| MCP adapter | Kotlin, Ktor, MCP Kotlin SDK | URL tools for MCP clients |
| Web server | Nginx | Serves Angular and proxies API and redirect requests |
| Deployment | Docker images, Kubernetes manifests | Container builds and cluster configuration |

The browser uses Keycloak with PKCE (`S256`). The API validates the token's issuer, audience, and scopes, and associates users with the JWT subject. The MCP adapter exchanges incoming MCP tokens for API tokens before calling the backend.

## Repository layout

```text
frontend/                 Angular application
src/main/java/com/mikle/   Spring Boot controllers, services, persistence, and security
src/main/resources/       Backend configuration and migration SQL
mcp-server/               Standalone Kotlin MCP application and tests
nginx/                    Frontend image and reverse proxy configuration
k8s/                      Kubernetes deployments, services, configuration, and ingress
Dockerfile                Backend image
build.gradle              Backend build
```

## Local development

Use JDK 21 and a Node.js version supported by the checked-in Angular dependencies (`^20.19.0`, `^22.12.0`, or `>=24.0.0`). The frontend declares npm 11.1.0. PostgreSQL, Redis, and a configured Keycloak instance must be reachable when you run the applications locally.

The examples below use Bash. Run them from the repository root unless indicated otherwise. There is no Docker Compose file in this repository.

### 1. Configure Keycloak

The repository does not include a realm export. Create and configure the following in your Keycloak instance:

- Realm: `url-shortener`.
- Public browser client: `url-shortener-web`, with the authorization code flow and PKCE. Allow `http://localhost:4200/*` as a redirect URI and `http://localhost:4200` as a web origin for local development.
- API audience: `url-shortener-api`.
- Scopes: `url:read`, `url:write`, and `url:delete`. Configure scope and audience mappings so browser access tokens contain the required claims.
- A test user, or enable realm self-registration to use the application's registration action.

For the optional MCP adapter, also configure a confidential `url-shortener-mcp` client, an MCP audience of the same name, and token exchange into the API audience. Its client secret is supplied separately to the adapter.

### 2. Start the backend

Create an empty PostgreSQL database named `urldb` and a database user with access to it. Supply connection settings and the public Keycloak issuer URL:

```bash
export SPRING_DATASOURCE_URL='jdbc:postgresql://localhost:5432/urldb'
export SPRING_DATASOURCE_USERNAME='your-database-user'
export SPRING_DATASOURCE_PASSWORD='your-database-password'
export SPRING_REDIS_HOST='localhost'
export SPRING_REDIS_PORT='6379'
export KEYCLOAK_ISSUER='http://localhost:8081/realms/url-shortener'
export KEYCLOAK_JWK_SET_URI='http://localhost:8081/realms/url-shortener/protocol/openid-connect/certs'
export APP_BASE_URL='http://localhost:8080'
export CORS_ALLOWED_ORIGINS='http://localhost:4200'

./gradlew bootRun
```

The API listens on `http://localhost:8080`. `APP_BASE_URL` controls the origin of generated short links; it must point to a server that routes `/{shortCode}` to the backend.

The default schema mode is Hibernate `update`. A migration SQL file exists under `src/main/resources/db/migration/`, but the backend build does not currently include Flyway, so that file is not automatically executed.

### 3. Start the frontend

In [frontend/src/environments/environment.ts](frontend/src/environments/environment.ts), set:

- `apiUrl` to `http://localhost:8080`.
- `keycloak.url` to your Keycloak origin, such as `http://localhost:8081`.

The default empty `apiUrl` uses same-origin requests and requires a reverse proxy. The Angular development server has no API proxy configured.

```bash
cd frontend
npm ci
npm start
```

Open `http://localhost:4200` and sign in through Keycloak.

### 4. Start the MCP adapter (optional)

```bash
export KEYCLOAK_CLIENT_SECRET='your-mcp-client-secret'
export OAUTH_ISSUER='http://localhost:8081/realms/url-shortener'
export BACKEND_URL='http://localhost:8080'
(cd mcp-server && ./gradlew run)
```

The adapter exposes stateless Streamable HTTP at `http://localhost:3000/mcp`. Clients must supply an access token with audience `url-shortener-mcp` and the appropriate URL scopes.

| Tool | Required scope |
| --- | --- |
| `list_my_urls` | `url:read` |
| `find_url` | `url:read` |
| `create_short_url` | `url:write` |
| `delete_url` | `url:delete` |
| `clear_my_urls` | `url:delete` (also requires confirmation) |

See [mcp-server/README.md](mcp-server/README.md) for adapter details and [AppConfig.kt](mcp-server/src/main/kotlin/com/mikle/mcp/config/AppConfig.kt) for its environment variables.

## REST API

URL management requests require `Authorization: Bearer <access-token>`. Tokens must have audience `url-shortener-api` by default. Authentication and registration happen through Keycloak; the backend does not provide `/api/auth/login` or `/api/auth/register`.

| Method | Path | Scope | Success response |
| --- | --- | --- | --- |
| `POST` | `/api/url` | `url:write` | `201`, URL object |
| `GET` | `/api/url/my` | `url:read` | `200`, array of URL objects |
| `GET` | `/api/url/{id}` | `url:read` | `200`, owned URL object |
| `DELETE` | `/api/url/{id}` | `url:delete` | `204` |
| `DELETE` | `/api/url` | `url:delete` | `204`, clears the current user's links |
| `GET` | `/{shortCode}` | Public | `302`, with the original URL in `Location` |

Create a link using an API access token obtained through Keycloak:

```bash
export ACCESS_TOKEN='your-api-access-token'
curl -i http://localhost:8080/api/url \
  -H "Authorization: Bearer $ACCESS_TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"url":"https://example.com/very/long/link"}'
```

Example response (the ID and code vary):

```json
{
  "id": 1,
  "shortUrl": "http://localhost:8080/a1b2c3d4",
  "longUrl": "https://example.com/very/long/link"
}
```

The URL must be nonblank, start with `http://` or `https://`, and contain at most 2,048 characters. Creating the same URL again for the same user returns the existing mapping. Retrieving or deleting an ID that the user does not own returns `404`.

Public redirect routes accept eight lowercase hexadecimal characters. A missing mapping returns `404`.

## Backend configuration

Settings are defined in [application.yml](src/main/resources/application.yml).

| Environment variable | Default / requirement |
| --- | --- |
| `SPRING_DATASOURCE_URL` | Required PostgreSQL JDBC URL |
| `SPRING_DATASOURCE_USERNAME` | Required |
| `SPRING_DATASOURCE_PASSWORD` | Required |
| `SPRING_REDIS_HOST` | Required |
| `SPRING_REDIS_PORT` | Required |
| `SERVER_PORT` | `8080` |
| `APP_BASE_URL` | `https://urlshortener.local` |
| `CORS_ALLOWED_ORIGINS` | `https://urlshortener.local`; comma-separated origins |
| `KEYCLOAK_ISSUER` | `https://keycloak.urlshortener.local/realms/url-shortener` |
| `KEYCLOAK_JWK_SET_URI` | `http://keycloak:8080/realms/url-shortener/protocol/openid-connect/certs` |
| `KEYCLOAK_API_AUDIENCE` | `url-shortener-api` |
| `SPRING_JPA_HIBERNATE_DDL_AUTO` | `update` |
| `SPRING_JPA_SHOW_SQL` | `false` |
| `SPRING_CACHE_REDIS_TTL` | `3600000` milliseconds |

The issuer must exactly match the token's `iss` claim. The JWK endpoint must be reachable from the backend; it may use an internal address.

## Build and checks

Both JVM projects include a Gradle 8.14.3 wrapper. Set `JAVA_HOME` to a full JDK 21 installation. The first run downloads Gradle and build dependencies.

```bash
# Backend
./gradlew test
./gradlew integrationTest

# Standalone MCP project
(cd mcp-server && ./gradlew test)
(cd mcp-server && ./gradlew integrationTest)

# Frontend
cd frontend
npm ci
npm run build
npm test -- --watch=false
```

The JVM `test` tasks run without external services. The backend's `integrationTest` task requires access to a running Docker daemon. Testcontainers starts PostgreSQL 16 and Redis 7 on mapped ports, and Hibernate creates the test schema. The MCP `integrationTest` task starts local HTTP fixtures on ephemeral ports and runs without Docker or a Keycloak installation.

Each project's HTML reports are under `build/reports/tests/test/` and `build/reports/tests/integrationTest/`. Use `./gradlew build` inside either JVM project to run its standard build and unit tests.

Build container images from the repository root:

```bash
docker build -t url-backend:local .
docker build -f nginx/Dockerfile -t url-nginx:local .
docker build -t url-mcp-server:local mcp-server
```

The Nginx image builds the frontend with the production environment, whose Keycloak URL is `https://auth.urlshortener.ru`. Update [environment.prod.ts](frontend/src/environments/environment.prod.ts) to match your deployment before building.

## Kubernetes deployment

[k8s/](k8s/) contains manifests for the `urlshorter` namespace, PostgreSQL storage, Redis, Keycloak, the backend, Nginx, and the MCP adapter. The ingress hosts are `urlshortener.local`, `keycloak.urlshortener.local`, and `mcp.urlshortener.local`.

Before applying the manifests:

1. Make the three application images available on cluster nodes. The manifests use `imagePullPolicy: Never`; load the images locally or change the image references and pull policy for a registry.
2. Configure an Nginx ingress controller, host resolution, and a `urlshortener-tls` TLS secret in the namespace.
3. Supply the database, Keycloak, and MCP secrets referenced by the deployments, and configure the Keycloak realm and clients described above.
4. Align the frontend's production Keycloak URL with the local ingress hostname.
5. Update the MCP ConfigMap to use the variables read by `AppConfig.kt`, including `PORT`, `OAUTH_ISSUER`, `OAUTH_TOKEN_ENDPOINT`, `MCP_RESOURCE`, `MCP_ALLOWED_HOSTS`, and `MCP_ALLOWED_ORIGINS`. Its current `SERVER_PORT` and `KEYCLOAK_*` issuer/endpoint settings do not configure those fields.
6. Align the MCP Service's `targetPort: http` with the deployment's container port, currently named `https`, so service traffic can reach port 3000.

After preparing those settings:

```bash
kubectl apply -f k8s/namespace.yaml
kubectl apply -R -f k8s/
kubectl get pods,services,ingress -n urlshorter
```

The manifests need the configuration above before the application is usable; applying them alone does not provision the Keycloak realm or clients.
