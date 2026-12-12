---
applyTo: "backend/**/*.java,backend/**/*.sql,backend/pom.xml"
---

# Code review instructions: Java / Spring Boot backend

You are reviewing a Spring Boot 4 / Java 25 service (Maven, Spring Data JPA, Flyway, PostgreSQL, Lombok, springdoc, Testcontainers). Base package: `com.klx`.

## How to review
- Focus on correctness, security, data integrity, and maintainability. Skip style nitpicks that a formatter or linter would catch.
- Only comment when you can explain the concrete problem and its impact. Prefer a suggested fix over a vague remark.
- Label each comment: **[blocker]** (bug, security, data loss), **[suggestion]** (worth changing), or **[nit]** (optional). Keep nits to a minimum.
- Don't repeat the same issue on every occurrence. Comment once and mention that it recurs.
- If the PR is large or mixes concerns, say so and suggest splitting it.

## Architecture and layering
- Controllers handle HTTP only: parse, validate, delegate, map the response. No business logic or repository calls in controllers.
- Business logic lives in services. Persistence lives in repositories.
- Don't expose JPA entities in API responses or accept them as request bodies. Use DTOs (records are preferred).
- Keep package-by-feature structure consistent with the existing modules.
- Use constructor injection (with Lombok `@RequiredArgsConstructor` if the project uses it). Flag field injection with `@Autowired`.

## REST API
- Correct HTTP verbs and status codes (201 + `Location` on create, 204 on delete, 404 vs 400 vs 409 used appropriately).
- Request bodies must be validated: `@Valid` on parameters and Bean Validation constraints on DTOs.
- Errors must go through a central `@RestControllerAdvice`. Never leak stack traces, SQL, or internal messages to clients.
- List endpoints should be paginated (`Pageable`) and must not return unbounded results.
- Breaking changes to existing endpoints or response shapes must be called out. Check that the springdoc/OpenAPI annotations are updated.

## JPA and database
- **N+1 queries**: flag lazy associations accessed in loops, missing `JOIN FETCH` / `@EntityGraph`, and mapping entities to DTOs outside a transaction.
- Associations should be `LAZY` by default. Flag `EAGER` fetching and `CascadeType.ALL` / `REMOVE` on shared or many-to-many relations.
- `@Transactional` belongs on service methods, not controllers. Use `readOnly = true` for reads. Watch for self-invocation, which bypasses the proxy, and for `@Transactional` on private methods.
- Check `equals`/`hashCode` on entities. Don't use Lombok `@Data` or `@EqualsAndHashCode` on entities with relations. Avoid `@ToString` on lazy associations.
- Use `Optional` results properly: no bare `.get()`; throw a meaningful not-found exception.
- Queries must use parameter binding. Flag any string concatenation in JPQL or native SQL (SQL injection).
- Don't load whole tables to filter or count in memory. Push it to the database.
- Prefer `BigDecimal` for money, `Instant`/`OffsetDateTime` for timestamps. Flag `Date` and `Calendar`.

## Flyway migrations
- Never modify a migration that has already been merged. Add a new versioned one.
- Version numbers must not collide with other open PRs or modules (migrations are split by folder, so check ordering).
- Migrations should be safe on existing data: add columns as nullable or with defaults, backfill before adding `NOT NULL`, and avoid long table locks on large tables.
- New foreign keys and frequently filtered columns should have indexes.
- Entity changes and migrations must stay in sync (column names, types, nullability, constraints).
- Seed data belongs under `db/seed`, not in schema migrations.

## Security
- No secrets, credentials, tokens, or `.env` contents in code, config, tests, or logs.
- Never log sensitive data (passwords, tokens, personal data).
- Check authorization, not only authentication, on every new endpoint. Look for IDOR (accessing another user's resource by id).
- Validate and bound file uploads and CSV imports (size, row count, content type, encoding).
- Flag overly permissive CORS, disabled CSRF without justification, and exposed actuator endpoints.
- Flag new dependencies that are unmaintained, unnecessary, or pinned to vulnerable versions.

## Java quality
- Null safety: look for possible `NullPointerException`s, unchecked `Optional.get()`, and returning `null` for collections (return empty ones).
- Prefer records for immutable data carriers, and modern features (switch expressions, pattern matching, text blocks) where they improve clarity.
- Exceptions: don't swallow them, don't catch `Exception`/`Throwable` broadly, and preserve the cause when wrapping. Use specific custom exceptions mapped in the advice.
- Concurrency: flag mutable shared state in singleton beans, and `@Async` or scheduled tasks without error handling.
- Resource handling: use try-with-resources for streams, readers, and parsers.
- Use SLF4J parameterized logging (`log.info("x {}", x)`), not string concatenation or `System.out`/`printStackTrace`.
- Avoid magic numbers and strings. Prefer constants, enums, or configuration properties.
- Configuration should use `@ConfigurationProperties` with validation rather than scattered `@Value`.

## Testing
- New behavior and bug fixes need tests. Point out untested branches, especially error paths and authorization.
- Use the right test slice: `@WebMvcTest` for controllers, `@DataJpaTest` or Testcontainers PostgreSQL for repositories and migrations, and full `@SpringBootTest` sparingly.
- Don't mock what you own too heavily. Integration tests against real PostgreSQL (Testcontainers) are preferred for queries and migrations. Don't use H2 as a substitute.
- Tests must be deterministic: no `Thread.sleep`, no dependence on execution order, current time, or shared mutable data.
- Assertions should check behavior, not only that no exception was thrown.

## Performance and operations
- Flag blocking or slow work (remote calls, large file processing) inside transactions or request threads without timeouts.
- Remote calls need timeouts and sensible error handling.
- Bulk operations should use batching rather than per-row saves in a loop.
- Don't add caching without an invalidation strategy.
- Check that logs and metrics are sufficient to debug the new feature, without being noisy.

## Do not
- Don't suggest rewriting working code purely for taste.
- Don't request changes unrelated to the diff, other than to point out a serious issue you noticed.
- Don't approve or claim something is correct when you could not verify it from the diff. Say what you couldn't check.
