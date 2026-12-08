# Development

## Toolchain

| Tool | Version | Notes |
|---|---|---|
| JDK | **21** | The build targets 21. A newer JDK on `PATH` does not mean the build uses it. |
| Maven | via `./mvnw` | Maven 3.9+ if you invoke `mvn` directly. |
| Docker | 24+ | Required for PostgreSQL and for the Testcontainers test suite. |

The build is pinned with the Maven Wrapper, so no global Maven install is needed.

## Windows + WSL

This project is developed on Windows with the repository inside WSL. In that
setup Maven and JDK 21 exist **inside WSL only** — Git Bash on Windows may have
no `mvn` at all, or a different JDK. Run build commands through WSL:

```bash
wsl.exe -e bash -lc 'cd ~/projects/mpp-guard && ./mvnw -B test'
```

Docker must also be reachable from inside WSL (`docker ps` succeeds in the WSL
shell). Testcontainers starts its own `postgres:17` container; it never touches
the `mpp-guard-postgres` container or the `mpp-guard_postgres_data` volume.

Plain Linux and macOS shells need no wrapper prefix:

```bash
./mvnw -B test
```

## CI

`.github/workflows/ci.yml` runs two jobs on every push to `main` or
`feature/**`, every pull request and on manual dispatch:

| Job | What it does |
|---|---|
| Build and test | `./mvnw -B clean verify` against a Testcontainers PostgreSQL 17 |
| Dependency review | `actions/dependency-review-action`, fails on high severity |

### SHA-256 repository

This repository uses the **SHA-256** Git object format, so every commit id has
**64** hexadecimal characters instead of 40. Consequences:

- Git 2.30 or later is required to clone it (2.41 for an empty repository).
  `git clone` detects the format; do not convert or re-init the repository.
- Tools that assume a 40-character id break. `actions/checkout` supports
  SHA-256 from **6.0.3**; this workflow uses `@v7`.
- A 64-character id passed to the `ref` input of `actions/checkout` is not
  recognised as a commit, so checkout fetches `refs/heads/<id>` and fails with
  `couldn't find remote ref refs/heads/<id>`. Pass a branch name in `ref`.
- The synthetic `refs/pull/<n>/merge` commit is not used, because re-running an
  old workflow run can point at a merge commit that no longer exists.

## Everyday commands

```bash
# Start the development database
docker compose up -d

# Compile only
./mvnw -B -DskipTests compile

# Full test suite (unit + Testcontainers integration)
./mvnw -B test

# Package the runnable jar
./mvnw -B -DskipTests package

# Run the application against docker compose
./mvnw spring-boot:run
```

Useful endpoints once running:

| URL | Purpose |
|---|---|
| `http://localhost:8080/` | Dashboard (overview, operations, analytics, simulation, health) |
| `http://localhost:8080/actuator/health` | Liveness / readiness |
| `http://localhost:8080/actuator/prometheus` | Metrics |
| `http://localhost:8080/swagger-ui.html` | OpenAPI UI |
| `http://localhost:8080/v3/api-docs` | OpenAPI JSON |
| `http://localhost:8080/api/v1/simulations/scenarios` | Simulation scenario catalogue |

## Configuration

Environment variables override `application.yml`. Copy `.env.example` to `.env`
for local values. The defaults in `application.yml` are **local development
only** and must never be reused in another environment.

## Troubleshooting

**`Could not find a valid Docker environment` / `client version 1.32 is too old`.**
Docker Engine 29 raised its minimum API version to 1.44. Testcontainers 1.21.3 and
older pin 1.32. This project pins `1.21.4`, which negotiates correctly. If the
error reappears, check `testcontainers.version` in `pom.xml` before reaching for
`~/.docker-java.properties`.

**`Schema-validation: missing column [x]`.** An entity no longer matches the
migrations. Write a new `V{n}` migration; never edit an applied one.

**`FlywayValidateException: checksum mismatch`.** A previously applied migration
was edited. Restore it and add a new migration instead. On a disposable local
database only, `./mvnw flyway:clean` then re-migrate is acceptable — never on
anything holding data you care about.
