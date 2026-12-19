# OrderFlow roadmap

[Architecture.md](Architecture.md) defines the target. Each milestone has a feature branch, automated checks and design notes. Save questions in the [mock interview](interview-preparation/mock-interview.md) as each milestone finishes. Conduct the mock interview after the entire project is complete and deployed.

| Stage | Demonstration |
|---|---|
| 1. Foundation | Build independently, migrate PostgreSQL, verify isolation and health |
| 2. Identity | Register, authenticate, refresh and revoke credentials |
| 3. Products | Query a paginated catalog and explain the query plan |
| 4. Gateway | Route requests and propagate identity and correlation IDs |
| 5. Inventory | Race for the final unit and roll back partial reservations |
| 6. Orders | Replay an identical request and reject a conflicting key |
| 7. Kafka | Trace a keyed command and its reply |
| 8. Outbox | Redeliver after a publisher crash without duplicating work |
| 9. Payments and Saga | Confirm or compensate, reconciling unknown outcomes |
| 10. Notifications | Retry transient errors and quarantine poison events |
| 11. Redis | Invalidate catalog entries and enforce token buckets |
| 12. Resilience | Recover timed-out workflows with bounded retries |
| 13. Observability | Follow a transaction through metrics and traces |
| 14. Load tests | Report measured latency, throughput and invariant checks |
| 15. Delivery | Automate builds and assess deployment options |
