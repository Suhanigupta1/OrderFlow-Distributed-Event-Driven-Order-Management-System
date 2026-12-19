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

The servlet filters run before MVC chooses a controller. That explains why a request to the profile endpoint without credentials already returns 401. Spring's internal error dispatch can render the original error. A direct request to /error still needs authentication.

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

The 200 response contains accessToken, refreshToken, tokenType (Bearer) and expiresIn (900 seconds by default). Cache-Control is no-store. Keep both tokens private. Missing or malformed fields return 400. Unknown accounts and incorrect passwords return the same 401 INVALID_CREDENTIALS. Public clients should omit stale Authorization headers on login. Refresh and logout are covered in Step 2.5. Use the access token for the profile endpoint in Step 2.6.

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

Each login gets 32 random bytes encoded as an opaque URL-safe refresh token. Only its SHA-256 digest reaches PostgreSQL. A random token has high entropy, while human-chosen passwords require slow verification with BCrypt. A new family ID separates sessions. The save commits before the response is returned. See Step 2.5 for redemption.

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

## Step 2.5 · Refresh-token rotation and logout

In Postman, log in and copy the refresh token into a private variable named refreshToken. Select No Auth and JSON for both calls. A stale Authorization header can cause Spring Security to reject the request before it reaches the controller.

```json
{"refreshToken":"{{refreshToken}}"}
```

| POST endpoint | Expected result |
|---|---|
| /api/v1/auth/refresh | 200 and a new token pair with Cache-Control set to no-store |
| /api/v1/auth/logout | 204 and an empty body, including for an unknown or previously revoked token |

Send the **latest** refresh token to logout. After rotation replace both client tokens together. Missing, blank or oversized fields return 400. Unknown, expired and revoked tokens return the same 401 INVALID_REFRESH_TOKEN on refresh. Logout clears the server-side refresh session. Discard both tokens on the client. A previously signed access JWT remains usable until its own expiry, typically up to 15 minutes.

### Concurrency walkthrough

```mermaid
sequenceDiagram
    participant A as Request A
    participant DB as PostgreSQL
    participant B as Request B
    A->>DB: Lock account and read token T1 for update
    B->>DB: Wait for same account lock
    A->>DB: Revoke T1, flush, insert T2, commit
    DB-->>A: Return new pair
    DB-->>B: Read T1 after commit
    B->>DB: Detect reuse, revoke family including T2, commit
    DB-->>B: Return 401
```

A login starts a family with a fixed seven-day default lifetime. The replacement inherits the initial expiry, picks up the current account role and gets a fresh JWT ID and random refresh secret. PostgreSQL stores only refresh digests. V3 adds a partial unique index so there can be at most one unrevoked row per family. The explicit flush writes the old revocation before Hibernate queues the successor insert. Flush does not commit the transaction.

Locking only the submitted token would let a replay of T1 race with a rotation of T2. Acquiring the stable user lock first serializes both generations. The next query sees committed changes under PostgreSQL READ COMMITTED. This also briefly serializes refresh and logout across devices belonging to the same account. Only the matching family is revoked. A dedicated session row could narrow lock scope if measurements justify it.

The service uses noRollbackFor on InvalidRefreshTokenException so the security action survives the error response. Other runtime errors, including signing or insert failures, roll back the revocation. Retain revoked rows through family expiry to detect reuse. A cleanup job remains future work.

Strict reuse detection treats accidental simultaneous requests and a stolen token alike. Only send one refresh request per session at a time. If its response is lost, repeating the old request can force a new login. This trades retry convenience for immediate family revocation.

### Build and verify

```sh
./mvnw -pl user-service -am clean verify
docker compose --profile apps up -d --build user-service
curl -fsS http://localhost:8081/actuator/health/readiness
```

Run LoginTests to reproduce the concurrent HTTP test, family revocation across generations, expiry, idempotent logout and isolation between two logins.

## Step 2.6 · Current user profile

Log in, then select Bearer Token in Postman and supply the **accessToken** value. Send GET http://localhost:8081/api/v1/users/me with no body. The response contains only id, name, email and role. Cache-Control is no-store.

```mermaid
sequenceDiagram
    participant C as Client
    participant S as Spring Security
    participant M as UserController
    participant U as UserService
    participant P as PostgreSQL
    C->>S: GET /api/v1/users/me with Bearer JWT
    S->>S: Validate signature, issuer, audience, expiry and UUID subject
    S->>S: Map roles and check method authorization
    S->>M: Inject authenticated JWT
    M->>U: Request profile for JWT subject
    U->>P: Find user by primary key
    P-->>U: Current account
    U-->>C: 200 with UserResponse via controller
```

