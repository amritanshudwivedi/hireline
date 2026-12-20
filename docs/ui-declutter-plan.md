# UI declutter plan

Approved, not built yet. It is built after step 5c and the Phase 6 dashboard. The dashboard follows these
rules from the start.

The point of view: a recruiter seeing HireLine for the first time, in a 7-minute demo.
The scope: how existing data is shown. No new features, no table or rule changes.

## Rules for every recruiter page

- **One primary button per page.** Every other action is a secondary button or a link.
- **A "Next:" line** at the top, under the heading. It says what to do next and is worked out from data
  we already have.
- **Left sidebar nav, dark style,** with the app name at the top.
  - Links: Goals only. Dashboard becomes a real link when Phase 6 is built.
  - No greyed-out "soon" links, no Candidates link, no Settings link.
  - One shared Thymeleaf fragment, used by every recruiter page.
- **Our own styling.** Colours, spacing and type are HireLine's own. We don't copy any other product's look.
- **Audit data hidden by default, one click away.** This covers quotes, prompt versions, models and emails.
  It goes in a collapsible "Details" with a one-line summary.
- **Never hidden:** failures ("could not read / score: Try again") and the manipulation warning.
- **Plain stage names:** "Round 2: Deal review", not `ROUND_2`.
- **Readable times:** "18 Dec, 14:42", not raw ISO times.

## 1. Goal list (`/goals`)

- **Keep:** the table of goal, role, target, deadline and status.
- **Hide in Details:** nothing; the page is already short.
- **Change:**
  - each row links by role name, with the raw goal text under it in grey;
  - "Open jobs" moves to the goal page, next to the job link.
- **Next line:** "Open a goal to review its role profile or candidates."
  If there are no goals: "Create your first hiring goal."
- **Primary:** **New goal**.

## 2. New goal (`/goals/new`)

- **Keep:** the text box and the number of rounds (default 3).
- **Hide in Details:** the hint that round 1 is the AI interview.
- **Next line:** "Describe the goal in plain words. The AI drafts a role profile for you to approve."
- **Primary:** **Create goal**.

## 3. Goal page (`/goals/{id}`)

### While the profile is a draft

- **Keep:**
  - the AI's assumptions to confirm or correct;
  - role, target and deadline;
  - the criteria table;
  - the rounds table;
  - your name, then Approve.
- **Hide in Details:**
  - the "why" column of the criteria;
  - each round's "what it checks";
  - the model and prompt version;
  - the help text about redrafting.
- **Next line:** "Check the AI's assumptions and criteria, then approve."
- **Primary:** **Save and approve**.
- **Secondary:** Redraft with these, Save draft.

### After approval

- **Keep:**
  - a one-line summary: target, deadline, and whether applications are open or closed;
  - the candidate board (below), with the ranked table behind a "List" toggle;
  - the upload box.
- **Hide in Details:**
  1. the approved criteria and the round plan, read-only, with the "Edit (start version N)" button;
  2. the job-page box: link, Copy link, "Open jobs", last day to apply, open/close, and who changed it;
  3. the AI's assumptions and your corrections;
  4. approved by whom and when, the model, prompt and profile version;
  5. in the table: each candidate's email and the "AI reading" column. A badge appears only while a
     resume is being read or has failed.
- **Next line:** for example, "3 candidates are screened and waiting for an AI interview invite",
  or "Upload resumes or share the job link."
- **Primary:** **Upload resumes**. Opening a candidate is a link.

### Candidate board

- **Columns:** one per stage from the goal's round plan: Applied, Screened, Round 1 … Round N, Offer, Hired.
  - Each column header shows its count.
  - Rejected is a collapsed column at the end, also with a count; it opens with one click.
  - N comes from the largest plan any candidate on this goal follows. A candidate pinned to an older,
    longer plan therefore still has a column.
  - Round columns are labelled with the latest plan's round names ("Round 2: Deal review"). Extra columns
    that only older plans have are labelled plain "Round N".
- **Cards:**
  - Each card shows the name, the score, and the AI verdict badge (ADVANCE, BORDERLINE, REJECT, or none).
  - The whole card links to the candidate page.
  - Order inside a column: the ranked order (all must-haves first, then score).
- **No moves on the board.** Cards have no move buttons, no dropdowns and no dragging. Moves happen only in
  the candidate page's action box, so reasons, interviewers and overrides are always captured.
- **"List" toggle:** switches to today's ranked table, with paging. The board is the default.

## 4. Candidate page (`/candidates/{id}`)

### Top of the page

- the name;
- a stage timeline: Applied → Screened → Round 1 … Round n → Offer → Hired. The current step is
  highlighted, and REJECTED is shown as an off-ramp;
- one line with the score, must-haves met, and the AI interview's verdict.

### Next line

For example: "The AI interview recommends ADVANCE. Choose an interviewer and move to Round 2."

### One action box

- **Primary:** the forward move, such as "Move to Round 2: Deal review" or "Invite to AI interview".
- **Secondary:** Reject, as a link that opens the reason box.
- **Undo rejection** replaces both when the candidate is rejected.
- The interviewer picker and the reason box appear only for the chosen move.
- The override warning stays visible, because it changes what is required.
- The duplicate "Invite again" button in the interview section is removed; it lives only in the action box.

