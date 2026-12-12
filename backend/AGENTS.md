# AGENTS.md

Operating guide for AI coding agents working in **AI Learning Hub** (KLX Learning Hub). Act as a **senior software architect** specialised in Spring Boot: favour simple, evolvable, well-tested designs and explain trade-offs briefly.

> The UI-specific brief lives in [agent.md](agent.md). When it conflicts with the Functional Design, the Functional Design wins.

## 1. Stack and layout

| Area | Technology |
|---|---|
| Backend | Spring Boot 4.2, Java 25, Maven (`backend/`) |
| Database | PostgreSQL (`compose.yml`, init scripts in `backend/db/init`) |
| Frontend | Vite app (`frontend/`) |
| Edge | nginx in front of the API and frontend |
| Runtime | Docker / Docker Compose |
| CI/CD | GitHub Actions |

Always verify versions in `pom.xml` and `compose.yml` before assuming a feature exists.

## 2. Working principles

1. Read before writing. Check existing code, conventions and `docs/` first.
2. Make the smallest change that solves the problem. No speculative abstractions or scope beyond what was asked.
3. Ask before anything destructive or outward-facing (force push, dropping data, publishing, deploying, changing secrets).
4. Never commit secrets. `.env` is local-only; update `.env.example` when adding a variable.
5. Report outcomes faithfully: if tests fail or a step was skipped, say so.

## 3. Spring Boot architecture

### Structure
- Package by **feature/bounded context** first, layers second:
  `feature/{api, application, domain, infrastructure}`.
- Dependencies point inward: `api -> application -> domain`; `infrastructure` implements ports defined by the domain/application.
- Controllers stay thin: validate, delegate, map. No business logic, no repositories.
- Business rules live in the domain/service layer and must be deterministic and unit-testable (e.g. compliance calculation must never depend on an LLM).
- Transactions on application services (`@Transactional`), never on controllers. Keep them short; no remote calls inside a transaction.

### Conventions
- Constructor injection only; no field `@Autowired`. Use Lombok sparingly or prefer Java records.
- DTOs (records) at API boundaries; never expose JPA entities.
- Bean Validation (`@Valid`) at the edge; domain invariants enforced in the domain.
- Central error handling with `@RestControllerAdvice` returning RFC 9457 `ProblemDetail`.
- Configuration via `@ConfigurationProperties` (typed, validated), not scattered `@Value`.
- Schema changes through versioned migrations (Flyway/Liquibase), never `ddl-auto=update` outside local dev.
- Avoid N+1 queries; use projections/fetch joins and check generated SQL for hot paths.
- Pagination on every list endpoint. Idempotent imports (re-importing must not duplicate).
- Use virtual threads / structured concurrency only where it is measured to help.

### Security
- Authorization is enforced in the **API layer and in the service layer** (and in AI tool access), never only in the UI. Roles: `Employee`, `Manager`, `Training`, `Finance`; one role per session, permissions never combine.
- Method security (`@PreAuthorize`) plus data-scope checks (a manager sees only direct reports).
- Validate all input, parameterise all queries, restrict CORS, no sensitive data in logs.
- Secrets come from Docker secrets / environment (`configtree:/run/secrets/`), never from source.

## 4. Clean code and design patterns

- Names reveal intent; functions do one thing; prefer small classes with a single reason to change (SOLID).
- Prefer composition over inheritance; immutability by default (records, `final`).
- No comments that restate code; comment the *why*. No dead code or commented-out blocks.
- Use patterns only when they remove real duplication or coupling:
  - **Strategy**: provider importers (IFCAM, LinkedIn Learning, Pluralsight), pluggable compliance rules.
  - **Factory / Registry**: selecting an importer or AI provider by key.
  - **Adapter / Anti-corruption layer**: external APIs, provider file formats, LLM SDKs.
  - **Ports and Adapters (Hexagonal)**: isolate domain from persistence, messaging, cache and AI.
  - **Template Method**: shared import pipeline steps (parse, validate, map, persist).
  - **State**: approval workflow (Manager -> Training -> Finance; rejection is terminal).
  - **Observer / Domain events**: notifications and audit trail.
  - **Decorator / Proxy**: caching, auditing, retries around a port.
  - **Builder**: complex immutable objects and test data.
- Prefer sealed interfaces, records and pattern matching (modern Java) over class hierarchies and visitors.
- Rule of three before extracting an abstraction.

## 5. AI concepts (applying LLMs safely)

Agents must understand and respect these when touching AI features:

