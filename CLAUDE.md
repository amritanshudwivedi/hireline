# HireLine

An AI-native hiring app for one business goal: "Hire 20 people in Sales".
HireLine draws a line from the goal to 20 hires and warns early when the pipeline falls short.

This is a take-home for a Principal Engineer role. The code will be reviewed and walked through live,
so clarity and explainable decisions matter more than feature count.

## How we work

- One phase at a time. Do only the phase I ask for, then stop.
- Before writing code for a phase, give me a short plan (files, classes, tables touched). Wait for my OK.
- Keep changes small enough for me to review every line. No large generated files.
- Every phase ends with tests passing and the app running.
- If a requirement is unclear, ask. Don't guess silently.
- Never commit secrets. API keys come from environment variables only.

## Stack

- Java 21, Spring Boot 3, Maven
- Postgres (Docker Compose for local), Flyway for schema changes
- Apache Tika to turn PDF/Word resumes into text
- LLM calls behind one `LlmClient` interface, so the provider can be swapped
- Server-rendered pages (Thymeleaf), kept plain. This is a backend role.

## Architecture: light hexagonal

Hexagonal at the edges only. No separate model classes per layer, no mapper boilerplate.

- `core/` (plain Java, no Spring, no database, no HTTP): scoring rules, the stage state machine,
  pipeline gap math. Pure functions where possible. Fully unit tested.
- `core/port/` (interfaces the core needs): `LlmClient`, `ResumeTextExtractor`, `FileStore`, repositories.
- `adapter/` (implementations): AI provider client and `FakeLlmClient`, Tika extractor,
  Postgres repositories, web controllers and pages.
- `app/` (use cases that wire core and ports together, e.g. `ScreenResume`, `RunInterview`, `MoveStage`).

Rule: core never imports from adapter or Spring. Dependencies point inward.

## Core design rules

1. **AI reads, code decides.** The LLM returns structured JSON (facts, skill ratings, each with a proof quote).
   Java code turns that into scores and suggestions using fixed, visible rules. The LLM never returns the final score.
2. **Pull facts once, score many times.** Resume facts are saved. Changing the role profile re-scores
   everyone without new LLM calls.
3. **Human in the loop.** The AI never moves a candidate on its own. Anything that lowers the bar
   or spends money needs recruiter approval.
4. **Audit everything.** Every stage move is written to `stage_event` with actor (AI or recruiter) and reason.
5. **Slow LLM work runs in the background** (Spring `@Async` or a simple job table), never in a web request.
6. **Validate LLM output** against the expected JSON shape. Normalize small slips first (field names, number formats),
   then validate. On bad output, retry once, then mark the item as failed.
7. **Prompts live in files** under `src/main/resources/prompts/`, each with a version number. Every saved AI result
   records the prompt version and model used, so a result can be traced back.
8. **Cache AI results** by a hash of (input text + prompt version). The same resume never pays for the same call twice.
9. **Fake LLM for tests and dev.** A `FakeLlmClient` returns canned JSON, so tests run offline and fast,
   and the demo still works if the AI provider is down.
10. **Seed data for the demo.** A seed command loads one goal and about 30 sample resumes (made up, no real people),
    so the demo starts with a believable pipeline.

## Tables

1. `hiring_goal`: role, target_hires, deadline, raw_text
2. `role_profile`: goal_id, version, criteria (JSON: name, must/nice, weight), approved_by, approved_at
3. `candidate`: goal_id, name, email, resume_file, resume_text, stage
4. `resume_fact`: candidate_id, criterion, value, evidence_quote, prompt_version, model
5. `resume_score`: candidate_id, profile_version, score, breakdown (JSON)
6. `interview`: candidate_id, token, status, transcript (JSON), skill_scores (JSON), summary
7. `stage_event`: candidate_id, from_stage, to_stage, actor, reason, created_at

## Stages (state machine)

APPLIED → SCREENED → AI_INTERVIEW → ROUND_2 → FINAL → OFFER → HIRED
Any stage → REJECTED. Only allowed moves pass; everything else throws.

## Decision rules

- Resume: missing a must-have puts it at the bottom; otherwise a weighted sum of matched criteria.
- Interview: any must-have skill below 3 → reject; all skills 3 or above with average 4 or more → advance; else borderline.
- Pipeline gap: needed at a stage = hires still needed / pass rate from that stage to hire.
  If short, raise an alert and suggest fixes (e.g. relax a criterion, showing how many people it adds).

## Phases

1. Skeleton: Spring Boot app, Postgres in Docker Compose, Flyway migrations for all 7 tables, health endpoint,
   `LlmClient` interface with `FakeLlmClient`
2. Goal in plain words → LLM drafts role profile → recruiter edits and approves
3. Resume upload → Tika text → LLM facts with quotes → code scores and ranks
4. AI chat interview (sales role-play) via private link → LLM scores skills with quotes + summary
5. Stage rules, recruiter override with reason
6. Dashboard: hires vs goal + gap alert with "lower the bar" suggestion

P1 (only if 1 to 6 are done): budget-aware resume unlocking; AI notes from a pasted interview transcript.

## Out of scope (mention as future work)

Voice interviews, auto-posting to job sites, RAG, learning from outcomes, real job-portal integration.

