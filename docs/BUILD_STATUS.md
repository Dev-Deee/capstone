# Cadence build status

Audited 22 Dec 2026 by reading code and tests only. I did not use docs, the README or memory as evidence.

- **Backend:** `capstone` develop at `342af96`.
- **Frontend:** `capstone_frontend` develop at `0c5da5f`.
- **End-to-end tests:** branch `feature/e2e-playwright` (PR #20, still open, **not on develop**).

> **The PRD was not available.** It isn't in either repo, on this machine, in Google Drive, or pasted into any past session. So the table below lists features as they exist in the code, and it cannot say which ones are Section 4.1 in-scope items. The only Section 4.1 reference in the code is `common/service/FileStorageService.java`, which links "Material (Section 4.1)" to course materials. Every "PRD claim" check below uses PRD section numbers quoted in code comments, not the PRD text. Send me the PRD and I'll map it row by row.

**Status key.** *Done*: an API and/or screen exists for the whole flow. *Partial*: part of the flow is missing or stubbed. *Not started*: no working code (unused fields or enums don't count).

**Test key.** *Integration*: a backend `@SpringBootTest` on H2 (`IntegrationTestBase`). *Unit*: a plain backend test. The frontend has no unit tests. *E2E*: a Playwright spec on the PR #20 branch.

## Features

| Feature | Backend | Frontend | Tests | Evidence |
|---|---|---|---|---|
| Accounts: register (with consent), email verify, reset password, lockout, sign out, devices | Done | Done | Integration: LoginLockoutTest, LogoutTest, InputValidationTest, ClientErrorStatusTest. Unit: EmailServiceTest, EmailTransportTest, EmailSenderConfigTest, ValidationPatternsTest. E2E: auth (12) | `security/controller/AuthController` (18 endpoints) |
| Phone number verification (OTP) | Partial: the code is only written to the log | Done: `AccountSettings` | None | `security/service/ConsoleSmsService` is the only `SmsService` |
| Institutions and multi-tenancy: sign-up, switch, leave, isolation, status | Done | Done | Integration: InstitutionSignupTest, TenantIsolationTest, LeaveInstitutionTest, InstitutionStatusTest. E2E: tenancy (7) | `institution/service/InstitutionOnboardingService`, `security/JwtAuthFilter` |
| Roles and admin permissions, including cohort-scoped admins | Done | Done | Integration: LastSuperAdminTest, AnalyticsPermissionTest. E2E: people (13) | `admin/service/AdminPermissionService` |
| Invites: staff invite links, cohort invite codes | Done; staff accepting as a **new account give no consent** (see Q4) | Done | Integration: InviteFlowTest. E2E: people, journey | `security/service/InviteService.acceptAsNewAccount` |
| Cohorts, subjects, facilitator-to-subject assignment | Done | Partial: admins can assign but can't see existing assignments | E2E: people, "assigning a facilitator…" (checks the success message and the API, not the screen) | `cohort/controller/FacilitatorCohortController` (POST and `/me` only) |
| Class attendance: rotating code, QR link, check-in, closing | Partial: only `SessionCodeStrategy`; the QR link routes the student but a code is still required, and there is no QR or COMBINED verification | Done | Integration: BiometricCheckInTest. E2E: attendance (8) | `attendance/strategy/AttendanceVerificationStrategy` ("QR and COMBINED … later") |
| Manual attendance override, with a reason | Done | Done: `OverrideAttendance` | E2E: attendance, "corrects a record, with a reason". No backend test found | `attendance/dto/request/ManualAttendanceOverrideRequest`, audit `OVERRIDE` |
| Daily campus resumption | Done | Done | Integration: ResumptionCloseTest. E2E: attendance | `attendance/controller/ResumptionSessionController` (11 endpoints) |
| Biometric check-in (WebAuthn) | Done | Done: `BiometricCheckIn`, `lib/webauthn.ts` | Integration: BiometricCheckInTest (11, with SoftwareAuthenticator). No E2E | `attendance/service/CheckInBiometricService` |
| Assignments: create, schedule, attachments, submit, extensions | Done | Done | Integration: AssignmentAttachmentAndScheduleTest, StudentAssignmentVisibilityTest. E2E: assignments (12) | `assignment/controller/AssignmentController`, `ExtensionRequestController` |
| Review and grading: send back, redo, held grades, regrade | Done | Done | Integration: ReviewAndGradingTest (10). E2E: assignments | `assignment/controller/SubmissionReviewController` |
| Course materials (code comment calls this Section 4.1) | Done | Done | Integration: CourseMaterialsTest. E2E: courses (6) | `course/controller/CourseController` (18 endpoints) |
| Analytics (facilitator and institution) | Done | Done | Integration: FacilitatorAnalyticsTest, InstitutionAnalyticsTest, AnalyticsPermissionTest. E2E: app-and-analytics | `analytics/service/InstitutionAnalyticsService` |
| In-app notifications, plus email for a short list of types | Done (SMS channel is a stub) | Done | Integration: NotificationBackboneTest (11). E2E: notifications (5) | `notification/model/NotificationChannel` |
| **Extra:** automatic nudges | Done | Done: notification lands on the right assignments list | Integration: NudgesTest. E2E: notifications | `config/AssignmentNudgeJob` |
| **Extra:** messaging and announcements | Done | Done: `/dashboard/messages` | Integration: MessagingTest (12). E2E: messaging (5) | `messaging/controller/ConversationController`, `AnnouncementController` |
| **Extra:** web push and installable app | Done | Done: `public/sw.js`, `lib/pwa.ts` | Integration: PushNotificationTest, PushDisabledTest. Unit: WebPushCryptoTest. E2E: app-and-analytics (delivery itself skipped) | `notification/controller/PushController` |
| **Extra:** super-admin assignment review overview | Done | Done: `/dashboard/super-admin/assignments` | Integration: SuperAdminReviewOverviewTest. E2E: assignments, "institution-wide review list" | `repository/SubmissionRepository.countByAssignmentInInstitution` |
| **Extra:** platform-admin console and password | Done: overview, institutions list, status change | Done: `/dashboard/platform`, `/platform/account` | Integration: PlatformConsoleTest, PlatformAdminTest, PlatformAdminPasswordTest, SeederTest. E2E: tenancy | `institution/controller/PlatformController` |
| Delete my own account (anonymise) | Done: `DELETE /api/users/me` | Not started: no screen calls it | Integration: LastSuperAdminTest checks only that the last super admin is refused | `user/controller/UserController:142` |
| Profile image | Done | Done | None found | `UserController` (validation "kept minimal for now") |
| Not started (only named in comments, enums or unused fields) | Hall/GPS check-in (`ResumptionAttendanceRecord.latitude` is never set), heartbeat, device fingerprinting, guardian access (`Institution.guardianLinkageMode` and `guardianNotificationDefault` exist with no flow), attendance pattern flags, feedback to admins, export, disputes, real SMS | | | `attendance/model/Session` header comment; `GuardianLinkageMode` |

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

- **Backend: none.** There is no `@Disabled`, `assume*` or `@Ignore`. The last full run passed 205 of 205.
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

- `security/service/ConsoleSmsService`: the only SMS implementation, and it only logs. Phone OTPs and invite-code texts are never sent.
- `notification/model/NotificationChannel`: "SMS is a stub for later."
- `attendance/strategy/AttendanceVerificationStrategy`: QR and COMBINED verification modes are not built.
- `security/service/InviteService:281`: "One active enrollment per student (platform-wide, for now)."
- `user/controller/UserController:154`: profile image type and size checks "kept minimal for now".
- `audit/enums/AuditAction`: `CONSENT_GIVEN`, `CONSENT_REVOKED`, `LOGOUT`, `APPROVE`, `DENY`, `EXPORT` and `PLATFORM_ACCESS` are never recorded.
- `ResumptionAttendanceRecord.latitude` and the guardian fields on `Institution`: no code reads or writes them.

## PRD claims found false

I couldn't check the PRD itself. These are claims in code comments, several of them about the PRD, that the code contradicts:

1. **`attendance/model/Session` header:** says QR mode is "not fields on this entity yet". `Session.qrToken` exists (non-null, unique) and is used by `SessionService` and `GET /api/sessions/qr/{qrToken}`.
2. **`audit/service/AuditLogService` header:** lists "consent changes" as logged. Nothing records `CONSENT_GIVEN` or `CONSENT_REVOKED`, and there is no way to revoke consent.
3. **`user/model/User` / `UserController` tag ("Section 9 — consent"):** suggests every user gives consent. Staff who accept an invite as a new account never do (Q4).
4. **`ConsoleSmsService`:** describes itself as "local-only", but it is the only `SmsService` bean, so production uses it too.

## Specific questions

1. **Does `Session.qrToken` exist?** **Yes.** `attendance/model/Session.java:61-62`, `@Column(name = "qr_token", nullable = false, unique = true)`. It is set when a session opens, returned in `SessionResponse`, and resolved publicly by `SessionController:124`. It only routes the student to the right page; the code is still the credential, because `VerificationMethod` is only `CODE` or `MANUAL_OVERRIDE`. `ResumptionSession` has the same field.
2. **Is the one-active-cohort limit per institution?** **No, it applies across the whole platform.** `CohortEnrollmentRepository.findByStudentAndIsActiveTrue(User)` takes no institution. `CohortInviteCodeService.join` and `InviteService:281-283` refuse a second active enrollment anywhere. So a student enrolled at school A can't join a cohort at school B. The comment says "platform-wide, for now". The database only enforces unique (`student_id`, `cohort_id`).
3. **Does override-rate monitoring exist?** **No.** Overrides are recorded and audited (`AuditAction.OVERRIDE`, a reason is required), but nothing counts, rates, thresholds or flags them. There is no code for "override rate" or "flag" anywhere.
4. **Is consent captured?** **Partly.**
   - **Captured:** student registration (`AuthService:77-93`) and institution sign-up (`InstitutionOnboardingService:55-76`). Both refuse to proceed without `consentGiven: true` and store the timestamp and version `v1`. Both sign-up screens ask for it.
   - **Not captured:** staff accepting an invite as a new account (`InviteService.acceptAsNewAccount`; `AcceptStaffInviteRequest` holds only token and password). The seeders set consent themselves.
   - **Missing entirely:** consent is never audited and can't be revoked.
5. **Is the PENDING correction applied?** **Yes, in the backend.** `Institution.isUsable()` returns `status != SUSPENDED`, so PENDING institutions stay fully open. Sign-in, the auth filter, joining by code and the nudge queries all check that, or check `SUSPENDED` directly. `InstitutionStatusTest` covers it: `activeAndPendingInstitutionsStayOpenToTheirMembers` (run for both ACTIVE and PENDING) and `markingAnInstitutionPendingDoesNotInterruptOpenSessions`. New sign-ups start ACTIVE. I did not check the frontend platform-console wording.
