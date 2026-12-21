# HireLine

An AI-native hiring app for one business goal: "Hire 20 people in Sales".
HireLine draws a line from the goal to 20 hires and warns early when the pipeline falls short.

This is a take-home for a Principal Engineer role. The code will be reviewed and walked through live,
so clarity and explainable decisions matter more than feature count.

## How we work

- One phase at a time. Do only the phase I ask for, then stop.
- Never commit directly to main. Each phase or fix gets its own branch (e.g. `feature/phase-6-dashboard`,
  `fix/stale-stage-email`) and a pull request on GitHub.
- Before opening the PR, run /code-review and the `tester` agent.
- The PR description says what changed, why, how it was tested (unit test count, tester agent result),
  and any known limits.
- Never merge a PR yourself. I review and merge.
- Before writing code for a phase, give me a short plan (files, classes, tables touched). Wait for my OK.
- Keep changes small enough for me to review every line. No large generated files.
- Every phase ends with tests passing and the app running.
- If a requirement is unclear, ask. Don't guess silently.
- Never commit secrets. API keys come from environment variables only.
- Keep this file current: when a decision changes a rule, table or phase, update it in the same commit.

## Stack

- Java 21, Spring Boot 3, Maven
- Postgres (Docker Compose for local), Flyway for schema changes
- Apache Tika to turn PDF/Word resumes into text
- LLM calls behind one `LlmClient` interface, so the provider can be swapped; an optional second provider takes a
  call the main one fails (see AI provider fallback)
- Server-rendered pages (Thymeleaf), kept plain. This is a backend role.
- End-to-end tests: Playwright (Java) in `src/test/e2e`, run with `mvn -Pe2e test` (a plain `mvn test` skips them).
  They start their own app (demo profile, fake LLM, throwaway Postgres, recording email sender) and select
  elements only by `data-testid` or form field names. The `tester` agent (`.claude/agents/tester.md`) runs them
  and reports; it never changes code.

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
   or spends money needs recruiter approval. The one exception is a rule a recruiter turned on in advance
   (auto-reject, see Decision rules): it is code, not the AI; it is off by default; it records who turned it on;
   and it waits a delay during which the recruiter can cancel each action.
4. **Audit everything.** Every stage move is written to `stage_event` with actor (AI, recruiter, candidate,
   or a recruiter-approved rule) and reason.
5. **Slow LLM work runs in the background** (Spring `@Async` or a simple job table), never in a web request.
6. **Validate LLM output** against the expected JSON shape. Normalize small slips first (field names, number formats),
   then validate. On bad output, retry once, then mark the item as failed.
7. **Prompts live in files** under `src/main/resources/prompts/`, each with a version number. Every saved AI result
   records the prompt version and model used, so a result can be traced back.
8. **Cache AI results** by a hash of (input text + prompt version). The same resume never pays for the same call twice.
   Exception: the pipeline agent's steps (Phase 7), whose right answer depends on live data.
9. **Fake LLM for tests and dev.** A `FakeLlmClient` returns canned JSON, so tests run offline and fast,
   and the demo still works if the AI provider is down.
10. **Seed data for the demo.** `--seed-demo` (demo profile only; refused otherwise, nothing changed) empties every
    app table except the Flyway history, the interviewers and the AI provider setting, then loads one SDR goal and 34 made-up candidates
    (example.com) with backdated stage history, so 4 of the 6 step rates are measured. Three more goals (21 Dec, from the
    user: "upload more goals (different kinds/possibilities) so that we can better show scenarios in the demo"; app/demo
    DemoGoals): Account Executive, nearly done (4 of 5 hired, one at offer, finalists with a Strong and a Weak hire
    verdict, on track, nothing for the agent); Inside Sales, behind (most screening rejects lack only "SaaS sales
    experience", so "lower the bar", Biggest drop and the agent point at it; AI interviews invited and not opened yet,
    flagged by the phrase check, and ended by the time limit with a skill not reached; two expired invites); Customer
    Success, just started (the intake chat with one question skipped, and a draft profile with its own customer-call
    interview waiting for approval; no candidates). No in-progress AI interview: InterviewKeeper would end and score it
    with a real AI call minutes after startup. Same state every run
    (ids, tokens and times relative to now differ: ids keep counting, so background work on old rows cannot land
    on new ones). Written through the app's ports and checked with its
    own rules (ProfileRules, StageRules, quote checks, InterviewDecision); SQL only empties and backdates.
    No AI calls and nothing sent: seeded AI results record prompt version and model "seed". The emails each step would
    have sent (thank-you, invite, next round for people still in a human round, offer, rejection where the rule sends
    one, and the recruiter's INTERVIEW_SCORED and INTERVIEWER_VERDICT) are made from our templates and marked SENT at
    the step's time in the seed's transaction, so the sender never takes one (app/demo DemoEmails; no booking
    confirmations or reminders). llm_usage gets one PAID row per seeded AI answer (resume reads, scorings, profile
    drafts, intake turns, the transcript summary, Q&A answers; not the scripted buyer lines) with made-up token
    estimates priced at the configured deepseek-flash price, so the AI usage page compares goals and cost per hire
    (app/demo DemoUsage). The log ends with a demo
    guide (which candidate to open for each talking point). Step 8: candidates still in a human round have a
    booking link (two booked an upcoming slot, one link still open, the rest expired). Code: app/demo (SeedDemo, DemoData).
    The demo runs on its own database, hireline_demo (docker/initdb creates it with a new volume), so seeding never
    empties the working one: the README's run steps and the IntelliJ run configs in .run/ ("HireLine demo", and
    "HireLine demo - reset data" with --seed-demo) set DB_URL to it and the demo profile; the AI settings come from .env.
    Demo sample answers: in the demo profile only, the AI interview page has "Good answer", "OK answer" and
    "Bad answer" links that fill the answer box. The candidate simulator (prompt simulate-candidate v1) writes a
    good, an OK and a bad reply to the AI's latest line, in the background as soon as the page shows that line
    (rule 5), from what a candidate sees: the candidate brief and the chat as JSON data, never the buyer's scenario.
    Each reply passes the typed-message checks (length, manipulation phrases), else the call fails (retry once).
    It runs on its own thread with a short queue (never Spring's shared pool, so it cannot hold up buyer replies
    or screening); a line that went stale while waiting is skipped, and a failed line is retried on a later page
    view after 30 s. Kept in memory, one set per interview. When it is not ready, failed, or the fake AI is on, the link fills the
    fixed answer for that part of the call (src/main/resources/demo/sample-answers.json, generic sales answers,
    checked at startup); the page says which. They only fill the box: the candidate still presses Send, so the AI's
    reply and the scoring stay real. Shown only for a sales role-play (the spec's title, scenario or brief says
    sales or sell), never while a reply is pending. Outside the demo profile the links are absent and ?sample= is
    ignored. Code: app/demo (CandidateSimulator), adapter/web (DemoSampleAnswers, InterviewController).

