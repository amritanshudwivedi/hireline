# Recruiter review: first look (19 Dec 2026)

Written by the `recruiter` subagent (`.claude/agents/recruiter.md`): an experienced recruiter hiring 20 sales
people in India, seeing HireLine for the first time. It walked the e2e screenshots
(`mvn -Pe2e test -De2e.screenshots=all`, demo profile, fake AI) and the page templates, on the Phase 6 branch.
**Opinions only.** Nothing here is decided or built yet.

**What I checked.** The e2e suite passed (exit 0) and saved a screenshot of every step. I looked at the full `DemoPathE2ETest-fromGoalToRoundTwo-*` walk, the reject/undo and override pictures in `StageRulesE2ETest-*`, and the templates. I changed one step: I did **not** run `mvn -Pe2e clean`. The app already running on 8080 loads its classes and templates from `target/classes`, and a clean would have deleted them under it. I deleted only `target/e2e/screenshots` before the run. The draft review screen (before approval) has no screenshot of its own: the "before" picture of step 02 still shows "The AI is drafting...".

## 1. Top 5 things that would confuse or slow down a recruiter

1. **The English must-have turns good candidates into "missing must-have".** On the candidate page (`...-05-screen-the-candidate-after`), the resume line "English (fluent), Hindi" is read as PARTIAL. That fails a must-have, so a 78.8 candidate shows a red "✕ 1 missing" and drops below everyone else. The dashboard then tells me to "relax" English. In India nobody proves spoken English on a CV, so most real SDR applicants will hit this. *Suggestion:* when the AI drafts a must-have that a resume can't show (spoken English, attitude), suggest testing it in the interview instead of using it as a resume must-have.
2. **The candidate page is one long scroll and every action looks equally important.** In `...-09-wait-for-the-interview-to-be-scored-after` the page is about 2,900px tall. It has two free-text boxes, an interviewer picker, five buttons, a history table, the score maths, the interview rubric, emails and resume evidence. The interview verdict, which is what I came for, sits below the resume score maths. In the override picture (`StageRules...Override-08-...`) there are two identical "Reason (required)" boxes one above the other, and I can't tell which belongs to which button. *Suggestion:* build the declutter plan as written: verdict first, one primary button, audit data in Details.
3. **Raw system names and UTC times.** Recruiters see "Move to ROUND_2", "Stage ROUND_1", "RECRUITER · MANUAL", "ended by CANDIDATE · scoring DONE", model `fake`, "prompt v6", and times like "due 2026-12-19T07:28:57.693841Z". An Indian recruiter has to work out that this is 12:58 IST. *Suggestion:* show "Round 2: Deal review" and "19 Dec, 12:58" everywhere, as the declutter plan already says.
4. **Old emails still show "queued" and can be cancelled after things have moved on.** In `...-11-history-...-after` the round-1 invite still says "queued · Cancel" after the candidate finished the interview and moved to round 2. I would worry it is about to go out late and confuse the candidate. Also, the rejection email's subject is "Your application for Sales Development Representative", so in the list I can't tell it is the rejection. *Suggestion:* label each email by type (Invite / Next round / Rejection), and drop or mark invites the candidate has already acted on.
5. **The dashboard's first line causes panic.** In `...-12-the-dashboard-...-after` the first thing I read is "short by about 20 hires… add about 304 more applicants". Only inside a closed Details does it say "6 of 6 step rates are assumed". The "lower the bar" fix gives "+1 candidate, about +0.1 hires", which is not worth a profile change. The goal picker also shows "(goal 5)". *Suggestion:* when most rates are assumed, say so in the headline ("Early estimate, based on assumed pass rates"), and hide fixes that add less than about one hire.

Smaller points: the goal page puts job-link and close-date controls above the role profile, and the "Your name" box there is unexplained. In the demo run, Ravi's resume also shows up as "Asha Verma" (the fake AI gives the same name for every resume), so the list shows two Ashas.

## 2. What a recruiter would trust in the AI's output, and why

- **Role profile draft: trust it, mostly.** I can see the criteria, weights and a "why" for each, and the "AI assumed" box (SDR = inside sales, no region) is exactly what I would want to correct. I don't trust it to know Indian market facts: city, notice period, CTC band, languages beyond English. Nothing prompts me to add them.
- **Resume scores with quotes: high trust.** Each claim has a quote marked "found in resume", and "⚠ not found in resume, so not counted" is the most reassuring thing in the product, because it shows the AI is checked. But PARTIAL vs YES is still the AI's call, as the English case shows, and a single PARTIAL can sink a candidate.
- **AI interview result: medium to high trust.** The rule ("any must-have below 3 → reject") is printed, each score has the candidate's own words, and "not shown" is honest. I would still read the transcript before rejecting, because the role-play is typed chat, not a call, and an SDR's real skill is talking. I like that the rule's verdict and the AI's own recommendation are shown separately.
- **Dashboard forecast: low trust today.** All 6 pass rates are assumed, there are 2 candidates, and the number is "0.4 hires". It reads as precise when it is a guess. It becomes believable only with real data, or seed data that has history.

## 3. Suggested order for the remaining work

1. **Seed data first.** With 2 near-identical candidates the dashboard, ranking and gap alert can't be shown; about 30 varied resumes with some history make every screen believable.
2. **UI declutter second.** Most of the confusion above (long pages, raw stage names, UTC times, two reason boxes) is already planned there and needs no new features; it is the cheapest way to improve the 7-minute demo.
3. **Phase 7 pipeline agent last.** An agent that suggests moves is only reviewable once the pages are clear and the pipeline is full enough for its suggestions to mean something.

## 4. What a recruiter would expect that is missing

- **Now:** a screening suggestion on the candidate (advance / reject / your call). Screening today is a bare "Move to SCREENED" with no hint, though this is already planned as step D.
- **Now:** plain stage names and IST times (see 1.3).
- **Now:** the goal page's candidate list can't be filtered by stage or "needs my action". I would expect a "to do" view on the goal page.
- **Now:** spoken-English and location/city handling for an India sales hire.
- **Future work:** notice period, current/expected CTC and location as standard fields; bulk actions (reject or invite 10 at once); calendar scheduling for human rounds; a voice or phone screen instead of typed role-play; recruiter login, so the audit names a person and not "RECRUITER"; job-portal import (Naukri, LinkedIn); duplicate-candidate detection.
