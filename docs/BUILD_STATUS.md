# Cadence build status

First audited 22 Dec 2026; last updated 24 Dec 2026, at the end of A9 and B2, to match develop. Evidence is code and tests only. Docs, the README and memory are not used as evidence.

- **Backend:** `capstone` develop at `f0e9da2`.
- **Frontend:** `capstone_frontend` develop at `5924a1f`.
- **End-to-end tests:** on frontend develop since #20 (`e2e/`).

**What changed in A9 and B2**, all merged into develop. The new screens are built on the D2 components:
- **A9 (frontend):**
  - #34: override review pages for owners, admins and platform admins.
  - #30: at-risk attendance pages for owners, admins and facilitators. The nightly job still ships off by default (`AT_RISK_ENABLED=false`); turning it on is a separate decision.
  - #31: a cohort switcher on My Learning for students in several cohorts.
  - #32: the invite-code screen says how many were skipped, and why.
  - #33: Account Settings, including account deletion, for admins and super admins.
- **B2, disputes:**
  - Backend #50: students ask about a class, a daily check-in or a released grade within 14 days. Facilitators uphold in their subjects, and `MANAGE_DISPUTES` holders or the owner decline. Answers are final, and the student can withdraw. Migration `2026-12-27_disputes.sql` is release step 8. `MigrationConstraintsTest` covers `MANAGE_DISPUTES`, `DISPUTE_RAISED` and `DISPUTE_RESOLVED`: removing any of them from the migration fails it.
  - Frontend #35: "Ask about this", "My questions", and the staff Disputes pages and home panels. Before merging, the disputes (6) and attendance (9) specs were rerun on the rebased branch, and passed.
  - Design brief #49 (`docs/design/B2-disputes.md`) is still open.
- Last full backend run: #50 before merging, 320 of 320.

**What changed in D2** (design system), all merged into frontend develop:
- frontend #28: the Calm blue tokens (colour, radius, elevation, motion) as CSS variables with dark values, and `docs/design/design-system.md` with the rules. No existing screen changed (compiled CSS: nothing removed).
- frontend #29: `components/ds/` (buttons, fields, choices, card, badge, tabs, table, dropdown, dialog, toast, banner, empty state, skeleton, page header, app shell with the phone drawer) and a `/design` page that exists only in development (404 in production builds). Screens move onto it in A9 and D3 to D4.
- Backend: #46 (at-risk job off by default, `AT_RISK_ENABLED`) and #47 (this file at the end of B1, A3 and A6).

**What changed in B1, A3 and A6**, all merged into develop:
- **Backend:**
  - #30 (with frontend #26): consent on every path, withdrawal, GPS consent, audited.
  - #43: B1 at-risk attendance flags (API and nightly job). The job is off by default until the screens exist (#46).
  - #44: A3, nothing is sent to people who withdrew consent.
  - #45 (with frontend #27): A6, self-deletion with the password, every session ended, devices and biometrics removed.
  - #38, #39, #40, #41: audit actions, small fixes, personal data out of logs, HMAC hashes.
- **Frontend:** #20 (E2E suite), #21 (Phone tab), #24 and #25 (design audit and direction), #26, #27.
- Last full backend run: develop plus #46, 306 of 306.

**Earlier, since 22 Dec:**
- **Backend:**
  - #28: phone verification with an SMS sender and an off switch.
  - #31, then #33: several cohorts per institution, with an admin alert.
  - #32: admins can see and remove facilitator assignments.
  - #36: override-rate monitoring.
  - Docs: #29 (host-neutral), #34 (`docs/PRD.md`), #35 (`docs/architecture-decisions.md`).
- **Frontend:**
  - #22: "Move" uses the move endpoint, and asks which cohort to move from when a student has several.

> **The PRD is now `docs/PRD.md`. Where it disagrees with `docs/architecture-decisions.md`, the decisions file wins.** The PRD column below gives the section a row implements. Known mismatches, and which document the code follows, are listed under "PRD and decisions file" at the end.

