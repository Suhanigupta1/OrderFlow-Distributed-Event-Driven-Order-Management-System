# Milestone 2 · User Service

## Step 2.1 · Request security

Read [SecurityConfig](../../user-service/src/main/java/com/orderflow/user/security/SecurityConfig.java) alongside [its tests](../../user-service/src/test/java/com/orderflow/user/security/SecurityConfigTests.java).

```mermaid
flowchart TD
    A[Request on port 8081] --> B[Spring Security filter chain]
    B --> C{GET health, liveness or readiness?}
    C -->|Yes| D[Actuator]
    C -->|No| E{Authenticated request?}
    E -->|No| F[401 ProblemDetail and Bearer challenge]
    E -->|Yes| G[Spring MVC]
```

The servlet filters run before MVC chooses a controller. That explains why a request to the future profile endpoint already returns 401. Spring's internal error dispatch can render the original error. A direct request to /error still needs authentication.

The security starter supplies the filter chain and BCrypt. A PasswordEncoder bean lets the registration service depend on the interface. BCrypt generates a fresh salt on every encode call, so verify passwords with matches. The validation starter will support request constraints. The resource server starter supplies bearer token and JOSE support for the JWT step. No production authentication mechanism is enabled yet. Spring Security Test injects a principal for one request in a test-only controller.

SessionCreationPolicy.STATELESS prevents Spring Security from storing authentication in an HTTP session. Form login, Basic authentication, request caching and default logout are disabled. The API will take credentials explicitly through headers or JSON. Reassess CSRF protection before adding browser-managed credentials such as cookies.

The authentication entry point writes 401 for anonymous requests. The access denied handler handles a future authenticated principal with insufficient permissions. Both operate outside controller exception handling. Role restrictions come later.

## Verify locally

Run from the repository root with Docker running and .env configured as described in the [README](../../README.md).

```sh
./mvnw -pl user-service -am clean verify
docker compose --profile apps up -d --build user-service
# Once the service has started
curl -i http://localhost:8081/actuator/health/readiness
curl -i http://localhost:8081/api/v1/users/me
```

Expect HTTP 200 for readiness when PostgreSQL is available. Expect HTTP 401 with a Bearer challenge and application/problem+json for the profile request. No token can authenticate a real client at this step.
