# B2: Disputes (design brief)

Status: **approved 24 Dec 2026**, with the answers below. Based on develop `7e63535`.

> **Decisions (Dayo, "approved: B2"):**
> 1. What can be disputed: as proposed (class attendance, daily check-in, released grades).
> 2. 14 days, as the setting `app.disputes.window-days`.
> 3. Facilitators can uphold in their own subjects. **Only `MANAGE_DISPUTES` holders and the super admin can decline.** Facilitators also get **"Pass to an admin"**, with a note that only admins can see.
> 4. Final, no appeal. The student can withdraw while it's open.
> 5. As proposed: the student sees the outcome and the note; the note is required when it's not upheld.
> 6. `DISPUTE_RESOLVED` is added to the default email types. **The email says only that it was answered, never the outcome.**
> 7. Students see "Ask about this" and "My questions". Staff screens and the API say "dispute".
>
> **Additions:**
> - Overrides made by an upheld dispute are marked, and **left out of A4's override rate**, with a test.
> - One open dispute per item is enforced **in application code as well as** by the migration's partial index. The PR says which layer each test covers.
> - Migration `2026-12-27_disputes.sql`, after `2026-12-26_at-risk-flags.sql`, is release step 8.
> - `BUILD_STATUS.md` notes that whoever builds the GPS purge must skip records with open disputes.
>
> Where the text below differs, these decisions win.

A dispute is a student saying "this record about me is wrong", and a named person answering it. Under the proposal, it changes nothing by itself. Any change still goes through the existing override and regrade paths, so the audit trail stays the one that already exists.

## What the PRD says

| Where | What it settles |
|---|---|
| 4.1 (line 68) | "Dispute resolution workflow" is MVP scope |
| 14 (line 587) | `Dispute` is one of the entities. Its fields are never listed |
| 9, 18.2 (line 685) | Raising a `Dispute` on an `AttendanceRecord` **suspends that record's 90-day GPS purge** until the dispute is `RESOLVED`. If the purge already ran, the resolution note says plainly that location data is gone |
| 11 (line 468) | `AuditLog` captures "dispute resolutions" |
| 12 (line 495) | "dispute resolved" is a named domain event with notification listeners |
| 7.1.1 (lines 427 to 436) | A code-similarity result `FLAGGED_FOR_DISPUTE` "can be escalated directly into the existing `Dispute` workflow" |
| 18.8 (lines 749 to 751) | Guardians with an `ACTIVE` link may raise disputes; a `PENDING` link may not. A guardian revoking consent doesn't close a dispute they raised |
| 10 (line 477) | Report 5 is "Feedback & Disputes Summary" |
| 6.6 (tone) | Records are "a pattern warranting review, not an automatic accusation" |

**What the PRD doesn't settle:**
- what can be disputed;
- the dispute's fields and statuses;
- who answers it;
- time limits;
- whether a decision can be appealed;
- what the student sees.

Those are the questions at the end. The PRD's cross-reference to "Section 8" for the dispute workflow points at guardian access, which has no workflow in it.

**Not in B2:**
- **Guardian-raised disputes.** Guardians aren't built (the `guardian` package is empty). The entity keeps `raisedBy` separate from `student`, so guardians fit in later without a migration of the data.
- **Code-similarity escalation.** `CodeSimilarityResult` doesn't exist yet. Its `FLAGGED_FOR_DISPUTE` would be one more kind later.
- **Report 5.** It's for B3, reading this table.
- **The GPS purge.** There's no purge job in the code today. The scheduled jobs are the assignment, course, nudge and at-risk jobs, plus `NotificationCleanupJob` and `TokenCleanupJob`. B2 stores what the purge will need ("does this record have an open dispute?"). Whoever builds the purge must skip records with open disputes. I'll list that in BUILD_STATUS so it isn't lost.

## What exists today (recon)

- **Class attendance.** `AttendanceRecord(session, student, status, verificationMethod)`. **A student with no record was absent: absences aren't stored** unless someone overrides. So a dispute about a missed class can't point at a record. It has to point at the session plus the student.
- **Correcting class attendance.** `PUT /api/sessions/{id}/attendance/{student}` with a required reason. It's allowed for the facilitator who opened the session or a super admin (`AttendanceRecordService:159`), and audited as `OVERRIDE`.
- **Daily check-in.** `ResumptionAttendanceRecord` per cohort day. Corrections need a super admin, or `MANAGE_RESUMPTION_CODES` for the cohort (`ResumptionAttendanceRecordService:269`), and are audited as `OVERRIDE`.
- **Grades.**
  - `PATCH /api/submissions/{id}/grade` (`RegradeRequest`, with a required reason) changes accepted work only.
  - `Assignment.gradesReleasedAt` decides when students see grades.
  - `SubmissionAttempt` keeps what was decided at review time and never changes, "so the history of a disputed grade stays intact".
