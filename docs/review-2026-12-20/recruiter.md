# HireLine: a recruiter's first run (20 Dec 2026)

Reviewer: a recruiter with 10 years of hiring the old way (spreadsheets, Naukri, phone screens, chasing panels on email).
App: the throwaway copy on port 8081 with the fake AI. I created my own goal (goal 2) and took one candidate from
application to Hired.

What I did: intake, redraft, approve; 3 applications and 2 uploaded CVs; took one candidate through the AI
role-play (as the candidate), a booked round 2, an interviewer's Strong hire, a manager shortlist, then round 3,
Offer and Hired. I also rejected one person with AI-drafted feedback (checked in Mailpit) and looked at the dashboard,
the agent, Questions, Company, AI usage and the Q&A page. The AI is fake (canned answers), so I judged the workflow
and the guard rails, not the AI's quality.

## Verdict

It clearly beats my old way for the middle of the funnel. I would use it for SDR volume hiring today if a real AI
reads CVs as well as the design promises.

What would have taken me hours:
- **CV screening.** 300 SDR CVs at 2 to 3 minutes each is 10 to 15 hours. Here each comes with a score and a
  checked quote per criterion; I can verify one in 20 seconds.
- **First-round phone screens.** 20 minutes each, plus no-shows. The AI role-play replaces them, runs any time, and
  gives skill scores with the candidate's own words.
- **Scheduling.** Booking link, reminders, the interviewer's email and freeing the slot on a move just happened.
- **Chasing feedback.** The interviewer's page with a required verdict beats "please fill the form" emails.
- **The forecast.** "Short by about 19 hires: about 291 more applicants" is the sentence I have to work out in
  Excel for my manager every Monday.

## What I would trust, and what I would not

**I would trust:**
- The resume score. It is code: weights, YES/PARTIAL/NO, and a quote check. When the quote was not in the CV it
  scored 0 and said so. That is the right default.
- The interview rule. When the AI's quotes were not in my messages it showed "not counted" and gave BORDERLINE,
  even though the AI itself said ADVANCE, and it told me to read the transcript.
- The audit trail. Every move, booking, verdict and email is in History with who did it.

**I would not trust without reading:**
- The AI-written strengths and concerns on the interview. Nothing checks them. It said "Did not explore who else
  decides", but I asked exactly that.
- The rejection feedback draft. It said "ask more questions about the buyer's needs" for someone who never took
  the interview. I deleted that line before sending.
- The pipeline agent's summary (see bug 1).
- The first profile draft: it made "Full-cycle sales (closing deals)" an SDR must-have while its own job
  description says SDRs book meetings for AEs. Read every line before approving.

## What confused or slowed me

1. **New goal form (/goals/new)** is free text only; I expected fields for headcount, deadline and location.
2. **The intake ignored my answers (fake AI):** "Bengaluru only" became "No region given", and my redraft request
   changed nothing. I could not test this step.
3. **Applied → Screened → Invite is two clicks per candidate**, with no bulk actions or name search. At 291 more
   applicants that will hurt.
4. **Goals look the same everywhere.** The dashboard dropdown and AI usage list four "Sales Development
   Representative" goals. On AI usage the goal number is missing, so I could not tell which row was mine.
5. **Round feedback disappears after the move.** Once I moved the candidate past round 2, Kavya's Strong hire and
   the AI summary were only in History. At Offer I want every round's verdict on one card.
6. **I could move to Offer with the final round unbooked and no feedback,** with no warning. One stray click skips
   the regional head.
7. **The manager chat answered "Who are the top candidates?" with no names (fake AI).** The ranked list should come
   from code, not the AI's prose. The "1 proposal waits for your confirmation" line stayed after I confirmed.
8. **The interviewer's list has no role or goal column.** An interviewer on two goals cannot tell the rows apart.

## Bugs

1. **The agent's summary says it proposed things it did not (major, trust).** Go to /dashboard?goal=2 on a new
   goal with no expired invites and no relax options, and press Ask the agent. It says "Finished" with: "I proposed a
   new invite for a candidate whose link expired unopened, and one change to the bar." No proposals are shown.
   Expected: code rejected the proposals, so the summary must not claim them. Show what was actually proposed, or
   flag the mismatch. A real AI can do the same when a propose is refused in the step that finishes.
2. **Every new CV scores 0 in the demo (major, demo only).** On a new goal, apply with a strong SDR CV: 0.0,
   "2 missing", "Quote not found" on every line. The fake AI returns quotes from one fixed CV. Anyone trying the
   demo with their own CV will think screening is broken. Tell them on the page, or make the fake AI quote the
   uploaded text.
3. **Uploaded CVs are all named "Asha Verma" in the demo (minor).** Upload "Meghna Pillai" and "Arjun Nair": both
   show as Asha Verma, and emails say "Hi Asha Verma". The manager's "Shortlist Asha Verma" then does not say
   which one. There is no way to correct a name on the candidate page, in any mode.
4. **A stale internal email (minor).** The hiring manager shortlists at round 2 and the recruiter then hires.
   The queued "the hiring manager shortlisted … move them on" email still goes out. Expected: it is cancelled by
   the move, like the candidate's stage emails.
5. **Booking offers Christmas Day (minor).** /book/… offered Fri 25 Dec. There is no holiday calendar
   (Indian holidays differ by state).
6. **Interview scenario does not match the company (fake AI, minor).** Company docs: Medibook, clinic booking
   software. My intake answer said the same. The drafted role-play is a CRM sold to a logistics company.

## Improvements I want most, in order

1. **Bulk actions on the list:** screen, invite or reject many at once, with filters (score, must-haves, source)
   and name search. This is what makes 300 applicants workable.
2. **Make the AI's prose earn trust like the scores do:** check the interview strengths and concerns, the
   rejection draft and the agent summary against the data, or label them clearly as unchecked.
3. **One "hiring packet" at Offer:** every round's verdict, notes, the AI interview and the CV on one card. Warn
   when a round has no feedback.
4. **Offer stage that does something:** CTC offered, joining date, offer letter sent and accepted, and dropouts
   after accepting. In India, 20 to 30% of accepted offers do not join. The forecast should count it.
5. **Structured goal form:** headcount, deadline, location and budget band as fields, with the text kept as notes.
6. **Company name and branding on candidate pages and emails.** "The hiring team" with no company looks like spam.
   The job page also has no location, experience range or salary band.
7. **Interview logistics in the booking:** video link, office address or phone, and a calendar invite for both.

**Missing for a recruiter in India:** notice period and current/expected CTC as fields (my CV said "Notice period:
30 days. Current CTC 6 LPA" and nothing used it); location and relocation; languages as a filter (Kannada, Tamil,
Telugu); joining-date tracking; WhatsApp as a channel; duplicate detection across Naukri, referrals and the job
page; referral source; Naukri/LinkedIn import; a holiday calendar.
