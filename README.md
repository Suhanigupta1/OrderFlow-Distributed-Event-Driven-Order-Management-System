# OrderFlow

**Milestone 2 · User Service** — [Open Swagger UI](http://localhost:8081/swagger-ui/index.html) or [view the OpenAPI contract](http://localhost:8081/v3/api-docs) after local startup. Register, log in, authorize with the access JWT, read your profile and rotate or revoke a session. [Follow the walkthrough](docs/milestones/milestone-02-security.md#step-28--swagger-ui). Gateway routing is pending.

A Java 21 and Spring Boot 3.5 learning project exploring how an order survives retries, concurrent purchases and partial failures.

**Milestone 1 · Foundation** — Seven independently packaged applications, six PostgreSQL databases, Flyway migrations, Kafka in KRaft mode and Redis. The applications expose health endpoints. Gateway routes, order processing, event handling and the Saga are planned.

### User Service test coverage

Run `./mvnw -pl user-service -am clean verify` with Docker running. Open `user-service/target/site/jacoco/index.html` for the local JaCoCo report. The [verification notes](docs/milestones/milestone-02-security.md#step-27--authentication-verification) cover the HTTP lifecycle, rollback and log checks.

## Architecture

```mermaid
flowchart LR
    Client -. future REST .-> Gateway
    Gateway -.-> User & Product & Order & Inventory
    Gateway & Product -.-> Redis
    Order <-.-> Kafka
    Kafka <-.-> Inventory & Payment
    Kafka -.-> Notification
    User --> U[(user_db)]
    Product --> P[(product_db)]
    Order --> O[(order_db)]
    Inventory --> I[(inventory_db)]
    Payment --> T[(payment_db)]
    Notification --> N[(notification_db)]
```

Solid arrows show current database connections. Dotted arrows show planned communication. The gateway uses WebFlux. Business services use Spring MVC and JPA. Each service owns its migrations. The event-contracts module is reserved for versioned messages.

## Run locally

Install JDK 21 and Docker with Compose v2. Run from the repository root. The Maven Wrapper supplies Maven. Copy the example once and choose unique local passwords before the first database startup. Keep the same values for the lifetime of the volume.

```sh
cp -n .env.example .env
docker compose up -d --wait
./mvnw clean verify
docker compose --profile apps up -d --build
sh infrastructure/verify.sh
```

The build uses Docker for disposable PostgreSQL tests. The app images copy the packaged JARs, so rebuild with Maven after code changes. The verification script checks database privileges and polls readiness. For local use only, the Compose ports bind to loopback.

| Application | Port | Database |
|---|---:|---|
| api-gateway | 8080 | — |
| user-service | 8081 | user_db |
| product-service | 8082 | product_db |
| order-service | 8083 | order_db |
| inventory-service | 8084 | inventory_db |
| payment-service | 8085 | payment_db |
| notification-service | 8086 | notification_db |

PostgreSQL uses localhost:55432, Kafka localhost:59092 and Redis localhost:56379.

### Work on one service

With only infrastructure running, use the following commands. Stop the containerized copy of the service first if its port is occupied.

```sh
./mvnw -pl user-service -am verify
./mvnw -pl user-service spring-boot:run
# In a second terminal
curl -fsS http://localhost:8081/actuator/health/readiness
```

Inspect or stop the stack while preserving the PostgreSQL volume.

```sh
docker compose --profile apps ps
docker compose logs --tail=80 user-service
docker compose --profile apps down
```

## Engineering notes

- [Architecture specification](docs/Architecture.md) and [roadmap](docs/plan.md)
- [High-level design](docs/architecture/HLD.md) and [low-level design](docs/architecture/LLD.md)
- [Foundation walkthrough](docs/milestones/milestone-01-foundation.md)
- [Post-deployment mock interview · questions only](docs/interview-preparation/mock-interview.md)
- [Foundation study guide with answers](docs/interview-preparation/milestone-01-foundation.md)
- [User Service walkthrough, testing and Swagger](docs/milestones/milestone-02-security.md)
- [User Service study guide with 23 answers](docs/interview-preparation/milestone-02-user-service.md)

- [Milestone 3 · Product Service design and implementation plan](docs/milestones/milestone-03-product-service.md)