**Status key.** *Done*: an API and/or screen exists for the whole flow. *Partial*: part of the flow is missing or stubbed. *Not started*: no working code (unused fields or enums don't count).

**Test key.** *Integration*: a backend `@SpringBootTest` on H2 (`IntegrationTestBase`). *Unit*: a plain backend test. The frontend has no unit tests. *E2E*: a Playwright spec on the PR #20 branch.

## Features

| Feature | PRD | Backend | Frontend | Tests | Evidence |
|---|---|---|---|---|---|
| Accounts: register (with consent), email verify, reset password, lockout, sign out, devices | 9, 18.1 | Done | Done | Integration: LoginLockoutTest, LogoutTest, InputValidationTest, ClientErrorStatusTest, ConsentTest (9). Unit: EmailServiceTest, EmailTransportTest, EmailSenderConfigTest, ValidationPatternsTest. E2E: auth (12) | `security/controller/AuthController` (18 endpoints) |
| Phone number verification (OTP) | 18.1 | Partial: off by default (`PHONE_VERIFICATION_ENABLED`); with it on, limits per number and per IP apply, and `SMS_PROVIDER` has only `log`, so codes are written to the log, not sent | Done: `AccountSettings` | Integration: PhoneVerificationTest, PhoneVerificationDisabledTest, PhoneVerificationIpCapTest, SmsSendingTest | `security/service/DefaultSmsService`, `common/sms/LogSmsSender` |
| Institutions and multi-tenancy: sign-up, switch, leave, isolation, status | 5 (decisions file) | Done | Done | Integration: InstitutionSignupTest, TenantIsolationTest, LeaveInstitutionTest, InstitutionStatusTest. E2E: tenancy (7) | `institution/service/InstitutionOnboardingService`, `security/JwtAuthFilter` |
| Roles and admin permissions, including cohort-scoped admins | 3, 18.1 (decisions file: ADMIN + permissions) | Done | Done | Integration: LastSuperAdminTest, AnalyticsPermissionTest. E2E: people (13) | `admin/service/AdminPermissionService` |
| Invites: staff invite links, cohort invite codes | 18.1 | Done; accepting as a new account needs consent (#30); invites to someone who withdrew consent are refused, and invite-code sends skip them (`skipped`) | Done; the invite-code screen shows how many were skipped (#32) | Integration: InviteFlowTest, WithdrawnConsentMessagesTest. E2E: people, journey, consent | `security/service/InviteService.acceptAsNewAccount` |
| Cohorts, subjects, facilitator-to-subject assignment | 4.4 | Done, including several cohorts per institution with an admin alert (`STUDENT_ADDED_TO_ANOTHER_COHORT`), and a move endpoint (`POST /api/cohorts/{from}/enrollments/{student}/move`) | Partial: assignments are listed and removable, and "Move" asks which cohort to move from. A student in several cohorts can narrow My Learning to one (#31). There is no screen to add a second cohort, and the profile shows only the first | Integration: FacilitatorAssignmentsTest, SeveralCohortsPerInstitutionTest (13), SeveralCohortsAlertTest (6). E2E: people, cohort-switcher | `cohort/controller/FacilitatorCohortController` (POST, GET, DELETE, `/me`), `cohort/service/CohortEnrollmentService` |
| Class attendance: rotating code, QR link, check-in, closing | 6.1 | Partial: only `SessionCodeStrategy`; the QR link routes the student but a code is still required, and there is no QR or COMBINED verification | Done | Integration: BiometricCheckInTest. E2E: attendance (8) | `attendance/strategy/AttendanceVerificationStrategy` ("QR and COMBINED … later") |
| Manual attendance override, with a reason | 6.6 | Done, with rate monitoring: per facilitator per institution, own overrides on own class sessions over 30 days, a flag when above 15% with at least 20 records, routed to `REVIEW_ATTENDANCE_OVERRIDES` holders, then owners, then platform admins, never the facilitator. `overridden_by` is recorded | Done: overriding (`OverrideAttendance`) and the flag review pages (#34) for owners, admins and platform admins. No label for the new permission yet | Integration: OverrideMonitoringTest (8). E2E: attendance, "corrects a record, with a reason"; override-reviews (4) | `attendance/service/OverrideMonitoringService`, `attendance/controller/OverrideReviewFlagController`, `PlatformOverrideFlagController` |
| Daily campus resumption | 6.1, 6.8 | Done | Done | Integration: ResumptionCloseTest. E2E: attendance | `attendance/controller/ResumptionSessionController` (11 endpoints) |
| Biometric check-in (WebAuthn) | 6.12 (decisions file: never mandatory) | Done | Done: `BiometricCheckIn`, `lib/webauthn.ts` | Integration: BiometricCheckInTest (11, with SoftwareAuthenticator). No E2E | `attendance/service/CheckInBiometricService` |
| Assignments: create, schedule, attachments, submit, extensions | 7 | Done | Done | Integration: AssignmentAttachmentAndScheduleTest, StudentAssignmentVisibilityTest. E2E: assignments (12) | `assignment/controller/AssignmentController`, `ExtensionRequestController` |
| Review and grading: send back, redo, held grades, regrade | 7 | Done | Done | Integration: ReviewAndGradingTest (10). E2E: assignments | `assignment/controller/SubmissionReviewController` |
| Course materials (code comment calls this Section 4.1) | 4.1 | Done | Done | Integration: CourseMaterialsTest. E2E: courses (6) | `course/controller/CourseController` (18 endpoints) |
| Analytics (facilitator and institution) | 13.2 | Done | Done | Integration: FacilitatorAnalyticsTest, InstitutionAnalyticsTest, AnalyticsPermissionTest. E2E: app-and-analytics | `analytics/service/InstitutionAnalyticsService` |
| In-app notifications, plus email for a short list of types | 12 | Done (SMS channel is a stub) | Done | Integration: NotificationBackboneTest (11). E2E: notifications (5) | `notification/model/NotificationChannel` |
| **Extra:** automatic nudges | 12 | Done | Done: notification lands on the right assignments list | Integration: NudgesTest. E2E: notifications | `config/AssignmentNudgeJob` |
| **Extra:** messaging and announcements | 12.1 (broadcast); 4.3 rules out peer chat | Done | Done: `/dashboard/messages` | Integration: MessagingTest (12). E2E: messaging (5) | `messaging/controller/ConversationController`, `AnnouncementController` |
| **Extra:** web push and installable app | none | Done | Done: `public/sw.js`, `lib/pwa.ts` | Integration: PushNotificationTest, PushDisabledTest. Unit: WebPushCryptoTest. E2E: app-and-analytics (delivery itself skipped) | `notification/controller/PushController` |
| **Extra:** super-admin assignment review overview | none | Done | Done: `/dashboard/super-admin/assignments` | Integration: SuperAdminReviewOverviewTest. E2E: assignments, "institution-wide review list" | `repository/SubmissionRepository.countByAssignmentInInstitution` |
| **Extra:** platform-admin console and password | decisions file (PLATFORM_ADMIN) | Done: overview, institutions list, status change | Done: `/dashboard/platform`, `/platform/account` | Integration: PlatformConsoleTest, PlatformAdminTest, PlatformAdminPasswordTest, SeederTest. E2E: tenancy | `institution/controller/PlatformController` |
| Delete my own account (anonymise) | 9 | Done (#45): needs the password; refused for a sole super admin; every session ended; name, email, phone, student ID, photo, password, push, devices, biometrics, pending codes and own notifications removed; records kept; audited | Done for everyone: students and facilitators (Settings, Privacy tab), admins and super admins (Account Settings, #33), and on the consent screen (#27) | Integration: AccountDeletionTest (3), LastSuperAdminTest. E2E: account-deletion (2), staff-account-settings (3) | `user/service/AccountDeletionService` |
| Consent: give, withdraw, GPS consent; withdrawn people get nothing | 9, 18.1 | Done (#30, #44): `CONSENT_REQUIRED` gate, withdrawal signs out everywhere; while withdrawn, no notifications, push, notification email or invitations; essential email still sent | Done (#26): consent box, `/consent`, Privacy tab | Integration: ConsentTest (9), WithdrawnConsentMessagesTest (5). E2E: consent (2) | `consent/ConsentPolicy`, `notification/service/NotificationService.deliver` |
| At-risk attendance flags | 4.1, 13.3, 14 | Done (#43): nightly rules (low attendance, consecutive absences, several subjects, low daily check-in), open until resolved, `stillPresent`, scoped API, notifications. The job is off by default (#46, `AT_RISK_ENABLED=false`) | Done (#30): list and detail with acknowledge and resolve, for owners, admins with `VIEW_AT_RISK_FLAGS` and facilitators. Nothing raises flags until the job is turned on | Integration: AtRiskFlagsTest (13), AtRiskJobSwitchTest. E2E: at-risk (4), with the job on every 20 s | `attendance/service/AtRiskDetectionService`, `AtRiskFlagService`, `config/AtRiskFlagJob` |
| Disputes ("Ask about this") | 4.1, 14, 18.2, 18.8 | Done (B2): class, daily check-in and grade disputes within 14 days; one unresolved per item (service lock and partial index); facilitators uphold in their subjects, `MANAGE_DISPUTES` or the owner declines; pass to an admin; final, withdrawable; upheld goes through the override or regrade and is left out of the override rate | Done (#35): "Ask about this" on class, daily check-in and grade rows; "My questions"; staff Disputes list and detail (start review, uphold, decline with a note, pass to an admin); home panels | Integration: DisputeTest (13), MigrationConstraintsTest. E2E: disputes (6) | `dispute/service/DisputeService` |
| Profile image | none | Done | Done | None found | `UserController` (validation "kept minimal for now") |
| Not started (only named in comments, enums or unused fields) | 6.2–6.5, 6.9–6.11, 8, 10, 13.1 | Hall/GPS check-in (`ResumptionAttendanceRecord.latitude` is never set), heartbeat, device fingerprinting, guardian access (`Institution.guardianLinkageMode` and `guardianNotificationDefault` exist with no flow), feedback to admins, export, real SMS provider (only `log` exists) | | | `attendance/model/Session` header comment; `GuardianLinkageMode` |

## Scheduled jobs (`@EnableScheduling` in `CadenceApplication`)

| Job | Schedule | What it does |
|---|---|---|
| `config/AssignmentPublishJob.publishDue` | every minute (`0 * * * * *`) | publishes scheduled assignments |
| `config/CoursePublishJob.publishDue` | every minute at :30 | publishes scheduled courses |
| `config/AssignmentDeadlineEnforcementJob.enforceDeadlines` | every 15 min | closes assignments past their deadline (unless an extension keeps them open) |
| `config/AssignmentNudgeJob.sendDeadlineNudges` | `app.nudges.cron`, default every 5 min (`NUDGES_CRON`) | due-soon, overdue and redo reminders |
| `config/AssignmentNudgeJob.sendReviewDigest` | `app.nudges.digest-cron`, default 08:00 daily | facilitator digest of work waiting for review |
| `security/config/TokenCleanupJob.purgeExpiredTokens` | 03:00 daily | deletes expired tokens |
| `notification/config/NotificationCleanupJob.purgeReadNotifications` | 03:30 daily | deletes old read notifications |
| `config/AtRiskFlagJob.run` | `app.at-risk.cron`, default 02:30 daily; only when `AT_RISK_ENABLED=true`, off by default (#46) | raises and re-checks at-risk attendance flags |

The test properties turn both nudge schedules and the at-risk schedule off (`-`).

## Skipped tests

- **Backend: none.** There is no `@Disabled`, `assume*` or `@Ignore`. The last full run (#50 before merging) passed 320 of 320. `MigrationConstraintsTest` checks that the last migration to rebuild each enum CHECK constraint, in filename order, lists every value.
- **E2E (on develop since #20):** these skip only when a condition holds. In the last full run (#26 with #30, 23 Dec), 126 passed, 0 failed and 6 skipped. Runs are chunked: one spec at a time, one worker, backend at `-Xmx512m`, each chunk waiting for 3.5 GB free.

| Spec : line | Skips when | Skipped in last run? |
|---|---|---|
| mobile:5 | the project isn't a phone size | yes, all 5 phone checks during the desktop pass; they ran in the phone pass |
| app-and-analytics:73 | Chrome can't create a push subscription | **yes, so real push delivery is untested** |
| app-and-analytics:15 | the service worker isn't running (`NEXT_PUBLIC_ENABLE_SW`) | no |
| app-and-analytics:65, :83 | the backend has no VAPID keys | no |
| attendance:124 | the session response has no QR token | no. The field exists, so this guard can never fire |
| notifications:111 | student2 has no notifications yet | no |
| tenancy:113, :139; journey:255 | no `PLATFORM_ADMIN_*` credentials | no |

## TODOs and stubs

The code has no literal `TODO` or `FIXME` in either repo. The deferred work:

- `common/sms/LogSmsSender`: the only SMS sender (`SMS_PROVIDER=log`). Phone codes are written to the log, never sent. Phone verification is off by default.
- `notification/model/NotificationChannel`: "SMS is a stub for later."
- `attendance/strategy/AttendanceVerificationStrategy`: QR and COMBINED verification modes are not built.
- `user/controller/UserController:154`: profile image type and size checks "kept minimal for now".
- `audit/enums/AuditAction`: `APPROVE`, `DENY` and `EXPORT` are never recorded. `CONSENT_GIVEN`, `CONSENT_WITHDRAWN` (#30), `LOGOUT` and `PLATFORM_ACCESS` (#38) now are.
- `ResumptionAttendanceRecord.latitude` and the guardian fields on `Institution`: no code reads or writes them.

## Code comments found false

These are claims in code comments that the code contradicts. The PRD-versus-code checks are in the next section.

1. **`attendance/model/Session` header:** says QR mode is "not fields on this entity yet". `Session.qrToken` exists (non-null, unique) and is used by `SessionService` and `GET /api/sessions/qr/{qrToken}`.
2. ~~`audit/service/AuditLogService` header, "consent changes"~~: true since #30.
3. ~~`User` / `UserController` "Section 9 — consent"~~: true since #30; every path asks.
4. ~~`ConsoleSmsService` "local-only"~~: fixed in #28. It was replaced by `DefaultSmsService` with a configurable sender.

## Specific questions

1. **Does `Session.qrToken` exist?** **Yes.** `attendance/model/Session.java:61-62`, `@Column(name = "qr_token", nullable = false, unique = true)`. It is set when a session opens, returned in `SessionResponse`, and resolved publicly by `SessionController:124`. It only routes the student to the right page; the code is still the credential, because `VerificationMethod` is only `CODE` or `MANUAL_OVERRIDE`. `ResumptionSession` has the same field.
2. **Is the one-active-cohort limit per institution?** **There is no limit now.** #31 made it per institution, and #33 (decided 23 Dec 2026, in the decisions file) allows several active cohorts per institution, alerting the institution's owners and the cohorts' `MANAGE_COHORTS` holders. The only rule left is the database's unique (`student_id`, `cohort_id`). `CohortEnrollmentRepository.findActiveInInstitution` returns a list.
3. **Does override-rate monitoring exist?** **Yes, since #36 (backend only).** See the override row above. Release note: `2026-12-24_override-monitoring.sql` must run after `2026-12-23_several-cohorts-alert.sql`.
4. **Is consent captured?** **Yes, since #30.** Student registration, institution sign-up and accepting a staff invite as a new account all require it. Accounts created before #30 without it are asked at their next sign-in (`CONSENT_REQUIRED`). It's audited, can be withdrawn, and while it's withdrawn nothing is sent (#44).
5. **Is the PENDING correction applied?** **Yes, in the backend.** `Institution.isUsable()` returns `status != SUSPENDED`, so PENDING institutions stay fully open. Sign-in, the auth filter, joining by code and the nudge queries all check that, or check `SUSPENDED` directly. `InstitutionStatusTest` covers it: `activeAndPendingInstitutionsStayOpenToTheirMembers` (run for both ACTIVE and PENDING) and `markingAnInstitutionPendingDoesNotInterruptOpenSessions`. New sign-ups start ACTIVE. I did not check the frontend platform-console wording.

## PRD and decisions file

Where they disagree, the code follows the decisions file. Known mismatches, besides the multi-tenant scope, several cohorts per institution, and WebAuthn "never mandatory" (6.1 and the decisions file) versus "required" (6.12):

1. **Roles.** The PRD's MANAGEMENT role and platform-level "Super Admin" are ADMIN + AdminRole permissions, an institution-scoped SUPER_ADMIN, and PLATFORM_ADMIN in the code.
2. **QR (4.1).** QR is routing only; the code is the credential.
3. **WebAuthn capability re-check at login (6.12, 18.2).** Not done; capability is set once.
4. **Biometric scope.** Per device, not per user.
5. **Notification channels (12).** Email is live, and Web Push exists, which neither document mentions.
6. **GPS and confidence scoring (6.2–6.5).** Deferred; the columns exist and nothing sets them. **Whoever builds the GPS purge must skip records with open disputes**: a record whose student has
   an unresolved (open or in review) dispute about it keeps its location data until the dispute is
   answered or withdrawn. Location is stored on daily check-ins (`ResumptionAttendanceRecord`);
   `DisputeRepository.hasUnresolvedForDailyCheckIn(resumptionSessionId, studentId)` answers it, and
   `hasUnresolvedForClass(sessionId, studentId)` does the same for class records (B2).
7. **Guardian consent per institution (5, 8).** Fields exist and are unused; the decision is pending.

Where the PRD and the code differ and the decisions file says nothing:

8. **Direct messaging.** 4.3 rules out peer-to-peer chat, but the code has direct messaging (Conversation, Message, NEW_MESSAGE).
9. **Entity names.** PRD `BroadcastMessage` is `Announcement` in the code. PRD `Material` is `Course`, `CourseSection` and `CourseMaterial`.
10. **Names.** PRD `User.fullName` is first, middle and last name.

Agree: lockout after 5 attempts for 15 minutes; email verification gates re-login; read notifications are purged after 180 days.
