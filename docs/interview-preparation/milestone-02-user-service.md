# User Service interview guide

Use the [question bank](mock-interview.md) for the post-deployment mock. These answers describe the implementation on the Milestone 2 branch. Follow the [HLD](../architecture/HLD.md) and [LLD](../architecture/LLD.md) while explaining transaction boundaries.

## Spring Security

### 1. Why can an unmapped endpoint return 401 before Spring MVC returns 404? Where would you customize that response?

Spring Security runs its servlet filters before MVC chooses a handler. A protected request can fail there even when no controller matches. SecurityConfig uses an AuthenticationEntryPoint for 401 and an AccessDeniedHandler for 403. Controller advice handles exceptions raised within MVC.

### 2. What does stateless authentication change about the security context between requests? When would you revisit the CSRF decision?

Spring builds the authentication context for one request and does not persist it in an HTTP session. The next request must supply credentials again. CSRF is disabled for this explicit Bearer and JSON design. Revisit it if browsers automatically attach credentials, for example after adopting refresh cookies.

### 3. Why can two BCrypt hashes for the same password differ, and how should the login service verify one?

BCrypt stores a random salt and work factor with the encoded hash. PasswordEncoder.matches uses the stored parameters to check the supplied password. Encoding again would generate a different salt. The API also checks the 72-byte limit in UTF-8.

## PostgreSQL and registration

### 4. Two registrations with differently capitalized versions of one email arrive together. Which layer guarantees uniqueness, and why?

Both callers can complete a preliminary lookup before either inserts. PostgreSQL serializes conflicting index entries through users_email_ci on lower(email). Only one insert succeeds. The integration test expects 201 and 409 from competing HTTP requests.

### 5. What changes when a JPA test flushes and clears its persistence context before reading an entity again?

Flush sends pending SQL and surfaces constraint failures. Clear detaches managed entities so a subsequent read must materialize database state. Neither proves commit. The rollback test makes an independent query after the HTTP request ends.

### 6. Two requests present the same refresh token. Where must the transaction start and end for a pessimistic lock to protect rotation?

The public service method starts a transaction before it acquires the owner lock. It reads the token under a write lock, checks its state and saves the replacement before commit. A lock released after lookup would leave the check and write vulnerable to races.

### 7. Why does registration hash the password before opening its database transaction? What changes if the transaction wraps the entire service method?

BCrypt consumes CPU. Keeping it outside the transaction avoids extending the transaction and potentially occupying a pooled connection while hashing. The actual registration write is a single transactional repository operation.

### 8. How does the conflict target prevent an unrelated database error from becoming a misleading HTTP 409?

ON CONFLICT targets lower(email). Only that collision produces a zero row count. A primary key collision or another integrity failure propagates separately. Translating every database exception to an email conflict would mislead callers and hide defects.

### 9. How would you prevent privilege escalation through a registration DTO? What information does a duplicate-email response reveal?

The request record accepts name, email and password. Unknown fields are rejected and the insert assigns CUSTOMER explicitly. A 409 reveals that a registered address exists, a trade-off to reconsider before public deployment alongside rate limits and generic account recovery responses.

## Credentials and keys

### 10. Trace login through AuthenticationManager, DaoAuthenticationProvider, UserDetailsService and BCrypt. Which object supplies the JWT subject?

ProviderManager delegates to DaoAuthenticationProvider. The UserDetailsService finds the account by email and returns a principal whose username is the account UUID. BCrypt checks the password. TokenIssuer uses the authenticated principal name as sub. Invalid credentials never reach issuance.

### 11. Why verify issuer, audience and expiry even when a token has a valid signature? Which services should hold the private key?

A valid signature identifies a signer. Issuer and audience constrain the trust domain and intended recipient, while expiry limits the lifetime. Only the issuer needs signing capability. Other services should receive verification keys, with a rotation plan.

### 12. Why store a fast digest of an opaque refresh token while using an adaptive hash for passwords? What changes if two service replicas generate independent signing keys?

