# Cadence — backend

Spring Boot 4 · Java · PostgreSQL. Multi-tenant academic-operations platform.

## Running locally

```bash
docker start cadence_db          # PostgreSQL (see docker/)
./mvnw spring-boot:run           # API on http://localhost:8080
./mvnw test                      # integration tests on in-memory H2
```

Configuration comes from environment variables (a local `.env` is fine). Schema changes that
`ddl-auto=update` can't make on its own (CHECK constraints) are in `docker/migrations/` — apply
them to every existing database.

### Seeded accounts

On startup, two accounts are created if they don't already exist. Once an account exists its password
isn't touched, so a password changed in the app stays changed.

| Variables | Account |
|---|---|
| `SUPER_ADMIN_EMAIL`, `SUPER_ADMIN_PASSWORD` | Owner (SUPER_ADMIN) of the seed institution, Semicolon Africa |
| `PLATFORM_ADMIN_EMAIL`, `PLATFORM_ADMIN_PASSWORD` | The Cadence platform admin: the platform console and every institution. Belongs to no institution. Skipped if the email is blank. |

---

## CI/CD

| Branch | What runs |
|---|---|
| `feature/*`, `fix/*`, `ci/*`, `develop`, PRs into `develop`/`main` | **CI** (`.github/workflows/ci.yml`): build, all tests, Docker image build |
| `main` | **Deploy** (`.github/workflows/deploy.yml`): tests again, then `railway up` (retired — see below) |

`develop` is the integration branch; `main` only moves by a `develop → main` pull request, and every
push to it is a production deploy. The web app (`capstone_frontend`) follows the same rule and deploys
to Vercel.

### Railway setup (retired)

> **Not the deployment target any more.** The Railway trial has ended; production will run on a VM
> behind a reverse proxy, set up later. `deploy.yml` still contains the Railway steps until that work
> replaces it: while the old `RAILWAY_TOKEN` secret is set, a push to `main` runs them and fails;
> without it the job passes with a warning and deploys nothing. The variables in step 2 and the
> migration step apply to any host. Kept for reference:

1. Create a project with a **PostgreSQL** database and an empty service (e.g. `cadence-api`). Turn off
   the service's own GitHub auto-deploy — the workflow deploys it, only after tests pass.
2. In the service's variables set:

   | Variable | Value |
   |---|---|
   | `DB_URL` | `jdbc:postgresql://<PGHOST>:<PGPORT>/<PGDATABASE>` from the database's variables |
   | `DB_USERNAME`, `DB_PASSWORD` | the database's `PGUSER` / `PGPASSWORD` |
   | `JWT_PRIVATE_KEY_PEM`, `JWT_PUBLIC_KEY_PEM` | the PEM text of a fresh RSA key pair (not your local one) |
   | `CORS_ALLOWED_ORIGINS`, `FRONTEND_URL` | the Vercel URL, e.g. `https://cadence.vercel.app` |
   | `WEBAUTHN_RP_ID`, `WEBAUTHN_ORIGIN` | the web app's domain (`cadence.vercel.app`) and origin (`https://cadence.vercel.app`) |
   | `SUPER_ADMIN_*`, `PLATFORM_ADMIN_*`, `EMAIL_*`, `CLOUDINARY_*` | as in `.env` |

   Railway sets `PORT`; the app listens on it.
3. Apply `docker/migrations/*.sql` to the new database once, in date order.
4. Create a **project token** for the production environment. In GitHub → Settings → Secrets and
   variables → Actions add secret `RAILWAY_TOKEN` and variable `RAILWAY_SERVICE` (the service name).

Until those are set, the deploy job passes with a warning and deploys nothing.

---

## Notifications

PRD Section 12. A producing service publishes a **domain event** once; independent listeners fan it
out. Producers never know about notifications — adding a channel means adding a listener.

```
service ── DomainEvents.publish(event) ──► (after commit, async) NotificationListener
                                                      └─► NotificationService.deliver
                                                             ├─ in-app rows (batch insert, deduped)
                                                             ├─ email, whitelisted types only
                                                             └─ Web Push to the recipient's browsers (if configured)
```

