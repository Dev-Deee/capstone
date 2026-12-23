# Cadence — Locked Architecture Decisions

Source: the claude.ai Project "capstone project" memory (exported 2026-12-23). Where this file and `docs/PRD.md` disagree, this file wins.

## Attendance architecture (locked)

- Two-tier model — tiers are fully independent: no valid campus check-in is required before class attendance
- Tier 2 — Class/session attendance: facilitator-initiated, multiple times per day for spot-checks ("Option A" — no register/roll-call UI; students self-verify via code each time)
- Confirmed 4-layer attendance flow, applying identically to both Session and ResumptionSession: (1) QR routing via unique `qrToken` — deep-links to the correct attendance page, contains NO code, contributes 0 confidence points (routing only, never verification); (2) Session/Resumption code — the actual credential, spoken/displayed separately, manually entered; (3) WebAuthn fingerprint/FaceID — capability-gated per Section 6.12, never mandatory; (4) GPS — soft signal per Section 6.2, never blocks
- QR is routing only: a previously significant conflation — QR and Session Code are distinct and non-interchangeable
- IP matching over BSSID: Institution Network IP Matching achieves most of BSSID's location-verification value with zero native app cost

## AdminRole redesign (designed, since built — see "AdminRole/Permission system — actual current state")

- MANAGEMENT role is being replaced by a flexible `AdminRole` system; `STUDENT`, `FACILITATOR`, `SUPER_ADMIN` remain as fixed enum roles
- MANAGEMENT becomes admin-creatable `AdminRole` entities (e.g., "Head of Academics", "Community Manager", "Facility Manager", "Operations Lead"), each with a `Set<Permission>` and per-assignment cohort scoping via `UserAdminRoleAssignment`
- `AdminPermissionService` does explicit service-layer checks (`hasPermission()`, `hasPermissionForCohort()`, `requirePermission()`, `requirePermissionForCohort()`) — not `@PreAuthorize` annotations
- Requires refactoring every existing `@PreAuthorize("hasRole('MANAGEMENT')")` across `CohortController`, `SubjectController`, `FacilitatorCohortController`, `UserController`, `InstitutionController`, `AuthController` (admin email change), `CohortInviteCodeController`
- `SUPER_ADMIN` check stays as an always-passes short-circuit in each; a new `admin` module is needed

## Standing conventions & principles

- Subject-scoping is foundational: Session and Assignment must be subject-scoped (not just cohort-scoped); `AttendanceFlag` and `PerformanceInference` compute per-subject first, then roll up to cohort-wide aggregates; `FacilitatorCohort` requires a 3-way unique constraint
- IDOR protection: `BaseEntity` exposes only `UUID publicId` externally; internal `Long id` never leaves the system. Multi-tenant isolation via the `findEntityByPublicId` vs. `findEntityByPublicIdScopedToInstitution` pattern
- Enum module-ownership rule: enums belong to the module that owns the concept; `common` is only for things with no single domain owner used across most/all modules
- DTO conventions: records by default, `@Builder` when 4+ fields, `dto/request` + `dto/response` subpackage split standard across all modules, hand-written `toResponse()` mapping preferred over MapStruct; cross-module service methods must be `public`
- Login identifier: accepts email OR phone via a unified identifier field
- Email verification design: gates re-login (not initial registration) — deliberate, to preserve low-friction self-registration

## Scope expansion: multi-tenant SaaS (project-direction decision)

- Decided to build out a full multi-tenant SaaS architecture for Cadence, consciously expanding beyond the PRD's locked scope (PRD explicitly scopes this as a single-institution pilot: "deliberately scoped to one institution... a broader multi-institution product is a future contingent ambition only, not an active design target," and Section 16.3: "no tier structure, target market, or pricing model is being designed in this document")
- This multi-tenant direction includes: a `PLATFORM_ADMIN` role, cross-institution memberships, feature flags, and self-serve institution onboarding

## Institution sign-up & approval gating (Stage 1 decision)

- Self-serve institution sign-up is instant for now (no approval/review step) — the multi-tenant SaaS expansion has no real adversary yet (only Dayo and test users creating institutions), so an approval workflow has no job to do currently
- `Institution.status` is built as an enum (not a boolean) from the start specifically so a future `PENDING` value can be added later without a schema migration or redesign — this is the architectural-optionality move (free now), distinct from actually building the approval workflow itself (a review queue, admin screen, waiting state — real cost, deferred until something makes it necessary)
- Decision framing agreed: this mirrors the PRD's own pattern (Section 5 architecture decisions built at full cost now vs. Section 4.2 features deliberately sequenced later) — not a blanket "defer security," but the same build-vs-sequence split the PRD already uses elsewhere
- A separate invite flow (existing OWNER/ADMIN inviting others by email into their institution) is the other sign-up path, distinct from self-serve institution creation

