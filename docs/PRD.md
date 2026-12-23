# Product Requirements Document
## Academic Operations Platform

**Prepared for:** Semicolon Africa — Software Engineering Capstone
**Version:** 1.0
**Status:** Locked for Development

---

## 1. Problem Statement

> How might we digitize administrative operations to automate manual processes in Semicolon Africa?

Semicolon Africa currently manages attendance, assignments, and learning materials through fragmented, informal tools: paper registers, WhatsApp groups, and scattered spreadsheets. This produces no reliable single source of truth, no accountability trail, and no early warning when a student begins to disengage. This is the problem this platform solves, for Semicolon, now.

## 2. Product Vision

A configurable platform that digitises administrative operations for Semicolon Africa — attendance, assignments, and learning materials — replacing fragmented, manual tracking with a single, auditable source of truth.

This is a pilot, deliberately scoped to one institution. The goal of Phase 1 is not to prove a broad market thesis but to get the platform in front of real users at Semicolon, learn from actual usage, and iterate. Success at this stage is measured by whether the platform genuinely reduces administrative burden and improves outcomes for Semicolon's students, facilitators, and management — not by how many other institutions could theoretically adopt it.

The architecture — a modular monolith with clean, API-first service boundaries — is still built deliberately rather than quickly, because good architecture at small scale costs little and preserves optionality: if the Semicolon pilot validates the approach, the same foundation can extend to a more efficient, more broadly applicable product later, without a rewrite. That later product is a stated ambition, not a current commitment, and it is not designed for in this document beyond the architecture choices that keep it possible (Section 5).

This PRD documents the Semicolon pilot (Phase 1) in full detail. Anything beyond it — additional institutions, additional modules, a broader market — is future iteration, contingent entirely on what Phase 1 teaches, and is named only at the level of "this is where good architecture leaves the door open," not designed as a parallel scope.

## 3. Target Users

| Role | Description |
|---|---|
| Student | Enrolled learner in a cohort |
| Facilitator | Teaches and manages sessions and assignments; may also hold management access |
| Management | Institution-wide oversight and analytics |
| Guardian | Parent/sponsor with consented, scoped visibility into a linked student |
| Super Admin | Platform-level configuration across institutions |

Users may hold multiple roles simultaneously (e.g., a facilitator who is also management).

## 4. Scope

### 4.1 In Scope (MVP — Phase 1)

- Multi-strategy attendance verification (QR code, session code, combined, GPS-tuned geofencing)
- Student, facilitator, and management profile images and document uploads via a shared, provider-agnostic file storage abstraction (Cloudinary — Section 5)
- Institution network IP matching, a purely server-side additive confidence signal (Section 6.11)
- On-device biometric verification (WebAuthn), mandatory where the device supports it, graceful fallback otherwise (Section 6.12)
- Device fingerprint history — soft, pattern-based device-sharing detection (Section 6.10)
- Attendance duration tracking (check-in/check-out, auto-checkout at session close)
- Presence heartbeat with incomplete-departure flagging (Section 6.9)
- GPS and presence consent, disclosed in plain language before first use, versioned for re-consent (Section 6.5)
- Assignment lifecycle management with auto-generated submission tracking
- Subject-level facilitator assignment within a cohort — a facilitator may teach one or several distinct subjects to the same cohort; a cohort may have several facilitators, each owning a different subject (Section 4.4)
- Assignment submission via link or file upload (validated file types, size-capped)
- Facilitator-defined automated code checks via GitHub Actions (CI/CD signal, review aid — Section 7.1)
- Fork validation and self-hosted code similarity detection (Sections 7.1, 7.1.1)
- Lightweight submission scoring (PASS / NEEDS_REVISION / FAIL) — not a full gradebook
- Assessment engine — single/multiple choice, deterministic auto-grading, server-side time enforcement (Section 7.2)
- Learning materials vault
- Calendar view (Sessions and Assignment deadlines, read layer over existing data)
- Role-based dashboards and analytics
- Attendance pattern detection (at-risk flagging)
- Cross-domain performance inference (Section 13.3)
- Cohort activity feed
- Broadcast messaging (one-way announcements, cohort or institution-wide scope)
- Event-driven notification backbone (domain events → in-app Notification; SMS/email channels stubbed for later activation)
- Session-to-learning linkage
- Unified feedback and survey system, pseudonymous and multi-entry by design
- Guardian/sponsor access with configurable consent model
- Dispute resolution workflow
- Audit logging (indefinite retention)
- NDPR-aligned consent and GPS data retention (90-day purge)
- Six fixed management/self-service reports, including student transcript export (PDF/Excel)

### 4.2 Sequenced to Later Phases (Not Rejected — Timeline and Risk-Driven)

These are genuinely within the problem statement's scope ("administrative operations... in Semicolon Africa") and are architected for, not excluded from the pilot's future — but sequenced after Phase 1 validation, for the reasons stated. Whether they are ever built depends entirely on what Phase 1 shows, not on a pre-committed roadmap:

- **Fee/Finance management** — introduces payment-handling risk (gateway integration, webhook reliability, refund/arrears logic) and an estimated 4–6 week build addition unsupported by the current MVP timeline. Phase 2, contingent on pilot outcomes funding the additional build and sales-cycle risk this tier of work carries.
- **HR/Payroll** — also genuinely in-scope for "administrative operations," sequenced later than Finance because it serves a different user (institutional back-office staff) than the MVP's primary users (students, facilitators, management, guardians), giving it lower immediate validation value at the pilot stage.
- **Timetable/scheduling engine** — a true constraint-satisfaction scheduler (auto-generating schedules around teacher/room availability) is separate, harder work than the MVP's calendar view and is sequenced to Phase 2.
- **Library/Transport** — the one item not applicable to any phase of a bootcamp-style pilot; would only become relevant if the platform later expanded to serve traditional K-12 schools, itself a separate, unconfirmed expansion decision.

### 4.3 Explicitly Out of Scope (Architectural Decisions, Not Timeline-Driven)

- Peer-to-peer or group chat — broadcast messaging (one-way, Section 4.1) serves the cross-cohort visibility goal without competing with WhatsApp
- File preview in-browser — upload/download only
- Native mobile application — resolved the BSSID/native-API dependency by removing the need for it (Section 5)
- RFID and Wi-Fi BSSID verification — documented future work, requires native mobile capability not built in MVP
- Real-time WebSocket layer — deferred until a paying customer requires it; polling/event-driven in-app notification serves MVP needs
- Custom/configurable report builder — six fixed reports cover MVP reporting needs
- AI-based grading (essays, code quality, subjective evaluation) — the Assessment engine and CI/CD checks are deliberately limited to deterministic, objective criteria; subjective grading remains a human, facilitator-owned decision

### 4.4 Subject-Level Facilitator Assignment

A `Cohort` (e.g. "Backend Engineering Cohort 24") is a container, not a single undifferentiated stream of teaching — it comprises distinct subjects ("JavaScript Fundamentals," "Database Design," "System Design"), each potentially run by a different facilitator, or by the same facilitator running more than one.

```
Subject
  └── id
  └── institutionId FK       — institution-scoped, reusable across cohorts
                                (Cohort 24 and Cohort 25 may both run
                                "Database Design" without redefining it)
  └── name
  └── description
  └── isActive

FacilitatorCohort
  └── id
  └── facilitatorId FK
  └── cohortId FK
  └── subjectId FK           — a facilitator is assigned per subject
                                WITHIN a cohort, not per cohort as a whole
  └── assignedAt
  └── isActive
```

The uniqueness constraint on `FacilitatorCohort` is three-way — `(facilitator, cohort, subject)` — not two-way. This is what allows one facilitator to hold multiple valid assignments in the same cohort (one row per subject they teach) while still preventing the same facilitator being double-assigned to the identical subject twice.