- **Events** live in `common.event` and extend `DomainEvent` (event id, time, institution, optional actor).
  The actor is optional on purpose — anonymous feedback must never carry one (PRD 18.6).
- **Listeners** use `@TransactionalEventListener(AFTER_COMMIT)` on the bounded `eventExecutor`, so a
  rolled-back change emits nothing and a listener can't slow or roll back the request. Failures are
  logged at ERROR.
- **Recipients**: only people with an active membership in that institution and an undeleted account;
  never the person who caused the event. Removal from one institution doesn't affect another.
- **Idempotent**: one row per (event, recipient) via a unique `dedupe_key`.
- **Batch fan-out**: rows go in with one JDBC batch insert (`ON CONFLICT DO NOTHING`) — the path an
  institution-wide broadcast (PRD 18.9) will use.
- **Tenant-scoped**: each notification belongs to one institution; a user sees an institution's
  notifications (and unread count) only while working in it.
- **API** (`/api/notifications`): list (paged, newest first), `/unread-count`, `PATCH /{publicId}/read`,
  `POST /read-all`. Someone else's notification is "not found". The web app polls; no WebSockets (PRD 4.3).
- **Retention**: `NotificationCleanupJob` deletes *read* notifications 180 days after reading, daily at
  03:30. Unread ones are kept. Notifications are not audit data; `AuditLog` is separate.

### Event catalogue