- **Patterns to copy.**
  - `OverrideReviewFlag` and `AttendanceFlag`: status `OPEN → ACKNOWLEDGED → RESOLVED`, audited with statuses only, never notes. Notifications go through the backbone, and settings live in `app.*`.
  - `ExtensionRequest`: a student asks, a facilitator answers.
- **Audit.** `AuditAction` already has `CREATE`, `APPROVE`, `DENY` and `UPDATE`, so B2 needs no new audit values and no rebuild of `audit_log_action_check`.
- **Empty placeholders.** The `dispute` package exists (`controller/`, `model/`, `service/`, `dto/`, `repository/`), all `.gitkeep`.

## Proposal

### What a student can dispute

| Kind | Points at | Can be raised when |
|---|---|---|
| `CLASS_ATTENDANCE` | a `Session` and the student, with or without a record | the session has ended, the student was enrolled in its cohort when it started, and it's within the window |
| `DAILY_CHECK_IN` | a `ResumptionSession` and the student | the day has ended, and it's within the window |
| `GRADE` | a `Submission` of theirs | grades for the assignment are released, and it's within the window |

- **Window:** 14 days from the session's end, the day's end, or the grade release (`app.disputes.window-days`).
- **One dispute per item.** While one is open, a second is refused with "You've already raised this. You'll be told when it's answered."
- After resolution, see question 4.

### Entity `Dispute` (new table, created by `ddl-auto`)

```
Dispute
  publicId
  institution, cohort, subject (nullable: daily check-in has none)
  kind: CLASS_ATTENDANCE | DAILY_CHECK_IN | GRADE
  session (nullable) | resumptionSession (nullable) | submission (nullable): exactly one set
  student            the person the record is about
  raisedBy           the student in B2; a guardian later (18.8)
  requestedStatus    nullable; PRESENT or LATE for attendance
  reason             the student's words, 1 to 1,000 characters, required
  status             OPEN → IN_REVIEW → RESOLVED (or WITHDRAWN by the student while open)
  outcome            nullable until resolved: UPHELD | NOT_UPHELD
  resolutionNote     shown to the student; required for NOT_UPHELD
  resolvedBy, createdAt, reviewStartedAt, resolvedAt
```

- **A unique index** on (kind, session or resumption session or submission, student) where the status is open or in review. This stops a double click from raising two disputes.
- **No copy of the record's data.** The dispute points at the session or submission. The screens read the current record, plus `SubmissionAttempt` history for grades.

### Resolving

- **Upheld, attendance:** the reviewer picks the corrected status, and the server calls the **existing override** with the reason "Dispute upheld" and the dispute id. The record change is audited as `OVERRIDE`, exactly as today.
- **Upheld, grade:** the reviewer enters the new grade, and the server calls the **existing regrade** with the reason "Dispute upheld". The change is audited, and the attempt history is untouched.
- **Not upheld:** nothing changes. A note to the student is required, such as "The class code closed at 10:05 and your check-in came at 10:20."
- **Both in one transaction:** either the dispute and the change both happen, or neither does.

### Who sees and acts

| Who | Sees | Can |
|---|---|---|
| Student | their own disputes and the outcome note | raise, withdraw while open |
| Facilitator | disputes in the subjects they teach in that cohort (`FacilitatorCohort`): class attendance and grades | start review; **uphold**. Declining: see question 3 |
| Admin with new permission **`MANAGE_DISPUTES`** (cohort-scoped grants honoured, like A4) | every dispute in their cohorts, all three kinds | start review, uphold, decline |
| Super admin | everything in the institution | start review, uphold, decline |
| Platform admin | nothing: this is inside an institution (decisions file) | none |

**Rules:**
- Nobody can act on a dispute about themselves. A staff member who is also a student in a cohort can't resolve their own.
- A reviewer sees the student's reason, the record as it is now, and for class attendance the check-in time and method. Raw GPS and device data stay out of the dispute screens. The confidence signals that are already shown to facilitators are shown as they are today.

**Audit, with statuses only and never the reason or note:**
- `CREATE` on `Dispute` when it's raised;
- `UPDATE` when review starts or the student withdraws;
- `APPROVE` (upheld) or `DENY` (not upheld) on resolution.

### Notifications (PRD 12)

- **`DisputeRaisedEvent`** goes to the reviewers who can act on it. In-app only.
  - For class attendance and grades: the subject's facilitators in that cohort.
  - For all kinds: `MANAGE_DISPUTES` holders covering the cohort, and the super admin.
  - Wording: "Ada Obi has asked about their attendance for Mathematics on 3 Dec." The link goes to the dispute.
