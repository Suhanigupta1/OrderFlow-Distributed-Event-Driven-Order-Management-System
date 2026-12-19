# Low-level design · Foundation

## Startup and failure boundaries

```mermaid
sequenceDiagram
    participant JVM
    participant Boot as Spring context
    participant Pool as HikariCP
    participant F as Flyway
    participant DB as Service database
    participant J as Hibernate
    JVM->>Boot: SpringApplication.run
    Boot->>Pool: Configure service credentials
    Boot->>F: Initialize migration runner
    F->>Pool: Obtain connection
    Pool->>DB: Authenticate
    F->>DB: Check history and apply pending SQL
    alt Checksum mismatch or invalid SQL
        F-->>Boot: Fail startup
    else Valid schema
        Boot->>J: Create EntityManagerFactory
        J->>DB: Validate mapped entity metadata
        Boot-->>JVM: Accept readiness checks
    end
```

Spring Boot discovers the main class package and its descendants. Auto-configuration selects infrastructure from the classpath and properties. No domain entities exist yet, so Hibernate validation has no mapped columns to check. Flyway and SQL integration tests provide the current database checks.

## First migrations

```mermaid
erDiagram
    ORDERS ||--o{ ORDER_ITEMS : contains
    ORDERS {
        uuid id PK
        uuid user_id
        string idempotency_key
        string request_hash
        bigint version
        numeric total_amount
    }
    ORDER_ITEMS {
        uuid id PK
        uuid order_id FK
        uuid product_id
        int quantity
        numeric unit_price
        numeric total_price
    }
    INVENTORY ||--o{ INVENTORY_RESERVATIONS : backs
    INVENTORY {
        uuid id PK
        uuid product_id UK
        int available_quantity
        int reserved_quantity
        bigint version
    }
    INVENTORY_RESERVATIONS {
        uuid id PK
        uuid product_id FK
        uuid order_id
        int quantity
        string status
    }
```

Only local references use foreign keys. An order item snapshots the unit price and PostgreSQL computes its line amount. The order total still needs service-level verification within the creation transaction. Repeated product lines must be consolidated before insertion.

| Invariant or access path | Mechanism | Remaining application work |
|---|---|---|
| Same user and key | Composite unique constraint | Compare request hash and return the original order or conflict |
| Recent orders | Index on user, descending timestamp and ID | Cursor pagination with an ID tie-breaker |
| Reservation uniqueness | Unique order and product pair | Atomic conditional update and reservation in one transaction |
| Expiry scan | Partial index for reserved rows | Coordinate expiry with payment and commitment |
| Payment deduplication | Unique order ID | Reuse the payment record across retry attempts |
| Notification deduplication | Event, type and recipient key | Reconcile uncertain provider responses |
| User identity | Unique index on lower(email) | Query with identical normalization |
| Product listings | Partial category and ID index | Verify with EXPLAIN ANALYZE on representative data |

A nonnegative check prevents an invalid stored value. Two readers can still both see one unit and overwrite the quantity with zero. The inventory milestone must check affected rows from an atomic conditional update. No performance claims follow from index creation alone.