**Resolved (see Sections 6.4, 7, 13.3):** `Session` and `Assignment` now reference `Subject` directly, not `Cohort` alone — attendance and submission data is genuinely subject-scoped, and pattern detection (`AttendanceFlag`, `PerformanceInference`) runs at the subject level before rolling up to a cohort-wide aggregate. Full detail and rationale documented at the point each entity is defined, rather than repeated here.

## 5. Architecture Decisions

| Decision | Rationale |
|---|---|
| Modular monolith for MVP (not microservices, yet) | Single developer, capstone timeline; clean module boundaries preserve a deliberate extraction path to microservices as individual modules (Finance, HR, Timetable) mature and require independent scaling, deployment, or team ownership — avoids premature operational overhead now while not foreclosing that evolution |
| Single web frontend (React/Next.js), no native mobile | Avoids dual-codebase burden; resolves BSSID/native-API dependency by removing the need for it |
| QR + Session Code + GPS as primary verification | Fully browser-compatible; no hardware or native app dependency |
| Haversine formula for geofencing | Industry-standard for building/room-scale distance checks; Vincenty's added precision is irrelevant at this scale and costs more compute |
| Hall-level GPS reference points (not school-level) | Room-level precision catches "wrong building, same campus" cases a single school-wide coordinate would miss |
| Feedback as one merged entity, no unique constraint | Enables multi-entry anonymity technique — removes the 1:1 mapping between "a student had feedback" and "an identifiable record exists" |
| Guardian consent as configurable per institution | Adult learners (Semicolon) require student-controlled soft consent; minors (secondary school context) require institution-mandated linkage |
| AuditLog separate from CohortEvent | CohortEvent is user-facing activity; AuditLog is compliance/security-relevant and persists independently of entity changes |
| Event-driven internal architecture (domain events → multiple listeners) | A single domain event (e.g., AssignmentPublished) fans out to Notification, CohortEvent, and AuditLog independently. Adding a future SMS/email channel becomes a new listener, not a rewrite of every producing service — directly supports the "modules bake on without a rebuild" vision |
| Modular monolith with clean service boundaries, extractable to microservices later | Chosen specifically so Finance, HR, and Timetable modules can be added in later phases without re-architecting the core, and so any module can later be pulled out into its own service once it needs independent scaling or deployment — the deliberate technical enabler of the SaaS vision stated in Section 2 |
| Cloudinary for file storage (profile images, Material uploads, Submission file uploads) | Single API covers both image transformations and raw document storage via `resource_type: auto`, versus S3's generic-storage-only approach requiring separate handling per file type; minimal setup (one API key, no IAM/bucket policy configuration) fits the solo-developer timeline. A `FileStorageService` interface abstracts the provider, so a future switch to S3 touches one implementation class, not every calling module |
| Enums live in their module-owning package, not `common` | e.g. `Role` → `user/enums`, `AttendanceStatus` → `attendance/enums` — each enum has one clear domain owner in nearly every case; forcing them into `common` by default creates fake ownership and unnecessary inter-module imports. `common` is reserved for genuinely cross-cutting concerns used across most or all modules (`BaseEntity`, `ResourceNotFoundException`) — not a default dumping ground for anything unclear |

## 6. Attendance Verification — Detailed Design

### 6.1 Verification Flow — QR Routing, Code Verification, Layered Confirmation

**Corrected from earlier design:** QR is not a verification method equivalent to the session code — it is a **routing mechanism**. This distinction was previously conflated (`QrCodeStrategy` implied QR and Code were alternative, interchangeable verification strategies); the actual, confirmed design separates them cleanly:

```
1. QR CODE (routing only)
   — Unique per Session/ResumptionSession (qrToken field)
   — Scanning it deep-links the student directly to the correct
     attendance-entry page for THAT specific session — eliminates
     any chance of submitting against the wrong subject or day
   — Contains NO verification code — routing only, never a credential

2. SESSION/RESUMPTION CODE (the actual credential)
   — Spoken aloud or displayed by the facilitator/admin, separately
     from the QR — "called out," not embedded in the QR
   — Student manually enters it on the page the QR routed them to
   — This is the real verification step — two independently
     communicated proofs (saw the right QR, knew the separately
     shared code), not one mechanism doing double duty

3. WEBAUTHN (fingerprint/Face ID) — capability-gated, never mandatory
   — Applies identically at both tiers (class Session and
     ResumptionSession) — Section 6.12's fallback rule is unchanged
     by this flow: required only where User.webAuthnCapable = true,
     graceful Code-only fallback otherwise

4. GPS — soft signal, non-blocking, both tiers
   — Contributes to confidence scoring only; absence or presence
     never gates completion on its own (Section 6.2)
```

This four-layer flow applies identically to both class `Session` attendance and `ResumptionSession` (campus-level) attendance — the QR+Code pairing is the universal minimum at both tiers; WebAuthn and GPS layer on as additive confidence, never hard requirements, at either tier.

```
Session / ResumptionSession
  └── ...existing fields
  └── qrToken: String, unique   — routing only; the QR image encodes a
                                   URL built from this token
                                   (e.g. cadence.app/attend/{qrToken})
  └── sessionCode / resumptionCode: String   — the actual credential,
                                                 unchanged from earlier design
```

RFID and Wi-Fi BSSID remain documented as production-target future work, requiring native mobile capability not built in MVP.

### 6.2 Confidence Scoring

```
Session/Resumption Code verified            → +40 points
GPS in geofence (Hall radius, Haversine)    → +40 points
GPS accuracy < 20m                          → +10 points
Multi-sample GPS reading (3+ samples)       → +10 points
isMocked = true                             → hard reject
─────────────────────────────────────────────────────────
Score ≥ 80   → PRESENT, clean
Score 50–79  → PRESENT, flagged for review
Score < 50   → REJECTED
```

Note: QR contributes no points on its own — it is routing, not a verification factor. Confidence is derived from the code, GPS, and (where applicable) WebAuthn/Institution Network Matching, not from the act of scanning a QR.

A student with GPS disabled but a valid code scores 40 — below the REJECTED floor, not silently passed. This ensures the passive GPS audit layer cannot be bypassed by simply disabling location; the facilitator must manually override in that case, with the override logged and monitored (Section 6.5).

### 6.3 GPS Accuracy Tuning

- `enableHighAccuracy: true` requested explicitly
- Multiple readings sampled over 3–5 seconds; best (lowest-error) reading used
- Reject-and-reprompt when accuracy exceeds 50m

### 6.4 Session Reference Points

Each `Session` references a `Hall` (pre-surveyed, fixed coordinate) by default, or captures a live coordinate for one-off/outdoor sessions.

`Session` also references `Subject` (Section 4.4) — a session is always for a specific subject within its cohort, not an undifferentiated cohort-wide event. This resolves the open item previously tracked at Section 18.11: attendance data is now genuinely subject-aware, not blended across everything a cohort runs.

```
Session
  └── ...existing fields (hallId, verification mode, expiry, etc.)
  └── subjectId FK    — which subject this session belongs to
```

### 6.5 GPS & Presence Consent

Before a student's first attendance attempt, a one-time, plain-language disclosure is shown. It must describe **all** location access the platform performs, including periodic presence confirmation during an active session (Section 6.9) — not only the check-in moment. The disclosure states:

- Location is accessed when marking attendance, and periodically (every 5–10 minutes) while a session the student has checked into remains open
- Location access stops the moment the student checks out or the session closes — it never runs outside an active, checked-into session
- Location is never accessed on days the student has not marked attendance
- Raw coordinates are purged after 90 days (Section 9); only the derived verification outcome persists