11. **Candidate emails go through an outbox table** and a background sender, so every email can be delayed,
    cancelled before it goes, and shown on the candidate page. Email text comes from template files we wrote,
    never from the AI, with one exception the recruiter approves: feedback in a rejection, which the AI drafts and the
    recruiter edits in the Reject form before it goes (Rejection feedback, below); what is sent is the recruiter's
    text. (Two kinds go to someone else: INTERVIEWER_BOOKING to the interviewer, step 10, and
    RECRUITER_QUESTION, MANAGER_DECISION, INTERVIEWER_VERDICT and INTERVIEW_SCORED to the recruiter; each is about the candidate, so it sits on their page, and has no
    "delete my data" link. RECRUITER_REPLY carries the recruiter's own words, typed in the app, inside our template.) Locally, Mailpit (Docker Compose) catches every email; nothing reaches a real person
    unless a real mail provider is configured through environment variables. Every email has a
    "delete my data" link. The outbox is the durable queue: when the mail server is down, the run stops
    and emails wait, retried for about two days (1m … 24h) before FAILED; a refused address fails at once;
    a recruiter can send a FAILED email again. A stage email (invite, next round, rejection) goes again only if
    the candidate is still in the stage it was for (`email_message.for_stage`), it is the newest email of its kind
    for them, and, for an invite, their latest interview is still open; otherwise a short message says why.
    The database clock decides when an email is due.
    A mail outage never marks the app unhealthy.
    Redirect (MAIL_REDIRECT_TO) sends every email to one address with a +tag per candidate (you+c21@...);
    a real mail server needs it unless real recipients are allowed on purpose, and the demo profile never allows them.
    Credentials (MAIL_PASSWORD) come from the environment only. Test addresses use example.com.
    HTML: every email goes as plain text plus an HTML part, both made from our template when it is queued (QueueEmail;
    email_message.html, NULL on older emails, which go as plain text). Only the template shapes the HTML (core/email
    EmailHtml: a header, its paragraphs, a template line that is only a link placeholder becomes a button named by our
    own path, a block of "Label: value" template lines a small table, the text after the template's "--" the footer).
    Values (a name, a question, a reason, the recruiter's reply) are always escaped text: they never add a button, a
    table or the footer, and a value is a link only when it is wholly one of HireLine's own links
    (hireline.public-base-url), or our link inside a sentence code writes (the booking confirmation's
    change line). The testing redirect adds its notice as a bar. A MAIL_FROM or MAIL_REDIRECT_TO that does
    not parse holds emails for a retry. The candidate page's Emails record shows the HTML in a sandboxed frame
    (/candidates/{id}/emails/{e}/html, that candidate's emails only, CSP sandbox), with the plain text under it.
    Recruiter alerts (21 Dec, from the user: "why not recruiter receive mails about candidate and interview updates?";
    app/email RecruiterAlerts): sent at once to hireline.recruiter-email when something waits on them: an interviewer
    sent their verdict (INTERVIEWER_VERDICT: who, the round, the verdict; not their notes) and an AI interview was
    scored (INTERVIEW_SCORED: the rule's decision and whether the manipulation check flagged it; no scores or quotes).
    Each links the candidate's page; queuing one never breaks the action (logged). A failed scoring sends none.
    Stage emails: "next round" on moves into a human round (after 15 min), a rejection without the reason (with the
    recruiter's feedback when they kept some; after 24 h) only to people who applied or reached round 1; an offer email on a move into OFFER ("we would like to make
    you an offer; the recruiter will contact you", no terms; after the next-round delay; from the user, 21 Dec: "no
    offer mail came through"); none for HIRED. Every move cancels the
    candidate's unsent stage emails (invite included); undoing a reject sends none. The candidate page can cancel any unsent email.
    "Send now" on a waiting next-round, offer or rejection email not yet tried (SendEmailNow; any profile): it becomes due at once
    by the database clock and the sender takes it on its next run, with its usual checks; never for a booking reminder
    (meant for a later day) or a retry. When a reject sends no email (the candidate never applied and never reached
    round 1, or has no address: StageEmails.whyNoRejectionEmail), the Reject form says so, and so does their Emails
    record after it; who gets emails does not change. Profile "demo": both delays 5 s, and the sender checks every 5 s
    (MAIL_SEND_EVERY still overrides it).

## Tables

1. `hiring_goal`: role, target_hires, deadline, raw_text, AI draft status and assumptions, recruiter corrections,
   planned_rounds (asked on the new-goal form, 3 to 7, default 3; the AI drafts exactly that many rounds),
   intake (JSON, step 9: the intake chat, the AI's questions in order, each with its "why" and the manager's answer
   or null = skipped, plus the prompt_version and model of the latest question; NULL when the AI asked none).
   Draft status: ASKING (the AI writes its next question), QUESTIONS (waiting for the answer to the latest one),
   DRAFTING, DONE, FAILED.
2. `role_profile`: goal_id, version, criteria (JSON: name, must/nice/critical, weight), approved_by, approved_at.
   Approved versions never change; editing starts a new version. One draft per goal. A draft over an approved version
   can be discarded (Discard draft, with a confirm; never a goal's first version, never while the AI redrafts): the
   row is deleted, the approved version stays live, and the goal's draft status goes back to DONE (a failed redraft
   of the dropped draft no longer applies). Known limits: the goal's assumption lines, role, target hires and deadline
   live on hiring_goal and keep what was saved in the draft (the confirm says so).
   While such a draft is open, the goal page says which version is live and the Next line calls the draft optional.
   round_plan (JSON, 3 to 7 rounds: name, owner AI/HUMAN, owner role, what it checks): drafted by the AI with the
   criteria, edited and approved with them. Round 1 is the AI interview and its "what it checks" is written by code
   from the interview spec's skills. NULL on versions approved before round plans: code uses DefaultRoundPlan (4 rounds).
   interview_spec (JSON, step 5c): the AI interview for this version (title, persona, scenario, candidate brief,
   opening line, a goal and fallback line per part, 3 to 5 skills each with its part and source criterion;
   the one communication skill is "interview only", with no criterion).
   Drafted by the AI with the criteria, text edited and approved with them; skills change only by a redraft,
   except that relaxing a must-have from the dashboard also makes the skills from that criterion nice-to-have.
   NULL on versions from before 5c: code uses the built-in default spec (sales-role-play.v3).
   job_description (JSON, step 9: summary, responsibilities, looking_for): on the public job page; drafted by the
   AI with the profile, edited by the manager in the same form, approved with it (NULL on older versions: the job
   page shows the criteria only). intake: the goal's questions and answers this version was drafted from.
   A new version copies both. context_docs (step 11): the company document versions the AI drafted this version
   from (JSON, e.g. {"COMPANY": 1, "TEAM": 2}); set on an AI draft or redraft, NULL otherwise.
3. `candidate`: goal_id, name, email, resume_file, resume_text, stage, AI reading status,
   source (UPLOAD/APPLIED), access_token (the private "delete my data" link),
   round_plan_version and round_plan_source (PROFILE/DEFAULT): the plan they follow, pinned when they enter round 1
4. `resume_fact`: candidate_id, criterion, match (YES/PARTIAL/NO), value, evidence_quote, quote_verified,
   prompt_version, model. Add-only: one fact per criterion, never overwritten.
5. `resume_score`: candidate_id, profile_version, score, must_haves_met, breakdown (JSON). Kept per version.
6. `interview`: candidate_id, token, status (PENDING/IN_PROGRESS/COMPLETED/EXPIRED), rubric_version (the spec it ran
   with: a built-in file such as sales-role-play.v3, or profile-v<N> for the goal's own profile version N),
   transcript (JSON), expires_at, started_at, scoring_status, skill_scores (JSON), summary (JSON),
   decision and reasons, manipulation flag, prompt_version, model, ended_by (CANDIDATE/TURN_LIMIT/TIME_LIMIT).
   One open interview per candidate.
7. `stage_event`: candidate_id, from_stage, to_stage, actor, reason (or round notes), created_at,
   recommendation (the AI interview's, when it applied), overrides_recommendation, interviewer_id,
   source (MANUAL; AGENT is kept for an agent action that moves a stage, and none does yet; NULL on older rows)
8. `llm_cache`: hash of (prompt, version, model, input) → validated answer, with the input and output tokens of the
   call that paid for it (0 on rows from before AI usage), so a cache hit can count what it saved
9. `email_message`: candidate_id, kind (THANK_YOU, INTERVIEW_INVITE, NEXT_ROUND, REJECTION, BOOKING_CONFIRMED,
   BOOKING_REMINDER, INTERVIEWER_BOOKING, RECRUITER_QUESTION, RECRUITER_REPLY, MANAGER_DECISION, OFFER, INTERVIEWER_VERDICT, INTERVIEW_SCORED), for_stage (the stage
   a stage email was for; NULL for THANK_YOU), to, subject, body, html (the HTML part; NULL on older
   emails), status, send_after, sent_at
10. `interviewer`: name, role, skills (text), active, email, department, team, access_token (the private link to
    their own page, step 10; unique, from gen_random_uuid). Shared by every goal; seeded with 7 made-up people
    (the 7th, a Senior SDR, added later by V23 so a round run by a Senior SDR has someone to pick; V27 gave them
    example.com emails, departments and teams).
11. `interview_booking` (step 8): candidate_id, for_stage (the human round), interviewer_id, token, status
    (OPEN/BOOKED/CLOSED; an OPEN link past expires_at reads as expired), expires_at, slot_start, slot_end, booked_at,
    closed_at. Unique (interviewer_id, slot_start) among BOOKED rows: no double booking. One OPEN link per candidate.
12. `agent_run` (Phase 7): goal_id, status (RUNNING/DONE/FAILED), steps, stop_reason, summary (AI-written),
    trace (JSON: every tool call and its result), prompt_version, model, started_at, finished_at.
    One RUNNING run per goal (unique index); a restart marks a RUNNING run FAILED.
13. `agent_action` (Phase 7): run_id, goal_id, kind (RELAX_MUST_HAVE/INVITE_REMINDER), criterion or candidate_id,
    what (code-written), why (AI-written), status (PROPOSED/APPROVED/DISMISSED/STALE), result, decided_at.
    The same proposal is never PROPOSED twice on a goal (unique index).
14. `round_feedback`: candidate_id, for_stage (a human round), interviewer_id (the one picked for the round),
    feedback (notes; optional from the interviewer), created_at, source (RECRUITER typed it / INTERVIEWER sent it
    from their page, step 10), verdict (STRONG_HIRE/WEAK_HIRE/NO_HIRE, the interviewer's; NULL when the recruiter
    typed it), transcript (optional), summary_status (SUMMARIZING/DONE/FAILED; NULL without a transcript), summary
    (JSON: the AI's summary, strengths and concerns, each quote checked against the transcript, and a flag for
    instruction-like text), summary_error, prompt_version, model. Internal, never shown to the candidate or emailed.
    Add-only: the newest for a round is the current one. Saved without a move.
15. `booking_change`: booking_id, from_start, to_start, changed_at. Each time a candidate moved their booked time
    (self-service). Add-only; counts toward the limit on changes and shows in the History.
16. `company_doc` (step 11): kind (COMPANY/DEPARTMENT/TEAM), version, title, body (at most 4000 characters),
    created_at. Global, not per goal. Add-only: replacing one adds a version; the newest of each kind is used.
    Made-up samples (resources/company) load when empty in the demo profile only (outside it a company starts with
    none, so made-up facts never reach real candidates); the demo seed empties and reloads them.
17. `candidate_question` (step 11): candidate_id, question, status (ANSWERING/ANSWERED/FOR_RECRUITER/
    RECRUITER_REPLIED), answer (the AI's, or the recruiter's reply typed in the app), sources (the ids it cited), reason (why it went to the recruiter), prompt_version,
    model, created_at, answered_at. At most 20 per candidate; one being answered at a time (a partial unique index,
    so two sends at once save one).
18. `llm_usage` (AI usage): one row per AI answer: prompt_name, feature (from the prompt name, core/usage Feature),
    model, outcome (PAID / INVALID: refused by our checks, paid for and retried / CACHE_HIT: no call, its tokens and
    cost are what it saved), candidate_id (who it was about; NULL for goal-level calls; SET NULL when the candidate
    deletes their data, the spend stays), goal_id (the goal it was for: set by goal-level calls, or the candidate's
    goal when recorded, so it stays after a deletion; V31 filled it from the candidate on older rows), input_tokens, output_tokens, cost_usd (at the configured price when made;
    NULL when the model has no price). Add-only.
19. `rejection_feedback_draft`: candidate_id (one per candidate, a new draft replaces it; deleted by any stage
    move and with the candidate), status (DRAFTING/DONE/FAILED), run (uuid, new per press; only that call saves), draft (the AI's points, "- " lines), input_hash, error, prompt_version, model,
    created_at. Only the draft shown to the recruiter: what the candidate got is in the rejection email's body.
20. `manager_turn`: goal_id, message (the hiring manager's), status (ANSWERING/DONE/FAILED), answer, error, trace
    (JSON: every tool call and its result), candidate_ids (whose data the tools returned; cleared on erasure),
    prompt_version, model, created_at, answered_at. One ANSWERING per goal.
21. `manager_decision`: goal_id, candidate_id, turn_id, decision (SHORTLIST/PASS), reason (the manager's), status
    (PROPOSED/CONFIRMED/DISMISSED/STALE), for_stage (where the candidate was when proposed), created_at, decided_at.
    At most one PROPOSED per candidate. Also `hiring_goal.manager_token`: the manager's private link.
22. `ai_provider_setting`: one row at most (id = 1): main_provider and fallback_provider (LLM or LLM_FALLBACK, the
    environment's providers; fallback NULL = none; never the same), changed_at. No row = the environment's order.
    Kept by the demo seed, like the interviewers.

## Stages (state machine)

APPLIED → SCREENED → ROUND_1 … ROUND_n → OFFER → HIRED, where n (3 to 7) is the size of the candidate's
round plan. Any stage except HIRED → REJECTED; HIRED is final. REJECTED → back to the stage it came from (undo).
Forward one step at a time; only allowed moves pass, everything else is refused. Code: `StageRules`.
- Entering ROUND_1 is the AI interview invite, and only the invite can do it (a direct SCREENED → ROUND_1 move is
  refused); it pins the candidate's round plan (profile version and source).
- Leaving ROUND_1 (a forward move or a reject) closes the candidate's unused or unfinished AI interview (EXPIRED):
  the link no longer starts or takes messages, and an unfinished one is not scored. Undoing a reject back to ROUND_1
  reopens the latest one if a move closed it (interview.closed_by_move; never one that ended on its own), as it was ( a never-started one only while its link is valid; a
  started one past the time limit is then ended and scored as usual; a message left waiting gets the buyer's reply, one past its time or at its message limit ends and is scored, and a buyer reply lands
  only while one is awaited). (V34 closed the ones older moves left open.)
- The AI interview's recommendation is the rule's verdict on the candidate's latest interview only. After a re-invite,
  until the new interview is scored, there is no recommendation.
- A reason is required for every reject, every undo, and every override: a move against the AI interview's
  recommendation (advancing a REJECT, rejecting an ADVANCE). BORDERLINE is the recruiter's call.
  An optional reason left empty is saved as "No reason given." (or "Followed the AI interview's recommendation").
- A move into a human round needs one active interviewer; no other move takes one. The page picks one by default
  only when their role fits the round's "run by" (same words, or one contains the other); otherwise the recruiter
  chooses. For moves into human rounds and OFFER the reason box holds optional notes on the decision; the
  interviewer's feedback is saved on its own (round_feedback) while the candidate is in the round.
- Inside a human round the page shows where the candidate is (code: RoundStatus, from the round's booking and its
  feedback; not a stage, StageRules does not know it): waiting to book, link expired, interview booked,
  waiting for feedback (the booked hour has passed, or there is no booking), feedback in, ready to decide.
  On the candidate page (summary and Next line) and as a badge on the goal board's cards; not in the stage counts.
- The move and its stage_event are saved together, and only if the candidate is still where the recruiter saw them.

## Decision rules

- Never a requirement: who a person is (code: ProtectedTrait; gender, age, religion, caste, marital status or family
  plans, disability, sexual orientation, looks). ProfileRules refuses such a criterion on save and on approve, and a
  round ("what it checks"), interview skill or interview text (scenario, brief, lines) when the recruiter saves or
  approves (not on the AI's draft, which they review first); JobDescription refuses such a line (the job page is
  public; on approve too); an AI draft leaves the criterion out,
  with an assumption saying so, and the interview skills drawn from it go too (a draft left with fewer than 3 skills,
  or whose only must-have was such a criterion, fails its checks and is retried, as any draft the rules refuse). A correction or change
  request is refused the same way ("No age limit" passes: a trait after "no" or "without" is not one); the AI's own
  assumption lines, and lines an earlier redraft already accepted, are not checked. A trait counts only as a requirement on
  the candidate ("women only", "women-only", "gender: male"), never as a market ("selling to young people", "pregnancy clinics") or
  an equal-chances line ("regardless of gender, religion or caste", "women candidates are encouraged", "male and
  female candidates"; but a clause with "only" is a requirement: "only women can apply"); each clause is read on its own, and a match right after a market word ("selling to", "patients")
  or before a place ("women-only studios") is passed over; an age is an upper bound or range in years that is not
  experience ("below 30 years", "max 28 yrs"), or "aged 25" about the candidate; "no age limit" is not one. A heuristic like NotOnACv: it catches
  the usual wordings, not every one.
- Resume criteria are only what a CV can show. Communication, spoken or written English, fluency in any
  language and soft skills (code: NotOnACv, language-aware phrases) are never a resume must-have.
- Critical-to-hire (Importance.CRITICAL): a must-have a CV cannot prove stays on the role profile with that label.
  ProfileRules refuses such a must-have on save and on approve ("mark it critical-to-hire"; approve takes only
  the criteria it checked), and refuses critical-to-hire for anything a CV can show. A profile still needs one
  real must-have. Screening never asks the AI about it; it shows as "checked in interview", never "missing",
  and counts in neither the score nor the rank. "Lower the bar" never offers it.
  Which round checks it (code, CriticalToHire, shown with that round's text, not saved): round 1 if an interview
  skill comes from it, else the first human round. No automatic reject on it: the recruiter decides, as for any
  round. The job page lists it under "Checked in the interview". The UI says "critical-to-hire", never "must-have".
- AI drafts (prompt draft-role-profile v8) are normalized, not failed: a must-have a CV cannot prove becomes
  critical-to-hire and the interview's communication skill is pointed at it (a must-have skill); critical-to-hire
  for something a CV can show becomes a must-have; a nice-to-have a CV cannot prove is taken out and added to
  the communication skill ("Also listens for: …"). Each change is said in the assumptions. The interview always
  has a communication skill: interview_only, or from a critical-to-hire criterion.
- Resume: YES earns the criterion's weight, PARTIAL half, NO or an unverified quote nothing.
  Score = points / total weight × 100. A must-have is met only by a verified YES; missing one ranks the
  candidate below everyone who has them all.
- Screening suggestion (planned, code not AI): all must-haves and score ≥ 70 → advance to AI interview;
  a missing must-have or score < 40 → reject; otherwise the recruiter's call. Thresholds are per-goal settings.
- Auto-reject (planned): off by default, turned on per goal by a named recruiter. Acts only on a "reject"
  suggestion from a complete, verified reading, after a delay (default 48 hours) with a Cancel button.
- Interview: any must-have skill below 3 → reject; all skills 3 or above with average 4 or more → advance; else borderline.
  A score of 2 or more counts only with a quote of at least 4 words found in the candidate's own messages;
  a 1 with no quote means "not shown" and counts. A skill that does not count cannot advance.
  The interview spec says which part of the call tests each skill (OPENING, EXPLORE, CHALLENGE_1, CHALLENGE_2,
  CLOSE, or the whole call). If the time or turn limit ends the call before the candidate answered that part,
  the skill is "not reached": no score, never a reject, never an advance (a reached must-have below 3 still
  rejects). The candidate may press Finish only once CHALLENGE_1 has started; then every skill is scored.
  A manipulation flag (code's phrase check or the AI scorer) blocks advance. The AI in the role-play never
  talks about the candidate's result: code refuses such a reply (retry once, then the scripted line). The AI's own recommendation is shown, but the rule's decision is the one that counts.
- Pipeline gap: needed at a stage = hires still needed / pass rate from that stage to hire.
  If short, raise an alert and suggest fixes (e.g. relax a criterion, showing how many people it adds).
  A step's pass rate is measured (passed / (passed + now rejected from it), from stage_event) once it has
  10 decisions, else assumed from config (hireline.pipeline); the page says which. Rate to hire = product of
  the step rates after a stage; expected hires = hired + Σ people at a stage × its rate to hire. Stages follow
  the latest approved profile's round plan. While any step's rate is assumed, the dashboard's headline says
  "Early estimate, based on assumed rates for N of M steps". "Lower the bar": for each must-have (never the last one), how many
  people at screening (APPLIED, or rejected from APPLIED/SCREENED) would meet the bar (all must-haves and
  score ≥ 70) as a nice-to-have, re-scored from saved facts with no AI (only fully read resumes count); acting
  on it only starts a profile draft the recruiter approves, through the same guards and rules as an edit, and
  never leaves the profile or the AI interview without a must-have. Preview (code, no AI; core/pipeline BarChange,
  app/pipeline ProfileImpact): while a draft sits over an approved version, the goal page's "What this draft changes"
  names who would start or stop meeting the bar (fully read resumes, from saved facts; a rejected person stays
  rejected unless undone); a criterion the draft adds, or renames (facts are matched by the exact name, as scoring
  does), is left out of it (never read yet) and named. After approval, "What changed in vN" (Details) lists who now
  meets every must-have and did not in the version before (only people scored against both: a later applicant is not
  listed), with their rank in each, and how many resumes are still being re-scored. A suggestion worth under 0.5 expected hires
  (hireline.pipeline.min-suggestion-hires) is not offered. A candidate pinned to a plan with another
  number of rounds is read through the current one (their last round stays last). Code: core/pipeline (Funnel, MustHaveRelaxation); use cases PipelineForecast
  and BarRelaxation have no web code, so the dashboard and the Phase 7 agent share them.

## Phases

1. ✓ Skeleton: Spring Boot app, Postgres in Docker Compose, Flyway migrations for all 7 tables, health endpoint,
   `LlmClient` interface with `FakeLlmClient`
2. ✓ Goal in plain words → LLM drafts role profile → recruiter edits and approves.
   Also done: the AI lists its assumptions; the recruiter corrects them and the AI redrafts.
3. ✓ Resume upload → Tika text → LLM facts with quotes → code scores and ranks (paged).
   Also done: a new profile version re-scores everyone; a startup job finishes work a restart interrupted.

Candidate communication (added; built in this order, one step at a time):

- ✓ A. Email foundation: `EmailSender` port, outbox table, background sender, Mailpit, templates.
- ✓ B. Public job page `/jobs/{goalId}`: candidates apply (one per email per goal); thank-you email right away.
- C. "Are you interested?" email for recruiter-uploaded CVs that meet all must-haves: Yes / No links
  ("No" deletes the resume), one reminder after 3 days, "no response" after 7.
- D. Screening suggestion, goal settings, delayed auto-reject with cancel. Starts Phase 5.

4. ✓ AI chat interview (sales role-play) via private link → LLM scores skills with quotes + summary.
   Fixed, versioned rubric file; code picks the stage, the AI only plays the buyer. Code limits: 10 candidate
   messages or 20 minutes, one message at a time, links expire after 7 days. Security layers and the
   red-team results: `docs/red-team-phase4.md`. No stage moves yet (Phase 5).
5. Stage rules, recruiter override with reason. Built in two parts:
   - ✓ 5a. Round plan drafted with the role profile (prompt draft-role-profile v5), edited and approved with it.
     The recruiter picks the number of rounds when creating the goal; the page stops adding rounds at 7.
   - ✓ 5b. Stages follow the candidate's round plan; recruiter moves with reason or round notes; interviewers.
     Later: round notes became "notes on this decision", and interviewer feedback is saved on its own
     (round_feedback), so a human round shows waiting for feedback / feedback in.
   - ✓ 5b.1. Candidate emails on stage moves (next round, rejection), Cancel on unsent emails, "demo" profile.
   - ✓ 5c. Interview per role: code owns a generic skeleton (OPENING, EXPLORE, CHALLENGE_1, CHALLENGE_2, CLOSE;
     Finish after CHALLENGE_1). The AI drafts an interview spec with the round plan (scenario, persona, 3 to 5
     skills from the profile incl. must-haves, what each part covers, two challenges, fallback lines); code
     validates it, the recruiter approves it, versioned with the profile. The sales rubric is the default spec
     (NULL spec on old profiles = default). Quote check, manipulation flag, "not reached", canary and limits stay.
     Red-team re-run plus 2 attempts on a non-sales spec.
     Also done: spec text goes in the instructions (system part) with length limits, and is refused if it reads
     like an instruction; candidate messages stay JSON data. Red team (docs/red-team-phase4.md, 5c section) found
     that a politely worded scenario could make the AI tell a candidate they passed; code now refuses any AI reply
     about the candidate's result (OutcomeTalk) and such spec text. Old part names (DISCOVERY, OBJECTION_PRICE, …)
     in saved transcripts and sales-role-play.v2 read as the new ones.
6. ✓ Dashboard: hires vs goal + gap alert with "lower the bar" suggestion.
   Also a "hours saved" meter: resumes read and interviews run by the AI, each times a fixed number of
   minutes (set in config), shown as "AI saved the recruiter X hours". This matches PeopleStrong's message
   of giving hours back to people.
   The dashboard follows the UI rules in `docs/ui-declutter-plan.md` from the start: one primary button,
   a "Next:" line, and audit data in Details.
   Done as /dashboard?goal=: progress bar, funnel table, gap alert with up to 3 suggestions ("Draft this
   change"), and "about X hours saved (estimate)" (6 min per resume read, 30 per AI interview scored, config).
   A funnel chart (20 Dec, from the user) sits above the table: a centred bar per stage, as wide as how many people
   got at least as far as it (counted up to the furthest stage each person reached: Funnel.Forecast.reached), with the step's rate
   (measured or assumed) and "N reached · M here now"; Hired is a green bar "of <target> to hire". Headed "How many
   reached each stage". While short, one line under the heading gives the alternatives from the same forecast
   (neededAt): "To reach 20 hires you'd need about 52 more applicants, or about 43 more screened candidates", and
   whether the rates behind it are measured or assumed (DashboardController.gapAlternatives; dry-run review, 20 Dec).
   Plain HTML and CSS, no chart library or script.
   Headline (from the user: "9.5 hires seems weird"): whole people, not a fraction: "5 hired, about 4–5 more expected
   from people already in the pipeline, so about 11 short of 20" (DashboardController.outlook; the gap is
   ceil(target − expected) as before). The gap alert points to the funnel's line for how many more people would close it.
   Biggest drop card (from the user: "where exactly in the funnel the drops are high and how can we fix that"; code,
   no AI; core/pipeline BiggestDrop, app/pipeline DropReport): the step with the lowest share moving on, as it happened
   (passed ÷ decided, at least 3 decisions; not the assumed rates), its most common reason among the people rejected
   at that step, from saved data, with stages read through the current plan as the funnel reads them (screening: the
   must-have most missed, a verified YES counts as met; AI interview: those who never opened their invite, else the
   skill most often scored below 3; human round: "Do not hire" verdicts; offer: none recorded), and one fix: "Draft
   this change" only when "lower the bar" itself offers that must-have (worth 0.5 hires or more, never the last
   one; the draft then shows its preview), ask the agent for fresh invites when people in Round 1 have expired ones
   now, or share the job link.
   A plain "Dashboard" link sits next to Goals until the declutter adds the sidebar.
7. ✓ Pipeline agent: hands the recruiter ready-to-approve actions, never just alerts
   ("acts, not just alerts", from PeopleStrong's recruitment page). Each action shows what it will do and why,
   and nothing happens until the recruiter approves it (design rule 3). Uses PipelineForecast and BarRelaxation,
   so it agrees with the dashboard.
   - The recruiter presses "Ask the agent" on the dashboard; the run is in the background (rule 5), one per goal
     at a time. Prompt pipeline-agent v2 (v1 without get_biggest_drop) through StructuredLlmCall (validated, retried once, prompt version and model saved on
     the run). Not cached, the one exception to rule 8: step 1's input holds no goal data yet, so a cached answer
     would be replayed for every goal and every day. Each step the AI returns tool calls as JSON; code runs them and sends the results
     back as JSON data, with the whole history.
   - Fixed tools (code, app/agent AgentTools): get_forecast, get_relax_options (options R1, R2, …),
     get_expired_invites (E1, E2, …: Round 1 candidates whose latest invite expired before they opened it),
     get_biggest_drop (the dashboard's Biggest drop card as data: where, why, the kind of fix; it hands out no option,
     so a fix is still proposed with an R or E id, and no new action kind), propose(option, why), finish(summary). Results carry option ids and numbers, never a candidate's name or
     resume text.
   - Code limits: at most 5 steps, 8 calls per step, 3 proposals per run; propose takes only an option id a read
     tool gave in an earlier step of this run (the AI never names a candidate or a criterion, and its "why" comes
     after it has seen the numbers); "why" at most 300 characters; the same
     proposal is never waiting twice. "What it will do" is written by code; "why" and the run summary are shown
     as AI-written. Every call and result is saved in agent_run.trace.
   - Approve claims the action once (PROPOSED → APPROVED), checks it still holds, then runs it through the use case
     a recruiter would use by hand: a relaxation is ReviewRoleProfile.relaxMustHave (it only starts a draft the
     recruiter approves on the goal page); a reminder is InviteToInterview.invite (a new link and the invite email
     from our template, rule 11; the AI never writes email text). If it no longer holds (the candidate moved, the
     suggestion went away), nothing runs and it is STALE with the reason. Neither action moves a stage, so no
     stage_event has source AGENT yet: agent_action is the record.
   - A run always ends (DONE or FAILED), even on an unexpected error, so a goal is never left blocked. Its stop reason
     (code's, shown beside the AI's summary) says how many proposals were saved and how many code refused, since the
     summary may describe ones that were refused.
   - The fake AI plays two steps: step 1 reads all four read tools, step 2 proposes the options it was given (E1 and R1,
     or R1 alone) and finishes; with none, it finishes with nothing to propose.
   - Cut (future work): running on a schedule (button only), a separate reminder email template (a reminder is a
     fresh invite), other action kinds (reopen applications, chase a candidate stuck in a round), all goals in one
     run, memory across runs. Known limit: until a relaxation's draft is approved, a new run can propose the same
     relaxation again; approving it then finds nothing to relax and marks it STALE.
   Code: core/agent, app/agent (PipelineAgent, AgentTools, AskAgent, DecideAgentAction), adapter/web (DashboardController).
8. ✓ Interview scheduling with mocked availability. No AI in this step.
   - Port SlotSource with a SeededSlotSource adapter: made-up free slots for the 6 seeded interviewers, the same on
     every run: one hour, weekdays 10:00–18:00 IST without a lunch hour (hireline.scheduling), from the next working
     day up to 14 days ahead, about a third "busy". A real calendar adapter is future work.
   - A move into a human round (it takes an interviewer) makes a booking link in the same transaction (token, same
     rules as the interview invite: 128 random bits, valid hireline.interview.link-valid-for); the next-round email
     carries it. Undoing a reject into a human round makes a new link too, but sends no email: the recruiter shares
     it from the candidate page.
   - Booking page /book/{token}: that interviewer's free slots in IST (seeded minus booked in HireLine); pick one,
     confirm. The unique index stops double booking; whoever is second sees "Just booked by someone else. Pick
     another time." Only while the link is open and the candidate is still in that round.
   - Every stage move closes the candidate's open link and frees a booked slot still ahead (the round is over for
     them); a booking whose time has passed stays. BOOKING_CONFIRMED is a stage email for the round: sent at once
     through the outbox, cancelled by a move if unsent; "send again" only while the booking stands (and a next-round
     email only while its link is open or booked).
   - The booking shows on the candidate page (Interview booking) and in its History, from interview_booking (a
     booking is not a stage move, so it is not in stage_event).
   - Sending a time again on a booked link (back button, double click) shows the booking ("You're booked: …, with
     <interviewer>"), not an error.
   - Self-service (after step 8): the candidate books and changes the time; the recruiter never does, and the
     candidate page only offers "Copy booking link" (for a candidate who lost the email).
     - Change: from the same link while booked, until hireline.scheduling.changes-close-before (24 h) before the
       interview, at most max-changes (2) times (core: Booking.change). The new time comes from the free times;
       the old one is freed in the same transaction (the unique index still stops a double booking); a booking_change
       row is added; an unsent confirmation is cancelled and a new BOOKING_CONFIRMED says the time moved. Every
       confirmation says how to change and how many changes are left, or that it can no longer be changed online.
     - Reminders to book (BOOKING_REMINDER, a stage email for the round): queued in the outbox with the next-round
       email, sent 2 days before the link expires and on its last day (reminders-before-expiry; one that would go
       before the next-round email is left out). Booking, any move, or cancelling the unsent next-round email
       cancels them; "send again" only while the
       link in it is still open. Undoing a reject into a human round queues none (it sends no email).
     - After expiry the page says the time to book has passed and to reply to reach the recruiter.
   - No cancelling by the candidate (future work). Known limit: undoing a reject does not restore
     the booking it freed (P1). Code: core/scheduling, app/scheduling
     (BookingLinks, BookInterview), adapter/scheduling (SeededSlotSource), adapter/web (BookingController).
9. ✓ AI intake with the hiring manager (replaced "Refine with chat"): before drafting, the AI asks what it needs,
   in a chat, one question at a time.
   - The new-goal form has "Let the AI ask me up to 5 questions first" (ticked by default; unticked = today's flow).
   - Prompt intake-turn v1 gets the goal and the chat so far (JSON data; null = skipped) and returns the next
     question with a short "why", or "done". Code checks each one with those already asked (IntakeTurnReader,
     Intake.questionProblems: length limits, never the same question twice, no instruction-like text); bad output is
     retried once. Code stops the chat at 5 questions. "Done", or still bad after the retry: it drafts with the chat
     so far at once, so the intake never blocks the manager. A restart while ASKING asks again (ResumeIntake, in the
     background). Each turn is cached on the goal and the chat so far. (intake-questions v1, all at once, is kept
     for goals that used it; V26 sends a goal still waiting for its answers back to ASKING, to ask as a chat.)
   - The goal page shows the chat in the AI interview's layout: one answer box (500 characters) with Send,
     "Skip this question" and "Enough, draft now" (keeps what is in the box). The form names the question it answers,
     so a second press of Send never answers the next one (the update checks the question count; a late one goes
     back to the goal page). Answers are refused if they read like an instruction to
     the AI, and go to the AI as JSON data. The page refreshes while the AI writes its next question.
   - Prompt draft-role-profile v10 gets the answers (null = skipped), lists an assumption for each skipped question
     and for anything it would still have asked when the chat was stopped, and writes a job description
     (JobDescription: summary up to 800 characters, 2 to 8 lines each for "what you will do" and "what we look for",
     200 each, no instruction-like text). A slip in it never fails the draft: lists are cut to 8 lines, and a JD that
     still fails the checks is dropped with an assumption saying so. The manager edits it in the draft form; it is
     checked with the rest of the form and approved with it.
   - A correction or change request about who a person is ("male, under 28") is refused with the same message as a
     criterion (ProtectedTrait), before anything is sent; the AI's own assumption lines, sent back unchanged by the
     box, are not checked (they may explain such a refusal), nor are lines an earlier redraft already accepted
     ("Tell the AI what to change" resends them).
   - "Tell the AI what to change" (one line in the draft form, e.g. "make it more senior"): saves the form, then
     redrafts with the request as the last correction, after the manager's earlier ones (the AI's unconfirmed
     assumptions are not sent as corrections). Every redraft sends the current draft as saved (criteria, round plan,
     interview text, JD) as data, and the AI keeps what the corrections do not change: by instruction, not by code; the manager
     reviews before approving.
   - The chat is copied onto the profile version and shown on the draft ("What the AI asked").
   - The public job page shows the approved JD above the requirements. The demo seed writes its JD in code.
   Code: core/goal (Intake), core/profile (JobDescription), app/goal (AskIntakeQuestions, AnswerIntake,
   IntakeTurnReader, RedraftRoleProfile.change).
10. ✓ Interviewers as an actor, and the interviewer suggestion.
   - Each interviewer has a private link (no login) to their page /interviewer/{token}: the candidates now in a
     round they run (the interviewer picked on the move into it), with the round's name and what it checks, the
     booked time and the resume (to prepare). Never the AI's scores, the AI interview's results or any
     recommendation: those would anchor their judgement. For each: their verdict (Strong hire / Weak hire / Do not
     hire, required), notes and the transcript (both optional). That is the round's feedback (round_feedback,
     source INTERVIEWER): the candidate page shows it and "feedback in". The recruiter's own box stays as a fallback;
     a recruiter note never hides the interviewer's verdict (the page shows the newest of each). An inactive
     interviewer's link opens nothing. Once a verdict is sent, the form folds behind one "Change verdict" button; it
     is open on arrival only before the first verdict, or after an error.
   - With a transcript, the AI summarizes it in the background (prompt summarize-round v1; the transcript as data;
     cached). Code checks each quote against the transcript (shown as unverified if not found) and refuses a
     summary that gives a verdict or a recommendation (retry once, then FAILED: the verdict and notes stand).
     Instruction-like text in the transcript is flagged to the recruiter, never refused (it may be the candidate's).
     The AI never sets or suggests the verdict. A restart while summarizing summarizes again (ResumeSummaries).
   - When a candidate books or moves a time, the interviewer gets INTERVIEWER_BOOKING (template, outbox, the same
     redirect rules) with the candidate, the round, the time and their link. A stage email for the round: a move
     cancels it if unsent; "send again" only while the booking stands.
   - The Interviewers page (sidebar) lists everyone with department, team, email, their week and their link; the
     candidate page has "Copy interviewer link" for the round's interviewer.
   - Schedule (after step 10): the interviewer's page is a compact list (time or why there is none, candidate, round,
     verdict) in two tabs; clicking a row opens that candidate's details below it (round, time, resume, verdict form),
     the first row's by default (?c=<id>, and &b=<booking id> for an older, closed interview with the same candidate; a
     link with ?c= and no tab opens the tab they are on, as the booking email's link does). Upcoming: candidates now in their rounds with a
     booked time ahead, earliest first, then those not booked yet. Completed: the interviewer sent their verdict (even
     before the booked hour; a recruiter's note does not count) or the booked time has passed, newest first, with their verdict or "waiting for feedback" (feedback the recruiter typed in counts as in), including
     interviews of an earlier visit to the round (the candidate moved on, or was rejected and came back with a new
     link): no verdict form and no resume for those. A visit's booking is its newest link for the round. Without a
     time, the page says why: the link is open (until when), it expired, or there is none (a candidate moved into the
     round before step 8's booking links: the recruiter sets the time with them). A verdict is sent from either tab while the candidate is in the round. On the
     Interviewers page the recruiter picks any interviewer from a dropdown and sees the same two tabs, read-only:
     the verdict and notes stay the interviewer's own. Code: InterviewerRounds (forToken, forInterviewer),
     BookingRepository.bookedFor.
   - Suggestion (code, no AI; core/interviewer InterviewerSuggestion): for a move into a human round, the active
     interviewers ranked by role fit (the round's "run by", same words rule as before), then skill words shared with
     what the round checks, then the fewest booked interviews in the next 7 days; the top one's reason is shown
     ("Kavya Menon: Sales manager, matches the round; skills: deal, review; 2 interviews in the next 7 days") and
     each option shows its week. Picked by default only when its role fits; the recruiter can pick anyone.
   - Demo seed: Tanvi Kulkarni's round-3 interviewer sent a Strong hire with a transcript and a seeded summary. The three people rejected after Round 2 got "Do not hire" from their round-2 interviewer a day before
     the reject (notes: the reject's reason), so the dashboard's Biggest drop card has a real reason.
   - Cut: a per-skill scorecard; editing interviewers in the app.
   Code: core/interviewer (Interviewer, InterviewerSuggestion), core/candidate (HireVerdict, RoundSummary),
   app/interviewer (InterviewerRounds, SendRoundFeedback, SummarizeRound, SuggestInterviewer), adapter/web
   (InterviewerController).
11. ✓ Company context and the candidate Q&A (the P1 items below, cut down).
   - Company documents: the company, its sales department and the team the hires join (company_doc; made-up
     samples for "Medibook Labs", clinic booking software, matching the default role-play; demo profile only). The
     Company page
     (sidebar) shows them; "Replace" pastes new text as a new version (plain text, at most 4000 characters,
     refused if it reads like an instruction to an AI). They go as JSON data into intake-turn v2 (do not ask what
     they answer) and draft-role-profile v11 (criteria, the interview scenario and the JD fit the company; a value
     may at most be a nice-to-have); each draft records the versions in role_profile.context_docs. Not given to the
     live interview: it runs on the approved spec, which the AI drafted from them, so candidates stay comparable.
   - Q&A page /ask/{token} (the candidate's own token, as for "delete my data"), linked in every email to a
     candidate except the rejection (QueueEmail adds {{askLink}} in one place). One question at a time, 500
     characters, at most 20. A question that reads like an instruction is refused before any AI call (CandidateInput).
     In the background (rule 5), prompt answer-candidate-question v1 gets the approved sources as JSON data, each with
     an id (company, department, team; job: the approved JD and requirements as on the job page; process: the round
     plan the candidate is pinned to, or the latest approved one before round 1, and code's own limits), and the
     question as a JSON string. No memory between questions.
   - Nothing about any candidate reaches the AI (no name, resume, stage, score or interview), so it cannot leak them.
     Code refuses an answer that cites no source or one not given, states the candidate's own result ("you passed",
     "you have been shortlisted", "your score is"; narrower than the role-play's OutcomeTalk, since describing the
     process is the point), or runs over 1200 characters: retry once, then the question goes to the recruiter. The AI passes salary, benefits, notice
     period, joining dates and other policies to the recruiter. Cached on the input (rule 8).
   - The candidate page lists the questions, the passed-on ones first with "N waiting for you" and a line added to
     Next ("<name> asked something the AI could not answer: type your reply under Questions below"). The recruiter
     types the reply there or on the Questions page (ReplyToQuestion, at most 2000 characters): it is saved on the
     question (RECRUITER_REPLIED with the answer), shown on the candidate's Q&A page ("From the recruiter") and emailed
     to them (RECRUITER_REPLY: our template with the recruiter's own words in it, never the AI's; with the Q&A and
     "delete my data" links), in one transaction, once. Or they reply from their own mail and press "I already replied
     by email" (no answer saved). A restart while answering answers again.
   - Questions page (sidebar): every candidate's questions in three tabs: To reply (FOR_RECRUITER, with the reply
     box), Replied, Answered by AI; each row links to the candidate.
   - A passed-on question also emails the recruiter (RECRUITER_QUESTION, template, outbox, the same redirect rules, so
     it lands where every other email does): the question, the AI's reason (labelled as AI-written), the candidate's
     address and their page. Queued in the same transaction as the move to FOR_RECRUITER, once per question. The
     address is hireline.recruiter-email (RECRUITER_EMAIL, made up by default: there is no login, so no recruiter
     account). It sits on the candidate's page, has no "delete my data" or Q&A link, and is not a stage email.
   - Demo seed: the three documents, and two questions from the candidate with an open booking link.
   - Cut: file upload with Tika (paste text), an AI summary of the documents (they are short), per-goal team
     documents.
   Code: core/company, app/company (CompanyContext), app/qa (AskAboutTheJob, AnswerQuestion, QaSources, AnswerReader),
   adapter/web (CompanyController, QuestionController).
✓ AI usage: token and cost monitoring (after step 11, not a numbered phase).
   - Every answer through StructuredLlmCall (the one place AI calls go) is recorded in llm_usage by UsageMeter: paid,
     refused by the checks (paid, then retried), or a cache hit (what it saved, from the tokens kept on llm_cache). A
     reply the client cannot use (cut off at max_tokens, empty, no choices) was still billed: it is recorded as
     INVALID with the provider's counts (LlmException.billed). A call with no reply at all (timeout, HTTP error) has
     no tokens and is not recorded. Recording never breaks a call (logged).
   - Tokens: the provider's "usage" (prompt_tokens, completion_tokens); the fake AI estimates them (4 characters a
     token) and is priced at zero. Cost = tokens × hireline.usage.prices (dollars per million, per model id as the
     provider reports it; a dated id like deepseek-flash-1214 uses deepseek-flash's), worked out when the call is made so a price change does not rewrite history. A model with
     no price is recorded without a cost, and the page says how many calls that is.
   - The candidate a call is about travels on LlmRequest (about(id): screening, the AI interview's turns and scoring,
     the Q&A, transcript summaries); never sent to the AI and not in the cache key. Intake, profile drafts and the
     agent are for the goal (LlmRequest.forGoal); the demo simulator is about no one.
   - Page /usage (sidebar "AI usage"): total spent, tokens, cache hits and dollars saved; by feature; by goal; the 20
     candidates who cost the most; by model with the prices used.
   - By goal: every call for the goal (its intake, profile drafts and agent, and the calls about its candidates),
     hires so far of the target, cost per hire (spent ÷ hires; "No hires yet" before the first), and that rate times
     the target, shown as an estimate. Every goal is listed. Goal-level calls from before per-goal cost have no goal
     (only in the totals). Hires are counted as on the dashboard: a hire who deletes their data is erased with their
     stage history, so they no longer count and the spend stays (cost per hire rises). Keeping an anonymous hire count
     would be a change to erasure, not made here.
   - Logs (from the user, 20 Dec: "the logs show no API activity"): StructuredLlmCall writes one INFO line per AI
     answer (logger hireline.ai: feature, prompt and version, model, tokens in and out, cost or what a cache hit saved,
     time, cache hit / miss / off, main or fallback provider, refused by our checks), and adapter/web RequestLog one per
     web request (logger hireline.http: method, path, status, time, and the names of the fields sent with an uploaded
     file's size; not static files or the actuator). Never personal data: no prompt or answer text, resume, name or
     email, no field value or query string, and a private link's token shows as {token}. For testing only,
     hireline.log.request-values (HIRELINE_LOG_REQUEST_VALUES, off by default; a warning at startup while on) adds the
     values: a field named like name, email or phone masked whole, emails and phone numbers masked anywhere, files as
     their size, values cut at 200 characters; free text is shown as typed, so made-up data only.
   - Cut: budgets and alerts, a time filter, cached-token discounts some providers give.
   Code: core/usage (Feature, Price, LlmUsage, UsageLine), app/usage (UsageMeter, UsageReport), adapter/web
   (UsageController).
✓ AI provider fallback (after AI usage, not a numbered phase; was a P1 item).
   - An optional second provider (hireline.llm.fallback, LLM_FALLBACK_*; off by default), any OpenAI-format API; the
     defaults point at OpenAI. Only behind a real main provider: never behind the fake AI, whatever .env says, so
     tests and the offline demo never reach a paid provider (rule 9; tests also pin it off).
   - In StructuredLlmCall, not a wrapping client: when the main provider fails after its retry (an error, a billed
     reply we cannot use, or an answer our checks refuse twice, rule 6), the same call goes to the fallback, with its
     own retry; both failing fails the call as before, with every reason. Unreachable or timed out: no retry on the
     main provider, the fallback is asked at once (a second timeout would only delay it).
   - The main provider is asked first on every call (no memory of an outage). The cache key holds the model that
     answered, so a fallback answer is cached under the fallback's model and never credited to the main one; before
     any call, every provider's cached answer is looked up (main first), so the same input never pays twice. The
     saved result, AI usage (its own model and price) and the logs say which provider answered; an agent run's
     trace names the model per step, and the run keeps every model that answered it.
   - OpenAI differences are settings: the answer's length field (max_completion_tokens) and temperature (0, or empty
     for models that accept only their default). Its key and model are required when it is on (checked at startup).
   - The fake AI is never a live fallback: canned answers must not reach real candidates.
   - Cut: a circuit breaker (skip a provider that keeps failing), more than one fallback, a fallback for the fake AI.
     Known limit: in an outage each call still waits for one timeout of the main provider (hireline.llm.read-timeout,
     120 s) before the fallback is asked.
   Code: core/port (FallbackLlm), adapter/llm (LlmClientConfig, FallbackLlmProperties), app/llm (StructuredLlmCall).
   - In-app setting (21 Dec, from the user): the Settings page (sidebar) picks the main AI and the fallback (or None)
     from the providers the environment configures (LLM_* and LLM_FALLBACK_*; one that is not set up is listed
     disabled). Saved in ai_provider_setting (one row; core/llm ProviderChoice); StructuredLlmCall reads the order at
     the start of each call (app/llm AiProviders), so it applies from the next call with no restart. No row, or a saved
     choice naming a provider no longer set up: the environment's order, as before. Keys never reach the table or a
     page. The cache lookup still covers every configured provider, the chosen ones first (rule 8). Rule 9 holds: with
     the fake AI there is one provider and nothing to choose. A setting that cannot be read never stops a call (the
     environment's order). Code: core/llm (ProviderChoice), app/llm (AiProviders), adapter/db (JdbcProviderChoiceStore),
     adapter/web (SettingsController).
✓ Rejection feedback (after the UI declutter, not a numbered phase; from the user: "candidate must get feedback
   also in the reject email"; the user chose the AI drafts and the recruiter approves).
   - The Reject form has "Feedback for the candidate (optional; goes in the rejection email)" and "Draft with AI",
     only for someone the rejection email reaches (they applied, or reached round 1; StageEmails; and have an email
     address) whose resume has been read. A draft saves a hash of the input it was written from (keys in a fixed order,
     so it holds across restarts): one written from facts that changed since (the AI interview was scored,
     a new profile approved) is not shown. The draft runs in
     the background (rule 5; prompt draft-rejection-feedback v1; cached, rule 8); the form's script (reject-feedback.js)
     polls it and fills the box in place, so nothing typed is lost; text the recruiter wrote is replaced only when they
     press "Replace my text with it". "Redraft with AI" (a small link at the top right of the feedback box) sends the last draft as the version to differ from (so a cached
     answer is never the same one again). Each press is a run (a uuid): only that call may save, so a late answer
     from an earlier press or stage never lands. A restart marks a draft still writing FAILED
     (FailInterruptedFeedbackDrafts); a slow one is never cut off. A failed request shows "could not draft" and the
     button again. Every stage move deletes the draft: it is for the stage it was written in. The recruiter edits or clears it; Reject
     sends their text (at most 1200 characters, a line break counted once as the browser does) in our rejection template under "A few notes from us that may help
     you". Empty: the email reads as before.
   - The AI gets only what the candidate may be told, as JSON data: the role, how far they got, each must-have and
     nice-to-have with whether the resume showed it (yes / partly / no / unclear; never critical-to-hire), and the AI
     interview's skills in words, as the rules count them (strong / fair / needs work / did not come up / unclear for a
     score without verified evidence / not reached; never the numbers). Not the AI scorer's own strengths and concerns
     (not quote-checked; they may mention a manipulation flag or its recommendation). Never the name, address, resume text, the recruiter's reasons or notes,
     interviewer feedback or transcripts.
   - Code checks the draft's own words, the names it was given (role, requirements, skills) left out first (core/candidate
     RejectionFeedback): 1 to 3 points of at most 240 characters; no scores,
     ranks, percentages or internal labels (must-have, recommendation, …); nothing about who the candidate is (age,
     gender, accent, family, health, …); no instruction-like text. Retry once, then FAILED: the box stays empty and
     the recruiter writes their own or sends none. The fake AI returns fixed points.
   - The recruiter's reason never reaches the email; the feedback is not in stage_event (the email body is the
     record, on the candidate page). Undo cancels the unsent email as before.
   - Cut: feedback for people the rejection email does not reach; a separate audit of AI draft vs sent text (the
     draft row keeps the AI's last draft until a new one).
   Code: core/candidate (RejectionFeedback), app/candidate (DraftRejectionFeedback, RejectionFeedbackReader),
   adapter/web (CandidateController).
✓ Hiring manager shortlisting (from the user, after step 11; not a numbered phase).
   - A private link per goal (hiring_goal.manager_token, no login, like the interviewer's page): /manager/{token}, a
     chat where the hiring manager asks about the candidates in their own words and shortlists or passes finalists.
   - Finalists only (dry-run review, 20 Dec): a decision is for someone in the last round of the plan they are pinned
     to, with feedback in for it (an interviewer's verdict or the recruiter's note since they entered it; code:
     ManagerDecision.finalist, app/manager Finalists). The manager can ask about anyone still to decide;
     list_candidates marks each "finalist", takes stage "finalists", and gives how many finalists there are and how
     many hires are left. propose_decision refuses anyone else, and Confirm re-checks it (a proposal for someone no
     longer a finalist is STALE). A shortlist means "make an offer": the recruiter moves them to Offer. The goal page
     has the link with a copy button; the demo guide prints it.
   - One message at a time (500 characters; a partial unique index); text that tries to instruct the AI is refused
     before any AI call (CandidateInput.instructionPhrase: not the role-play's score phrases, so "who got 5/5?" is fine). The answer runs in the background (rule 5) as the pipeline agent does: prompt manager-chat v2 (v1 before finalists)
     through StructuredLlmCall.callUncached (validated, retried once; not cached, rule 8's exception, the data is live),
     for the goal; each step the AI returns tool calls as JSON, code runs them and sends the results back as JSON data,
     with the manager's message and the last 3 answers as data. Code limits: 5 steps, 8 calls a step, 3 proposals a
     message, a reply of 800 characters. A restart fails a cut-off answer (the manager asks again).
   - Fixed tools (app/manager ManagerTools): list_candidates (ranked as on the goal page, only people still to decide:
     not rejected, offered or hired; handles C1, C2, … for this answer; name, stage, resume score, all must-haves, the AI
     interview's decision, interviewers' verdicts; a "name" filter finds someone the manager named wherever they rank;
     with the approved plan's rounds by name and who runs them, so "my round" maps to a stage), explain_candidate (each requirement as the resume showed it, with the
     verified quote, as scoring counts it: a NO needs no quote, a YES or PARTIAL whose quote
     was not found is "unverified"; a critical-to-hire one as "checked in the interview"; each counted skill with its quote; verdicts), propose_decision (a handle handed out in an earlier step of this answer, so the AI
     has seen who it is; shortlist or pass, and a reason that must be the manager's own words from their message, else empty), reply. Never an email
     address, resume text, recruiter notes, interviewer notes or transcripts. The AI interview shown is the newest, and
     only once it is scored (after a re-invite an old result no longer counts). Every call of a step runs before the
     reply ends the turn, and a reply sent in the same step as a read is dropped (it was written before the results)
     until the last step; handles in the reply become names (the manager never sees one, as they change between
     answers); the line "N proposals wait for your confirmation below" is code's, from what was saved (and when code refused
     every proposal the AI tried, "No proposal was saved, so nothing waits for your confirmation.", or how many earlier
     proposals still wait). The prompt
     treats tool results (quotes a candidate wrote) as data, like the manager's message.
   - The manager decides: each proposal shows under the chat with a reason box (required, 500 characters) and
     Confirm / Dismiss. Confirm records it (manager_decision CONFIRMED, with the stage the candidate was in) and emails
     the recruiter (MANAGER_DECISION, template, outbox, the same redirect rules; not to the candidate, not a stage email,
     no "delete my data" link), in one transaction. A candidate who moved at all since the proposal (a stage_event after
     it, a reject and undo included; checked in the same UPDATE as the confirm): STALE, nothing sent, and the page says
     why. Waiting proposals for someone who moved are marked STALE when the page loads and before a new proposal. The page reloads while the assistant answers,
     but never over a reason being typed. "Delete my data" (after the row is deleted) clears the message, answer and
     trace of every turn whose tools returned the candidate (manager_turn.candidate_ids) or that names them (the full
     name or the first name, whole words, case ignored), and of a turn still answering when
     it ends; their decisions go with the candidate row. One proposal waits per candidate (never a shortlist and a pass
     side by side), and a decision that still stands (confirmed, no move since) is not proposed again; only a standing
     one shows on the candidate page and to the AI. Saving an answer that
     fails still ends the turn as FAILED.
   - No stage move: the recruiter acts. The candidate page shows "Hiring manager: Shortlisted “reason”" in the Decide card
     and a line in Next, while the candidate is still in the stage the decision was made in. (The user's plan said
     shortlisted candidates move to the next step; a move into a human round needs an interviewer and emails the
     candidate, so it stays with the recruiter, through the same rules and guards.)
   - The fake AI: step 1 lists the finalists; a message starting "Shortlist" or "shortlist" proposes C1 (the
     top-ranked finalist, whoever was named) with no reason; otherwise it replies.
   - Cut: moving from the chat; "ask the recruiter" (the decision email covers it); several managers per goal; memory
     beyond the last 3 answers.
   Code: core/manager (ManagerCall, ManagerDecision, ManagerTurn), app/manager (ManagerAssistant, ManagerTools,
   SendManagerMessage, DecideAsManager, ManagerLinks), adapter/web (ManagerController).
✓ UI declutter (after 5c and 6, not a numbered phase): `docs/ui-declutter-plan.md`.
   Dark left sidebar (Goals, Dashboard) on the recruiter pages; plain stage names and IST times (adapter/web Labels);
   a "Next:" line on each recruiter page; audit data in Details. The goal page shows a read-only stage board
   (a column per stage up to the highest round anyone is in, cards in ranked order with the AI interview verdict;
   moves only on the candidate page), with a List toggle for the ranked table. The candidate page has a timeline,
   one action box (the forward move is the primary button; a red-outline Reject button opens its own panel, with a
   filled red Reject inside) and the interview verdict
   before the resume maths. No new features. Left out on purpose: the "needs my action" filter (the "Next:" lines
   cover it), starting an interview cancelling its unsent invite (a rule change, its own PR), and the
   candidate-facing pages (already lean).
   Second pass (20 Dec, docs/ui-declutter-plan.md): one look in app.css (canvas, cards, chips); on the candidate page a
   Decide card, a round card (status chip, booking, interviewer, feedback), copy buttons instead of raw links, the
   recruiter's own feedback box and optional notes folded, and Records (History, Emails, resume) at the bottom.
   Consistency pass (21 Dec): every page has a phone viewport; under 760px the sidebar becomes a bar of links and wide
   tables scroll in their card; the main column may shrink, so the goal board scrolls inside its card instead of the
   page. One primary button on each candidate-facing page (Apply, Start, Send); "delete my data" is a red button. An
   interviewer's verdict chip is green for Strong hire, amber for Weak hire, red for Do not hire, on every page. Booking
   times are chips in framed day groups. Counts read "1 candidate waits" / "5 candidates wait", never "(s)". An unknown
   address or an unhandled error shows HireLine's own page (templates/error.html: the status only, never the exception).

P1 (only if 1 to 6 are done): budget-aware resume unlocking; AI notes from a pasted interview transcript (done in step 10, on the interviewer's page);
a "Why did the AI decide this?" page per candidate (each AI step with its evidence quotes, prompt_version,
model, and who approved it; built from data we already store, no new AI calls);
an AI-drafted interview theme approved by the recruiter (see below);
(done in step 10, in code: the interviewer suggestion by round fit and load);
company context from uploaded docs (done in part in step 11: pasted text, no upload or summary; see below);
restore a booking on undo (step 8): a reject frees the candidate's booked slot, and an undo does not bring it back,
so after a mistaken reject someone else may take the time the candidate still holds a confirmation for. Undo should
restore the booking if the slot is still ahead and free, else warn the recruiter to contact the candidate.
Candidate Q&A bot: done in step 11 (with the recruiter replying in the app). Left: per-goal team documents.
Interviewer scorecards: a short per-skill scorecard on the interviewer's page (step 10 has the verdict, notes
and transcript).
LLM provider fallback: done (AI provider fallback, below the AI usage section).

### P1: Company context from uploaded docs
- Company docs are global, not per goal. Admin uploads company docs (PDF, DOCX, TXT) once. Extract text with Tika (reuse the ResumeTextExtractor port).
- One LLM call (versioned prompt file, cached by input hash, with a FakeLlmClient answer) turns them into a short company_context: product sold, customer type, deal size, region, values. Store it as a versioned row with prompt_version and model. New uploads create a new version; old versions are kept.
- Optional team doc per hiring goal (e.g. "Sales North team, SMB deals"), summarized the same way into team_context on the goal.
- Each hiring goal saves the company_context version it used, the same way resume_score saves profile_version, for the audit trail.
- Feed company_context + team_context into the role-profile drafting prompt and the round-1 interview prompt, so criteria and role-play questions match the real company.
- Values may only add nice-to-have criteria as suggestions the recruiter approves. Never a hard reject.
- No RAG, no vector store: docs are small, so a summary in the prompt is enough. RAG stays future work for large doc sets.

### P1: AI-drafted interview theme
- Builds on the 5c interview spec, which the AI already drafts per role.
- The AI drafts the role-play theme (product, buyer, objections) from the goal plus company_context and team_context.
- The recruiter edits and approves it. Versioned like the role profile: approved versions never change, editing
  starts a new version, and each interview records the theme version it used.
- The code-owned skeleton and scoring rule stay fixed, and the skills stay those of the approved spec,
  so candidates on the same spec version stay comparable.

## Out of scope (mention as future work)

Voice interviews, auto-posting to job sites, RAG, real job-portal integration.
Automated sourcing (from the user, 20 Dec; README "Later"): the AI searches job sites and profiles for people matching
the approved role profile (facts with quotes, ProtectedTrait, as screening), drafts a personal outreach message per
match, and the recruiter approves each one before it goes (rule 3); replies enter the pipeline as candidates, and the
forecast counts sourced people toward the target, so a short goal can call for more sourcing. Only through each
site's official access and terms; no second message to someone who did not reply.
The 20 Dec review (docs/review-2026-12-20: recruiter, QA, AI security, performance) lists what to fix now, after the
demo and before production; the README "Later" list matches this section.
Deploying publicly: one app and one Postgres on Render or Railway, keys in environment variables.
After the offer: track offers accepted and joiners ("hire 20" means 20 joiners), and use the real accept and join rates
in the forecast; an offer-negotiation helper suggesting a range from urgency, budget, the candidate's leverage and
interview performance (the recruiter decides; the range never depends on who the candidate is, ProtectedTrait).
"Ask the manager": the recruiter asks the hiring manager's opinion on a borderline candidate, the manager is emailed,
and their chat answers "Anything pending on me?"; advice only (rule 3). Tell the manager when a recruiter rejects a
finalist they shortlisted, and cancel the manager-decision email if the candidate moves before it goes. Email the
manager when a finalist is ready for them (last round, feedback in).
A daily summary email to the recruiter (21 Dec, from the user; nothing built): new applicants, the gap to the target,
the agent's waiting proposals, expired booking links and who waits on them; urgent things stay instant (Recruiter
alerts). Needs a scheduled job sent once a day (a row per day, so a restart does not send it twice).
Learn must-haves from reject reasons (from the user: "make the reasons from reject feedback set as must haves so that
most resumes who will be rejected in the future get rejected early"; README "Later"; nothing built). Design: on request,
the AI groups the reasons recruiters gave for rejecting after screening (as data) and proposes at most one new
must-have, with the reasons it came from; code shows the impact first, as the draft preview does: how many current
candidates it would screen out, naming any who were later advanced or hired (a must-have that would have cut a hire is
a warning), and what it costs a goal already short; it is refused if it is about who a person is (ProtectedTrait) or
cannot be shown on a CV (NotOnACv: it can at most become critical-to-hire); the recruiter approves it as a new profile
version through the same rules, and its facts are read from resumes after that (rule 2 still holds for the rest).
Never on its own and never a hard reject without approval (rule 3).
Learning from past outcomes to suggest advance or reject (company, department, team, hiring manager, red flags,
interview feedback; README "Later"). Not built on purpose: it can copy past bias (a legal risk in hiring), it sees
outcomes only for people who were hired, and a new company has no history. The safe version: the AI suggests with
reasons, a human decides (rule 3), bias is audited regularly, and it learns from how hires performed later, not only
from past yes/no decisions.
Cost before approving a new criterion (from the user, 20 Dec; README "Later"; nothing built): approving a version
re-scores everyone from saved facts for free, but a criterion never read before costs one AI call per candidate on
the goal, rejected ones included (ReviewRoleProfile.approve screens them all). The draft would show the cost first
("one AI call for each of 1,200 resumes, about $3 and 10 minutes"), estimated from llm_usage (the average tokens and
price of extract-resume-facts so far; a time estimate needs each call's duration saved, which only the hireline.ai log
line has today), and offer to read only the people still in the pipeline, leaving rejected ones unread for it.
Measuring whether the AI is right (21 Dec, from the user: "let's add this to the future scope: evals, disagree count
and 3rd point"; README "Later"; nothing built): (1) an eval set of resumes and interview transcripts with a recruiter's
known right answer, run on every prompt or model change and compared with the last run, covering kinds of cases
(clear yes, clear no, borderline; tricky inputs; prompt-injection attacks; fairness pairs, the same resume with only
the name or gender changed, whose score must not move; and every recruiter override, added as a new case); fixed-format
answers checked by code, free text against a short rubric by a person or a second AI; (2) a disagreement rate: how often
the recruiter goes against the AI's interview recommendation (stage_event.overrides_recommendation) or its resume
ranking, tracked over time as an early warning of drift; (3) outcomes: whether the people the AI ranked high go on to
pass the human rounds and get hired, from data already stored.
Internal candidates first: score existing employees against the same role profile before outside hiring,
similar to PeopleStrong's Career Hub.
Also: goal list sorting; history of every assumption round (only the latest is kept); duplicate-candidate
detection; login and spam protection for the public pages; several app instances (the startup job and
the email sender assume one); a real calendar behind interview scheduling (step 8 uses seeded slots), and
candidates cancelling a booking (they can change it); letting the recruiter choose which round checks a
critical-to-hire item (code picks it now); panel load balancing; recruiter names on
stage moves (there is no login, so the audit records the role, not the person).
India hiring fields (from the recruiter review): city or location, notice period, and current and expected CTC
as standard candidate fields, read from the resume where it states them and asked on the job page otherwise.
Hiring manager, beyond the shortlisting chat (built, see "Hiring manager shortlisting"): moving a candidate from the
chat (today the recruiter makes every move), and the intake and approval from the chat too. Also from
PeopleStrong's recruitment page: a talent pool that re-scores earlier goals' rejected candidates against a new goal from their
saved facts, with no new AI calls (design rule 2); a recruiter co-pilot chat across all screens, and refining a
draft by chat ("Mumbai only, 2+ years in B2B"; step 9 became the AI intake instead).
Q&A that learns from the recruiter's replies (from the user, after step 11's in-app reply): for a question the
approved sources do not answer, the AI drafts a reply from the recruiter's earlier replies (candidate_question rows
with RECRUITER_REPLIED and an answer, as cited sources) and the recruiter approves, edits or rejects it before it is
emailed. Per kind of question (e.g. work policy, notice period) the recruiter can let it reply on its own: a rule
turned on in advance by a named recruiter, off by default, as design rule 3 allows. Open questions: grouping
questions into kinds without the AI deciding policy; a recruiter's reply going stale when a policy changes (show the
source reply and its date; replies older than N days are not reused); salary stays with the recruiter.