Spring Security stores the verified authentication in the request's security context, normally accessed via SecurityContextHolder. The MVC argument resolver injects its principal with @AuthenticationPrincipal. This keeps the controller independent of static context access. @EnableMethodSecurity activates the @PreAuthorize check for CUSTOMER or ADMIN. Spring adds the ROLE_ prefix when evaluating hasAnyRole.

Authorization and ownership answer different questions. The role allows calling the method. Only the verified subject selects a row. Even an administrator cannot choose a different profile by sending a query parameter or identity header. The service maps the record inside a read-only transaction. Reading from PostgreSQL costs one lookup but avoids stale profile fields and putting email into the JWT. Role authorization still uses the signed role until token expiry or renewal.

| Result | Meaning |
|---|---|
| 200 | Current profile returned |
| 401 | Credentials missing or invalid, malformed subject, or account no longer exists |
| 403 | Valid authentication without CUSTOMER or ADMIN authority |

### Build and verify

```sh
./mvnw -pl user-service -Dtest=ProfileTests test
./mvnw -pl user-service -am clean verify
docker compose --profile apps up -d --build user-service
curl -i http://localhost:8081/api/v1/users/me
```

The last command intentionally omits credentials and should return 401. ProfileTests uses PostgreSQL and real signed JWTs to verify customer and administrator ownership, current data, forbidden roles and invalid identities.

## Step 2.7 · Authentication verification

### Reproduce the checks

Run from the repository root with Java 21 and Docker running. Mockito and JUnit Jupiter come from the existing Boot test starter. JaCoCo runs as a Maven build plugin for User Service. Its test agent records executed bytecode and its verify goal produces HTML, XML and CSV reports.

```sh
# Fast service tests without Docker
./mvnw -pl user-service -Dtest=AuthServiceTests,TokenIssuerTests test
# HTTP lifecycle and rollback against disposable PostgreSQL
./mvnw -pl user-service -Dtest=AuthenticationLifecycleTests test
# Clean build and coverage report for the entire User Service
./mvnw -pl user-service -am clean verify
# On macOS
open user-service/target/site/jacoco/index.html
```

Run clean verify for a fresh measurement. A selective test run measures only the paths it exercises. Maven clean removes previous reports. Generated reports stay under target and out of Git.

### Why the tests use different boundaries

| Boundary | Evidence | Limitation |
|---|---|---|
| JUnit and Mockito | A failed password check never invokes token issuance. Registration passes the encoded password to persistence. Non-role authorities stay out of role claims. | Mocks cannot demonstrate a database rollback. |
| Spring MVC security tests | The filter chain protects private paths and keeps health probes public. | A mock principal bypasses signature validation. |
| Testcontainers and HTTP | Requests traverse the real web server, security chain, JPA and PostgreSQL. Login, profile, refresh and logout work together for a registered account. | Covers User Service directly. Gateway routing, browser storage and multi-replica behavior remain untested. |

### What happens when the signing provider fails?

```mermaid
sequenceDiagram
    participant C as Client
    participant S as RefreshTokenService
    participant DB as PostgreSQL
    participant E as JWT encoder
    C->>S: Refresh T1
    S->>DB: Lock and flush revocation of T1
    S->>E: Sign replacement access token
    E-->>S: JwtEncodingException
    S->>DB: Roll back
    S-->>C: 500 TOKEN_ISSUANCE_FAILED
    C->>S: Retry T1 after signer recovery
    S-->>C: 200 with replacement pair
```

The rollback test uses a Mockito spy to fail one signing call. It checks the committed token row from outside the request transaction and retries through HTTP. A flush sends SQL to PostgreSQL. Only commit makes the revocation permanent. Replay deliberately commits revocation on a 401, while an infrastructure failure rolls it back. A lost HTTP response after a successful commit has different semantics and must follow the strict reuse policy from Step 2.5.

### Review notes

- TokenIssuer now filters authorities by the ROLE_ prefix before stripping it. Blind substring extraction could turn a future scope into a role or fail on a short authority.
- Credential-bearing records redact their string representations. The signing error handler logs a fixed diagnostic and returns a generic problem response. Avoid enabling request body, Authorization header or SQL bind-value logging in deployment.
- Logout blocks renewal. The lifecycle test also confirms an existing access JWT still works immediately after logout. Short access lifetimes bound that window.
- The HTTP test exercises the actual Spring transaction proxy. Keep signing errors outside the noRollbackFor exception class and handle them at the web boundary.