`User.gpsConsentGiven`, `gpsConsentTimestamp`, and `gpsConsentVersion` record this. Any change to what the platform actually accesses requires a new `gpsConsentVersion` and re-consent — consent captured against an older, narrower description does not carry forward to broader access.

A student who declines is routed to code/QR-only verification, capped at FLAGGED status — never CLEAN — since the passive GPS audit layer is permanently unavailable to them, not just absent for one session. Declining also disables heartbeat presence tracking for that student; their records carry `INCOMPLETE_DEPARTURE` by default rather than a measured duration.

### 6.6 Manual Override

A facilitator may manually mark a student present when verification fails or GPS is unavailable, recorded as `MANUAL_OVERRIDE` with a mandatory reason. To prevent this becoming an integrity bypass, override frequency is governed by two deliberately different numbers:

| Number | Meaning |
|---|---|
| **10%** | *Target* (Section 15). The rate at which the platform is considered to be working well — most attendance verifying cleanly without human intervention. A healthy system trends toward this. |
| **15%** | *Alert threshold*. The rate at which a facilitator's override usage triggers a management review flag. |

The gap between them is intentional tolerance: alerting at exactly the target would fire constantly on normal variation. A facilitator sitting between 10% and 15% is above target but not flagged; above 15% is treated as a pattern warranting review, not an automatic accusation.

Review flags route to a Management user **other than** the facilitator who triggered them, or to Super Admin where no other Management user exists — a facilitator holding both roles (Section 3) can never review their own override pattern. The routing decision is recorded in `AuditLog`.

### 6.7 Attendance Duration Tracking

`AttendanceRecord` captures both `checkInAt` and an optional `checkOutAt`, with `durationMinutes` computed between them. Session close (manual or automatic expiry, Section 6.8) auto-checks-out any student still marked present, so duration is always captured without requiring a second deliberate action from most students. Early leavers may check out manually.

### 6.8 Manual Session Close

A facilitator may close a session's attendance window before its scheduled expiry (`Session.closedAt`, `closedBy: FACILITATOR`), preventing late marks after they've moved on. Sessions not manually closed expire automatically (`closedBy: SYSTEM_EXPIRY`). No `AttendanceRecord` may be created after either closure event.

### 6.9 Presence Heartbeat & Incomplete Departure

Point-in-time verification confirms a student was present at check-in; it does not confirm they remained. While a session is active, the student's browser sends a lightweight "still here" ping every 5–10 minutes. This is a probabilistic proxy, not a certainty — a backgrounded tab or locked phone stops pings without necessarily meaning the student left — but a persistent gap in the ping record is a visible, honest signal rather than a silently clean duration figure.

```
AttendanceRecord
  └── ...existing fields
  └── lastHeartbeatAt: nullable datetime
  └── heartbeatGapDetected: Boolean
```

If a student never checks out and the session auto-closes with no recent heartbeat, the record is flagged `INCOMPLETE_DEPARTURE` rather than silently credited with full-session duration — visible to the facilitator as a data-quality signal worth a look, not hidden inside a clean-looking number.

**Consent implication:** because heartbeat pings run for the session's duration rather than a single moment, the consent disclosure in Section 6.5 covers periodic presence confirmation explicitly, not just the check-in moment. A student who declines location consent has heartbeat tracking disabled entirely (Section 6.5), meaning their attendance records carry `INCOMPLETE_DEPARTURE` by default rather than a measured duration — an accepted consequence of declining, not a penalty.

**Heartbeat timing authority:** gaps are measured using **server-received timestamps only**, never device-reported time — consistent with the deadline and session-close rules elsewhere in this section. A device with an incorrect clock cannot manufacture or mask a gap. Any ping received after `Session.closedAt` is discarded rather than recorded, so closure is a hard boundary and `INCOMPLETE_DEPARTURE` evaluation stays deterministic.

### 6.10 Device Fingerprint History