| Event | Notifies | Status |
|---|---|---|
| `AttendanceOverriddenEvent` | the student | **wired** (class + resumption overrides) — also emailed by default |
| `StudentCohortChangedEvent` | the student | **wired** (admin adds a student to a cohort, or moves them from one cohort to another) |
| `InviteAcceptedEvent` | the inviter | **wired** (staff, co-owner and student invites) |
| Assignment published / closed | cohort students | later stage |
| `AssignmentDueSoonEvent` | students who haven't handed in | **wired** (automatic nudge, below) — also emailed by default |
| `AssignmentOverdueEvent` | students who haven't handed in or asked for more time | **wired** (automatic nudge) — also emailed by default |
| `RedoDueSoonEvent` | the student | **wired** (automatic nudge) — also emailed by default |
| `ReviewsWaitingDigestEvent` | the facilitator | **wired** (automatic nudge, in-app only) |
| `SubmissionSentBackEvent` | the student | **wired** (work sent back to redo; shown at once) — also emailed by default |
| `GradesReleasedEvent` | each reviewed student | **wired** (facilitator releases an assignment's grades; or one student accepted after release) |
| `CoursePublishedEvent` | the course's audience (its cohorts, or every student) | **wired** (a course is published, now or on schedule) |
| `NewMessageEvent` | the message's recipient | **wired** (`NEW_MESSAGE`, in-app only; collapsed — no new one while one for that conversation is still unread; reading the conversation marks it read) |
| `AnnouncementPostedEvent` | students actively enrolled in the chosen cohorts | **wired** (`ANNOUNCEMENT_POSTED`, in-app only) |
| `StudentAddedToAnotherCohortEvent` | the institution's `SUPER_ADMIN`s and `MANAGE_COHORTS` holders for either cohort (a cohort-scoped grant only for its own); never the student or the person who made the change | **wired** (`STUDENT_ADDED_TO_ANOTHER_COHORT`, in-app only; a student gains a cohort alongside another here by invite-code join or admin add — not a move, not a first enrolment, and never from a staff invite, since accepting one is refused for someone already a member; audited by type only) |
| Extension approved / denied | the student | later stage |
| Extension requested | the facilitator | later stage |
| Check-in awaiting biometric (still pending after N min) | the student | later stage |
| `AttendanceFlaggedEvent` | subject flags: the subject's facilitators in that cohort and `VIEW_AT_RISK_FLAGS` holders covering it; cohort-wide flags: those holders and the `SUPER_ADMIN`s only; never the student | **wired** (`AT_RISK_FLAG_RAISED`, in-app only; the nightly at-risk job, one notification per recipient per night with counts and cohort names only, no student names; see "At-risk attendance flags") |
| Feedback received | facilitator / admins with `VIEW_FEEDBACK` — **no actor** | later stage (needs feedback) |
| Dispute opened / resolved | the parties | later stage (needs disputes) |
| Institution-wide broadcast | every active member | later stage (uses the batch fan-out) |

Adding one: create the event in `common.event`, publish it from the service after the change, add a
`NotificationType` and a handler in `NotificationListener`.

### At-risk attendance flags

`AtRiskFlagJob` runs nightly (`app.at-risk.cron`, default 02:30) **only when `AT_RISK_ENABLED=true`**
(`app.at-risk.enabled`, default off: turn it on once the web app has the at-risk screens). It applies fixed rules (PRD 13.3, 14) to
every active enrolment of a student who hasn't withdrawn consent. Window: the last `app.at-risk.window-days`
(28). Only class sessions that have ended (closed, or past their expiry) and started after the student
enrolled count. Pending fingerprint check-ins count neither way; no record or `ABSENT` is a miss.

| Flag | Scope | Raised when (defaults) | Not evaluated when |
|---|---|---|---|
| `LOW_ATTENDANCE` | one subject | attended under 75% (`min-rate`) | fewer than 4 sessions (`min-sessions`) |
| `CONSECUTIVE_ABSENCES` | one subject | the last 3 sessions missed (`streak`) | fewer than 3 sessions |
| `SEVERAL_SUBJECTS` | cohort-wide | subject flags (pattern present) in 2 or more subjects and at least half of the student's subjects | sessions in fewer than 2 subjects |
| `LOW_DAILY_CHECK_IN` | cohort-wide | daily check-ins under 75% | fewer than 5 days (`min-daily-days`) |

A flag stays open until a person resolves it. Each run records whether its pattern is still there
(`stillPresent`, `lastCheckedAt`) and refreshes its figures. There's never a second open flag for the same
student, cohort, subject and type; a new one can follow only a resolved one. Seen and handled at
`/api/attendance/at-risk-flags` (list with `cohortPublicId`, `subjectPublicId`, `status` filters; get;
`/acknowledge`; `/resolve` with an optional note of up to 1,000 characters) by the `SUPER_ADMIN`, admins
holding `VIEW_AT_RISK_FLAGS` (institution-wide or for their cohorts), and facilitators for the subjects
they teach in that cohort (never cohort-wide flags). Students don't see flags. Status changes are audited
with the statuses only, never the note. Existing databases need `docker/migrations/2026-12-26_at-risk-flags.sql`.

### Automatic nudges

`config/AssignmentNudgeJob` sends reminders on a schedule, across every institution that isn't
suspended. Students must be actively enrolled in the assignment's cohort; drafts are never nudged.

| Nudge | When | To |
|---|---|---|
| `ASSIGNMENT_DUE_SOON` | an OPEN assignment's deadline is within `app.nudges.due-soon-lead` (24 h) | each student with nothing handed in and no approved extension |
| `ASSIGNMENT_OVERDUE` | `overdue-after` (30 min) to `overdue-window` (24 h) past the deadline, **only while the assignment stays open** (an extension is pending or an approved one runs later — the same test the deadline job uses before auto-closing) | each student with nothing handed in and no extension of their own; it points them to asking for one |
| `REDO_DUE_SOON` | a sent-back submission's redo-by date is within `redo-lead` (24 h) | the student, if they haven't handed in again (once per redo round) |
| `REVIEW_WAITING_DIGEST` | daily at 08:00 server time (`app.nudges.digest-cron`) | each facilitator with handed-in work waiting, one per institution: "6 submissions waiting for your review across 2 assignments" |

The deadline nudges run every 5 minutes (`app.nudges.cron`) with windowed queries. Each nudge goes
to a person at most once: the job first claims a row in `nudge_log` (unique on kind + recipient +
target, where the target is the assignment, the submission plus its redo round, or the day plus the
institution) and only notifies if the insert went in, so reruns, restarts and several instances
never repeat one. A cron set to `-` turns that schedule off (the tests do this). No per-institution
settings yet.


### Push notifications (installable app)

Every newly written in-app notification is also sent as a **Web Push** message to each browser the
recipient turned push on for (the "Push notifications" switch on the web app's Notifications page;
on iPhone/iPad only from the Home Screen app, iOS 16.4+). It's extra, like email: asynchronous on the
`eventExecutor`, best-effort, and never affects in-app delivery.

- **Protocol**: RFC 8291 message encryption (`aes128gcm`) + RFC 8292 VAPID, implemented on the JDK
  alone in `WebPushCrypto` (ECDH P-256, HKDF-SHA256, AES-128-GCM, ES256) — no BouncyCastle or
  web-push library. It's checked against the RFC 8291 Appendix A test vector.
- **Payload**: `{ title, body, url, type }`, where `url` is `FRONTEND_URL` + the notification's link.
- **API** (`/api/push`, signed in): `GET /public-key` → `{ enabled, publicKey }`;
  `POST /subscriptions` with the browser's `PushSubscription.toJSON()`; `DELETE /subscriptions`
  with `{ endpoint }` (only your own; idempotent). A subscription belongs to the user, not an
  institution; the same browser subscribing as another account moves to that account. Up to 10
  devices per user (the oldest is dropped). Signing out of the web app removes that browser's subscription.
- **Cleanup**: a subscription the push service answers 404/410 for is deleted; successes stamp `last_success_at`.
- **Endpoints** must be `https` on a known push service (`PUSH_ALLOWED_HOSTS`), so the server can't
  be pointed at arbitrary URLs.
- **Off by default**: without all three VAPID variables the app starts normally, `GET /public-key`
  says `enabled: false`, subscribing is refused (409) and nothing is sent. A malformed or mismatched
  key pair logs a WARN at startup and also leaves push off.

| Variable | Notes |
|---|---|
| `VAPID_PUBLIC_KEY` | base64url, 65-byte uncompressed P-256 point (starts with `B`, 87 chars) |
| `VAPID_PRIVATE_KEY` | base64url, 32-byte private scalar (43 chars). **Secret** — production server only, never in the repo or the frontend |
| `VAPID_SUBJECT` | a contact for push services: `mailto:you@example.com` or an `https://` URL |
| `PUSH_ALLOWED_HOSTS` | optional; default `fcm.googleapis.com,android.googleapis.com,push.services.mozilla.com,notify.windows.com,push.apple.com` (suffix match) |
| `PUSH_TTL_SECONDS` | optional; how long a push service holds an undelivered message, default `86400` |
| `FRONTEND_URL` | already set; the base of each notification's link |

Set these in the production API environment. Nothing new is needed on **Vercel**: the web app fetches
the public key from the API.

**Generating a VAPID key pair** (once per environment; keep the same pair afterwards — changing it
invalidates every existing subscription, and users must turn push on again) with OpenSSL:

```bash
openssl ecparam -name prime256v1 -genkey -noout -out vapid.pem
# VAPID_PRIVATE_KEY
openssl ec -in vapid.pem -outform DER 2>/dev/null | tail -c +8 | head -c 32 | base64 | tr '/+' '_-' | tr -d '=\n'; echo
# VAPID_PUBLIC_KEY
openssl ec -in vapid.pem -pubout -outform DER 2>/dev/null | tail -c 65 | base64 | tr '/+' '_-' | tr -d '=\n'; echo
rm vapid.pem
```

Any standard Web Push tool's key generator gives the same format (e.g. the `web-push` npm package's
`generate-vapid-keys`). If the pair doesn't match, the startup log says so and push stays off.

