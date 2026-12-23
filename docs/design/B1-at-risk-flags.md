# B1: At-risk attendance flags (design brief)

Status: **approved 23 Dec 2026**, with the answers below. Based on develop `62d2ed3`.

> **Decisions (Dayo, "approved: B1"):**
> 1. The thresholds as proposed, as settings with those defaults.
> 2. Attendance flags only. `PerformanceInference` is a later phase.
> 3. **Flags stay open until a person resolves them.** The nightly job records whether the pattern is still present. While a flag is open or acknowledged, there's no duplicate.
> 4. Students don't see their own flags in B1.
> 5. Subject flags notify the subject's facilitators and holders of `VIEW_AT_RISK_FLAGS`. **Cohort-wide flags go to admins only.** One notification per recipient per night.
>
> Where the text below differs, these decisions win. In particular, there's no automatic `CLEARED` resolution.

## What the PRD says

| Where | What it settles |
|---|---|
| 4.1 (line 60) | "Attendance pattern detection (at-risk flagging)" is MVP scope |
| 13.3, 14 | Entity `AttendanceFlag`, with a nullable `subjectId`: set when the flag concerns one subject's sessions, null for a cohort-wide pattern. Detection is "rule-based, deterministic", with no machine learning |
| 13.3, 18.11 (line 771), decisions file | Compute **per subject first**. The cohort-wide record is a roll-up of the subject signals, **not** a re-blend of raw numbers, so that "every Database Design session, no System Design sessions" doesn't average out to an unremarkable 50% |
| 13.3 | A facilitator sees only flags for their own subject. Management sees both the per-subject flags and the cohort-wide picture |
| 18.2 | Sessions before a student joined don't count. No history means "No data yet", never 0% |
| 18.7 | Rules that need a window don't fire for a student without enough history: that's "not enough data yet", never "evaluated and fine" |
| 12 | "Attendance flagged" is a named domain event with notification listeners |
| 8 | Guardians later see "open flags" in plain language (B5, not here) |
| 10 (report 2) | The "At-Risk Students" report reads these flags (B3, not here) |
| 15 | "Flag resolution time" is a success metric, so detection, acknowledgement and resolution times are stored |
| 6.6 (tone) | A flag is "a pattern warranting review, not an automatic accusation" |

**What the PRD doesn't settle:** `AttendanceFlag`'s fields ("…existing fields" are never listed), the rules and thresholds, who is notified, and whether students see their own flags. Those are the decisions below.

**Not in B1:** `PerformanceInference` (13.3: `COMBINED_RISK`, `DECLINING_TREND`, `STRONG_PERFORMANCE`). It correlates attendance with assignment **and assessment** results under configurable weights (13.2, 18.7). The assessment engine and the weights don't exist yet, so building it now would mean inventing two of its three inputs. I propose it as its own later phase, reusing the job, statuses and screens from B1.

## What exists today (recon)

- `AttendanceRecord(session, student, status PRESENT|LATE|ABSENT|PENDING_BIOMETRIC, …)`. Only overrides store ABSENT; a student with no record was absent.
- `Session(cohort, subject, facilitator, closedAt, …)` is already subject-scoped.
- `ResumptionSession` / `ResumptionAttendanceRecord` is daily check-in per **cohort**, with no subject.
- `CohortEnrollment.enrolledAt` is already used by analytics to leave earlier sessions out (`FacilitatorAnalyticsService`, `InstitutionAnalyticsService`).
- `OverrideReviewFlag` (A4) is the pattern to copy: status `OPEN → ACKNOWLEDGED → RESOLVED`, audited changes with statuses only, a permission, notifications through the backbone, and settings in `app.override-monitoring.*`.
- Scheduled jobs exist (`@Scheduled`, cron in settings). There's no `AttendanceFlag` anywhere in the code.

## Proposal

### Entity `AttendanceFlag` (new table, created by `ddl-auto`)

```
AttendanceFlag (BaseEntity: id, publicId, createdAt)
  institution FK, student FK (User), cohort FK
  subject FK            nullable: null = cohort-wide
  flagType ENUM         LOW_ATTENDANCE | CONSECUTIVE_ABSENCES | SEVERAL_SUBJECTS | LOW_DAILY_CHECK_IN
  triggerMetrics JSON   snapshot at detection: attended, eligible, rate, window, streak
  detectedAt, acknowledgedAt, resolvedAt
  status ENUM           OPEN | ACKNOWLEDGED | RESOLVED   (same as PerformanceInference, 13.3)
  stillPresent BOOLEAN  set by each nightly run: is the pattern still there?
  lastCheckedAt         when the job last evaluated it
  note                  nullable, max 1,000; never copied into the audit log or notifications
```

At most one open or acknowledged flag per (student, cohort, subject, type). The job updates `triggerMetrics` on an existing flag rather than adding a second one.

### Rules (nightly, deterministic, all thresholds in settings)

Eligible sessions:
- **Closed** sessions of that subject and cohort, from the trailing **28 days**.
- After the student's `enrolledAt`.
- Only while the enrolment is active (`CohortEnrollment.isActive`).

Records still `PENDING_BIOMETRIC` are left out of both counts, so an unfinished fingerprint isn't counted as an absence.

