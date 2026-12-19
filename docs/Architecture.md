# Event-Driven Order Management System

> **Step 2.2** — User Service maps users and refresh tokens through JPA. The [persistence design](milestones/milestone-02-security.md) uses a nullable revocation timestamp in place of the conceptual boolean. Token issuance and rotation are pending.

> **Step 2.1** — User Service applies a stateless [Spring Security filter chain](milestones/milestone-02-security.md) on port 8081. Only the three GET health probes are public. The authentication APIs in section 13 are planned.

> **Implementation status · Milestone 1** — The gateway and six service applications expose health checks. Each business service has a dedicated PostgreSQL database and a V1 migration. Kafka and Redis run as local infrastructure. Business flows below describe the target architecture. See the [HLD](architecture/HLD.md), [LLD](architecture/LLD.md) and [runbook](../README.md).

## 1. Project Overview

Build a scalable, fault-tolerant, event-driven Order Management System using Java, Spring Boot and microservices architecture.

The system should handle the complete order lifecycle, including user authentication, product management, inventory reservation, payment processing, order confirmation, cancellation and notifications.

The system should demonstrate real-world distributed system concepts, including eventual consistency, concurrency control, asynchronous communication, distributed transactions, fault tolerance and observability.

## 2. Technology Stack

| Component | Technology |
| - | - |
| Programming Language | Java 21 |
| Backend Framework | Spring Boot 3.x |
| Architecture | Microservices |
| API Gateway | Spring Cloud Gateway |
| Authentication | Spring Security, JWT |
| Relational Database | PostgreSQL |
| ORM | Spring Data JPA, Hibernate |
| Caching | Redis |
| Message Broker | Apache Kafka |
| Distributed Transactions | Saga Pattern |
| Reliable Event Publishing | Transactional Outbox Pattern |
| Database Migration | Flyway |
| Fault Tolerance | Resilience4j |
| API Documentation | Swagger / OpenAPI |
| Unit Testing | JUnit 5, Mockito |
| Integration Testing | Testcontainers |
| Containerization | Docker, Docker Compose |
| Monitoring | Prometheus, Grafana |
| Distributed Tracing | OpenTelemetry, Jaeger |
| Load Testing | k6 |
| CI/CD | GitHub Actions |
| Build Tool | Maven |
| Deployment | AWS (optional) |

## 3. Functional Requirements

- User registration and authentication.

- Role-based authorization for customers and administrators.

- Product creation, modification and retrieval.

- Product search and pagination.

- Inventory management and stock reservation.

- Order creation and cancellation.

- Mock payment processing.

- Order status tracking.

- Automatic inventory release on payment failure.

- Asynchronous email notifications.

- Order history retrieval.

- Automatic expiration of unpaid orders.

## 4. Non-Functional Requirements

- Horizontal scalability.

- High availability.

- Eventual consistency across services.

- Prevention of duplicate orders and payments.

- Prevention of inventory overselling.

- Reliable event delivery.

- Fault tolerance and automatic retries.

- Secure API access.

- Centralized monitoring and distributed tracing.

- Low-latency read operations.

- Independent deployment of services.

## 5. Microservices

### 5.1 API Gateway

Responsibilities:

- Single entry point for client requests.

- Request routing.

- JWT validation.

- Rate limiting using Redis.

- Correlation ID generation.

- Request logging.

- Authentication and authorization enforcement.

Port: 8080

### 5.2 User Service

Responsibilities:

- User registration.

- User login.

- Password hashing using BCrypt.

- JWT access and refresh token generation.

- Role-based access control.

- User profile management.

Database: PostgreSQL

Port: 8081

### 5.3 Product Service

Responsibilities:

- Product catalog management.

- Product search.

- Filtering and pagination.

- Product price management.

- Redis-based product caching.

- Cache invalidation after product updates.

Database: PostgreSQL

Port: 8082

### 5.4 Order Service

Responsibilities:

- Create and cancel orders.

- Maintain order lifecycle.

- Validate idempotency keys.

- Store product price snapshots.

- Coordinate the order Saga.

- Publish order-related events.

- Maintain order history.

- Handle compensation workflows.

Database: PostgreSQL

Port: 8083

### 5.5 Inventory Service

Responsibilities:

- Maintain available and reserved stock.

- Reserve inventory for orders.

- Prevent concurrent overselling.

- Release reserved inventory.

- Confirm inventory deductions.

- Handle duplicate reservation requests.

- Publish inventory success and failure events.

Database: PostgreSQL

Port: 8084

### 5.6 Payment Service

Responsibilities:

- Simulate payment processing.

- Maintain payment transaction records.

- Prevent duplicate payments.

- Process refunds.

- Handle payment failures and timeouts.

- Publish payment-related events.

Database: PostgreSQL

Port: 8085

### 5.7 Notification Service