## Institution/Membership model (locked)

- A user can belong to and own more than one institution (e.g. one person can own two institutions) — confirms the `Membership` join-table model (User↔Institution many-to-many) rather than a direct single-institution FK on `User`
- CORRECTED (superseded the original framing): `SUPER_ADMIN` is institution-scoped, not platform-wide — whoever registers/founds an institution becomes that institution's `SUPER_ADMIN`. `PLATFORM_ADMIN` is the genuinely new, separate role that oversees the entire platform across all institutions.
- `Membership.role` reuses the existing `Role` enum (`STUDENT`, `FACILITATOR`, `SUPER_ADMIN`) relocated from a global field on `User` to a per-`(user, institution)` field on `Membership` — not a newly-invented `OWNER`/`ADMIN`/`MEMBER` enum. This is necessary because a user can now belong to multiple institutions (possibly with a different role in each), so role can no longer live as a single global value on `User`.
- `PLATFORM_ADMIN` is a third axis entirely outside `Membership` — a flag or minimal enum on `User` itself (e.g. `User.isPlatformAdmin`), representing cross-institution platform oversight. It is not tied to any institution and is not granted via institution sign-up or invite flows.
- Migration implication, security-critical: the existing `SUPER_ADMIN` always-passes short-circuit in `@PreAuthorize` checks was written under single-tenant assumptions, where "always passes" was safe because only one institution existed. Under multi-tenant, that short-circuit must become scoped to the `SUPER_ADMIN`'s own institution — otherwise a `SUPER_ADMIN` of Institution A would incorrectly bypass checks and access Institution B's data. The new, unscoped "always passes everywhere" behavior belongs to `PLATFORM_ADMIN` only.
- The existing `AdminRole`/`Permission` system (`MANAGE_COHORTS`, `VIEW_FEEDBACK`, etc., replacing `MANAGEMENT`) is unaffected by this and remains a separate, more granular axis for admin-creatable roles within an institution, assigned via `UserAdminRoleAssignment` — distinct from both `Membership.role` and `PLATFORM_ADMIN`

## Stage 1 — final implemented model (built, not just designed)

- Role model has 4 roles, not 3: `STUDENT`, `FACILITATOR`, `SUPER_ADMIN`, `ADMIN`. `Membership` holds a *set* of roles per `(user, institution)`, not a single role — a user can hold several roles at once within the same institution (consistent with PRD Section 3: "users may hold multiple roles simultaneously").
- `ADMIN` (the Membership-level role) is a coarse tenancy marker only — it grants no permissions by itself. `SUPER_ADMIN` creates the actual `AdminRole` entities (e.g. "Head of Academics") and assigns them to users holding `ADMIN`, via the existing `UserAdminRoleAssignment`/`Permission` system. So the chain is: `Membership.role` includes `ADMIN` (coarse "this person administers here") → `SUPER_ADMIN` grants a specific `AdminRole` with specific `Permission`s to that same user (fine-grained "what they can actually do"). `SUPER_ADMIN` and `PLATFORM_ADMIN` remain as previously corrected (institution-scoped founder role vs. platform-wide oversight flag on `User`).
- Invite-before-account-exists was dropped: creating an invite no longer pre-creates a `User` row, resolving the pending-invite-vs-self-signup race condition more cleanly than originally specced.
- Known accepted gap carried into Stage 2: a student can have only one active cohort platform-wide, not one per institution — pre-existing behavior, not a Stage 1 regression, deliberately not fixed in Stage 1 (out of scope for a foundation stage; `CohortEnrollment` logic). SUPERSEDED 2026-12-23: see "Later notes".
- Decisions locked during implementation: slug collisions are rejected (not silently altered) with a suggested alternative; slugs are immutable and some words are reserved; a forwarded invite link is hard-rejected if the accepting email doesn't match (the stricter option); the sole remaining `SUPER_ADMIN`/owner of an institution cannot be demoted, suspended, removed, or voluntarily leave/delete their own account; an `ADMIN` inviting a `STUDENT` requires the `MANAGE_ENROLLMENTS` permission specifically; account-wide suspend/remove actions were scoped to apply to one institution only, not every institution the user belongs to.
- Stage 2 priority order agreed: (1) AdminRole/Permission system full build-out, (2) the per-institution cohort-limit fix, (3) Assignment/Submission/ExtensionRequest modules (core PRD features, capstone-demonstrable). Feature flags (the remaining item from the original multi-tenant-SaaS scope note) deliberately deprioritized — no concrete need yet, same reasoning as not building the `PENDING` approval workflow ahead of need.

