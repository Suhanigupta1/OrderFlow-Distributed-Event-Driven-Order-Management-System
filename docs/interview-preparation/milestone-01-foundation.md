# Milestone 1 mock interview

Try answering aloud before reading each answer. Use the [LLD](../architecture/LLD.md) to sketch a database startup and an inventory reservation.

### 1. What did you build personally?

I set up a Java 21 reactor with seven Spring Boot applications and a messaging library placeholder. I verified service startup against PostgreSQL and tested database access boundaries. I can demonstrate health checks and constraints. The order workflow remains planned.

### 2. How do Maven aggregation and inheritance differ?

Modules tell the reactor which projects belong in a build. A parent supplies inherited configuration. A project can use a different parent from the aggregator. Show how -pl selects a service and -am adds its required reactor dependencies.

### 3. Why separate databases if they share a server?

Separate credentials protect ownership and prevent accidental joins. The six databases still share CPU, disk, administrator access and outage risk. Splitting the server later changes connection settings without requiring cross-service SQL rewrites.

### 4. What if someone edits V1 after deployment?

Flyway compares the local checksum with the recorded checksum. Validation normally fails before the application becomes ready. Restore the original file and add a forward migration. Investigate any actual schema drift before considering repair.

### 5. Why validate instead of Hibernate update?

Reviewed SQL makes changes reproducible and allows explicit indexes and backfills. Hibernate checks mapped fields. It cannot prove every constraint or index exists. With no entities yet, test the SQL directly.

### 6. How does auto-configuration work?

Spring Boot evaluates conditions such as available classes, properties and existing beans. A JDBC driver plus datasource configuration allows it to construct a pool. A custom bean can cause a default configuration to back off.

### 7. What does SpringApplication.run do?

It prepares the environment, creates and refreshes an application context, instantiates beans and starts the embedded server. Successful initialization and readiness are separate from merely opening a port.

### 8. How would you size a connection pool?

Budget connections across replicas. Six services with one instance each and five connections per pool can consume up to 30 pooled connections. That is a configuration bound, not measured throughput. Reserve headroom for operations and validate pool wait times under load.

### 9. Which Docker state survives a restart?

An image packages the runtime. A container is a running or stopped instance. A named volume stores PostgreSQL files independently of container replacement. A new initialization script will not automatically run on an existing data directory.

### 10. Why Testcontainers over H2?

The tests execute PostgreSQL-specific SQL such as partial indexes and generated columns. Docker startup costs time, but the database semantics match the local deployment. Role isolation still needs the actual Compose setup.

### 11. Does a monorepo force simultaneous deployments?

Each service produces its own JAR and image. Compatible event and API evolution permits independent releases. Incompatible shared-library changes can still force coordination.

### 12. What if PostgreSQL goes down?

During startup, Flyway cannot finish without a connection. At runtime, the database readiness indicator can fail while the JVM stays live. Check pool timeouts, credentials and server availability before restarting processes.

### 13. Is a nonnegative inventory constraint sufficient?

Two transactions can read the same available unit and each write zero. A conditional decrement must succeed for exactly one buyer. Persist the reservation in the same transaction and guard retries with a unique key.

### 14. Why can a healthy gateway still return 404?

Health confirms the running application. Business routes are deliberately absent in this milestone. Future end-to-end tests must verify actual routing, security and downstream behavior.
