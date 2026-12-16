# Eletroluk Workshop Management System — Backend API

[![CI](https://github.com/unspoken-tech-org/workshop_rest_api/actions/workflows/ci.yml/badge.svg)](https://github.com/unspoken-tech-org/workshop_rest_api/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/unspoken-tech-org/workshop_rest_api)](https://github.com/unspoken-tech-org/workshop_rest_api/releases)
![Java 25](https://img.shields.io/badge/Java-25_LTS-ED8B00?style=flat&logo=openjdk&logoColor=white)
![Spring Boot 3.5](https://img.shields.io/badge/Spring_Boot-3.5-6DB33F?style=flat&logo=springboot&logoColor=white)
![PostgreSQL 16](https://img.shields.io/badge/PostgreSQL-16-4169E1?style=flat&logo=postgresql&logoColor=white)
![Flyway](https://img.shields.io/badge/Flyway-Migrations-CC0200?style=flat&logo=flyway&logoColor=white)
![OpenTelemetry](https://img.shields.io/badge/Observability-OTLP_Stack-F46800?style=flat&logo=opentelemetry&logoColor=white)

Production REST API powering **Eletroluk**, a live appliance repair workshop management system in daily production use by a 6-person repair team — engineered for near-zero-latency local networks with cloud-native reliability, security, and observability.

> **Part of the Eletroluk Full-Stack System:** this backend pairs with the Flutter desktop/web client in [`flutter-workshop-front`](https://github.com/unspoken-tech-org/flutter-workshop-front) via an OpenAPI-governed contract (Spectral) and RFC 9457 `ProblemDetail` error semantics, verified end-to-end by [`workshop-e2e-stack`](https://github.com/unspoken-tech-org/workshop-e2e-stack) and governed by [`workshop-coord`](https://github.com/unspoken-tech-org/workshop-coord).

---

## System Architecture

```mermaid
flowchart LR
    Client["Flutter Desktop / Web Client<br/>(flutter-workshop-front)"]
    WAN["Cloudflare Tunnel<br/>(WAN Zero Trust)"]
    LAN["Split-Brain DNS + Caddy<br/>(LAN Offline Resilience)"]
    API["Spring Boot 3.5 API<br/>(Java 25 · JPA + JDBC)"]
    DB[("PostgreSQL 16<br/>Flyway + pgBackRest")]
    OBS["OTLP Observability<br/>Collector · Alloy · Loki 3<br/>Prometheus 3 · Tempo · Grafana"]

    Client -->|WAN| WAN --> API
    Client -->|LAN| LAN --> API
    API -->|Writes JPA / Reads JDBC| DB
    API -->|Logs · Metrics · Traces| OBS
```

---

## Production Engineering Highlights

- **Hybrid Persistence (Implicit CQRS — 2.3x lower p50 latency):** Spring Data JPA handles transactional writes and entity invariants, while Spring JDBC executes externalized native PostgreSQL queries ([`db/query/`](apps/api/src/main/resources/db/query/)) using `LATERAL JOIN`, `json_agg()`, `pg_trgm` fuzzy search, and `unaccent()` to eliminate Hibernate N+1 overhead.
- **Zero-Downtime Schema Evolution (Expand-and-Contract):** 25+ forward-only Flyway migrations, including a live expand-and-contract split of `devices` into `customer_devices` and `service_orders` ([`V20` expand](apps/api/src/main/resources/db/migration/postgresql/V20__20261127_customer_devices_expand.sql) → [`V26` contract](apps/api/src/main/resources/db/migration/postgresql/V26__20261206_contract_devices_to_service_orders.sql)) without breaking older clients.
- **Security & Idempotency by Design:** Device-bound API keys, short-lived RS256 JWTs, hashed API keys & revocable opaque refresh tokens ([`V14`](apps/api/src/main/resources/db/migration/postgresql/V14__20261120_hash_api_keys_and_refresh_tokens.sql), token-version revocation in `V17`), RBAC (`ADMIN` / `SERVICE`), and database-backed idempotency keys ([`V19`](apps/api/src/main/resources/db/migration/postgresql/V19__20261126_idempotency_keys.sql)).
- **DevSecOps CI, Full-Stack E2E & Automated Disaster Recovery:** Every PR runs [`.github/workflows/ci.yml`](.github/workflows/ci.yml) with StepSecurity Harden Runner, Trivy gates (filesystem SARIF and built Docker image), [Spectral OpenAPI contract linting](.spectral.yaml), ShellCheck, JaCoCo, and **Testcontainers** integration tests. End-to-end journeys (70+ flows, fault injection, and WhatsApp mocks) are verified against the real API and ephemeral `tmpfs` PostgreSQL in [`workshop-e2e-stack`](https://github.com/unspoken-tech-org/workshop-e2e-stack). Backups (pgBackRest WAL archiving) are continuously verified via [`restore-test.yml`](.github/workflows/restore-test.yml).
- **Zero-Downtime Self-Hosted Delivery:** Production deploys ([`deploy-api-prod.yml`](.github/workflows/deploy-api-prod.yml)) tag the active image as `:backup`, inject secrets into isolated QA/Prod environments (separate databases & RSA keypairs), verify `/actuator/health`, and automatically roll back on failure.
- **Full OTLP Observability:** Local and production stacks ship logs, metrics, and traces through OpenTelemetry Collector, Alloy, Loki 3, Prometheus 3, Tempo, and Grafana with `X-Request-Id` correlation and sensitive-field masking (CPF, tokens, passwords).
- **AI-Ready Engineering Governance:** Repository guardrails, architectural conventions, and verification standards are codified in [`AGENTS.md`](AGENTS.md), [`CONVENTIONS.md`](CONVENTIONS.md), and the multi-repo governance hub [`workshop-coord`](https://github.com/unspoken-tech-org/workshop-coord) so both humans and coding agents adhere to the same CI-enforced bar.

---

## Performance Benchmark: JPA vs. Native JDBC

Same endpoint, same payload (`GET /v1/customer/{id}`), 1,000 requests at 50 concurrent connections on PostgreSQL 16:

| Implementation | p50 | p95 | p99 | Throughput |
| :--- | :---: | :---: | :---: | :---: |
| **Spring JDBC (Native SQL + `LATERAL JOIN`)** | **34 ms** | **65 ms** | **80 ms** | **1,362 req/s** |
| **Spring Data JPA (Hibernate)** | 77 ms | 110 ms | 127 ms | 624 req/s |

**Why it matters:** A single database round-trip with `LATERAL JOIN` + `json_agg()` delivers **2.3x lower median latency**, **37% lower tail latency (p99)**, and **2.2x higher throughput**, while keeping JPA for clean write-side domain integrity.

---

## Key Architectural Decisions (ADRs)

| Decision | Choice | Rationale & Trade-off |
| :--- | :--- | :--- |
| **Deployment Topology** | Modular Monolith | Zero inter-service network hops, ACID transactions without sagas, and simple on-premise operations. Trade-off: scales vertically rather than horizontally, matching single-site workshop hardware. |
| **Persistence** | Hybrid JPA (writes) + JDBC (reads) | Eliminates ORM read bottlenecks on nested aggregations while preserving Hibernate dirty-checking and cascades for mutations. |
| **Async Side Effects** | `@TransactionalEventListener(AFTER_COMMIT)` + `@Async` | Decouples non-critical updates (e.g., `ServiceOrderViewedEvent`) from request latency without requiring an external broker. |
| **Network Resilience** | Cloudflare Tunnel (WAN) + Split-Brain DNS & Caddy (LAN) | Same HTTPS domain works seamlessly online (Zero Trust, zero open ports) and during ISP outages via local DNS + DNS-01 TLS. |
| **Environment Isolation** | Strict QA vs. Prod keypairs & DB volumes | QA and Prod sign JWTs with distinct RSA keys; tokens are cryptographically invalid across environments. |

---

## Tech Stack

| Layer | Technology |
| :--- | :--- |
| **Runtime & Framework** | Java 25 LTS, Spring Boot 3.5, Gradle 9.9 |
| **Persistence & Schema** | PostgreSQL 16, Spring Data JPA, Spring JDBC, SimpleFlatMapper, Flyway 11.20 |
| **API & Contracts** | Springdoc OpenAPI 2.10, Spectral linting (`.spectral.yaml`), RFC 9457 `ProblemDetail` |
| **Security** | Spring Security, RS256 JWT, hashed API keys & refresh tokens, RBAC |
| **Testing & Quality** | JUnit 5, Testcontainers 2.0 (PostgreSQL), Maestro E2E ([`workshop-e2e-stack`](https://github.com/unspoken-tech-org/workshop-e2e-stack)), JaCoCo, Spotless, Trivy, ShellCheck |
| **Infra & Observability** | Docker multi-stage builds, Caddy, Cloudflare Tunnel, pgBackRest, OTLP (Loki 3, Prometheus 3, Tempo, Grafana) |

---

## Quick Start

### Prerequisites
- Docker & Docker Compose
- Java 25
- Git

### Run Locally (API + PostgreSQL)

```bash
git clone https://github.com/unspoken-tech-org/workshop_rest_api.git
cd workshop_rest_api

# Start local PostgreSQL
docker compose --project-directory . -p workshop_rest_api -f apps/api/compose/local.yml up -d

# Run the API (http://localhost:8080 · Swagger UI: /swagger-ui.html · Health: /actuator/health)
./gradlew :apps:api:bootRun
```

### Run Locally with Full OTLP Observability Stack

```bash
docker compose --project-directory . -p workshop-observability-local \
  -f platform/observability/local/compose.yml --profile api up -d --build --wait
# Grafana UI: http://localhost:3000 (admin/admin)
```

See [`platform/observability/local/README.md`](platform/observability/local/README.md) for seed data, dashboards, and teardown commands.

### Run Test Suites

```bash
# Unit + Testcontainers integration tests
./gradlew :apps:api:test :apps:api:integrationTests
```

---

## Project Structure

```text
workshop_rest_api/
├── apps/
│   ├── api/
│   │   ├── compose/              # Docker Compose stacks (local, qa, production)
│   │   ├── docker/               # Multi-stage API Dockerfile & pgBackRest sidecar
│   │   ├── infra/pgbackrest/     # WAL archiving & backup configuration
│   │   └── src/
│   │       ├── main/java/com/tproject/workshop/   # Domain, REST controllers, events, idempotency, security
│   │       ├── main/resources/db/migration/       # Forward-only Flyway migrations
│   │       ├── main/resources/db/query/           # Externalized native PostgreSQL queries
│   │       └── test/                              # Unit & Testcontainers integration suites
│   └── security/                 # Dedicated security module scaffold
├── platform/
│   ├── gateway/                  # Caddy reverse proxy & gateway Compose stacks
│   └── observability/            # Local, edge, and control-plane OTLP stacks
├── .github/workflows/            # CI, DevSecOps scans, DR restore test, and QA/Prod deploys
├── .spectral.yaml                # OpenAPI contract linting rules
├── AGENTS.md                     # Engineering guardrails & agent workflow rules
└── CONVENTIONS.md                # Coding and architecture conventions
```

---

## License

Proprietary software developed for internal operational use at Eletroluk. Shared publicly as a production engineering reference.