Responsibilities:

- Consume order-related Kafka events.

- Send mock or actual email notifications.

- Maintain notification delivery history.

- Retry failed notifications.

- Handle duplicate events.

Database: PostgreSQL

Port: 8086

## 6. High-Level Architecture

Client\
|\
API Gateway\
|\
\|-- User Service\
\|-- Product Service\
\|-- Order Service\
\|-- Inventory Service (admin APIs)\
|\
Apache Kafka Event Broker\
|\
\|-- Order Service\
\|-- Inventory Service\
\|-- Payment Service\
\|-- Notification Service

Each business service owns its database.

Redis is used for product caching and distributed API rate limiting.

Prometheus, Grafana, OpenTelemetry and Jaeger provide monitoring and tracing.

## 7. Communication Strategy

Synchronous communication using REST APIs:

- User authentication.

- Product retrieval.

- Order creation request.

- Order status retrieval.

- Administrative operations.

Asynchronous communication using Kafka:

- Inventory reservation.

- Payment processing.

- Order confirmation.

- Inventory release.

- Refund processing.

- Notification delivery.

Use synchronous communication when an immediate response is required and asynchronous communication for long-running business workflows.

## 8. Order Creation Workflow

1. Client sends POST /api/v1/orders with an Idempotency-Key header.

2. API Gateway validates the JWT and applies rate limiting.

3. Order Service validates products and obtains authoritative prices.

4. Order Service creates an order with PENDING status.

5. Order Service writes an inventory reservation command into its outbox table within the same database transaction.

6. Outbox publisher publishes the command to Kafka.

7. Inventory Service consumes the command.

8. Inventory Service atomically reserves stock.

9. Inventory Service publishes InventoryReserved or InventoryReservationFailed.

10. Order Service receives InventoryReserved and publishes ProcessPayment.

11. Payment Service processes the mock payment.

12. Payment Service publishes PaymentSucceeded or PaymentFailed.

13. On successful payment, Order Service requests inventory commitment.

14. Inventory Service commits the reservation and publishes InventoryCommitted.

15. Order Service marks the order as CONFIRMED.

16. Notification Service consumes OrderConfirmed and sends confirmation.

17. Client retrieves the final status using the order status API.

The order creation API returns HTTP 202 Accepted with an order ID while asynchronous processing continues.

## 9. Saga Pattern

Use orchestration-based Saga.

Order Service acts as the Saga orchestrator.

Successful flow:

Create Order → Reserve Inventory → Process Payment → Commit Inventory → Confirm Order → Send Notification

Inventory failure:

Create Order → Inventory Reservation Failed → Cancel Order

Payment failure:

Create Order → Reserve Inventory → Payment Failed → Release Inventory → Cancel Order

Inventory commitment failure after payment:

Payment Succeeded → Retry Inventory Commitment → If definitively unsuccessful, Refund Payment → Release Inventory → Cancel Order

Do not automatically refund an ambiguous payment or inventory operation. Reconcile its actual status first.

Persist Saga state so the workflow can recover after application restarts.

## 10. Order State Machine

Order statuses:

- PENDING

- INVENTORY_RESERVED

- PAYMENT_PENDING

- PAYMENT_COMPLETED

- CONFIRMED

- CANCELLATION_PENDING

- CANCELLED

- REFUND_PENDING

- REFUNDED

- FAILED

Validate every state transition.

Terminal states must not be accidentally overwritten by delayed or duplicate Kafka events.

## 11. Kafka Topics

Commands:

- inventory.reserve

- inventory.release

- inventory.commit

- payment.process

- payment.refund

Events:

- order.created

- inventory.reserved

- inventory.reservation-failed

- inventory.released

- inventory.committed

- payment.succeeded

- payment.failed

- payment.refunded

- order.confirmed

- order.cancelled

Dead Letter Topics:

- inventory.reserve.dlt

- payment.process.dlt

- notification.dlt

Every message should contain:

- eventId

- eventType

- orderId

- correlationId

- timestamp

- schemaVersion

- payload

Use orderId as the Kafka partition key for order-related messages.

Assume at-least-once message delivery. Implement idempotent consumers instead of assuming exactly-once business execution.

## 12. Database Design

### User Database

users:

- id (UUID, primary key)

- name

- email (unique)

- password_hash

- role

- created_at

- updated_at

refresh_tokens:

- id

- user_id

- token_hash

- expires_at

- revoked

### Product Database

products:

- id (UUID, primary key)

- name

- description

- category

- price (DECIMAL)

- active

- created_at

- updated_at

### Order Database

orders:

- id (UUID, primary key)

- user_id

- total_amount

- currency

- status

- idempotency_key

- request_hash

- version

- created_at

- updated_at

order_items:

- id

- order_id

- product_id

- quantity

- unit_price

