# HireLine performance check, 2026-12-20 (app on :8081, demo data, fake AI)

Review only. No code changed. Load bursts were under 30 s each.

## Page timings (6 requests each, warm, localhost, HTTP 200 on all)

| Page | Median | Max |
|---|---|---|
| /goals | 5 ms | 6 ms |
| /goals/1 | 23 ms | 27 ms |
| /goals/1?view=list | 17 ms | 25 ms |
| /dashboard?goal=1 | 60 ms | 95 ms (first hit) |
| /candidates/1 | 16 ms | 39 ms (first hit) |
| /candidates/7 | 16 ms | 26 ms |
| /candidates/10 | 16 ms | 22 ms |
| /candidates/28 | 13 ms | 14 ms |
| /jobs | 4 ms | 5 ms |
| /jobs/1 | 7 ms | 9 ms |
| /interviewers | 5 ms | 7 ms |
| /company | 4 ms | 10 ms |
| /questions | 6 ms | 11 ms |
| /usage | 7 ms | 14 ms |
| /interviewer/{token}?c=7 | 19 ms | 36 ms |
| /ask/{token} | 4 ms | 7 ms |
| /manager/{token} | 5 ms | 9 ms |

Nothing is near 1 s. The slowest page is the dashboard at about 60 ms.

## Load (ab, 300 requests, 20 concurrent, 0 failed, 0 non-2xx on every run)

| Page | Req/s | p50 | p95 | p99 | max |
|---|---|---|---|---|---|
| /goals/1 | 517 | 33 ms | 67 ms | 120 ms | 132 ms |
| /dashboard?goal=1 | 115 | 163 ms | 223 ms | 252 ms | 267 ms |
| /candidates/7 | 556 | 33 ms | 55 ms | 65 ms | 85 ms |
| /interviewer/{token}?c=7 | 372 | 51 ms | 73 ms | 85 ms | 88 ms |
| /manager/{token} | 2274 | 7 ms | 16 ms | 20 ms | 25 ms |

The dashboard is about 5x slower than the others under load and sits at 115 req/s. That is still fine for a demo: 20 simultaneous users get a 0.25 s worst case.

## Leaks
- RSS of the 8081 JVM: 376,640 KB before, 422,640 KB after about 1,500 load requests (+46 MB, normal heap and JIT growth, not repeated runs, so no leak signal; a longer soak would be needed to be sure).
- DB connections (pg_stat_activity, db review): 26 total in the server before (includes other databases/sessions), 11 for the review db during and after the load. They do not grow: the Hikari pool stays at its default of 10, plus 1 other session. No leak.

## Findings

1. **N+1 on the dashboard (low demo risk).** `PipelineForecast.path()` (app/pipeline/PipelineForecast.java:75) calls `events.findByCandidate(id)` once per candidate, so the dashboard runs about 1 + 34 stage_event queries (plus a profile lookup per distinct round-plan version). That is the 60 ms vs 5-20 ms of other pages and the 115 req/s ceiling. Cost grows linearly with candidates. Fix: one `findByGoal(goalId)` query for stage events grouped by candidate. The agent and the dashboard share this use case, so both gain. (PG's xact counter lagged and showed only 4 transactions; the code read is the evidence.)
2. **Pool sizing (low risk now, first thing to break at scale).** No Hikari, Tomcat or async settings in application.yml, so defaults apply: Hikari max 10 connections (confirmed: 11 sessions under load with 20 users), Tomcat 200 threads. At 20 users requests held a connection only for tens of ms, so no wait occurred, but 20 users on a page that holds a connection longer, plus background jobs, would queue on the 10-connection pool (default wait 30 s, then error). Fix: set `spring.datasource.hikari.maximum-pool-size: 20`, and make sure no request holds a transaction open across an AI call.
3. **Async work uses the default executor.** `@EnableAsync` (HireLineApplication) with no custom executor: Boot's default pool (8 core threads, unbounded queue) is shared by screening, interview scoring, buyer turns, Q&A, summaries, drafting. The demo candidate simulator correctly has its own 1-thread pool (CandidateSimulator.java:96). Risk: a burst of screening jobs (e.g. 34 resumes) can delay a buyer reply behind them. Fix: a separate small executor for interactive replies (BuyerTurn) so they are never queued behind batch screening.
4. **No AI call on a request thread.** Grep of adapter/web finds no LlmClient, StructuredLlmCall or other AI call; the 12 AI use cases (ScreenCandidate, BuyerTurn, ScoreInterview, AnswerQuestion, AskAboutTheJob, SummarizeRound, DraftRoleProfile, AskIntakeQuestions, ResumeIntake, PipelineAgent, ManagerAssistant, DraftRejectionFeedback) are all `@Async`. Rule 5 holds. Caveat: the LLM read timeout is 120 s, so a real-AI outage ties up a worker thread for up to 2 minutes per call (not a request thread). In the demo with the fake AI this does not apply.
5. **Log noise.** Two WARNs in app-8081.log: `HttpMessageNotWritableException: No converter for LinkedHashMap with Content-Type text/html` (a handler returned a Map on an HTML response, probably an error path hit by another reviewer) and one `MethodArgumentTypeMismatchException` (a bad id in a URL). Not performance, but the first looks like an error page that returns a 500 instead of a friendly message. No Hikari or timeout warnings.
6. **Scale note for /usage and /manager.** /usage did 9 transactions and /manager 8 per request; both are fast at 34 candidates but are full-table aggregates; they will grow with data. Fix if it ever matters: aggregate in SQL.

## Verdict
For one presenter plus a few people opening links, nothing will freeze or exceed 1 s: every page is under 100 ms warm, and 20 concurrent users get under 270 ms worst case with no errors, no connection growth, and no AI work on request threads. At 20 users the dashboard (N+1) would bend first, then the 10-connection Hikari pool if any request ever blocks on I/O while holding a connection. The first request to a page after startup is 2 to 3 times slower (JIT and Thymeleaf template cache): open the key pages once before the demo.

## Top 3 fixes by demo risk
1. Warm the key pages before the demo (goal, dashboard, a candidate, interviewer page): the only cost seen was first-hit 40-95 ms.
2. Replace the per-candidate `findByCandidate` in `PipelineForecast` with one query by goal (dashboard N+1).
3. Set Hikari `maximum-pool-size` explicitly (20) and give interactive AI replies their own small executor, so the interview chat is never queued behind screening or drafting jobs.
