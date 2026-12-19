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

## Step 2.3 · Customer registration

After building and starting User Service, run this example twice with a disposable local account. The first request creates a row and the second returns a conflict. The gateway has no registration route yet.

```sh
curl -i http://localhost:8081/api/v1/auth/register \
  -H 'Content-Type: application/json' \
  -d '{"name":"Sam","email":"sam@example.org","password":"local-example-only"}'
```

| Result | HTTP | Body |
|---|---|---|
| Created | 201 | id, name, normalized email and CUSTOMER role |
| Validation failure or unsupported field | 400 | INVALID_REQUEST with invalid field names when available |
| Duplicate email | 409 | EMAIL_ALREADY_EXISTS |

The request record trims names and email addresses. Names support up to 100 characters, emails up to 254. Passwords retain whitespace and require at least 12 Java string units and at most 72 UTF-8 bytes. These are initial project choices. BCrypt limits input by bytes. The DTO redacts its string representation and the response excludes credentials. Unknown JSON fields are rejected throughout User Service, including role. The explicit 409 makes existing email addresses discoverable. Reassess this trade-off and add throttling before public deployment.

```mermaid
sequenceDiagram
    participant C as Client
    participant M as Spring MVC
    participant A as AuthService
    participant P as PostgreSQL
    C->>M: POST register
    M->>M: Deserialize and validate
    M->>A: Valid RegisterRequest
    A->>A: BCrypt hash and normalize email
    A->>P: Insert customer on conflict do nothing
    alt One row inserted
        P-->>A: 1
        A-->>C: 201 via UserResponse
    else Email already exists
        P-->>A: 0
        A-->>C: 409 via controller advice
    end
```

The transaction starts at the repository method so password hashing finishes before a connection is needed. The insert targets the existing lower(email) index. Two concurrent callers may both see an unused address if they check first. A single insert lets PostgreSQL resolve the race. Other constraints still raise errors. This SQL is PostgreSQL-specific and bypasses JPA lifecycle callbacks, so the insert supplies the UUID and role and uses database timestamp defaults.

The integration test releases two HTTP clients through a barrier on Java 21 virtual threads and requires one 201 and one 409. This verifies a concurrent request scenario, not throughput.

```sh
./mvnw -pl user-service -Dtest=RegistrationTests test
```

## Step 2.4 · Login and token issuance

Run the Step 2.1 build and Compose commands, then register the disposable account from Step 2.3. In Postman send POST http://localhost:8081/api/v1/auth/login with a JSON body.

```json
{"email":"sam@example.org","password":"local-example-only"}
```

The 200 response contains accessToken, refreshToken, tokenType (Bearer) and expiresIn (900 seconds by default). Cache-Control is no-store. Keep both tokens private. Missing or malformed fields return 400. Unknown accounts and incorrect passwords return the same 401 INVALID_CREDENTIALS. Public clients should omit stale Authorization headers on login. Refresh, logout and profile endpoints come later.

```mermaid
sequenceDiagram
    participant C as Client
    participant A as AuthService
    participant D as DaoAuthenticationProvider
    participant U as UserDetailsService
    participant T as TokenIssuer
    participant P as PostgreSQL
    C->>A: Login via validated controller
    A->>D: Authenticate via ProviderManager
    D->>U: Load normalized email
    U->>P: Read user
    U-->>D: UUID, password hash and role
    D->>D: BCrypt matches
    alt Invalid credentials
        D-->>C: Generic 401 via controller advice
    else Authenticated
        D-->>A: Authenticated principal
        A->>T: Issue token pair
        T->>T: Sign access JWT and generate random refresh token
        T->>P: Commit refresh digest and new family
        T-->>C: 200 via controller
    end
```

### Trust and storage

Spring Security's existing resource server starter supplies Nimbus JOSE support. PasswordAuthentication registers a UserDetailsService lambda and a ProviderManager. The lookup uses email, but the authenticated principal name is the stable user UUID. The signed JWT includes the UUID, roles, issuer, audience, issue time, expiry and a unique ID. It contains no password hash or email. A signature authenticates the claims without hiding them.

JwtConfig restricts verification to RS256, checks the issuer orderflow-user-service and audience orderflow-api, requires a subject and expiry and uses zero clock skew. Keep clocks synchronized. SecurityConfig maps CUSTOMER to ROLE_CUSTOMER. The integration test uses a test-only route to verify the complete filter chain.

Each login gets 32 random bytes encoded as an opaque URL-safe refresh token. Only its SHA-256 digest reaches PostgreSQL. A random token has high entropy, while human-chosen passwords require slow verification with BCrypt. A new family ID separates sessions. The save commits before the response is returned. This step does not implement refresh-token redemption.

### Key and lifetime configuration

| Spring property | Default | Notes |
|---|---|---|
| orderflow.jwt.private-key | Generated in memory | Use a file URI for an externally mounted PKCS#8 RSA private key of at least 2048 bits |
| orderflow.jwt.access-ttl | 15m | At least one second |
| orderflow.jwt.refresh-ttl | 7d | Longer than the access lifetime |

The default local key changes on restart. For a stable key, run the JAR with a protected file outside the repository. Stop the Compose copy of User Service first to free port 8081. In a container, mount the key read-only and use its in-container file URI. A supplied unreadable key fails startup.

```sh
java -jar user-service/target/user-service-0.1.0-SNAPSHOT.jar --orderflow.jwt.private-key=file:/absolute/path/to/signing.pem
```

Before deployment, provision durable key material, publish only public verification keys to other services and plan key rotation. Independent ephemeral keys make tokens fail across replicas. Use TLS outside local development.

### Verification

```sh
./mvnw -pl user-service -Dtest=LoginTests,JwtConfigTests test
```

Tests exercise valid credentials, generic errors, input validation, database digest storage, the role mapping and rejection of tampered, expired, wrong-issuer and wrong-audience access tokens. A separate key-loading test reconstructs the same public key across configurations.