- total_price

saga_instances:

- id

- order_id

- current_step

- status

- retry_count

- expires_at

- updated_at

order_status_history:

- id

- order_id

- previous_status

- new_status

- created_at

### Inventory Database

inventory:

- id

- product_id (unique)

- available_quantity

- reserved_quantity

- version

- updated_at

inventory_reservations:

- id

- order_id

- product_id

- quantity

- status

- expires_at

- created_at

Unique constraint on order_id and product_id.

### Payment Database

payments:

- id

- order_id (unique)

- amount

- currency

- status

- transaction_reference

- created_at

- updated_at

refunds:

- id

- payment_id

- amount

- status

- created_at

### Notification Database

notifications:

- id

- event_id

- order_id

- recipient

- notification_type

- status

- retry_count

- created_at

### Common Reliability Tables

outbox_events:

- id

- aggregate_id

- event_type

- payload

- status

- retry_count

- created_at

- published_at

processed_events:

- event_id

- consumer_name

- processed_at

Add a unique constraint on event_id and consumer_name.

Each service requiring reliable event publishing should maintain its own outbox table.

Do not create cross-database foreign keys between microservices.

## 13. REST API Design

### Authentication APIs

POST /api/v1/auth/register

POST /api/v1/auth/login

POST /api/v1/auth/refresh

POST /api/v1/auth/logout

GET /api/v1/users/me

### Product APIs

POST /api/v1/products

GET /api/v1/products

GET /api/v1/products/{productId}

PUT /api/v1/products/{productId}

DELETE /api/v1/products/{productId}

### Order APIs

POST /api/v1/orders

GET /api/v1/orders/{orderId}

GET /api/v1/orders?page=0&size=20

POST /api/v1/orders/{orderId}/cancel

GET /api/v1/orders/{orderId}/history

### Inventory Admin APIs

GET /api/v1/inventory/{productId}

POST /api/v1/inventory/{productId}/adjust

### Payment Internal APIs

GET /internal/v1/payments/{orderId}

Payment processing and refund commands should normally be consumed through Kafka.

## 14. Concurrency Control

Prevent inventory overselling using atomic conditional database updates.

Reserve stock only when available_quantity is greater than or equal to the requested quantity.

Perform the inventory update and reservation record creation in a single database transaction.

For orders containing multiple products:

- Process products in a deterministic order.

- Reserve all products in one transaction.

- Roll back the complete transaction if any product has insufficient stock.

Use optimistic locking with JPA @Version for concurrent order state updates.

Handle optimistic locking failures with bounded retries.

## 15. Idempotency

The client must provide an Idempotency-Key for order creation.

Store the key together with the user ID, request hash and order ID.

Add a unique database constraint on user_id and idempotency_key.

If the same request is submitted again, return the existing order.

If the same key is reused with a different request body, return HTTP 409 Conflict.

Kafka consumers must check processed_events before applying business changes.

Record the processed event and its business changes in the same database transaction.

Payment processing and inventory reservations must also have business-level unique constraints.

## 16. Transactional Outbox Pattern

Do not directly update the database and publish Kafka events as two independent operations.

Instead:

1. Update the business entity.

2. Insert an outbox event in the same database transaction.

3. Commit the transaction.

4. A background publisher reads pending outbox events.

5. Publish the event to Kafka.

6. Mark the event as published after broker acknowledgment.

If the publisher crashes after publishing but before updating the outbox status, the event may be published again.

Consumers must handle duplicate events safely.

Start with a polling-based outbox publisher. Debezium CDC can be added as an advanced enhancement.

## 17. Caching Strategy

Use Redis with the cache-aside pattern for product retrieval.

Example cache keys:

- product:{productId}

- rate-limit:{userId}:{endpoint}

On a cache miss:

1. Retrieve the product from PostgreSQL.

2. Store it in Redis with a TTL.

3. Return the response.

Invalidate the product cache after successful database updates.

Do not use cached inventory values as the authoritative source for stock reservation.

Do not use cached product prices as the authoritative source for payment amounts.

## 18. Rate Limiting

Implement distributed token-bucket rate limiting using Spring Cloud Gateway and Redis.

Example configurable limits:

- General APIs: 100 requests per minute per user.

- Order creation: 10 requests per minute per user.

- Login: 5 requests per minute per IP.

Return HTTP 429 Too Many Requests when the configured limit is exceeded.

These are initial configuration values, not measured system capacity.

## 19. Fault Tolerance

Implement:

- Exponential backoff.

- Bounded retries.

- Dead Letter Topics.

- Circuit breakers for synchronous service calls.

- Request timeouts.

- Kafka consumer error handling.

- Saga timeout handling.

- Graceful application shutdown.

- Health and readiness checks.

Distinguish transient failures from permanent business failures.

Do not retry insufficient inventory or explicitly declined payments as transient failures.