---

## Messaging

Direct 1:1 messages and one-way cohort announcements, both inside the institution the caller is working
in (`messaging` module). No WebSockets: the web app polls (the open thread every ~10 s, the sidebar
badge every ~60 s), so every read path is one or two queries.

**Who may message whom** (`MessagingPolicy`, enforced on start *and* on every send). Any one rule is enough:

- staff (facilitator, admin, super admin) ↔ staff;
- a student ↔ an admin or super admin;
- a student ↔ a facilitator actively teaching one of the student's active cohorts.

Students never message other students. Both people need an active membership here and a live account;
roles come from that membership only. A person, conversation or message from another institution — or a
conversation you're not in — is "not found".

**Model.** `Conversation` (institution, the pair stored in canonical order — lower user id first — so one
conversation per pair per institution, denormalised last-message preview/time, and a per-participant
read watermark: the id of the last message read plus when) and `Message` (sender, body ≤ 4000 chars).
Unread = messages from the other person above my watermark.

**Announcements.** A super admin may post to any cohort here; an admin to cohorts covered by any active
admin grant (institution-wide or scoped to that cohort); a facilitator to cohorts they actively teach.
Students actively enrolled in any of the chosen cohorts see it in their feed and get an in-app
notification. Authors (and super admins) can delete one.