- **`DisputeResolvedEvent`** goes to the student. In-app, plus email: I'd add `DISPUTE_RESOLVED` to the default `app.notifications.email-types` (`NOTIFICATION_EMAIL_TYPES`). Today that list holds `ATTENDANCE_OVERRIDDEN`, `SUBMISSION_SENT_BACK` and the assignment reminders, and an upheld attendance dispute already sends `ATTENDANCE_OVERRIDDEN` through the override.
  - Wording: "Your question about Mathematics on 3 Dec has been answered."
  - The outcome is shown on the page, not in the notification.
- **Two new `NotificationType` values:** `DISPUTE_RAISED`, `DISPUTE_RESOLVED`.
- **Withdrawn-consent students** get nothing (A3's filter already covers this). They can't sign in to raise one either.

### API

```
POST  /api/disputes                     { kind, sessionPublicId | resumptionSessionPublicId | submissionPublicId,
                                          requestedStatus?, reason }                      (student)
GET   /api/disputes/mine                                                                  (student)
POST  /api/disputes/{publicId}/withdraw                                                   (student, while OPEN)
GET   /api/disputes?status=&cohortPublicId=&kind=                                         (reviewers, scoped)
GET   /api/disputes/{publicId}                                                            (the student or a reviewer)
POST  /api/disputes/{publicId}/start-review                                               (reviewer)
POST  /api/disputes/{publicId}/resolve  { outcome, note?, correctedStatus? | score?/passed?/feedback? }
```

Responses carry `publicId`s only. Errors are plain sentences, for example:
- "You can raise a question about this for 14 days after the class. That time has passed."
- "Grades for this assignment haven't been released yet."

### Migration (`docker/migrations/2026-12-27_disputes.sql`, dated after 12-26)

- Rebuild `notification_type_check` (adds `DISPUTE_RAISED`, `DISPUTE_RESOLVED`) and `admin_role_permission_permission_check` (adds `MANAGE_DISPUTES`).
- These must be the **last** rebuilds of both checks, so the file sorts after `2026-12-26_at-risk-flags.sql`. `MigrationConstraintsTest` checks both.
- The partial unique index for one open dispute per item.
- No existing data changes. Safe to run twice; I'll run it twice on a copy.
- Release notes: step 8.

### Settings

```
app.disputes.window-days     14
```

### Tests (integration on H2, plus mutation checks)

- **Raising:**
  - each kind can be raised inside the window, and is refused at window + 1 day;
  - a class before enrolment is refused;
  - an unreleased grade is refused;
  - another student's item is refused (404);
  - another institution gets 404.
- **Missed class:** a missed class with **no record** can be disputed, and upholding it creates the record as `PRESENT` or `LATE` with `MANUAL_OVERRIDE`.
- **Duplicates:** one open dispute per item, including two concurrent raises.
- **Upheld:** it changes the record or grade through the existing path, with an `OVERRIDE` or regrade audit row, and `SubmissionAttempt` is unchanged.
- **Not upheld:** it changes nothing and needs a note.
- **Rollback:** a failed correction rolls back the resolution.
- **Who can act:**
  - visibility for the facilitator (their subject only), the cohort-scoped admin and the super admin;
  - nobody can act on their own dispute;
  - the student can withdraw only while it's open.
- **Notifications:** reviewers once on raise; the student once on resolution; withdrawn-consent recipients get nothing.
- **Audit:** rows have no reason or note.

### Frontend (on the D2 design system)

- **Student, a "Question this" action on:**
  - class attendance rows;
  - daily check-in rows;
  - released grades.

  It opens a dialog with the reason and, for attendance, "What should it say?" (Present or Late).
- **Student, "My questions":** status, and the answer once resolved.
- **Reviewers:**
  - a list with filters, in the same pattern as the at-risk pages;
  - a detail page showing the record and the reason, with Start review, Uphold and Decline. Decline requires a note.
- **Home panels:** one line, "2 questions waiting", on the facilitator and admin homes.

## Questions for approval

1. **What can be disputed.** Class attendance, daily check-in and released grades. Agree? Assessment results and code similarity come later, when they exist.
2. **Window.** 14 days from the class, the day, or the grade release, as a setting. Accept, or give a number?
3. **Who can decline.** My proposal: facilitators can uphold disputes in their subject (correcting a mistake fast), but **declining needs an admin with `MANAGE_DISPUTES` or the super admin**, so nobody turns down a dispute about their own marking. The alternative is that facilitators can do both.
4. **Final or appealable.** My proposal: a resolved dispute is final, and the same item can't be disputed again, but the student can withdraw while it's open. The alternative is one appeal to admins after a facilitator's decision.
5. **What the student sees.** The outcome and the note on their dispute page. The note is required when it's not upheld. Agree?
6. **Notifications.** In-app to reviewers when raised (one per dispute) and to the student when resolved. Should `DISPUTE_RESOLVED` also be emailed by default (added to `NOTIFICATION_EMAIL_TYPES`), or in-app only?
7. **Wording.** In the student's screens it's "Question this" and "My questions", not "dispute". "Dispute" stays in staff screens and the API. Agree?