### Visible but short

- **Resume:** one line per criterion with ✓, ½ or ✗.
- **AI interview:** status, the rule's verdict, and the AI-written strengths and concerns.

### Hidden in Details, each with a one-line summary

1. **History:** the full stage history, including who moved them, reasons, interviewer and the override
   badge. It is open today; it becomes closed.
2. **Resume evidence:** the quote for each criterion, the "found in resume" check, the scoring rule text,
   the weights and points table, and the model and prompt version.
3. **Interview evidence:**
   - the per-skill scores with quotes;
   - the rule text;
   - the AI's own recommendation, and whether it differs from the rule's;
   - the model, prompt and rubric version.
4. **Transcript:** already hidden.
5. **Emails:** the list with status, Cancel and Send again. The summary line shows
   "1 email waiting to send" when something is queued, so Cancel stays one click away.
6. **Round plan source,** plus the resume text, which is already hidden.

## 5. Candidate-facing pages

These are the job list, job page, thank-you page, interview page and "delete my data" page.

- **No recruiter nav and no audit data:** they are already lean.
- **One primary button each:** Apply, Start, Send, or Withdraw and delete.
- **"Finish the conversation"** stays secondary.
- **No "Next:" line on the interview page:** the brief already does that job.

## Added after the recruiter review (19 Dec 2026)

From `docs/recruiter-review.md`, approved. Built with the rest of this plan.

- **Shorter candidate page, one Reason box.** The action box shows one reason box, shared by the chosen move
  (today the forward move and Reject each have one, stacked, and a recruiter can't tell them apart). The
  interview verdict comes before the resume score maths.
- **Plain stage names everywhere,** including the move buttons, the history and the stage board:
  "Move to Round 2: Deal review", never `ROUND_2`, `RECRUITER · MANUAL` or `scoring DONE`.
- **Times in IST:** "19 Dec, 12:58", never `2026-12-19T07:28:57Z`. One formatter, Asia/Kolkata by default
  (a setting, so it can change per company).
- **No stale "queued":** an invite whose interview the candidate has already started no longer shows as
  "queued · Cancel". Display: such an email reads "not needed: interview started". Behaviour: starting the
  interview cancels its unsent invite. This one is a small rule change; CLAUDE.md rule 11 gets it when it is built.
  Each email row also names its kind: Invite, Next round, Rejection, Thank you.
- **A "needs my action" filter** on the goal page's candidate list and board: candidates waiting on the
  recruiter (to screen, an interview scored and not yet moved, a failed reading or email). It is worked out
  from data we already have, with no new table. This is the one new feature in this plan, approved on purpose.

## As built (19 Dec 2026)

Built as above, with these differences:

- **Not built:** the "needs my action" filter (the "Next:" line on each page points at the next action instead),
  and "starting the interview cancels its unsent invite" (a rule change; it gets its own PR and CLAUDE.md rule 11
  then). The candidate-facing pages were not touched.
- **Board columns** go up to the highest round any candidate is in now (not the longest plan anyone is pinned to),
  so every card has a column and no column is empty only because of an old plan.
- **Reason boxes:** the forward move and Reject still have one box each, but Reject's is hidden behind
  "Reject…", so only one is in view at a time.
- **A failed resume reading** shows on the board as a notice that links to the List, where "Read again" is.
  After an upload the page opens on the List, which shows the new resumes being read.

## Second pass (20 Dec 2026)

The user found the candidate page cluttered. Layout and wording only: no behaviour, no rule or table changes.

- **One look everywhere (`app.css`):** a light canvas with white cards, quiet table headers, rounded chips, one blue
  for the primary button, readable (not monospace) document text, and a wider canvas so the board fits.
- **Candidate page:**
  - The round's status is said once: as a chip next to the round's heading. The "Next:" line says what to do.
  - A **Decide** card: the move, the interviewer (name, role, this week; skills on hover), the suggestion as a small
    "Suggested" chip, and the optional note behind "Add a note". A required reason stays in view.
  - A **round card** for the round they are in: the booking, the interviewer and their feedback in one place. Raw
    links are gone: "Copy booking link" and "Copy their link" copy them. The AI summary of a transcript is folded
    (labelled AI-written); the recruiter's own feedback box is folded behind "Add feedback yourself", since
    interviewers send theirs from their own page (open by default when there is no interviewer and no feedback).
  - Questions as a list, the reply box under the question; "Copy their Q&A link" instead of the raw link.
  - History, Emails and the resume text sit together under **Records** at the bottom.
- **Interviewers:** one column for the person (name, then role, department and team); "Copy link" instead of the
  raw link; the "Next:" line is an action and the explanation moves under it.
- **Company:** the "Next:" line is an action; the explanation moves under it.
- **AI usage:** "No AI calls yet." when a table is empty.

## What the build touches

- **Templates:** the 10 page templates, plus one shared sidebar fragment and the board fragment.
- **`app.css`:** the dark sidebar, the primary button, the timeline, the board and cards, and how Details looks.
- **Controllers:** small helpers for the "Next:" line and the stage labels.
- **Tests:** page tests are updated where the text they check changes. End-to-end tests use stable ids
  or `data-testid` attributes, so this change doesn't break them.