**API**

| Method | Path | What |
|---|---|---|
| GET | `/api/conversations` | My conversations (with at least one message), newest first, with last message and unread count |
| GET | `/api/conversations/unread-count` | `{count}` — unread messages here, for the sidebar badge |
| GET | `/api/conversations/contacts?q=` | People I may message, filtered by name (max 50) |
| POST | `/api/conversations` | `{userPublicId}` — get or create the conversation with that person |
| GET | `/api/conversations/{id}` | One conversation |
| GET | `/api/conversations/{id}/messages?before=&after=&size=` | Oldest → newest. `after` = polling for new ones; `before` = older history |
| POST | `/api/conversations/{id}/messages` | `{body}` — send |
| POST | `/api/conversations/{id}/read` | Mark everything read (also its "new message" notifications) |
| GET | `/api/announcements/mine` | Student feed (paged) |
| GET | `/api/announcements/sent` | Staff: what I posted (super admin: all here) |
| GET | `/api/announcements/audiences` | Cohorts I may post to |
| POST | `/api/announcements` | `{title, body, cohortPublicIds}` — post |
| DELETE | `/api/announcements/{id}` | Author or super admin |

Existing databases need `docker/migrations/2026-11-27_messaging.sql` (the notification type CHECK
constraint); the tables themselves come from `ddl-auto=update`.

---

## Email

`EmailService.send(...)` is the single entry point (verification, password reset, invites, invite
codes, notification email). The transport is chosen by **`EMAIL_PROVIDER`**; swapping provider is a
config change only.

| `EMAIL_PROVIDER` | Sends via | Use for |
|---|---|---|
| `log` *(default)* | nothing — logs the message and its links | local development |
| `smtp` | `JavaMailSender` | local/demo, hosts that allow outbound SMTP |
| `brevo-api` | Brevo HTTPS API | deployment |
| `resend-api` | Resend HTTPS API | deployment |
| `mailjet-api` | Mailjet Send API v3.1 (HTTPS) | deployment |

Sending is asynchronous with 5-second connect/read timeouts and up to 3 attempts for errors that may
pass (timeouts, 5xx, 429); a bad key or rejected address isn't retried. Failures are logged with the
provider name, never credentials, and never reach the user. Only the `log` provider writes email bodies
to the logs — real emails contain sign-in and reset links.

