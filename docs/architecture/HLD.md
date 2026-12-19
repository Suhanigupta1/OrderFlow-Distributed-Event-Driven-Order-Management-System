# High-level design

## Foundation

```mermaid
flowchart TB
    Dev[Developer or smoke test] -->|HTTP readiness| Gateway[Gateway 8080]
    Dev -->|HTTP readiness| Apps
    subgraph Apps[Independent JVMs]
        U[User 8081]
        P[Product 8082]
        O[Order 8083]
        I[Inventory 8084]
        T[Payment 8085]
        N[Notification 8086]
    end
    subgraph PG[Local PostgreSQL instance]
        U --> UD[(user_db)]
        P --> PD[(product_db)]
        O --> OD[(order_db)]
        I --> ID[(inventory_db)]
        T --> TD[(payment_db)]
        N --> ND[(notification_db)]
    end
    subgraph Infra[Ready for later milestones]
        Kafka[Kafka single broker]
        Redis[Redis]
    end
```

Each application can be rebuilt independently. A single PostgreSQL process reduces laptop resource use but shares CPU, disk and a failure domain. Each service role can connect to only its own business database. A database outage should remove affected services from readiness while keeping their JVM liveness checks independent.

## Target order flow

```mermaid
sequenceDiagram
    participant C as Client
    participant G as Gateway
    participant O as Order
    participant K as Kafka
    participant I as Inventory
    participant P as Payment
    C->>G: POST orders with idempotency key
    G->>O: Authenticated request
    O->>O: Validate prices and commit order plus outbox
    O-->>C: 202 with order ID via gateway
    O->>K: ReserveInventory via relay
    K->>I: Reserve all items
    I-->>O: InventoryReserved via Kafka
    O->>P: ProcessPayment via Kafka
    alt Payment succeeded
        P-->>O: PaymentSucceeded via Kafka
        O->>I: CommitInventory via Kafka
        I-->>O: InventoryCommitted via Kafka
        O->>K: OrderConfirmed for notification
    else Explicit decline
        P-->>O: PaymentFailed via Kafka
        O->>I: ReleaseInventory via Kafka
        I-->>O: InventoryReleased via Kafka
        O->>O: Cancel order
    end
```

An inventory rejection cancels before payment. An ambiguous response requires reconciliation. If commitment definitively fails after payment, refund and release before cancellation. The orchestrator will persist progress and consumers will deduplicate events. These are future behaviors.