### Measured results · Step 2.7

The clean User Service verify run passed 42 tests with zero failures, errors or skips. JaCoCo 0.8.13 reported the following module totals from target/site/jacoco/jacoco.xml. These are test coverage measurements for this step, not performance results.

| Counter | Covered | Total | Coverage |
|---|---:|---:|---:|
| Lines | 244 | 251 | 97.2% |
| Branches | 42 | 56 | 75.0% |
| Instructions | 1166 | 1196 | 97.5% |
| Methods | 94 | 95 | 98.9% |
| Classes | 21 | 21 | 100% |

Fourteen branch outcomes remain uncovered. Examples include invalid token timestamp ordering, missing claims and invalid key configuration. A line can execute while only one side of its condition runs. Inspect the highlighted branches in the HTML report before prioritizing new tests.

During review, DEBUG logging of test HTTP maps exposed disposable passwords and tokens. Spring Web now defaults to INFO and Hibernate bind tracing is off. The rollback test checks captured output for its fixture password, raw refresh token and provider diagnostic. This is a targeted regression check. External logging configuration and infrastructure access logs still need review at deployment.

## Step 2.8 · Swagger UI

Springdoc's Web MVC starter reads Spring mappings and DTOs to generate OpenAPI. The bundled UI renders that contract. The API remains protected by Spring Security even when called from Swagger. No new database migration is required.

### Start from the repository root

With Docker and Java 21 available, copy the local environment template once. Preserve existing database credentials.

```sh
cp -n .env.example .env
./mvnw -pl user-service -am clean verify
docker compose --profile apps up -d --build user-service
curl -fsS http://localhost:8081/actuator/health/readiness
```

Open [Swagger UI](http://localhost:8081/swagger-ui/index.html). The [OpenAPI JSON](http://localhost:8081/v3/api-docs) and [YAML](http://localhost:8081/v3/api-docs.yaml) are generated at runtime. Use local test data only. Swagger can display both tokens and passwords in the browser's request and response history.

### Five-operation demo

Select **Try it out** on each operation and click **Execute**. The examples are placeholders. Use one disposable address and password throughout.

| Order | Request | Action and expected outcome |
|---|---|---|
| 1 | POST /api/v1/auth/register | Use a unique email and at least 12 password characters. Expect 201. Repeat to see 409. |
| 2 | POST /api/v1/auth/login | Submit the same email and password. Expect 200. Retain both tokens privately. |
| 3 | GET /api/v1/users/me | Select **Authorize** and paste only the accessToken value. Swagger adds Bearer. Expect 200 and your account ID. |
| 4 | POST /api/v1/auth/refresh | Replace the example refreshToken with the latest opaque token. Expect 200. Replace both saved tokens and authorize again with the new access token. Replaying the previous refresh token revokes the session. |
| 5 | POST /api/v1/auth/logout | Submit the newest refresh token. Expect 204. Refresh with it to verify 401. Clear Swagger's authorization separately. |

The Swagger authorization dialog only changes what the browser sends. Signing out there does not revoke a server session. Server logout ends renewal and existing access JWTs remain valid until expiry. Locally generated keys change on restart.

### Exposure and verification

The UI and specifications are available anonymously for local demos. Authorization persistence and the remote validator are disabled. Set ORDERFLOW_DOCS_ENABLED=false in the environment and recreate User Service to disable both UI and API docs. Keep documentation disabled or behind controlled access for deployment. Never commit tokens or production request captures.

```sh
./mvnw -pl user-service -Dtest=FoundationTests test
./mvnw clean verify
```

FoundationTests verifies that the generated contract contains exactly the five intended paths, declares JWT authorization only on the profile, includes example DTOs, documents errors and leaves the 204 response empty. Runtime tests independently verify access control. See the [23 interview answers](../interview-preparation/milestone-02-user-service.md) for review after the project is deployed.

### Milestone 2 verification snapshot

The full reactor passed 56 tests, including 44 in User Service, with zero failures, errors or skips. The final User Service JaCoCo report counted 270 of 277 lines (97.5%) and 44 of 58 branches (75.9%). The earlier Step 2.7 figures predate OpenAPI configuration. After rebuilding the Compose service, readiness returned UP, Swagger UI served its HTML and initializer, and the live contract listed five paths with bearerAuth only on GET /api/v1/users/me.
