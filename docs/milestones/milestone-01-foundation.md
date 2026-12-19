# Milestone 1 walkthrough

Follow the [run commands](../../README.md#run-locally) first. Read the root POM, one service POM and its application.yml side by side.

## Build decisions

The root aggregates modules into Maven's reactor and also acts as their parent. Aggregation selects projects to build. Inheritance supplies configuration. The Spring Boot parent manages Java tooling and dependency versions. The Spring Cloud BOM aligns Gateway dependencies. Dependency management supplies versions without adding every dependency to every module. The Boot plugin repackages application JARs with a launcher. Event contracts stays a plain library and is empty until the messaging milestone.

| Dependency | Purpose |
|---|---|
| Gateway Server WebFlux | Reactive gateway runtime, with no routes yet |
| Netty native DNS on Apple Silicon | Load the platform resolver under macOS |
| Web | MVC and embedded Tomcat for blocking JDBC applications |
| Data JPA | Spring Data, Hibernate and a pooled JDBC datasource |
| PostgreSQL driver | PostgreSQL wire protocol at runtime |
| Flyway core and PostgreSQL extension | Discover, validate and apply vendor-specific migrations |
| Actuator | Expose health, liveness and readiness without exposing environment configuration |
| Starter Test | JUnit Jupiter, Spring test context and AssertJ |
| Boot Testcontainers | Supply temporary database connection details through @ServiceConnection |
| Testcontainers PostgreSQL and JUnit Jupiter | Create disposable real databases and manage their lifecycle |

## Trace a startup

1. Docker's PostgreSQL entrypoint runs the initialization script on an empty volume. It creates roles and databases, removes public connection rights to each business database and grants its owner access. Initialization runs once. Changing .env later requires rotating the database passwords as well.
2. Spring reads configuration and credentials. Environment values override local file defaults. Compose passes only the relevant password to each application. The shared instance is a local cost trade-off. The service role owns its schema so it can migrate locally. Use separate migration and runtime roles for a hardened deployment.
3. Flyway validates history and applies V1. Inspect the result with the commands below. Never change an applied migration to evolve the schema. Add V2 and keep changes compatible with older running instances.
4. JPA initializes with schema validation and open-in-view disabled. Future services must load required data inside a transaction before mapping DTOs.
5. Readiness includes database health. Liveness excludes external dependencies so a shared outage need not trigger restart loops. Startup errors fail fast and surface in Boot logs. There are no business exceptions or request DTOs yet.

```sh
docker compose exec db psql -U postgres -d order_db -c 'SELECT version, description, success FROM flyway_schema_history'
docker compose exec db psql -U postgres -d order_db -c '\d orders'
docker compose logs --tail=100 order-service
curl -fsS http://localhost:8083/actuator/health/liveness
```

## Debugging exercise

The local image uses two visible processors, serial garbage collection, a 160 MiB heap cap and first-tier compilation to limit startup contention across seven JVMs. Kafka has a 256 MiB maximum heap. Native memory, thread stacks and class metadata consume additional memory. These settings favor local startup and can reduce peak throughput. Revisit them before benchmarking or deploying.

Stop the local database briefly while running the applications. Compare readiness with liveness, then start the database again. Expect connection checks to take time while the pool waits. Avoid using this exercise on a shared environment.

```sh
docker compose stop db
curl -i http://localhost:8083/actuator/health/readiness
curl -i http://localhost:8083/actuator/health/liveness
docker compose start db
sh infrastructure/verify.sh
```

The JUnit suite checks application startup, readiness, schema presence, a second migration pass and negative inventory rejection. The Compose script separately checks real role permissions because Testcontainers supplies its own database owner. Kafka and Redis have infrastructure health checks only. No workflow runs through them yet.