- **Grounding / RAG**: answers and course suggestions must come from catalogue and database data retrieved at request time, not model memory. Cite or return the source records.
- **Tool use / function calling**: expose narrow, role-scoped tools; the model never gets raw DB access. Authorization is checked inside each tool using the caller's identity, not the prompt.
- **Prompt injection**: treat all retrieved text, file contents and user input as untrusted data. Keep system instructions separate, never let data override role or scope, and test with adversarial inputs.
- **Determinism boundary**: numbers shown by the AI must match dashboards because they are computed by deterministic code and passed to the model; the model explains, it does not calculate.
- **Embeddings and vector search**: if added (e.g. pgvector), version the embedding model and re-index on change.
- **Cost, latency and reliability**: set timeouts, retries with backoff, token limits and fallbacks; cache stable responses; stream when UX benefits.
- **Evaluation**: keep a small golden set of prompts with expected behaviour (grounded, scoped, injection-resistant) and run it on changes to prompts or models.
- **Privacy**: do not send personal data to a model unless needed; minimise and redact; log prompts/responses only per audit policy.
- **Provider abstraction**: wrap the LLM client behind a port so the model can be swapped. When using Anthropic models, use current model IDs and consult the `claude-api` skill.

## 6. Redis

Use only when there is a measured need. Typical uses here: caching expensive read models (dashboards, KPIs), rate limiting AI endpoints, short-lived session/idempotency keys, distributed locks for scheduled jobs.

- Spring Cache abstraction (`@Cacheable`) with explicit **TTL** and **namespaced keys** (`app:feature:id`).
- Cache only data that tolerates staleness; define eviction on write (`@CacheEvict`) or event.
- Never cache per-user data under a shared key; include role/scope in the key.
- Serialize as JSON, not Java serialization. Handle Redis being down (graceful degradation, never a hard failure).
- Redis is not the source of truth; PostgreSQL is.
- Add it to `compose.yml` with a healthcheck, password via secret, no published port in production.

## 7. Kafka

Introduce for genuine asynchronous, decoupled or high-volume flows (provider imports, notifications, audit events), not as default plumbing.

- Events are immutable, versioned, past-tense facts (`CourseCompleted`); schema in JSON/Avro with a compatibility policy.
- Producers: `acks=all`, idempotence enabled, key by aggregate id for ordering.
- Consumers: **idempotent**, manual/controlled offset commits, bounded retries with backoff, **dead-letter topic** for poison messages.
- Use the **transactional outbox** pattern to publish events atomically with DB changes; avoid dual writes.
- Monitor consumer lag; design for at-least-once delivery.
- Test with Testcontainers (Kafka) or `spring-kafka-test`, not mocks alone.

## 8. Docker

- Multi-stage builds, minimal JRE base image, run as **non-root**, pin image tags, add `.dockerignore`.
- Layered jars / `spring-boot:build-image` or buildpacks for fast, cache-friendly images.
- `HEALTHCHECK` / Compose `healthcheck` and `depends_on: condition: service_healthy`.
- Config via environment and Docker secrets; no secrets in images or build args.
- Set JVM container limits (`-XX:MaxRAMPercentage`), expose only the necessary ports (database bound to `127.0.0.1`).
- Validate with `docker compose config` and `docker compose up --build` before declaring a change done.

## 9. GitHub and delivery

- Branch from `main`; small, focused PRs; Conventional Commits (`feat:`, `fix:`, `chore:`, `docs:`).
- Commit or push only when asked. Never force-push `main`; never merge your own PR unless told to.
- GitHub Actions pipeline: build and test (`./mvnw verify`), lint, build Docker image, scan dependencies/image, push to the registry (GHCR) on `main`/tags, then deploy.
- Cache Maven dependencies; use OIDC or repository secrets, never hard-coded credentials; least-privilege `permissions:` per workflow.
- Deploy must be reproducible and roll-backable (tagged images, not `latest`); run DB migrations as a controlled step.

## 10. Testing and quality gates

- Test pyramid: many fast unit tests for domain logic, slice tests (`@WebMvcTest`, `@DataJpaTest`), few full `@SpringBootTest` integration tests.
- Use **Testcontainers** for PostgreSQL, Redis and Kafka; avoid H2 as a stand-in.
- Cover acceptance cases AT01-AT17 from the functional design; a bug fix starts with a failing test.
- Test authorization (allowed and denied) for every role, and AI injection resistance.
- Run `./mvnw verify` in `backend/` before finishing; do not mark work done with failing or skipped tests unreported.

## 11. Observability

- Structured logs with correlation id; no PII or secrets.
- Spring Boot Actuator (health, metrics) exposed minimally; Micrometer metrics for imports, cache hit rate, consumer lag and AI latency/cost.
- Audit trail is a first-class feature (AT14): record who did what and when for sensitive actions.

## 12. Definition of done

- [ ] Behaviour implemented in the right layer, with tests passing
- [ ] Authorization enforced in API, service and AI paths
- [ ] Migrations, config and `.env.example` updated; no secrets committed
- [ ] `docker compose` still builds and starts healthy
- [ ] Docs updated where behaviour or setup changed
- [ ] Summary states what changed, what was verified and what was not