## Stage 1 — both merge gates closed, verified

- Interrupted background task was `spring-boot:run` (a dev server for browser testing), unrelated to tests/migration — not a real concern. Full suite re-run clean twice: 33/33 passing both times.
- Gate 1 (three screens) verified in a genuinely separate session (second origin, own browser storage) with real multi-institution test data, then all test data removed. Two real bugs found and fixed during this verification: the institution switcher kept showing the previous institution's label after switching; "Not you? Sign out" on an invite page lost the invite instead of returning to it after sign-in.
- New deployment requirement surfaced by this verification: `CORS_ALLOWED_ORIGINS` is now a setting (needed to test a second origin safely; also genuinely needed for real deployment) — unknown origins are refused.
- Gate 2 (cohort-limit carryover) recorded in the backend PR as a known, accepted Stage 2 gap, per the earlier decision.
- Both gates closed — Stage 1 is merge-ready.

## AdminRole/Permission system — actual current state

- The redesigned, admin-creatable `AdminRole` system (institution-owned, `SUPER_ADMIN`-created, `UserAdminRoleAssignment` with nullable `cohortId`) already exists and is wired into real endpoints — it was substantially completed as part of Stage 1's leak-fixing work, not left for Stage 2 to build from scratch.
- Confirmed three-layer model, all per institution: `SUPER_ADMIN` (the institution's owner — passes every permission check inside its own institution; exclusively can create/edit/assign `AdminRole`s, change anyone's role, invite a co-owner, manage admin/owner accounts) → `ADMIN` (`Membership` role — opens the door to admin endpoints but grants almost nothing alone: with no `AdminRole`, an admin can only view attendance reports, view resumption sessions/rosters, and invite facilitators; can never manage admin/owner accounts or invite a `SUPER_ADMIN`) → `AdminRole`/`Permission` (the actual power: a named bundle of permissions, assignable institution-wide or cohort-scoped).
- Working permissions today: `MANAGE_COHORTS` (create/rename cohorts), `MANAGE_SUBJECTS` (create/rename subjects), `MANAGE_INVITE_CODES` (create/list/send student invite codes), `MANAGE_ENROLLMENTS` (move/enroll/invite students), `MANAGE_RESUMPTION_CODES` (open/close/regenerate/adjust resumption sessions, manual overrides), `MANAGE_FACILITATOR_ASSIGNMENTS` (assign facilitators to cohorts/subjects), `MANAGE_USERS` (list/edit/suspend/remove students and facilitators).
- Three permissions did nothing at the time of writing — recorded explicitly so nobody assumes they work: `VIEW_FEEDBACK` and `VIEW_INSTITUTION_ANALYTICS` weren't checked anywhere yet; `MANAGE_ASSIGNMENTS` was checked but unreachable because the endpoints it would gate were restricted to owners/facilitators only (likely resolves naturally once the Assignment/Submission module is built).
- Grants apply only within the institution that owns the `AdminRole`, as designed.

## Stage 2 and Stage 3 — built

- Stage 2 (narrow): `VIEW_INSTITUTION_ANALYTICS` now gates the admin attendance overview and per-cohort summary; a cohort-scoped grant sees only that cohort; super admins and platform admins see everything in their institution. Also closed a leak: any admin, even with no permissions, could read every cohort's resumption history and per-session roster — that now needs the analytics permission or the resumption-codes permission for that cohort.
- `VIEW_FEEDBACK` is not wired because there is no feedback feature in the code yet to gate; the guardian-exclusion and anonymity edge cases only come up once the feedback module exists. `MANAGE_ASSIGNMENTS` still unreachable until the Assignment/Submission module exists.
- Decision: add `VIEW_INSTITUTION_ANALYTICS` to the "Community Manager" `AdminRole` at Semicolon so that live role doesn't silently lose the Cohort Overview tab.
- Stage 3: biometric check-in built for both class sessions and campus resumption. Flow: QR → code → (if the student has biometrics registered) fingerprint/Face ID confirmation; until then the check-in shows "Awaiting biometric" and does not count as attendance. Students without biometrics see no change. A cancelled/failed prompt leaves the check-in waiting (retry without retyping the code, or facilitator override); a dropped connection keeps the student's place; if the session closes mid-prompt, confirmation is still accepted for 2 minutes, then the facilitator decides. The facilitator override existed in the backend with no UI — both rosters now have a "Change" control requiring a reason. Reuses the existing WebAuthn verification, shared rather than copied. Migration: `docker/migrations/2026-10-04_biometric-check-in.sql`.
- Decision: push both branches and open PRs; no further merge gate needed.
- Decision: the missing self-service "turn biometrics off when a sensor breaks" is an accepted known gap — facilitator override covers it, and the Section 6.6 override-rate monitoring would surface it if it becomes a pattern.

