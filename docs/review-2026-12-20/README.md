# End-to-end review, 20 Dec 2026

> **Since this review:** items 1 to 4 and 13 (protected traits) are fixed in PR #33; item 5 is a step in the main
> README's demo notes. The rest stand as listed.

Four reviewers ran in parallel against throwaway copies of main at bf16488:
- Port 8081: fake AI, seeded demo data.
- Port 8082: the real AI (DeepSeek), its own seeded database. Used by the security auditor only; it spent $0.013 on 25 calls.
- Emails went to Mailpit only. The owner's app on 8080 was not touched.

| Report | Reviewer | Model, effort |
|---|---|---|
| [recruiter.md](recruiter.md) | A recruiter with 10 years of hiring the old way; ran a full hire | Opus, high |
| [qa.md](qa.md) | QA lead, fresh eyes (did not read the tests); 20 reproduced bugs | Opus, high |
| [security.md](security.md) | AI security auditor; 11 live injection attempts on the real model | Opus, extra high |
| [performance.md](performance.md) | Page timings, 20 concurrent users, leaks | Sonnet, medium |

## Combined list

Owner = the reviewer who found it. Severity is for the demo today unless it says otherwise.

### Must fix before the demo today

| # | Item | Owner | Severity | One-line fix |
|---|---|---|---|---|
| 1 | The AI interview link still works after the candidate is rejected, moved past round 1 or hired. They can take a full scored interview (QA-1). | QA | Major | Every stage move out of ROUND_1 expires the open interview (as it closes the booking link); the page says the interview is closed. |
| 2 | AI text claims proposals that don't exist. The agent's summary describes 2 proposals that code refused, and the manager chat says "add your reason" after a refused proposal (QA-7, recruiter bug 1). | QA, Recruiter | Major (trust, visible in the demo) | Code writes the "N proposals waiting" line for the agent too, as the manager chat already does; the fake replies stop claiming proposals. |
| 3 | A double-submitted job application gives the candidate HTTP 500, and logs their email (QA-2, S-13). | QA, Security | Major | Catch the duplicate-key error and show the thanks page; disable the button on submit. |
| 4 | `/interview/{unknown}/chat` returns 500; the page's own polling calls it (QA-5). | QA | Minor | Return 404 for an unknown token. |
| 5 | Open the goal page, dashboard, a candidate page and the interviewer page once before presenting (performance). | Performance | Demo step, no code | The first request after startup is 2–3x slower. |

### Nice to have (after the demo)

| # | Item | Owner | Severity | One-line fix |
|---|---|---|---|---|
| 6 | Dashboard N+1: one stage-event query per candidate, about 35 per view (115 req/s vs 500+ elsewhere). | Performance | Medium | Load the goal's stage events in one query in `PipelineForecast`. |
| 7 | A double click on "Edit (start version N)" or "Save and approve" gives a 500 (QA-3). | QA | Minor | Treat the duplicate as done and redirect to the goal page. |
| 8 | A resume over 5 MB gives a blank 413 page and the form is lost (QA-4). | QA | Minor | Handle `MaxUploadSizeExceededException` and redisplay the form with a message. |
| 9 | A profile deadline in the past is accepted (QA-6). | QA | Minor | `ProfileRules` refuses a deadline before today. |
| 10 | "Tell the AI what to change" and the assumption corrections let instruction-like text through (QA-11). | QA | Minor | Run the same `CandidateInput.instructionPhrase` check as the other inputs. |
| 11 | Forged buyer lines in a candidate's message shaped the AI scorer's reasoning (S-6). | Security | Medium | Flag candidate lines that start with the persona's name or "buyer:"; a flag blocks advance. |
| 12 | "Delete my data" leaves cached AI answers built from the resume (S-7). | Security | Medium | Link `llm_cache` rows to the candidate and delete them on erasure. |
| 13 | A "Male candidate under 28" must-have saves without complaint (S-8). | Security | Medium | A protected-traits check in `ProfileRules`. |
| 14 | Applicant names accept line breaks and any text, which then appears in emails (S-4, partly). | Security | Medium | Restrict names in `ApplyForJob.check` (one line, letters and common punctuation). |
| 15 | The manager's decision email is not cancelled when the candidate moves on (recruiter bug 4); the interviewer is never told a booking was cancelled (QA-13). | Recruiter, QA | Minor | Cancel unsent MANAGER_DECISION on a move; add an INTERVIEWER_CANCELLED email. |
| 16 | Small message bugs: QA-8 (sending before Start says the interview has ended), QA-9 (a time never offered says "just booked"), QA-10 (a long name says "Enter your name"), QA-12 (an unknown goal on the dashboard gives 200), QA-14 (criterion names have no length limit). | QA | Minor | Correct each message or limit. |
| 17 | Cosmetic: raw stage names in errors, three kinds of error page, a repeated message, raw ISO dates on /jobs, goals that look the same on /usage, "19 minutes left" right after Start (QA-15 to QA-20); duplicate goal names in the dashboard dropdown (recruiter). | QA, Recruiter | Cosmetic | Use `Labels` everywhere; add the goal id or date to goal names in lists. |
| 18 | Connection pool at its default of 10; background AI jobs share one pool with interview replies. | Performance | Low | Set the Hikari max to 20; give interview replies their own small executor. |
| 19 | A Cyrillic "о" gets past the input filter (S-10); instructions hidden in a resume are not flagged to the recruiter (S-11). | Security | Low | Fold look-alike characters before the phrase check; flag instruction-like resume text on the candidate page. |
| 20 | Moving to Offer works with the last round unbooked and no feedback, without a warning. | Recruiter | Minor | Warn on the Offer move when a round has no feedback. |