Device-based verification confirms a device was present, not a specific person — a second device left on-site, or handed to someone else, defeats every mechanism above. Rather than blocking device changes outright (a student's phone can legitimately break, requiring temporary use of another device), the platform tracks device usage patterns per student and flags pattern breaks, not single events.

```
DeviceFingerprint
  └── id
  └── userId FK
  └── fingerprintHash        — derived from browser/device signals
  └── firstSeenAt, lastSeenAt
  └── useCount
  └── isTrusted: Boolean     — true after consistent repeated use

AttendanceRecord
  └── ...existing fields
  └── deviceFingerprintHash
  └── deviceFlagReason: nullable ENUM (NEW_DEVICE, UNTRUSTED_DEVICE, RAPID_DEVICE_SWITCH)
```

A new device is never rejected outright — it is logged as `NEW_DEVICE` (soft, informational) and becomes trusted automatically once used consistently, matching the legitimate "my phone broke" case. What surfaces for review is a device already strongly trusted to a *different* student (`UNTRUSTED_DEVICE`), or attendance alternating across multiple unrelated devices with no consistent pattern (`RAPID_DEVICE_SWITCH`) — the fraud signature, not the ordinary act of switching phones. Fingerprinting is a soft signal, not a cryptographic identifier, and is treated with the same honesty as GPS and QR: it raises the cost of credential sharing and makes the pattern visible, it does not make fraud structurally impossible.

### 6.11 Institution Network Matching

Unlike GPS, a request's source IP address cannot be spoofed to falsely originate from Semicolon's network — a VPN or proxy makes a device appear to be on a *different* network, which fails this check, it cannot make a device appear to be on Semicolon's actual network without genuinely routing through it. This makes IP matching a rare purely server-side signal with no client-trust weakness at all, sidestepping the browser-API limitations that constrain GPS and BSSID entirely.

```
InstitutionNetworkRange
  └── id
  └── institutionId FK
  └── ipRangeCidr          — Semicolon's known, stable public IP or CIDR block
  └── description           — e.g. "Semicolon Lagos — primary fiber connection"
  └── isActive

AttendanceRecord
  └── ...existing fields
  └── requestIpAddress
  └── matchedInstitutionNetwork: Boolean

DeviceFingerprint
  └── ...existing fields (Section 6.10)
  └── typicalIpRange: nullable      — learned per device over time, not hardcoded
  └── lastKnownIp: nullable
```

**Honest limitation:** a student on mobile data instead of campus Wi-Fi will not match, despite being genuinely on-site — mobile data does not route through Semicolon's network. A non-match therefore means nothing on its own; a match is a strong positive signal, contributing an additional confidence-score bonus, never a blocking requirement, consistent with the non-punitive philosophy applied to every other soft signal in this section. At the device level, a trusted device suddenly connecting from a network wildly outside its learned `typicalIpRange` contributes to the same `RAPID_DEVICE_SWITCH`-style anomaly detection already defined in Section 6.10, one more dimension of the same pattern-based trust model.

### 6.12 On-Device Biometric Verification (WebAuthn)

Distinct from the body-scan concept named and rejected in Section 6.13: this uses the student's own phone's existing fingerprint sensor or Face ID (via the WebAuthn standard) to confirm the person submitting attendance is the registered owner of the logged-in device. The biometric match happens entirely on-device — the platform never receives, stores, or processes any biometric data itself, only a cryptographic confirmation of a successful local match. This is the same mechanism already standard in banking apps, not novel or exotic technology.

```
User
  └── ...existing fields
  └── webAuthnCapable: Boolean       — detected at registration/first login, not self-reported
  └── webAuthnRegisteredAt: nullable

AttendanceRecord
  └── ...existing fields
  └── webAuthnVerified: Boolean
```

**Capability-aware, mandatory where supported:**

| Device capability | Behavior |
|---|---|
| `webAuthnCapable = true` | **Required** on every attendance mark, no exceptions — strongest available proof of device ownership |
| `webAuthnCapable = false` | Falls back to the existing QR/Code + GPS layered system unchanged (Section 6.1–6.4) — never penalized, never flagged as suspicious for lacking the hardware |

Capability is detected automatically at first login, not self-reported by the student — avoiding both a dishonest opt-out and a silent, unexplained degradation in experience for students on older or budget hardware, which is common in this context and would otherwise surface as a confusing, undiagnosed failure partway through the pilot.

**What this proves, stated precisely:** device-ownership authentication, strengthening the exact credential-sharing weakness named in Section 6.10 — a borrowed device generally cannot also pass its owner's biometric sensor. It does not prove physical presence in the building on its own; it is a strengthening layer on top of the existing verification stack (Section 6.1–6.4), not a replacement for it.

### 6.13 Named Future Direction: Biometric Presence Verification (Not Scoped, Not Built)

This is a materially different concept from Section 6.12's on-device WebAuthn — a body-scan/biometric door-sensor system (the technology class used in professional sports Electronic Performance and Tracking Systems), which would verify the specific person's physical presence directly, not merely confirm device ownership. Named here explicitly as an extreme future direction, not a roadmap item, for reasons distinct from the timeline/risk sequencing used elsewhere in this document:

- Capital-expenditure hardware and facilities installation, outside any software development scope
- Biometric data of this kind carries materially higher legal and consent obligations than the on-device WebAuthn approach in Section 6.12, which never transmits biometric data anywhere; the soft-consent and purpose-specific consent models built for GPS and guardian access do not meet this bar
- Directly reverses the consent-driven, anti-surveillance design philosophy held consistently throughout this PRD (Sections 6.5, 8, 9)

This is documented so the idea is captured, not lost — but any future work in this direction requires a separate legal, ethical, and infrastructure decision process before any design begins, not an extension of the current architecture.

## 7. Assignment Lifecycle

```
Assignment status:   DRAFT → PUBLISHED → OPEN → CLOSED
Submission status:   PENDING → SUBMITTED → LATE_SUBMITTED → MISSING → REVIEWED
Extension status:    PENDING_APPROVAL → APPROVED → DENIED
```

`Assignment` references `Subject` (Section 4.4), not just `Cohort` — resolving the same open item as `Session` (Section 6.4, formerly tracked at 18.11). A cohort running several subjects has assignments correctly attributed to the specific subject they belong to, not blended into one undifferentiated cohort-wide stream.

```
Assignment
  └── ...existing fields (cohortId, deadline, status, etc.)
  └── subjectId FK    — which subject this assignment belongs to
```

- Publishing an assignment auto-generates one `Submission` record per enrolled student
- A nightly job flips `PENDING` to `MISSING` at deadline — operates only on records still `PENDING`, avoiding race conditions with in-flight submissions
- Resubmission capped at 3 attempts before deadline
- Assignment content soft-locks after the first submission exists; only deadline extension and clarification notes are permitted post-lock
- Submission accepted via external link (GitHub, Notion, Drive) or direct file upload — type-whitelisted (PDF, DOCX, PPTX, ZIP, images), size-capped, matching the validation pattern already used for `Material`
- Facilitator sets `evaluationStatus` (NOT_REVIEWED / PASS / NEEDS_REVISION / FAIL) with an optional `evaluatorNote` — a lightweight scoring layer, deliberately not a weighted-average gradebook

### 7.1 Automated Code Checks (CI/CD Signal)

For coding assignments, a facilitator may attach automated checks rather than relying solely on manual code review:

1. Facilitator writes real unit tests and a `grade.yml` GitHub Actions workflow in a template repository, marked as a GitHub **Template Repository**. `AssignmentCriteria.clonedFromCriteriaId` allows starting from a prior assignment's criteria to reduce repeat setup effort.
2. Student uses the template — GitHub creates a new, independent repository fully owned by the student's personal account, with the test file and workflow inherited automatically. No fork, no shared history, no ownership transfer.
3. On first use, the student installs the platform's GitHub App (one-time only, all future assignments), granting narrow, revocable permission: trigger workflow runs and read results — nothing else, no code access, no admin rights. `User.githubAppInstalled` tracks this.
4. Student submits their repository link as their `Submission`.
5. Facilitator clicks "Run Checks" once for the whole cohort. The platform calls GitHub's `workflow_dispatch` API per student repository — no cloning, no execution on platform infrastructure; GitHub runs the tests on its own infrastructure.
6. GitHub returns a run ID immediately per trigger. On completion, a signed webhook (HMAC-verified) reports the result, matched to the correct `Submission` via the run ID.
7. `CiCdResult` is written (PASSED / FAILED / ERROR), with a link to full GitHub logs.
8. A domain event notifies every student whose check FAILED, without waiting for facilitator review.

**Fork validation.** The template flow (step 2) guarantees a genuinely independent repository, but does not by itself prevent a student from instead forking a classmate's already-completed repo and submitting that. GitHub's repository API distinguishes this reliably: a template-generated repo returns `fork: false` with no parent reference, while a genuine fork returns `fork: true` with a `parent`/`source` link back to its origin. Before a submitted repository link is accepted (or at "Run Checks" time), the platform validates this via `GET /repos/{owner}/{repo}`:

```
Submission
  └── ...existing fields
  └── repoValidationStatus: ENUM (VALID, FORK_REJECTED, NOT_A_REPO, ERROR)
  └── repoValidatedAt: datetime

AssignmentCriteria
  └── ...existing fields
  └── allowForks: Boolean, default false   — per-assignment override for the rare case
                                              a facilitator legitimately wants forking
                                              (e.g. an open-source contribution assignment)
```

A submission resolving to `fork: true` is rejected at validation time with a clear message directing the student to use the template button and resubmit — the same domain-event notification pattern as every other rejection in this system, firing immediately rather than surfacing only when the facilitator later runs checks.

**Residual gap: cloned, history-stripped copies.** Fork detection stops the visible, GitHub-tracked version of this problem. It does not catch a student who clones a classmate's repo locally, strips git history, and pushes it as a fresh instance of the template — this produces a clean `fork: false` result with no visible trail, because the copying happens outside GitHub's own tracking. This is a different problem — code similarity, not repository provenance — addressed by a separate check, Section 7.1.1.

#### 7.1.1 Code Similarity Detection

Rather than building custom similarity analysis, the platform integrates **JPlag**, an established, free, self-hostable tool purpose-built for this exact problem in educational contexts. This follows the same build-vs-buy discipline already applied to CI/CD execution (Section 7.1) — using an existing, proven tool rather than reinventing token-based code comparison.

```
CodeSimilarityCheck
  └── id
  └── assignmentId FK
  └── triggeredBy FK               — facilitator who ran it
  └── status: ENUM (RUNNING, COMPLETED, FAILED)
  └── triggeredAt, completedAt

CodeSimilarityResult
  └── id
  └── checkId FK
  └── submissionAId FK
  └── submissionBId FK
  └── similarityPercentage: decimal
  └── matchedSegmentsUrl: nullable   — link to JPlag's generated HTML comparison view
  └── reviewStatus: ENUM (NOT_REVIEWED, REVIEWED_NO_CONCERN, FLAGGED_FOR_DISPUTE)
```

**Flow:**

1. Facilitator clicks "Check Similarity" once per assignment, after the deadline has passed — comparing incomplete, in-progress work produces noise rather than signal, so this deliberately does not run pre-deadline
2. The platform runs JPlag self-hosted, comparing every `Submission`'s repository pairwise — student code never leaves the platform's own infrastructure, consistent with the data-handling posture established for the GitHub App (Section 7.1)
3. Results return as pairwise similarity percentages; a configurable threshold (informed by JPlag's own published guidance — roughly 0–5% is normal overlap, 40%+ warrants a human look) surfaces pairs worth reviewing
4. Facilitator reviews flagged pairs via JPlag's side-by-side comparison view, marking each `REVIEWED_NO_CONCERN` or `FLAGGED_FOR_DISPUTE`
5. A `FLAGGED_FOR_DISPUTE` result can be escalated directly into the existing `Dispute` workflow (Section 8) rather than a separate resolution path

**Hard boundary, stated in JPlag's own documentation and adopted here without exception:** a similarity score is never itself a finding of plagiarism — it is a prompt for human review. The facilitator's judgment closes the case, identical in principle to CI/CD results (Section 7.1) never overriding the facilitator's own `evaluationStatus`, and Assessment auto-grading (Section 7.2) being limited to objective, deterministic scoring only.

**Named limitation, stated honestly:** JPlag compares submissions only against each other, within the cohort. It cannot detect code copied from a public GitHub repository or tutorial outside the cohort entirely. Closing that gap would require a web-scale commercial scanning service — a paid, ongoing third-party dependency that also means student code leaving the platform's own infrastructure, a materially different data-handling posture than anything else in this system. Not pursued in MVP for that reason; named here rather than left undiscussed.

**This is a review aid, not an automatic grade.** The facilitator still sets the final `Submission.evaluationStatus` themselves — a passing check confirms the code runs correctly, not that it is well-written or understood. This is a deliberate boundary: automated tests catch logic errors, not code quality, architectural judgment, or comprehension.

### 7.2 Assessment Engine

For objective, auto-gradable checks (quizzes, knowledge checks) distinct from project-based assignments:

- `Assessment` — created by a facilitator, scoped to a cohort, with a time limit and passing score
- `Question` — single-choice or multiple-choice only; no open-ended or subjective question types, since those cannot be graded deterministically
- `Option` — per question, with a correct-answer flag
- `AssessmentAttempt` — a student's submitted answers, auto-scored by comparing selections against correct-answer flags; capped at one attempt per assessment

Auto-grading is limited by design to objective question types. Essay or code-quality auto-grading is explicitly out of scope (Section 4.3) — that class of evaluation requires AI-based judgment with materially higher error risk than this platform takes on.

## 8. Guardian Access Model

| Link Type | Consent Requirement | Context |
|---|---|---|
| `REGISTERED_GUARDIAN` | Soft consent — guardian named on registration form, student confirms | Semicolon adult learners |
| `INSTITUTION_MANDATED` | None required from student | Secondary school minors |

Guardians see only their linked student's attendance %, submission rate, and open flags — in plain language, never raw technical data, never other students' information.

## 9. Compliance & Data Retention

- `User.consentGiven`, `consentTimestamp`, `consentVersion` capture NDPR-aligned general consent; `gpsConsentGiven`, `gpsConsentTimestamp`, `gpsConsentVersion` capture purpose-specific location consent (Section 6.5)
- Raw GPS coordinates on `AttendanceRecord` are purged 90 days after capture via scheduled job; derived verification outcomes (status, confidence score) persist permanently
- `AuditLog` persists indefinitely — captures overrides, approvals/denials, consent changes, dispute resolutions, report exports, deletions, and login events
- Student-owned repositories and platform GitHub App access follow the same consent-driven principle as guardian linkage and GPS: repository ownership always remains with the student, and App access is student-granted and student-revocable at any time, independent of institutional control (Section 7.1)

## 10. Reporting (MVP — Six Fixed Reports)

1. Attendance Summary
2. At-Risk Students
3. Cohort Comparison
4. Facilitator Activity
5. Feedback & Disputes Summary
6. Student Transcript — attendance history, submission history, and evaluation/assessment outcomes for a single student; self-service exportable, distinct from the other five in being student-facing rather than management-facing

Each exports as PDF and Excel. No custom report builder in MVP.

## 11. Logging Standard

All service-layer code uses SLF4J — no silent catches, no `printStackTrace()`.

| Level | Usage |
|---|---|
| ERROR | Unexpected failures — DB errors, unhandled exceptions, integrity violations |
| WARN | Expected-but-notable — rejected verification, denied extension, low confidence score |
| INFO | Significant business events — session opened, assignment published, purge job completed |
| DEBUG | Detailed flow tracing — disabled in production |

## 12. Event-Driven Notification Architecture

Domain events are published internally when significant actions occur (assignment published, submission reviewed, attendance flagged, extension resolved, feedback resolved, dispute resolved, material uploaded, deadline approaching, guardian link requested, CI/CD check completed). Each event fans out to one or more independent listeners:

```
Domain Event → NotificationListener → Notification (IN_APP now; SMS/EMAIL channel stubbed)
             → CohortEventListener  → CohortEvent (existing activity feed)
             → AuditLogListener     → AuditLog (existing compliance trail)
```

The `Notification` entity stores `channel` as IN_APP, SMS, or EMAIL — only IN_APP is active in MVP. Activating SMS/EMAIL later requires adding a new listener, not modifying any producing service, directly supporting the modular "bake on" architecture goal.

### 12.1 Broadcast Messaging

Management or facilitators may publish one-way announcements (`BroadcastMessage`), scoped to a single cohort or institution-wide, delivered through the same event backbone as a `Notification` to every user in scope. This is deliberately one-directional — no reply, no thread, no peer-to-peer messaging — serving cross-cohort visibility (shared announcements, joint events) without introducing chat (Section 4.3).

## 13. Calendar View, Submission Scoring & Learner Analytics

**Calendar view** is a read layer over existing `Session` (date, time, hall, cohort) and `Assignment.deadline` data — no new entity required, low build cost, closes a real visibility gap for students and facilitators.

**Submission scoring** extends `Submission` with `evaluationStatus` (NOT_REVIEWED / PASS / NEEDS_REVISION / FAIL) and `evaluatorNote` — deliberately lightweight, not a gradebook. No weighted averages, no GPA computation, no report card templates; those remain Phase 2 (Section 4.2).

### 13.1 Feedback & Survey (Unified)

Organic, open-ended feedback and structured, facilitator-initiated surveys are handled by a single entity family rather than two parallel systems, since both serve the same underlying purpose — capturing opinion, not grading correctness:

```
Feedback
  └── ...existing fields (studentId, sessionId, type, rating, comment, isAnonymous, status, resolutionNote)
  └── formId              nullable FK — set only when this is a structured survey response
  └── structuredAnswers   nullable JSON — {questionId: answer}, only when formId is set

FeedbackForm
  └── id
  └── createdBy FK          — facilitator or management
  └── title
  └── scope: ENUM (COHORT, INSTITUTION_WIDE)
  └── questions: JSON       — [{id, text, type: RATING | SINGLE_CHOICE | SHORT_TEXT}]
  └── isActive
  └── createdAt
```

Organic feedback (`formId` null) retains the existing anonymity and multi-entry rules unchanged. A survey response is still just a `Feedback` row — same review lifecycle (`SUBMITTED → REVIEWED → ACTIONED`), same anonymity model — grouped and aggregated by `formId` for reporting.

### 13.2 Learner Performance Metrics

A computed view, not new storage, consistent with the platform's discipline of deriving figures live rather than persisting running totals:

```
assignmentAverage       → mean of PASS(100)/NEEDS_REVISION(50)/FAIL(0) across evaluated Submissions
assessmentAverage       → mean of percentageScore across AssessmentAttempts
attendanceRate          → existing calculation, unchanged
overallPerformanceScore → weighted blend (weights configurable per institution)
```

Surfaces as an additional panel on existing student/facilitator/management dashboards.

### 13.3 Cross-Domain Performance Inference

Beyond single-metric dashboards, a nightly job correlates attendance, assignment, and assessment data together, following the same rule-based, deterministic philosophy as `AttendanceFlag` — no predictive machine learning, since no historical outcome data yet exists to train against (Semicolon is the first pilot cohort; a predictive model requires labeled past outcomes this platform does not yet have).

Now that `Session` and `Assignment` are subject-scoped (Sections 6.4, 7), pattern detection runs **per subject**, not only as a cohort-wide blend. This is the resolution to the concern originally raised at what was tracked as Section 18.11: a student attending every "Database Design" session while skipping every "System Design" session must not average out to an unremarkable 50% and go unflagged — the pattern belongs to a specific subject, and detection needs to see it there, not after it has already been diluted into a cohort aggregate.

```
AttendanceFlag
  └── ...existing fields
  └── subjectId FK    — nullable; populated when the flag concerns a
                         specific subject's session pattern, null for
                         genuinely cohort-wide patterns (e.g. missing
                         every session across every subject)

PerformanceInference
  └── id
  └── studentId FK
  └── cohortId FK
  └── subjectId FK       — nullable; a COMBINED_RISK or DECLINING_TREND
                            inference is computed per subject where the
                            underlying data is subject-scoped (assignment
                            and attendance), null only for the aggregate,
                            cohort-wide roll-up view
  └── inferenceType: ENUM (COMBINED_RISK, DECLINING_TREND, STRONG_PERFORMANCE)
  └── triggerMetrics: JSON       — snapshot of the three metrics at detection time
  └── riskLevel: ENUM (LOW, MEDIUM, HIGH)
  └── detectedAt
  └── status: ENUM (OPEN, ACKNOWLEDGED, RESOLVED)
  └── note: nullable
```

**The rule, stated precisely:** the nightly job computes inference at the subject level first, then separately computes a cohort-wide aggregate as its own distinct record (`subjectId = null`) — the aggregate is a genuine roll-up of the subject-level signals, not a re-blending of raw attendance/assignment numbers that would recreate the exact averaging problem this resolution exists to prevent. A facilitator reviewing their own subject sees only the flags that belong to it; management sees both the per-subject detail and the cohort-wide picture.

Example rules: combined low attendance and low assignment average **within one subject** triggers `COMBINED_RISK` for that subject; a downward trend across two or more metrics over three consecutive weeks triggers `DECLINING_TREND`; consistently strong performance triggers a positive `STRONG_PERFORMANCE` flag — recognition, not only risk detection. True predictive modeling (estimated likelihood of failure/dropout) is named explicitly as Phase 2+, contingent on at least one full cohort cycle producing real outcome data to learn from — a data availability blocker, not a timeline one.

## 14. Entity Summary (37 Entities)

Institution, User, Cohort, CohortEnrollment, CohortInviteCode, FacilitatorCohort, Subject, Hall, Session, AttendanceRecord, AttendanceFlag, Assignment, Submission, ExtensionRequest, Material, CohortEvent, Feedback, Guardian, GuardianStudentLink, Dispute, AuditLog, Notification, AssignmentCriteria, CiCdResult, Assessment, Question, Option, AssessmentAttempt, BroadcastMessage, FeedbackForm, DeviceFingerprint, PerformanceInference, CodeSimilarityCheck, CodeSimilarityResult, InstitutionNetworkRange, RefreshToken, BlacklistedToken

`CohortEnrollment`, `CohortInviteCode`, `RefreshToken`, and `BlacklistedToken` were built during implementation (Sections 18.1's self-registration flow and JWT logout design) but had not previously been added to this list — corrected here to keep the PRD's entity count accurate against the actual codebase, not just the original design.

Full field-level detail in the accompanying ERD.

## 15. Success Metrics

| Metric | Target |
|---|---|
| Time-to-mark-attendance | Under 15 seconds |
| Manual override rate | Under 10% of attendance submissions (target; 15% is the separate alert threshold — see Section 6.6) |
| Assignment submission rate | Measurable increase vs. pre-platform baseline |
| Flag resolution time | Tracked, trending down over time |
| Onboarding time (new institution) | Under 1 day to first live session |
| Report generation frequency | Tracked as adoption signal |

## 16. Financial Viability

### 16.1 Semicolon's Role, Stated Precisely

This is a pilot at one institution. Its purpose is to validate — with real users, not projections — that attendance verification, assignment lifecycle management, and analytics genuinely reduce administrative overhead and improve outcomes at Semicolon specifically. It is not expected to generate revenue, and no broader market claim is being made at this stage.

### 16.2 Phase 1 — Validation, Not Revenue

At Semicolon, the platform is operated as internal infrastructure, funded the way any institution funds its own tooling. Its justification is cost avoidance and outcome improvement, evaluated against Semicolon's actual experience, not a hypothetical market:

| Value Driver | Mechanism |
|---|---|
| Facilitator time saved | Manual attendance and submission tracking automated |
| Reduced administrative overhead | Single source of truth replaces fragmented WhatsApp/Sheets tracking |
| Earlier at-risk intervention | Pattern detection surfaces disengagement before dropout, protecting tuition/sponsorship revenue already collected |
| Audit defensibility | Verifiable attendance records reduce disputes and strengthen accountability to sponsors/funders |

This phase produces no revenue by design. The cost of running it is the cost of learning whether the approach genuinely works, with real users, before any claim beyond Semicolon is made.

### 16.3 What Comes After — Iteration, Not a Committed Roadmap

If the Semicolon pilot validates the approach — real reduction in administrative burden, real facilitator and student adoption, real evidence pattern-detection catches problems early — the intent is to iterate toward a more efficient, more broadly usable product, informed directly by what Semicolon's actual usage teaches. This is stated as direction, not commitment: no tier structure, target market, or pricing model is being designed in this document, because designing pricing or market segments ahead of a single real usage cycle would be speculation presented as planning. What Section 5's architecture choices (modular monolith, API-first, event-driven) protect is the *option* to extend later without a rewrite — not a promise of what gets built next.

### 16.4 What Evidence Would Justify Moving Beyond Semicolon

Any future beyond this pilot is contingent on: measurable reduction in administrative time at Semicolon, at least one intervention traceable to pattern-detection flagging, a stable, bug-free system running a full cohort cycle, and genuine feedback from students and facilitators that the platform is worth using beyond the novelty of it being new. Absent that evidence, the honest outcome is that this remains a well-built internal tool for one institution — which is itself a legitimate, sufficient result for this phase.

### 16.5 What Is Explicitly Not Being Claimed

- No revenue projection, market size, or pricing model is attached to this document — that would be premature before a single real usage cycle
- No claim is made that this generalises to other institutions until Semicolon's pilot actually demonstrates it
- Architecture decisions (Section 5) are made to preserve future optionality, which is different from committing to build that future

## 17. Ideas Beyond This Pilot (Contingent, Not Committed — Section 16.3)

None of the following are planned. They are named here only so they are not lost, contingent entirely on Semicolon's pilot validating the core approach first:

- Native mobile app (unlocks RFID/BSSID verification)
- WebSocket real-time layer
- Fee/Finance management
- HR/Payroll
- Timetable/scheduling engine (constraint-based, beyond the MVP calendar view)
- Extension to institutions beyond Semicolon
- SMS/Email notification channel activation (architecture already supports this — Section 12)
- Sponsor digest automation beyond guardian dashboard
- Predictive performance modeling — blocked on historical outcome data from a completed pilot cohort (Section 13.3), not a timeline/effort constraint
- Biometric presence verification (body-scan/door-sensor) — named future direction only, distinct from the on-device WebAuthn now in MVP (Section 6.12); requires a separate legal/ethical/infrastructure decision process (Section 6.13)
- Web-scale code similarity scanning (beyond cohort-only comparison) — a paid, third-party dependency with different data-handling implications than the self-hosted JPlag check in MVP (Section 7.1.1)

## 18. Known Edge Cases & Resolution Rules

This section exists so ambiguity is resolved once, here, rather than re-litigated during implementation. Each item states the situation and the rule that governs it. Organized by subsystem, cross-referenced to the section that defines the underlying feature.

### 18.1 Identity, Roles & Access

**A user holds both FACILITATOR and MANAGEMENT roles (Section 3), and their own override rate breaches the alert threshold (Section 6.6).** They cannot review their own flag. Routes to a different Management user at the same institution, or Super Admin if none exists. Recorded in `AuditLog`.

**A Guardian is also a Student or Facilitator on the same platform.** Permitted. Guardian access is scoped strictly per `GuardianStudentLink.studentId` (Section 8) — it never expands or interacts with that same person's own Student/Facilitator permissions elsewhere. Enforced at the service layer, not assumed from role membership alone.

**Multi-tenant data isolation.** Every query touching `Cohort`, `Session`, `User`, or any entity scoped beneath `Institution` must filter by `institutionId` at the service layer — never left to controller-level discipline or assumed from context. A Management user at Institution A must structurally be unable to see Institution B's data, enforced in code, not by convention. Implementation convention: each service exposes both an unscoped `findEntityByPublicId()` (used only where the caller's institution isn't the relevant trust boundary — e.g. resolving a `Cohort` during self-registration, where the invite code itself is the trust boundary) and a `findEntityByPublicIdScopedToInstitution()` variant, which throws the same "not found" exception on a cross-tenant hit as on a genuine miss — never revealing that a record exists at a different institution.

**Login brute-force protection.** Five failed attempts trigger a time-based lockout (15 minutes), not a permanent one — a permanent lock would itself become a denial-of-service vector, letting an attacker lock out real users just by guessing wrong on purpose. `User.failedLoginAttempts` and `lockedUntil` track this; a successful login resets the counter. Lockout events are recorded in `AuditLog` (`ACCOUNT_LOCKED`), as is every failed attempt (`LOGIN_FAILED`) and successful login (`LOGIN`).

**Password reset.** Token-based. A reset request never reveals whether the submitted email exists — same enumeration-prevention principle as login's generic error message. A valid request generates a random token, hashed before storage (never the raw token at rest, same principle as `RefreshToken.tokenHash`), emailed with a 30-minute expiry link. Completing a reset revokes every existing `RefreshToken` for that user — a password reset is exactly the kind of event that should force re-authentication everywhere, not just where the reset happened.

**Email verification.** Deliberately gates **re-login after the initial session ends**, not initial registration or first access — registration still issues real tokens immediately, preserving the low-friction, at-scale self-registration goal invite codes were built to solve. A verification link (24-hour expiry, same hashed-token-at-rest pattern as password reset) is emailed at registration; `User.emailVerified` gates subsequent logins only. This closes the "is this really their email" gap over time without adding friction to the exact moment low-friction registration was designed to protect.

**Right to erasure (NDPR).** A full hard delete of a `User` is not possible without corrupting cohort-level statistics and `AuditLog` integrity that other students' records depend on. Deletion requests are honored via **soft-delete and anonymization**: `User.isDeleted = true`, PII fields (`fullName`, `email`, `phoneNumber`) nulled or replaced with a placeholder, while the historical shape of `AttendanceRecord`, `Submission`, and `AuditLog` entries referencing that user's ID is preserved for aggregate integrity. `AuditLog.beforeState`/`afterState` snapshots containing PII from before deletion are themselves subject to the same anonymization sweep, not treated as exempt.

### 18.2 Attendance (Section 6)

**A session is opened and never closed; the app or browser crashes before auto-expiry logic runs.** Every `Session` has a hard ceiling — auto-expires no later than a fixed maximum duration past `expiresAt` regardless of client-side failure, enforced server-side by the same scheduled-job pattern as deadline enforcement (Section 7).

**Two overlapping sessions for the same cohort** (facilitator error, duplicate open). Blocked at creation — a cohort cannot have two `Session` records with overlapping time windows and `isOpen = true` simultaneously.

**A student joins a cohort mid-term.** Attendance rate calculations honor `Cohort` membership start date — sessions prior to a student's join are excluded from their denominator, never counted as absences.

**Heartbeat ping arrives after `Session.closedAt`.** Discarded, not recorded (Section 6.9) — closure is a hard boundary.

**Device clock vs. server time.** All timing — deadlines, session expiry, heartbeat gap detection — uses server-received timestamps exclusively. Device-reported time is never authoritative anywhere in this system (Sections 6.9, 7).

**Session spans the 90-day GPS purge boundary and a Dispute is raised late (Section 9).** Raising a `Dispute` on an `AttendanceRecord` suspends that specific record's purge until `Dispute.status = RESOLVED`. If a dispute is raised after purge already occurred, the resolution note states plainly that raw location data is unavailable — an honest limitation, not investigated further.

**Shared or lab computers.** Multiple students legitimately using the same physical device would otherwise all trigger `UNTRUSTED_DEVICE` (Section 6.10). `DeviceFingerprint.isShared: Boolean` — institution-whitelisted per known shared hardware — suppresses the fraud flag for those specific devices while still logging usage.

**Overlapping Hall geofences.** Adjacent rooms closer than the default 30m radius (Section 6.4) can satisfy each other's geofence identically. Institutions with tightly-packed rooms must configure a smaller `geofenceRadius` per `Hall` rather than relying on the default; this is a per-institution configuration responsibility, not a platform-enforced guarantee at every physical layout.

**Empty state: brand-new cohort, zero sessions.** Attendance percentage displays as "No data yet," never as 0% — 0% implies sessions occurred and were missed, which is false for a cohort with no history.

**A `webAuthnCapable = true` student's hardware fails or is temporarily unavailable** (e.g., a cracked screen affecting the fingerprint sensor). Falls back to manual override (Section 6.6) with reason recorded — capability is re-detected at next login rather than being a permanent, unchangeable flag, so a repaired device restores the mandatory requirement automatically rather than leaving the student permanently downgraded to the fallback path.

**A student legitimately on campus but connected via mobile data, not institution Wi-Fi.** No `InstitutionNetworkRange` match — treated as neutral, not suspicious, consistent with the non-punitive design of every soft signal in this section (Section 6.11).

### 18.3 Assignments (Section 7)

**Group assignments.** Not designed. `Submission` assumes one student, one independent submission throughout this document. A shared, jointly-evaluated submission is explicitly out of scope for MVP — noted here so it is a deliberate exclusion, not a silent gap, should Semicolon ever run a team project.

**A student is removed from a cohort after an assignment is published.** Their lingering `Submission` record is excluded from cohort-wide submission-rate statistics from their removal date forward, consistent with the same membership-date-aware logic as attendance (18.2).

**A `Submission` has both `link` and `fileUrl` populated.** `submissionMethod` (Section 4.1) is the sole source of truth — whichever the student selected is shown and evaluated; the other field is hidden from the facilitator entirely, not merely deprioritized.

**Resubmission cap (3) racing with a facilitator's "Run Checks" trigger (Section 7.1).** CI/CD results bind to the `commitSha` at the moment `workflow_dispatch` fires — a snapshot. A resubmission after that point does not retroactively invalidate or refresh the result; the facilitator must explicitly re-trigger, and the UI displays which `commitSha` a result corresponds to.

### 18.4 CI/CD & Code Integrity (Sections 7.1, 7.1.1)

**GitHub webhook delivery fails or is dropped** (GitHub outage, network issue). `CiCdResult.status` stuck at `TRIGGERED` with no reconciliation path is a silent failure. A scheduled reconciliation job polls GitHub's run-status API for any `CiCdResult` still `TRIGGERED` after a timeout window, rather than relying on the webhook alone.

**GitHub API rate limits during a cohort-wide "Run Checks."** Triggering 30–40 `workflow_dispatch` calls at once is throttled/queued server-side, not fired as a synchronous burst loop.

**Facilitator forgets to mark the source repo as a GitHub Template.** Validated at `AssignmentCriteria` creation — the platform checks `is_template: true` via GitHub's API before allowing the assignment to move to PUBLISHED; publish is blocked with a clear message if the check fails.

**Student uninstalls the GitHub App mid-term** (their right, Section 7.1). The facilitator's aggregated results view shows a fourth explicit status — `APP_NOT_INSTALLED` — distinct from PASSED/FAILED/ERROR, never a silent gap in the list. A `Notification` prompts the affected student to reinstall.

**`AssignmentCriteria.clonedFromCriteriaId` referencing criteria in a different institution.** Blocked at the service layer — cloning is permitted across cohorts within the same institution only.

**Code similarity check run before the assignment deadline.** Not permitted — Section 7.1.1 runs post-deadline only, since comparing incomplete work produces noise rather than signal.

### 18.5 Assessment Engine (Section 7.2)

**Multiple-choice partial credit.** All-or-nothing per question — a question is correct only if the student's full selected set exactly matches the correct-answer set. No partial-credit weighting in MVP.

**Time limit enforcement.** Server-side and authoritative: `AssessmentAttempt` records `serverStartedAt`; submission is rejected if `serverSubmittedAt − serverStartedAt > Assessment.timeLimit`, evaluated server-side. Any client-side countdown is UX only and has no authority over acceptance — consistent with the server-time principle established in 18.2.

**Network drop mid-assessment.** Treated as a legitimate exception, not a fraud signal: the attempt is voided and the student's one-attempt cap (Section 7.2) is not consumed. Distinct from a student simply running out of time, which does consume the attempt.

**Assessment published, student joins the cohort afterward.** Same late-joiner logic as attendance and assignments (18.2, 18.3) — access and eligibility are governed by cohort membership date, not assumed universal.

### 18.6 Feedback & Survey (Section 13.1)

**Guardian visibility into structured survey responses.** Guardian access (Section 8) does **not** extend to `Feedback`/`FeedbackForm` responses of any kind, organic or structured, regardless of guardian type. This is stated explicitly rather than left to inference from Section 8's silence on the topic — consistent with the anonymity rationale (Section 5) that opinion data is protected specifically to preserve psychological safety, which guardian visibility would undermine.

**Editing or deactivating a `FeedbackForm` after responses exist.** Same soft-lock principle as `Assignment` (Section 7) — `FeedbackForm.isLocked` becomes true once the first response exists; questions cannot change after that point. The creator may deactivate the form to stop new responses, but cannot alter what existing respondents already answered.

**Anonymity vs. audit trail conflict.** `Feedback.isAnonymous` protects identity from facilitators, but `AuditLog` (Section 9) records `actorId` broadly across the system. Feedback submission actions are explicitly excluded from `AuditLog`'s actor-tracking — the submission event may be logged for volume/integrity purposes, but never with an `actorId` reference that could be cross-correlated to de-anonymize a submitter via timestamp matching.

### 18.7 Learner Performance & Inference (Sections 13.2, 13.3)

**Who sets `overallPerformanceScore` weights.** Management/Super-Admin only, configured at institution onboarding or changed only via an explicit, audited action (`AuditLog` entry, UPDATE on `Institution`). Never editable by a facilitator viewing an inconvenient number on their own dashboard.

**Weights changed mid-term.** Historical `PerformanceInference` records retain the `triggerMetrics` snapshot computed under the weights active at detection time — they are not retroactively recalculated. A dashboard comparing trends across a weight change must show the change point explicitly, not silently blend two different formulas into one line.

**`PerformanceInference` evaluated against a brand-new student with insufficient history.** Rules requiring a trend window (e.g., `DECLINING_TREND`'s three-week lookback) do not fire at all for a student below that history threshold — explicitly skipped, not evaluated against partial data as if complete. Absence of a flag for a new student means "not enough data yet," never "evaluated and found fine."

### 18.8 Guardian & Dispute (Section 8)

**A guardian with `GuardianStudentLink.status = PENDING` (soft consent not yet confirmed) attempts to raise a `Dispute`.** Blocked — only `status = ACTIVE` links may raise disputes or access any student data. A pending link has no platform access beyond the confirmation prompt itself.

**A guardian revokes consent while a `Dispute` they raised is still open.** The dispute remains open and is resolved on its own merits — revoking guardian access does not retroactively withdraw or invalidate a dispute already in the system.

### 18.9 Notifications & Reporting (Sections 10, 12)

**`Notification` table has no stated retention policy.** Unlike `AuditLog` (indefinite, Section 9), notifications are not audit data. A scheduled job purges or archives `Notification` records after a fixed window (e.g., 180 days) once read, preventing unbounded growth — this is distinct from, and does not affect, anything `AuditLog` separately retains about the same underlying event.

**Heartbeat and broadcast load at scale.** A 40-student, 8-hour session generates roughly 3,800+ heartbeat requests; an `INSTITUTION_WIDE` broadcast writes one `Notification` row per user. Both are within normal bounds at Semicolon's pilot scale (Section 16.1) and are noted here as a volume consideration for infrastructure sizing, not a design flaw requiring a different approach at this scale.

**Student Transcript (Report 6, Section 10) shared externally, e.g. with a future employer.** No tamper-evidence mechanism exists in MVP — the export is a standard PDF/Excel with no verification hash or QR-code-to-platform link. Named explicitly as a Phase 2 polish item (Section 17) rather than implied to be more secure than it is.

### 18.10 Precedence & Consistency Rules (Cross-Cutting)

**A `Session` with both `hallId` and `liveLatitude`/`liveLongitude` populated (Section 6.4).** `hallId`, when present, is authoritative — the live coordinate fields are only consulted when `hallId` is null. Both being set simultaneously should not occur through normal platform flows; if it does, `hallId` wins and the live fields are ignored, not averaged or reconciled.

**A `Hall` is decommissioned or physically changed while historical `AttendanceRecord`s reference it.** `Hall` is soft-deleted (`isActive = false`), never hard-deleted — historical records retain a valid reference to the Hall's coordinates as they were at the time, and `isActive = false` simply removes it from selection when opening new sessions.

### 18.11 Resolved — Subject-Scoped Assignment & Session Data (Section 4.4)

**`Assignment` and `Session` reference `Subject`, not just `Cohort`.** Previously tracked here as an open item; resolved. `FacilitatorCohort` correctly models a facilitator teaching multiple subjects within one cohort (Section 4.4); `Session.subjectId` (Section 6.4) and `Assignment.subjectId` (Section 7) ensure every attendance record and every submission is attributable to the specific subject it belongs to, not blended into one undifferentiated cohort-wide stream.

`AttendanceFlag` and `PerformanceInference` (Sections 6, 13.3) now compute at the subject level as the primary signal, with a separate cohort-wide aggregate record generated as a genuine roll-up rather than a re-blend of raw numbers — closing the exact failure mode this item was raised to prevent: a student attending every "Database Design" session while skipping every "System Design" session no longer averages into an unremarkable 50%.
