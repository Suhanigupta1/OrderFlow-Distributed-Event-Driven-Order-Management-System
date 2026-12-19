# OrderFlow mock interview

Attempt these questions after the whole project is complete and deployed. Use the deployed system and repository to support your answers.

## Milestone 1 — Project foundation

1. **Maven** — Why did you choose a Maven multi-module project? What is the difference between `<dependencies>` and `<dependencyManagement>`?

2. **Microservices** — If every business service has its own database, why are you running only one PostgreSQL container locally? What happens if that container crashes?

3. **Flyway** — You have already deployed `V1__create_users.sql` and now need to add a `phone_number` column. Would you modify the existing migration or create another migration? Why?

4. **Spring Boot** — What happens internally when `SpringApplication.run(UserServiceApplication.class, args)` executes?

5. **Concurrency and database design** — Two customers simultaneously attempt to purchase the last available unit. Is the inventory table’s `CHECK (available_quantity >= 0)` constraint sufficient to prevent overselling? Explain your reasoning.

## Milestone 2 — User Service

1. Why can an unmapped endpoint return 401 before Spring MVC returns 404? Where would you customize that response?
2. What does stateless authentication change about the security context between requests? When would you revisit the CSRF decision?
3. Why can two BCrypt hashes for the same password differ, and how should the login service verify one?
4. Two registrations with differently capitalized versions of one email arrive together. Which layer guarantees uniqueness, and why?
5. What changes when a JPA test flushes and clears its persistence context before reading an entity again?
6. Two requests present the same refresh token. Where must the transaction start and end for a pessimistic lock to protect rotation?
7. Why does registration hash the password before opening its database transaction? What changes if the transaction wraps the entire service method?
8. How does the conflict target prevent an unrelated database error from becoming a misleading HTTP 409?
9. How would you prevent privilege escalation through a registration DTO? What information does a duplicate-email response reveal?
10. Trace login through AuthenticationManager, DaoAuthenticationProvider, UserDetailsService and BCrypt. Which object supplies the JWT subject?
11. Why verify issuer, audience and expiry even when a token has a valid signature? Which services should hold the private key?
12. Why store a fast digest of an opaque refresh token while using an adaptive hash for passwords? What changes if two service replicas generate independent signing keys?
13. Why can a lock on one refresh-token row miss a replay racing with rotation of a newer token? What does locking the owner cost?
14. Why flush the revocation before inserting the replacement? How does flushing differ from committing?
15. How can a 401 response accidentally roll back replay protection? Explain the behavior when a client retries after losing a successful response.
16. How does a verified JWT become the controller's @AuthenticationPrincipal? What would happen without @EnableMethodSecurity?
17. Why does an allowed role alone fail to establish ownership? Explain why a supplied userId or X-User-Id cannot change the profile returned by /me.
18. Which profile data can change immediately after login, and which authorization decisions still depend on the access token? When should this endpoint return 401 versus 403?
19. How would you prove a failed token replacement rolls back a revocation that Hibernate has already flushed? Why is a mock repository insufficient?
20. What belongs in a Mockito unit test, a PostgreSQL integration test and a complete HTTP authentication flow? Which risks remain after all three pass?
21. Why can high line coverage hide a missed authorization branch? Give one example from the token issuer and explain the regression test.
22. What is the difference between OpenAPI, Swagger UI and Spring Security? How do you test for drift between the documented contract and runtime behavior?
23. Why declare bearerAuth only on the profile operation? What can go wrong if Swagger sends an expired JWT on refresh?
