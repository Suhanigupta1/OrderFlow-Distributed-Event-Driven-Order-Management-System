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

## Step 2.2 · Persistence

Flyway applies [V2](../../user-service/src/main/resources/db/migration/V2__create_refresh_tokens.sql) after V1. Hibernate checks both entity mappings at startup with ddl-auto=validate. The existing JPA, PostgreSQL and Flyway dependencies cover this step.

```mermaid
erDiagram
    USERS ||--o{ REFRESH_TOKENS : owns
    USERS {
        uuid id PK
        text email
        text password_hash
        text role
    }
    REFRESH_TOKENS {
        uuid id PK
        uuid user_id FK
        varchar token_hash UK
        uuid family_id
        timestamptz created_at
        timestamptz expires_at
        timestamptz revoked_at
    }
```

### Follow a database operation

1. A new User gets the CUSTOMER role. EnumType.STRING stores the name, so reordering Java enum constants cannot reinterpret existing rows. Hibernate generates UUIDs and audit timestamps. The protected no-argument constructor lets JPA materialize existing records.
2. UserRepository uses lower(email) to match the V1 expression index. Two competing registrations can both pass an existence check. The unique index decides which insert succeeds. The registration step will translate that constraint violation to HTTP 409.
3. Each refresh token points to one user through a lazy many-to-one relationship. A user lookup does not load session history. Resolve any required lazy data within a transaction because open-in-view is disabled.
4. Store a lowercase, 64-character hexadecimal digest of a high-entropy random token. The database checks format and uniqueness. The future issuer is responsible for hashing before persistence. BCrypt remains appropriate for human-chosen passwords.
5. The token is inactive at its exact expiry time. Repeated revocation preserves the first timestamp. The family ID groups replacements for one session. Separate indexes support user session lookup, family investigation and expiry scans.

### Transaction boundary for future rotation

Spring Data generates the repository implementations. The token query requests PESSIMISTIC_WRITE. The caller must hold a transaction across lookup, validation, revocation and replacement. A second transaction targeting the same token waits until the first completes. This row lock alone cannot serialize every operation involving different members of a family. Reuse handling and concurrent rotation tests belong to Step 2.5.

### Reproduce the checks

Run the build and start commands above to apply V2 locally. Inspect migration history and indexes without querying account data.

```sh
./mvnw -pl user-service -Dtest=PersistenceTests test
docker compose exec db psql -U user_app -d user_db -c 'SELECT version, description, success FROM flyway_schema_history ORDER BY installed_rank'
docker compose exec db psql -U user_app -d user_db -c '\d refresh_tokens'
```

The repository tests flush writes and clear the persistence context before reading back records. Otherwise, a test could simply read the same in-memory entity and miss a broken database mapping.