A provider selected without what it needs **falls back to `log` with a loud startup WARN** ("NO EMAIL
WILL BE SENT") rather than dropping mail silently. **In the `prod` profile the `log` provider, chosen or
fallen back to, fails startup**: production never writes mail to the log instead of sending it. Other
log lines never carry email addresses: they give the provider and subject only.

**Any shared non-prod environment (staging, a demo, a test server others can reach) must use a real
email provider, not `log`:** the `log` provider prints every message in full, including sign-in,
verification and reset links, to the application log.

### Environment variables

| Variable | Needed by | Notes |
|---|---|---|
| `EMAIL_PROVIDER` | all | `log`, `smtp`, `brevo-api`, `resend-api`, `mailjet-api` |
| `EMAIL_FROM_ADDRESS` | brevo-api, resend-api, mailjet-api (smtp: optional) | a sender on a domain you've verified with the provider |
| `EMAIL_FROM_NAME` | optional | default `Cadence` |
| `EMAIL_API_KEY` | brevo-api, resend-api, mailjet-api | from the provider dashboard (Mailjet: the API key) |
| `EMAIL_API_SECRET` | mailjet-api | Mailjet's secret key (its API uses a key pair) |
| `EMAIL_API_BASE_URL` | optional | override the API host (tests use a local fake) |
| `EMAIL_TIMEOUT_MS` | optional | default `5000` |
| `EMAIL_DAILY_CAP` | optional | default `280` — see below |
| `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD` | smtp | default host `smtp.gmail.com:587` (STARTTLS) |
| `NOTIFICATION_EMAIL_TYPES` | optional | notification types also emailed; default `ATTENDANCE_OVERRIDDEN,SUBMISSION_SENT_BACK` |

**Daily cap.** Free tiers cap sends per day, and account emails already use that allowance. Near
`EMAIL_DAILY_CAP` the app logs a WARN; at the cap, notification emails are skipped (in-app delivery
continues) while account emails are still attempted. Set the cap a little under your plan's limit.

### Choosing a provider

Free tiers as checked in October 2026 — **re-verify before relying on them**:

- **Brevo** — 300/day, SMTP and API, no card; free-plan emails carry Brevo branding.
- **Mailjet** — 6,000/month, 200/day cap.
- **Resend** — 3,000/month, 100/day cap, one domain on the free plan.
- **Mailgun** — 100/day, card required.
- SendGrid's free plan is gone (60-day trial); Amazon SES no longer gives new accounts a free allowance.
- **Gmail SMTP** — about 500 recipients/day on a personal account (~2,000 on Workspace), counted per
  recipient, needs an app password, may throttle sudden spikes, and every email comes from that Gmail
  address. Use a dedicated account for dev/demo, **never a personal one**.

### Gmail SMTP (dev / demo)

1. Create a dedicated Gmail account and turn on 2-Step Verification.
2. Google Account → Security → App passwords → create one for "Mail".
3. Set `EMAIL_PROVIDER=smtp`, `MAIL_USERNAME=<the address>`, `MAIL_PASSWORD=<the app password>`.

### Brevo or Resend (deployment)

1. Create an account and an API key (Brevo: SMTP & API → API keys; Resend: API Keys).
2. Add and verify your sending domain in the provider (see SPF/DKIM below).
3. Set `EMAIL_PROVIDER=brevo-api` (or `resend-api`), `EMAIL_API_KEY`, `EMAIL_FROM_ADDRESS=no-reply@yourdomain`.

### Mailjet (deployment)

1. Create an account; under **Account settings → API key management** copy the **API key** and the
   **secret key**.
2. Under **Senders & domains**, add your domain and set up SPF/DKIM (below), or at least validate the
   single sender address you'll send from. Mail from an unvalidated sender is refused — Mailjet reports
   it inside a 200 response, which Cadence treats as a failed send and logs.
3. Set `EMAIL_PROVIDER=mailjet-api`, `EMAIL_API_KEY=<API key>`, `EMAIL_API_SECRET=<secret key>`,
   `EMAIL_FROM_ADDRESS=no-reply@yourdomain`, and `EMAIL_DAILY_CAP=190` on the free plan (200/day).

Mailjet also offers an SMTP relay: on a host that allows outbound SMTP you can use `EMAIL_PROVIDER=smtp`
instead, with the relay host and port from Mailjet's dashboard, the API key as `MAIL_USERNAME` and the
secret key as `MAIL_PASSWORD`. Free-plan emails carry the Mailjet logo.

### SPF and DKIM (sending from your own domain)

Mail from your own domain is only trusted when DNS says the provider may send for it.

1. In the provider's dashboard, add the domain (e.g. `yourdomain.com` or a subdomain such as
   `mail.yourdomain.com`). It shows the exact DNS records to create — **copy those values; don't guess
   them**, they're specific to your account.
2. At your DNS host, add the **DKIM** record(s) — usually a TXT or CNAME at a `…._domainkey` name.
3. Add or update the **SPF** TXT record on the sending domain to include the provider (the dashboard
   gives the `include:` value). A domain has **one** SPF record: merge includes into it
   (`v=spf1 include:<provider> include:<other> ~all`) rather than adding a second record.
4. Recommended: a **DMARC** TXT record at `_dmarc.yourdomain.com`, starting with `v=DMARC1; p=none;`
   and tightening once mail is flowing.
5. Wait for DNS to propagate, then click Verify in the provider. Send a test and check the headers show
   `spf=pass` and `dkim=pass`.

### Hosting

- The web app is expected on **Vercel**. This backend — long-running, with scheduled jobs and
  PostgreSQL — can't run on Vercel's serverless model and needs a separate host.
