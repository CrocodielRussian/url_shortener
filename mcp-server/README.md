# URL Shortener MCP Server

Standalone Kotlin MCP adapter for the URL Shortener Spring Boot API.

The server exposes a stateless Streamable HTTP endpoint at POST /mcp.

It validates a Keycloak access token with audience url-shortener-mcp, checks the required URL scope, exchanges the token for an API token with audience url-shortener-api, and calls the Spring Boot API.

## Tools

| Tool | Scope | Operation |
|---|---|---|
| list_my_urls | url:read | List the current user's URLs |
| find_url | url:read | Find one owned URL |
| create_short_url | url:write | Create a short URL |
| delete_url | url:delete | Delete one owned URL |
| clear_my_urls | url:delete | Delete all owned URLs after confirmation |

## Configuration

Required variable: KEYCLOAK_CLIENT_SECRET

Common variables:

PORT=3000
BACKEND_URL=http://localhost:8080
OAUTH_ISSUER=http://localhost:8081/realms/url-shortener
OAUTH_MCP_AUDIENCE=url-shortener-mcp
OAUTH_API_AUDIENCE=url-shortener-api
MCP_RESOURCE=http://localhost:3000/mcp
KEYCLOAK_CLIENT_ID=url-shortener-mcp
MCP_ALLOWED_HOSTS=localhost,127.0.0.1,[::1]
MCP_ALLOWED_ORIGINS=http://localhost:6274,http://localhost:6277

## Run locally

set KEYCLOAK_CLIENT_SECRET=change-me
gradle installDist
build/install/url-shortener-mcp/bin/url-shortener-mcp

## Security model

- The MCP server never accesses PostgreSQL or Redis.
- The original bearer token is never sent to the backend.
- The backend receives only the exchanged API token.
- Ownership is enforced by Spring Boot using the JWT subject.
- Tokens and client secrets must not be logged.