## Corrections to earlier documentation (code reality vs. earlier notes)

- No midnight cron creates `ResumptionSession`s — they are opened by hand (the overview's "daily auto-generated via midnight cron" was not true of the code).
- There is no re-check of `webAuthnCapable`/biometric capability at login: "biometrics set up" only ever turns on when a student registers a device in Account Settings, and nothing turns it off (PRD Section 18.2 assumed a re-check at next login).
- Biometrics are per device, not per student: a student who registered a laptop but checks in on a phone will always need facilitator override unless the phone is registered too. Open question to settle before real rollout: whether Account Settings supports registering multiple devices or a new registration replaces the old one.
- The app has no fingerprint *login* screen — only device registration. There is no confidence score or GPS in the code yet for attendance to change (consistent with GPS/confidence being deferred).
- Test accounts with emails starting `s3-` were left in the local dev database and are to be removed.

## Stage 4 — notification backbone built

- Domain events publish once and listeners run after commit, asynchronously, so a rolled-back change sends nothing and a failing listener can't break the request. Notifications are per person per institution; only active members receive them, never the actor; duplicate events notify once; rows written in a batch for later broadcasts; read notifications purged after 180 days.
- In-app API (list, unread count, mark read, mark all read) plus a bell, dropdown and Notifications page polling every 45 seconds. Email goes through one sender interface chosen by `EMAIL_PROVIDER`: `log` (default, nothing sent), `smtp`, `brevo-api`, `resend-api`; background sending, 5-second timeouts, 3 attempts; daily cap on notification emails (account emails still attempted); by default only attendance-override notifications are emailed. The cap counter is in memory (resets on restart, not shared across instances) — accepted for pilot scale.
- Security fix found: the old `EmailService` logged every email body at INFO, including password-reset and sign-in links; now only the `log` provider writes bodies.
- Code reality corrections: the notification package was empty and no events/listeners existed at the time; a comment in `CadenceApplication` described notification/audit listeners and three scheduled jobs that don't exist and was corrected (verify which scheduled jobs actually exist, including `TokenCleanupJob`, before relying on them).

## Stage 5 — deployment

- Deployment is its own stage (`stage5-deployment-build-prompt.md`): Dockerfile, Flyway replacing the hand-run SQL migrations, env-based secrets incl. JWT keys, CI, and auto-deploy gated on green CI.
- Email in deployment should use an HTTPS API provider because some hosts block SMTP ports; Gmail SMTP on a dedicated account only for local dev/demo.
- Flyway's baseline must be generated after all pending migrations are merged, so every table is included.
- Decision (2026-10-15, supersedes the AWS EC2 target): target Oracle Cloud's Always Free VM (ARM64) for deploying both frontend and backend. AWS EC2 stays the documented fallback. Domain, hostnames, registry and backup target still to confirm.

## Institution cleanup (decided 2026-10-07)

- `Institution.isActive` boolean is to be removed; `Institution.status` (`ACTIVE`/`PENDING`/`SUSPENDED`) is the single source of truth for whether an institution is usable.
- `Institution.guardianLinkageMode` and `guardianNotificationDefault` are not used anywhere in the project yet; keep-vs-remove decision pending (ideally settled before Stage 5's Flyway baseline).
- Institution status semantics: `PENDING` means an incomplete registration — the institution is operational on the platform but limited until its status becomes `ACTIVE`; `SUSPENDED` is the closed state (members blocked, platform admin still has access); `ACTIVE` is full access.
- KYC/verification (KYB) design is on hold; it needs careful thought before any prompt is written.
- Decision (2026-10-07): rename `Institution.slug` to `Institution.handle` (column rename migration, same immutability and uniqueness rules).

## Later notes

- Matching and search tooling (agreed 2026-12-22): use Postgres `pg_trgm` for fuzzy name matching (duplicate-institution warning at sign-up, bulk roster name matching, and name comparison in the future KYC/verification step), enabled through a Flyway migration after checking the host allows `CREATE EXTENSION`; use Postgres full-text search (`tsvector` plus `ts_rank`) for the learning materials vault and message search; regex stays as the validation tool. Not adopted: spaCy, Naive Bayes, ResNet. No text analysis on feedback responses (it works against the pseudonymous-feedback design), and no server-side image or face models (on-device WebAuthn was chosen so no biometric data sits on the server).
- Decision (2026-12-23): a student may hold several active cohorts in the same institution (and at several institutions) — the earlier one-active-cohort limit is dropped; the admins are alerted when a student ends up in more than one cohort at an institution (allow, but alert admin). Asked because the product targets tech schools, virtual institutions and companies running short or long trainings.