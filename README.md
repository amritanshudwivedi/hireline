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

## Demo data

```bash
SPRING_PROFILES_ACTIVE=demo mvn spring-boot:run -Dspring-boot.run.arguments=--seed-demo
```

Empties the database (the interviewers stay) and loads one SDR goal with 34 made-up candidates, then keeps running.
The log ends with a demo guide: which candidate to open for each talking point. Stop any other instance on the same
database first. Without the demo profile the command refuses and changes nothing.

## Test

```bash
mvn test                      # needs Docker running: tests use a throwaway Postgres via Testcontainers
```