A random 256-bit refresh secret is impractical to guess. Its SHA-256 digest supports indexed equality lookup. Passwords need slower salted verification because users choose predictable values. Independent ephemeral signing keys break cross-replica verification and invalidate prior JWTs on restart.

## Session concurrency

### 13. Why can a lock on one refresh-token row miss a replay racing with rotation of a newer token? What does locking the owner cost?

An old token and its successor occupy different rows. Without a shared lock, a replay could race with another rotation and miss the new row. Locking the owner orders these operations but serializes requests across that user’s devices. A stable per-session row would narrow contention.

### 14. Why flush the revocation before inserting the replacement? How does flushing differ from committing?

V3 allows only one unrevoked row per family. Hibernate can schedule inserts before updates, so flush the old revocation first. Both writes remain in the same transaction. A later signing failure can still roll back the update.

### 15. How can a 401 response accidentally roll back replay protection? Explain the behavior when a client retries after losing a successful response.

By default an unchecked exception triggers rollback. The service makes a narrow exception for InvalidRefreshTokenException to commit the family revocation. An already committed rotation followed by a lost response looks like reuse on retry. Strict reuse detection can therefore require a new login.

## Profile access

### 16. How does a verified JWT become the controller's @AuthenticationPrincipal? What would happen without @EnableMethodSecurity?

The Bearer filter delegates validation to the JWT decoder. The converter builds authorities and the resulting Authentication enters the security context. MVC resolves the JWT principal from that context. Without method security the URL would still require authentication, but the controller’s role rule would not execute.

### 17. Why does an allowed role alone fail to establish ownership? Explain why a supplied userId or X-User-Id cannot change the profile returned by /me.

A role allows invoking a capability. Ownership decides which record that capability can access. The controller takes the verified subject UUID as its only identifier. Query parameters and identity headers are ignored, including for administrators.

### 18. Which profile data can change immediately after login, and which authorization decisions still depend on the access token? When should this endpoint return 401 versus 403?

The database supplies the current name, email and role shown in the response. Method authorization still depends on the role in the signed token until renewal or expiry. Missing, invalid or unknown identities receive 401. An authenticated identity without an allowed role receives 403.

## Testing

### 19. How would you prove a failed token replacement rolls back a revocation that Hibernate has already flushed? Why is a mock repository insufficient?

Use a real database, call the proxied service over HTTP, and have a spy fail exactly one signing call after flush. Check for a generic 500, read the original row outside that transaction and retry successfully. A mock can confirm call order but cannot prove PostgreSQL rolled anything back.

### 20. What belongs in a Mockito unit test, a PostgreSQL integration test and a complete HTTP authentication flow? Which risks remain after all three pass?

Mockito isolates decision logic such as rejecting failed authentication before signing. Testcontainers verifies SQL, indexes and transaction boundaries. HTTP tests verify the whole User Service contract. They leave gateway routing, real key rotation, browser behavior and multi-replica operation for later tests.

### 21. Why can high line coverage hide a missed authorization branch? Give one example from the token issuer and explain the regression test.

An executed line can still contain an untested condition. TokenIssuer previously stripped a fixed prefix from every authority. The unit test supplies both ROLE_CUSTOMER and SCOPE_read and inspects the issued claims to verify only CUSTOMER is included.

## API documentation

### 22. What is the difference between OpenAPI, Swagger UI and Spring Security? How do you test for drift between the documented contract and runtime behavior?

OpenAPI describes the expected contract. Swagger UI reads it and constructs requests. The security scheme tells clients how to send a JWT, while the filter chain and method authorization enforce it. Contract tests inspect the generated JSON and separate HTTP tests verify runtime access.

### 23. Why declare bearerAuth only on the profile operation? What can go wrong if Swagger sends an expired JWT on refresh?

Login and registration take JSON credentials, while refresh and logout accept the opaque refresh token in the body. A stale Authorization header can fail in the security filter before the controller runs. Operation-level bearerAuth keeps that header scoped to the profile request.