- **Many hosts block outbound SMTP (ports 465/587) on free plans**, and some cloud providers block it
  by default on new VMs, recommending an HTTPS email API instead. On such hosts use `brevo-api` or
  `resend-api`; with SMTP a
  blocked port shows up as connection timeouts in the logs (it fails within 5 seconds and the user is
  never kept waiting). Check your host's SMTP policy before choosing `smtp` in production.

## SMS and phone verification

No SMS provider has been chosen yet, so **texts are not sent**. `SMS_PROVIDER` picks the transport
(`common/sms/SmsSenderConfig`), the same way `EMAIL_PROVIDER` does for email; adding a provider is a new
`SmsSender` plus a case there. Sending runs in the background with up to three attempts for timeouts.
Nothing ever logs a text's body (it carries verification and invite codes); logs show a masked number
(`+234*******678`) only.

Nothing in Cadence requires a verified phone number: sign-in by phone, registration, invites and
password reset all work without one. Phone verification is therefore **off unless switched on**, and
while it's off the web app hides the Phone tab (`phoneVerificationAvailable` on `/api/users/me`).
Sharing an invite code by text is refused with a clear message while texts can't be delivered.

| Variable | Default | Meaning |
|---|---|---|
| `SMS_PROVIDER` | `log` | `log` only (sends nothing; local development and tests). Any other value fails startup. |
| `PHONE_VERIFICATION_ENABLED` | `false` | Turns on "verify your phone number". In the `prod` profile, `true` with `SMS_PROVIDER=log` fails startup. |
| `PHONE_VERIFICATION_DAILY_CAP_PER_NUMBER` | `5` | Codes per number per 24 hours |
| `PHONE_VERIFICATION_DAILY_CAP_PER_IP` | `20` | Codes per client IP per 24 hours |
| `PII_HASH_SECRET` | none | Server secret for the keyed hashes (HMAC-SHA256) of phone numbers and client IPs stored with codes. **Secret.** Required in the `prod` profile (at least 32 characters); elsewhere a development key is used with a warning. Changing it restarts the daily limits. |

Codes are 6 digits from `SecureRandom`, stored hashed and tied to the number they were sent to. Each
expires after 10 minutes, is cancelled after 5 wrong guesses, can't be re-sent within 60 seconds, and
stops working when the number changes. If every send attempt fails, the code is cancelled and doesn't
count against the limits, so the user can ask again straight away.

**The per-IP cap needs the real client IP.** The app reads the connection's address; behind a proxy
(the reverse proxy in production) that's the proxy, so every user would share one cap. Configure
forwarded headers at deployment, trusted from the reverse proxy only, before switching phone verification on.

The `prod` profile (`SPRING_PROFILES_ACTIVE=prod`) marks a production deployment: set it in production.

## Consent

Agreeing to the privacy notice is required to create an account, on every path: student
registration, institution sign-up, and accepting a staff invite as a new account. Consent belongs to
the person, so it's one state across every institution they're in. `GET /api/consent/version`
(public) gives the notice's current version for the consent box; forms may send it back as
`consentVersion`, and a stale one is refused (409) so a page left open across a change can't record
agreement to old text.

| Variable | Default | Meaning |
|---|---|---|
| `CONSENT_VERSION` | `v1` | The privacy notice's version. Raise it together with the notice's text in the web app. |

- **Version raised**: anyone who agreed to an older version is asked again. They can sign in, but
  until they agree, the API answers `403 {"code":"CONSENT_REQUIRED"}` to everything except their
  profile (`GET /api/users/me`), `/api/consent/**`, deleting their account (`DELETE /api/users/me`)
  and sign-out/refresh. Sign-in responses and `/api/users/me` carry `consentRequired`.
- **Withdrawing** (`POST /api/consent/withdraw {"type":"GENERAL"}`) signs the person out on every
  device and leaves the account in that same limited state: they can give consent again or delete
  the account. It also withdraws GPS consent.
- **While withdrawn, nothing is sent to them**: no in-app notifications (so no nudges, message or
  announcement alerts), no push, no notification email, and no invitations. A staff invite to them is
  refused (409, "This person can't receive invitations from Cadence right now."), and invite-code
  emails and texts skip them (the result's `skipped` says how many). Password reset and email
  verification still reach them, since they may need them to agree again or delete the account. They
  stay on rosters and every record is kept. Someone who simply hasn't agreed yet (an invited account,
  or a raised version) isn't withdrawn and still gets messages.