| Type | Scope | Fires when | Too little data (skipped, 18.7) |
|---|---|---|---|
| `LOW_ATTENDANCE` | one subject | attended / eligible **< 75%** | fewer than **4** eligible sessions |
| `CONSECUTIVE_ABSENCES` | one subject | missed the last **3** eligible sessions in a row | fewer than 3 |
| `SEVERAL_SUBJECTS` | cohort-wide (`subject = null`) | open subject flags in **2 or more** subjects, **and** in at least half of the subjects the student has sessions in. A roll-up of the flags, never of raw numbers (13.3) | the student has sessions in fewer than 2 subjects |
| `LOW_DAILY_CHECK_IN` | cohort-wide (`subject = null`) | daily resumption check-ins **< 75%** of days opened | fewer than **5** days opened |

Daily resumption is cohort-level data with no subject, which is why it's cohort-wide by nature (13.3's "null for genuinely cohort-wide patterns").

**When the pattern ends**, the flag stays open until a person resolves it. Each nightly run sets `stillPresent` (true or false) and `lastCheckedAt`, and refreshes `triggerMetrics`. The screen shows "Pattern no longer present" so a reviewer can close it quickly. If the pattern returns while the flag is still open, `stillPresent` goes back to true, with no new flag. A new flag can only follow a resolved one.

### Who sees and acts

| Who | Sees | Can |
|---|---|---|
| Facilitator | flags for subjects they're assigned to in that cohort (`FacilitatorCohort`), never cohort-wide ones (13.3) | acknowledge, resolve with a note |
| Admin with new permission **`VIEW_AT_RISK_FLAGS`** (cohort-scoped grants honoured, like A4) | all flags in their cohorts, subject and cohort-wide | acknowledge, resolve |
| Super admin | everything in the institution | acknowledge, resolve |
| Student | **not in B1** (see question 4) | — |
| Platform admin | nothing: this is inside an institution (decisions file) | — |

Every status change is audited (UPDATE on `AttendanceFlag`, statuses only, no note), as in A4.

### Notifications (PRD 12)

- A new event, `AttendanceFlaggedEvent`, fires on a **new** flag only. Updates and repeats don't fire it.
- A new `NotificationType.AT_RISK_FLAG_RAISED`. **Subject flags** go to the subject's facilitators in that cohort and to holders of `VIEW_AT_RISK_FLAGS` covering the cohort. **Cohort-wide flags** go to admins only: permission holders and the super admin. In-app only, using the existing backbone.
- A cohort's new flags are combined into **one notification per recipient per night**, not one per student.
- Withdrawn students produce no flags; this lines up with A3.
- Wording is neutral. For example: "3 students in Cohort Alpha have an attendance pattern worth a look in Mathematics."

### API

```
GET   /api/attendance/at-risk-flags?cohortPublicId=&subjectPublicId=&status=   (scoped by caller)
GET   /api/attendance/at-risk-flags/{publicId}
POST  /api/attendance/at-risk-flags/{publicId}/acknowledge
POST  /api/attendance/at-risk-flags/{publicId}/resolve   { note? }
```

Responses carry `publicId`s only. Each shows the student's name, the subject, the type, the metrics in plain numbers ("attended 2 of 7 sessions in the last 4 weeks"), status and times.

### Migration (`docker/migrations/2026-12-25_at-risk-flags.sql`, dated after 12-24)

- Rebuild `notification_type_check` (adds `AT_RISK_FLAG_RAISED`) and `admin_role_permission_permission_check` (adds `VIEW_AT_RISK_FLAGS`). `MigrationConstraintsTest` checks both.
- No existing data changes. The table is created by `ddl-auto`.
- Safe to run twice. I'll run it twice on a copy.

### Settings

```
app.at-risk.cron            default 0 30 2 * * *
app.at-risk.window-days     28
app.at-risk.min-rate        75
app.at-risk.min-sessions    4
app.at-risk.streak          3
app.at-risk.min-daily-days  5
```

### Tests (integration on H2, plus mutation checks)

- Each rule fires and doesn't fire at its boundary (74.9% / 75%, 3 vs 2 in a row).
- Too little data is skipped.
- Sessions before `enrolledAt` are excluded.
- `PENDING_BIOMETRIC` is excluded.
- Withdrawn students are excluded.
- The 13.3 case: all of one subject and none of another flags that subject, not the cohort average.
- `SEVERAL_SUBJECTS` rolls up flags, not numbers.
- One open flag per key; reruns add nothing; `stillPresent` flips when the pattern ends and returns; a new flag appears only after a resolved one.
- Visibility: a facilitator sees only their subject, the cohort-scoped admin only their cohorts, another institution gets 404.
- Audit rows have no note. There's one notification per recipient per night.

### Frontend

The screens follow the approved design system (D2). They're listed here and built as A9/B1 frontend work:
- a "Worth a look" panel on the facilitator and admin homes;
- a flags list with filters;
- a flag detail with acknowledge/resolve.

## Questions for approval (answered above)

1. **Thresholds.** 75% over 28 days, at least 4 sessions; 3 in a row; daily check-in 75% over at least 5 days. Accept, or give numbers?
2. **Scope.** B1 is attendance flags only, and `PerformanceInference` becomes a later phase. Agree?
3. **Auto-clear.** Flags close themselves (`CLEARED`) when the pattern ends. Or should they stay open until a person resolves them?
4. **Students.** Should students see their own open flags in plain language (PRD 8 lets guardians see them later)? My proposal is no for B1, because students already see their own attendance.
5. **Recipients.** Notify the subject's facilitators plus admins with `VIEW_AT_RISK_FLAGS`, or admins only?
