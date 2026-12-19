# Milestone 3 · Product Service design

**Status** Proposed design on the Milestone 2 baseline. Product Service already starts on port 8082, runs Flyway V1 against product_db and exposes health checks. The catalog endpoints below are planned.

## Service boundaries

```mermaid
flowchart LR
    C[Customer or admin] -->|Login| U[User Service 8081]
    C -->|Catalog GET or authorized write| P[Product Service 8082]
    P -->|Fetch and cache public verification keys| U
    P --> D[(product_db)]
    O[Future Order Service] -.->|Authoritative product and price lookup| P
    O -.-> S[(Order item price snapshots)]
```

Product Service owns catalog details, price and availability for sale. Inventory Service owns quantities and reservations. An active product may be out of stock. Order Service will snapshot authoritative prices at checkout so later edits cannot change historical totals. Use one catalog currency for this milestone and settle its code before order creation. Redis cache-aside and gateway routing remain separate milestones.

## API contract

| Operation | Access | Expected behavior |
|---|---|---|
| POST /api/v1/products | ADMIN | 201 and a Location header. Server assigns the UUID and active state. |
| GET /api/v1/products | Public | 200 with active items and explicit page metadata. An empty result is valid. |
| GET /api/v1/products/{productId} | Public | 200 or 404 for missing or inactive products. |
| PUT /api/v1/products/{productId} | ADMIN | Replace editable fields on an active product. Return 200 or 404. |
| DELETE /api/v1/products/{productId} | ADMIN | Set active to false. Repeating the request for an already disabled product returns 204. A missing UUID returns 404. |

Invalid input returns 400. Missing or invalid credentials for writes return 401. A valid CUSTOMER token receives 403. Public reads are a proposed catalog policy. Do not expose inactive records through a filter or accept client-provided IDs, roles or active status in write DTOs.

## Request flow and persistence

```mermaid
flowchart TD
    F[SecurityFilterChain] --> C[ProductController]
    C -->|Validated request| S[ProductService]
    S -->|Compose optional predicates| Q[JPA Specification]
    Q --> R[ProductRepository]
    S -->|Transactional writes| R
    R --> DB[(PostgreSQL)]
    S --> DTO[ProductResponse or paged response]
```

- Map the [existing V1 schema](../../product-service/src/main/resources/db/migration/V1__create_products.sql). Keep Hibernate validation enabled. Add migrations only for changes.
- Use BigDecimal for NUMERIC(19,2). Validate at most 17 integer digits and two decimal places. Accept zero under the existing price constraint. Reject negative or over-precise input before insertion. Avoid silent rounding.
- Use a conditional active-state update or optimistic locking to prevent a stale edit from restoring a deleted product. Test the edit/delete race. Document the chosen write conflict behavior before implementing PUT.
- Start with zero-based page 0, size 20, maximum 100. Allow only named sort fields and append UUID as a stable tie-breaker. Offset pagination supports page numbers but can skip or repeat results across concurrent changes. Consider cursor pagination for deep pages.
- Compose active, category, literal case-insensitive name search and inclusive price bounds with JpaSpecificationExecutor. Escape LIKE wildcards. Reject reversed bounds. Specifications avoid a separate method for every filter combination.
- The V1 partial index on (category, id) WHERE active can support category browsing ordered by ID. It cannot efficiently serve arbitrary contains searches. Inspect EXPLAIN (ANALYZE, BUFFERS) on documented fixtures before adding indexes. Record plans and measurements with dataset size. Avoid performance claims based on schema alone.

## Security and dependencies

Use the existing Web, Data JPA, PostgreSQL, Flyway, Actuator and Testcontainers setup. Add validation for request constraints, the OAuth2 Resource Server starter for RS256 verification, Spring Security Test for role checks and springdoc for interactive API documentation. Spring Data JPA already supplies Specifications.

The local issuer generates an ephemeral key. I propose publishing a public-only JWK set from User Service and configuring Product Service with its trusted URL. Give each signing key a key ID and include it on issued tokens. Verify signature, issuer, audience and expiry. Map roles to Spring authorities. Never copy signing credentials to Product Service. Compared with mounting a fixed public key, this supports key changes at the cost of a network dependency on cache misses. Test real login tokens across services, unknown key IDs, absence of private components and verification failure when keys are unavailable. Keep public registration restricted to CUSTOMER. Use controlled test fixtures for ADMIN.

## Feature commits and acceptance checks

1. **3.1 Persistence** — Map Product and implement active-only repository reads. Verify PostgreSQL decimal precision, active filtering and Flyway startup.
2. **3.2 Authorization** — Add public verification keys and protect write routes before exposing them. Prove 401, 403 and ADMIN access.
3. **3.3 Catalog operations** — Add validated DTOs, creation, detail lookup, replacement and soft deletion. Test missing IDs and concurrent edits.
4. **3.4 Discovery** — Add search, filters, stable sorting and pagination. Check boundary values and duplicate sort keys.
5. **3.5 Query plans** — Collect representative plans, justify any migration and retest.
6. **3.6 Delivery** — Verify the complete flow, Swagger, HLD, LLD, README and saved interview questions. Open a pull request and wait for review before Milestone 4.

## Baseline commands

Run from the repository root with Docker running and .env configured as described in the [README](../../README.md).

```sh
./mvnw -pl product-service -am clean verify
docker compose --profile apps up -d --build product-service
curl -fsS http://localhost:8082/actuator/health/readiness
```

The baseline verifies startup and migrations only. Add endpoint checks as each operation ships.