- **GPS consent** (`{"type":"GPS"}`) is purpose-specific and optional. Its state is recorded;
  check-in doesn't collect location yet, so withdrawing it changes nothing else and signs nobody out.
- Giving or withdrawing twice (double-click, two tabs, two devices) changes nothing the second time.
  Each change is audited as `CONSENT_GIVEN` / `CONSENT_WITHDRAWN` with the type and version only.

## Disputes

A student can ask about one of their own records: a class's attendance (also a missed class, which
has no record), a daily check-in, or a grade once it's released and the work accepted. The web app
calls this "Ask about this" and lists them under "My questions"; staff and the API say "dispute".
`POST /api/disputes` takes the kind, the item, the status it should say (Present or Late; none for a
grade) and a reason of up to 1,000 characters. It's open for `app.disputes.window-days` (14,
`DISPUTES_WINDOW_DAYS`) after the class ended, the day's check-in closed or the grades were released,
and only for items after the student enrolled.

- **One unresolved dispute per item.** A second is a 409, also when two arrive at once: the service
  checks under a lock on the student's membership row, and the partial unique index
  `uq_dispute_unresolved_item` backs it up in the database.
- **Who answers.** Facilitators see and can uphold class and grade disputes in the subjects they teach
  in that cohort. Declining needs `MANAGE_DISPUTES` (institution-wide or for the cohort) or the
  `SUPER_ADMIN`, and a note the student sees. A facilitator can instead pass it to an admin with a note
  only admins see. Daily check-in disputes are for admins only. Nobody acts on their own dispute.
- **Upholding** corrects the record through the normal override (attendance) or regrade (grade), in
  the same transaction, with the reason "Dispute upheld". Attendance overrides made this way carry
  `override_dispute_id` and are left out of the override-rate monitoring. Submission attempts are
  untouched.
- **Final.** An answer can't be reopened, and the item can't be disputed again. The student can
  withdraw while it's open or in review, and then ask again.
- **Notifications.** `DISPUTE_RAISED` goes in-app to the subject's facilitators, the cohort's
  `MANAGE_DISPUTES` admins and the owners. `DISPUTE_RESOLVED` goes to the student and is an email type
  by default; it says only that the question was answered, never the outcome.
- **Audit.** Raise, review, pass, withdraw and the answer are audited with statuses only, never the
  reason or the notes.

Endpoints: students use `POST /api/disputes`, `GET /api/disputes/mine` and `POST /{id}/withdraw`;
staff use `GET /api/disputes` (filters `status`, `cohortPublicId`, `kind`), `/{id}/start-review`,
`/{id}/pass-to-admin` (`{"note"}`) and `/{id}/resolve` (`{"outcome": "UPHELD" | "NOT_UPHELD", "note",
"correctedStatus", "score", "passed", "feedback"}`); both use `GET /api/disputes/{id}`. Existing
databases need `docker/migrations/2026-12-27_disputes.sql`.

## Deleting your own account

`DELETE /api/users/me {"password": "..."}` deletes the caller's account everywhere. The password is
required again (a wrong or missing one is a 400 and changes nothing). It's refused while the person is
the only SUPER_ADMIN of any institution, with a message saying to make someone else a super admin first.
It's allowed while consent is withdrawn, so the web app offers it on the consent screen too.

- **Removed**: name (it becomes "Deleted User"), email (replaced by a placeholder), phone and its
  verification, institution student ID, profile image (also from storage), password, push
  subscriptions, signed-in devices, biometric credentials, pending reset, verification and phone codes,
  and the person's own notifications.
- **Every session ends**: refresh tokens are revoked and deleted, the calling access token is
  blocklisted, and any other access token is refused because the account is deleted.
- **Kept**, on the anonymised account: attendance, submissions, enrolments, memberships, messages and
  audit rows, so cohort statistics and the audit trail stay correct.
- **Audited** as `DELETE` on `User`, with no personal data.
- The old email no longer signs in.