## 20. Security

- JWT-based authentication.

- BCrypt password hashing.

- Role-based access control.

- Validate JWTs at the gateway and protected services.

- Verify order ownership before returning customer data.

- Input validation using Jakarta Bean Validation.

- Environment-based secret management.

- Parameterized database queries.

- Secure internal service communication.

- Never log passwords, tokens or sensitive payment information.

Use mock payments. Do not collect real card details.

## 21. Design Patterns

Apply the following patterns where appropriate:

- Strategy Pattern: payment processing.

- Factory Pattern: payment processor selection.

- State Pattern: order lifecycle.

- Adapter Pattern: notification providers.

- Repository Pattern: database abstraction.

- Observer / Pub-Sub Pattern: event-driven communication.

- Saga Pattern: distributed transactions.

- Transactional Outbox Pattern: reliable event publishing.

- Circuit Breaker Pattern: fault tolerance.

- Cache-Aside Pattern: caching.

Avoid unnecessary design patterns where simpler implementations are sufficient.

## 22. Project Repository Structure

order-management-system/

- api-gateway/

- user-service/

- product-service/

- order-service/

- inventory-service/

- payment-service/

- notification-service/

- event-contracts/

- infrastructure/

  - kafka/

  - postgres/

  - redis/

  - monitoring/

- docs/

  - architecture/

  - api-specifications/

  - database-design/

  - sequence-diagrams/

  - architecture-decision-records/

- load-tests/

- docker-compose.yml

- .github/workflows/

- .env.example

- README.md

- pom.xml

Use a Maven multi-module monorepo.

Each service should be independently buildable and deployable.

## 23. Internal Service Structure

Follow a layered architecture inside each microservice:

- controller/

- dto/

- service/

- domain/

- entity/

- repository/

- mapper/

- config/

- security/

- exception/

- messaging/

  - producer/

  - consumer/

- outbox/

- scheduler/

- util/

Keep business logic outside controllers.

Use DTOs instead of exposing database entities through REST APIs.

Avoid sharing business entities and repositories across services.

## 24. Testing Strategy

Unit tests:

- Order state transitions.

- Price calculations.

- Payment strategy.

- Inventory validation.

- Idempotency handling.

Integration tests using Testcontainers:

- PostgreSQL transactions.

- Kafka event publishing and consumption.

- Redis caching.

- Outbox processing.

- Duplicate event handling.

- Concurrent inventory reservations.

End-to-end tests:

- Successful order.

- Insufficient inventory.

- Payment failure.

- Order cancellation.

- Duplicate order request.

- Duplicate Kafka event.

- Service restart during Saga execution.

- Payment timeout and reconciliation.

- Concurrent orders competing for limited inventory.

## 25. Observability

Use Spring Boot Actuator, Micrometer, Prometheus, Grafana and OpenTelemetry.

Track:

- Request throughput.

- P50, P95 and P99 API latency.

- HTTP error rates.

- Kafka consumer lag.

- Order success rate.

- Payment failure rate.

- Inventory reservation failures.

- Outbox backlog.

- Saga execution duration.

- Cache hit ratio.

- JVM memory usage.

Use structured logs containing order IDs, event IDs and correlation IDs.

## 26. Load Testing

Use k6 to test:

- Product retrieval under concurrent requests.

- Order creation throughput.

- Inventory reservation concurrency.

- Redis cache performance.

- API rate limiting.

- Kafka event processing under load.

Compare performance before and after caching.

Verify that inventory never becomes negative.

Measure actual throughput and latency on the available infrastructure.

Document hardware configuration, test duration and concurrency alongside results.

## 27. Deployment

Use Docker Compose for local development.

Run:

- API Gateway

- User Service

- Product Service

- Order Service

- Inventory Service

- Payment Service

- Notification Service

- PostgreSQL

- Kafka in KRaft mode

- Redis

- Prometheus

- Grafana

- Jaeger

For local development, a single PostgreSQL instance with separate databases and credentials per service is acceptable.

Configure GitHub Actions to:

1. Compile all services.

2. Run unit tests.

3. Run integration tests.

4. Build Docker images.

AWS deployment is optional after the local system is stable.

## 28. Definition of Done

The project is complete when:

- All core services run using Docker Compose.

- APIs are documented using Swagger.

- The complete order lifecycle works.

- Concurrent orders cannot oversell inventory.

- Duplicate requests cannot create duplicate orders.

- Duplicate events cannot repeat business operations.

- Failed payments trigger compensation.

- Workflows recover after service restarts.

- Automated tests cover critical scenarios.

- Monitoring dashboards display meaningful metrics.

- Load test results are documented.

- GitHub README includes architecture diagrams, setup instructions and design decisions.

Prioritize correctness, reliability and clean engineering over the number of technologies used.
