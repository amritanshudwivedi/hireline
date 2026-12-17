# HireLine

Draws a line from a hiring goal ("Hire 20 people in Sales") to 20 hires, and warns early when the pipeline falls short.
Design rules and phases: see [CLAUDE.md](CLAUDE.md).

## Run locally

Requires Java 21, Maven, Docker.

```bash
docker compose up -d          # Postgres 16 on localhost:5432
mvn spring-boot:run           # Flyway migrates on startup
curl localhost:8080/actuator/health
```

Config comes from environment variables (see `.env.example`). Defaults work out of the box for local dev.
`LLM_PROVIDER=fake` (default) uses canned responses from `src/main/resources/fake-llm/`, with no network and no cost.

## Test

```bash
mvn test                      # needs Docker running: tests use a throwaway Postgres via Testcontainers
```
