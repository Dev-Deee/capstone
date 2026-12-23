# Cadence build status

First audited 22 Dec 2026; updated 23 Dec 2026 to match develop. Evidence is code and tests only. Docs, the README and memory are not used as evidence.

- **Backend:** `capstone` develop at `91093d7`.
- **Frontend:** `capstone_frontend` develop at `1635cd5`.
- **End-to-end tests:** branch `feature/e2e-playwright` (PR #20, still open, **not on develop**).

**What changed since 22 Dec**, all merged into develop:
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
| Accounts: register (with consent), email verify, reset password, lockout, sign out, devices | 9, 18.1 | Done | Done | Integration: LoginLockoutTest, LogoutTest, InputValidationTest, ClientErrorStatusTest. Unit: EmailServiceTest, EmailTransportTest, EmailSenderConfigTest, ValidationPatternsTest. E2E: auth (12) | `security/controller/AuthController` (18 endpoints) |
| Phone number verification (OTP) | 18.1 | Partial: off by default (`PHONE_VERIFICATION_ENABLED`); with it on, limits per number and per IP apply, and `SMS_PROVIDER` has only `log`, so codes are written to the log, not sent | Done: `AccountSettings` | Integration: PhoneVerificationTest, PhoneVerificationDisabledTest, PhoneVerificationIpCapTest, SmsSendingTest | `security/service/DefaultSmsService`, `common/sms/LogSmsSender` |
| Institutions and multi-tenancy: sign-up, switch, leave, isolation, status | 5 (decisions file) | Done | Done | Integration: InstitutionSignupTest, TenantIsolationTest, LeaveInstitutionTest, InstitutionStatusTest. E2E: tenancy (7) | `institution/service/InstitutionOnboardingService`, `security/JwtAuthFilter` |
| Roles and admin permissions, including cohort-scoped admins | 3, 18.1 (decisions file: ADMIN + permissions) | Done | Done | Integration: LastSuperAdminTest, AnalyticsPermissionTest. E2E: people (13) | `admin/service/AdminPermissionService` |
| Invites: staff invite links, cohort invite codes | 18.1 | Done; staff accepting as a **new account give no consent** (see Q4) | Done | Integration: InviteFlowTest. E2E: people, journey | `security/service/InviteService.acceptAsNewAccount` |
| Cohorts, subjects, facilitator-to-subject assignment | 4.4 | Done, including several cohorts per institution with an admin alert (`STUDENT_ADDED_TO_ANOTHER_COHORT`), and a move endpoint (`POST /api/cohorts/{from}/enrollments/{student}/move`) | Partial: assignments are listed and removable, and "Move" asks which cohort to move from. There is no screen to add a second cohort, and the profile shows only the first | Integration: FacilitatorAssignmentsTest, SeveralCohortsPerInstitutionTest (13), SeveralCohortsAlertTest (6). E2E: people | `cohort/controller/FacilitatorCohortController` (POST, GET, DELETE, `/me`), `cohort/service/CohortEnrollmentService` |
| Class attendance: rotating code, QR link, check-in, closing | 6.1 | Partial: only `SessionCodeStrategy`; the QR link routes the student but a code is still required, and there is no QR or COMBINED verification | Done | Integration: BiometricCheckInTest. E2E: attendance (8) | `attendance/strategy/AttendanceVerificationStrategy` ("QR and COMBINED … later") |
| Manual attendance override, with a reason | 6.6 | Done, with rate monitoring: per facilitator per institution, own overrides on own class sessions over 30 days, a flag when above 15% with at least 20 records, routed to `REVIEW_ATTENDANCE_OVERRIDES` holders, then owners, then platform admins, never the facilitator. `overridden_by` is recorded | Partial: overriding works (`OverrideAttendance`). There is no flag review screen and no label for the new permission | Integration: OverrideMonitoringTest (8). E2E: attendance, "corrects a record, with a reason" | `attendance/service/OverrideMonitoringService`, `attendance/controller/OverrideReviewFlagController`, `PlatformOverrideFlagController` |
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
| Delete my own account (anonymise) | 9 | Done: `DELETE /api/users/me` | Not started: no screen calls it | Integration: LastSuperAdminTest checks only that the last super admin is refused | `user/controller/UserController:142` |
| Profile image | none | Done | Done | None found | `UserController` (validation "kept minimal for now") |
| Not started (only named in comments, enums or unused fields) | 6.2–6.5, 6.9–6.11, 8, 10, 13.1 | Hall/GPS check-in (`ResumptionAttendanceRecord.latitude` is never set), heartbeat, device fingerprinting, guardian access (`Institution.guardianLinkageMode` and `guardianNotificationDefault` exist with no flow), attendance pattern flags, feedback to admins, export, disputes, real SMS provider (only `log` exists) | | | `attendance/model/Session` header comment; `GuardianLinkageMode` |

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

The test properties turn both nudge schedules off (`-`).

## Skipped tests

- **Backend: none.** There is no `@Disabled`, `assume*` or `@Ignore`. The last full run of develop's code (#36 rebased on develop) passed 257 of 257. `MigrationConstraintsTest` checks that the last migration to rebuild each enum CHECK constraint, in filename order, lists every value.
- **E2E (PR #20):** these skip only when a condition holds. In the 1 Dec run, 6 skipped and 112 passed.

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
- `audit/enums/AuditAction`: `CONSENT_GIVEN`, `CONSENT_REVOKED`, `LOGOUT`, `APPROVE`, `DENY`, `EXPORT` and `PLATFORM_ACCESS` are never recorded.
- `ResumptionAttendanceRecord.latitude` and the guardian fields on `Institution`: no code reads or writes them.

## Code comments found false

These are claims in code comments that the code contradicts. The PRD-versus-code checks are in the next section.

1. **`attendance/model/Session` header:** says QR mode is "not fields on this entity yet". `Session.qrToken` exists (non-null, unique) and is used by `SessionService` and `GET /api/sessions/qr/{qrToken}`.
2. **`audit/service/AuditLogService` header:** lists "consent changes" as logged. Nothing records `CONSENT_GIVEN` or `CONSENT_REVOKED`, and there is no way to revoke consent.
3. **`user/model/User` / `UserController` tag ("Section 9 — consent"):** suggests every user gives consent. Staff who accept an invite as a new account never do (Q4).
4. ~~`ConsoleSmsService` "local-only"~~: fixed in #28. It was replaced by `DefaultSmsService` with a configurable sender.

## Specific questions

1. **Does `Session.qrToken` exist?** **Yes.** `attendance/model/Session.java:61-62`, `@Column(name = "qr_token", nullable = false, unique = true)`. It is set when a session opens, returned in `SessionResponse`, and resolved publicly by `SessionController:124`. It only routes the student to the right page; the code is still the credential, because `VerificationMethod` is only `CODE` or `MANUAL_OVERRIDE`. `ResumptionSession` has the same field.
2. **Is the one-active-cohort limit per institution?** **There is no limit now.** #31 made it per institution, and #33 (decided 23 Dec 2026, in the decisions file) allows several active cohorts per institution, alerting the institution's owners and the cohorts' `MANAGE_COHORTS` holders. The only rule left is the database's unique (`student_id`, `cohort_id`). `CohortEnrollmentRepository.findActiveInInstitution` returns a list.
3. **Does override-rate monitoring exist?** **Yes, since #36 (backend only).** See the override row above. Release note: `2026-12-24_override-monitoring.sql` must run after `2026-12-23_several-cohorts-alert.sql`.
4. **Is consent captured?** **Partly.**
   - **Captured:** student registration (`AuthService:77-93`) and institution sign-up (`InstitutionOnboardingService:55-76`). Both refuse to proceed without `consentGiven: true` and store the timestamp and version `v1`. Both sign-up screens ask for it.
   - **Not captured:** staff accepting an invite as a new account (`InviteService.acceptAsNewAccount`; `AcceptStaffInviteRequest` holds only token and password). The seeders set consent themselves.
   - **Missing entirely:** consent is never audited and can't be revoked.
5. **Is the PENDING correction applied?** **Yes, in the backend.** `Institution.isUsable()` returns `status != SUSPENDED`, so PENDING institutions stay fully open. Sign-in, the auth filter, joining by code and the nudge queries all check that, or check `SUSPENDED` directly. `InstitutionStatusTest` covers it: `activeAndPendingInstitutionsStayOpenToTheirMembers` (run for both ACTIVE and PENDING) and `markingAnInstitutionPendingDoesNotInterruptOpenSessions`. New sign-ups start ACTIVE. I did not check the frontend platform-console wording.

## PRD and decisions file

Where they disagree, the code follows the decisions file. Known mismatches, besides the multi-tenant scope, several cohorts per institution, and WebAuthn "never mandatory" (6.1 and the decisions file) versus "required" (6.12):

1. **Roles.** The PRD's MANAGEMENT role and platform-level "Super Admin" are ADMIN + AdminRole permissions, an institution-scoped SUPER_ADMIN, and PLATFORM_ADMIN in the code.
2. **QR (4.1).** QR is routing only; the code is the credential.
3. **WebAuthn capability re-check at login (6.12, 18.2).** Not done; capability is set once.
4. **Biometric scope.** Per device, not per user.
5. **Notification channels (12).** Email is live, and Web Push exists, which neither document mentions.
6. **GPS and confidence scoring (6.2–6.5).** Deferred; the columns exist and nothing sets them.
7. **Guardian consent per institution (5, 8).** Fields exist and are unused; the decision is pending.

Where the PRD and the code differ and the decisions file says nothing:

8. **Direct messaging.** 4.3 rules out peer-to-peer chat, but the code has direct messaging (Conversation, Message, NEW_MESSAGE).
9. **Entity names.** PRD `BroadcastMessage` is `Announcement` in the code. PRD `Material` is `Course`, `CourseSection` and `CourseMaterial`.
10. **Names.** PRD `User.fullName` is first, middle and last name.

Agree: lockout after 5 attempts for 15 minutes; email verification gates re-login; read notifications are purged after 180 days.