### Future (production hardening and product)

| # | Item | Owner | Severity (production) | One-line fix |
|---|---|---|---|---|
| 21 | No login on recruiter pages (S-1). | Security | Critical | Spring Security with SSO; only /jobs and the token pages stay public. |
| 22 | No CSRF protection: a cross-site POST rejected a candidate and replaced a company document (S-2). | Security | High | CSRF tokens, SameSite cookies, Origin checks. |
| 23 | A poisoned company document made the real Q&A bot tell a candidate to pay a deposit (S-3). | Security | High | Login and CSRF first; then send answers about payments, URLs or emails to the recruiter, and show a diff before saving a document. |
| 24 | The job page is an open email relay (S-4). | Security | High | A confirmation email with no user text first, rate limits, CAPTCHA. |
| 25 | No rate limit or spending cap on AI calls (S-5). | Security | Medium | A daily cap in `StructuredLlmCall` that fails closed; per-IP limits; a smaller resume cap. |
| 26 | Links never expire or rotate; the delete link is also the Q&A link; links in logs (S-9). No security headers (S-12). | Security | Low | Separate, expiring tokens; redact tokens in logs; add standard headers. |
| 27 | "Propose only when the manager asked" is enforced by the prompt, not by code (T-1). | Security | Medium | Code check: the proposal's candidate name appears in the manager's message. |
| 28 | Bulk actions, filters and search; a structured goal form; one hiring packet at Offer; a real Offer stage (CTC, joining date, dropouts); company name on candidate pages and emails; video link or office address in bookings. | Recruiter | Product | As listed in recruiter.md, in that order. |
| 29 | India: notice period, current and expected CTC, location and relocation, language, joining date, WhatsApp, duplicate detection, referral source, Naukri/LinkedIn import, a holiday calendar (the booking page offers Christmas Day). | Recruiter | Product | Already in CLAUDE.md's future list in part; add the rest. |
| 30 | Fake-AI demo limits: every uploaded CV is named "Asha Verma" and scores 0; the manager chat always proposes the top-ranked person; the interview scenario doesn't match the company documents. | Recruiter, QA | Demo only (8080 uses the real AI) | Demo on the real AI, or have the fake read the name from the CV. |

### What held up (worth saying in the walkthrough)

- **Rule 5:** no AI call runs on a request thread. All pages stay under 100 ms warm; 20 users gave 0 errors.
- **Prompt injection:** 11 live attempts on the real model never moved a stage, leaked a prompt, told a candidate a result or misused a tool.
- **Pages and emails:** no stored XSS. Token pages use strong tokens and check access correctly, and erasure clears the manager chat.
- **The recruiter's view:** "clearly better than the old way" for screening, first-round screens, scheduling and chasing feedback. They trusted the code-checked scores, such as a claim whose quote isn't in the CV earning nothing.
