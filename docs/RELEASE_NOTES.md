# Release notes: next release (develop to main)

Written 23 Dec 2026, last updated against develop `379aa35`. Nothing here has been released. Production is
not touched until the release is approved. The release order from earlier notes still holds:
backend to main, check it, then frontend to main. Never the frontend first.

## 1. Database migrations, in the order they must run

`ddl-auto=update` adds new tables and nullable columns itself, but it never rewrites CHECK
constraints and can't add NOT NULL columns to tables that have rows. Run these by hand on the
production database **before the new backend starts**, one at a time, in this order. Each is
safe to run twice. Several of them rebuild the same constraint (`notification_type_check`), and
the last one to run wins, so the order matters: it is filename order, which
`MigrationConstraintsTest` checks.

Main (`daa62cb`) is missing these eight files. Steps 1 and 2 came before this release cycle, and
there's no migration-tracking table to show whether production already ran them. Steps 3 to 6 are
safe to run twice. **Steps 1 and 2 are not, once later notification types exist.** Both only rebuild
`notification_type_check`, and step 1's list predates the messaging types. On a database that
already holds message or announcement notifications, step 1 fails with "check constraint … is
violated by some row". It runs in a transaction, so the failure changes nothing.

Check first. This query is read-only:

```sql
SELECT pg_get_constraintdef(oid) LIKE '%''NEW_MESSAGE''%'
   AND pg_get_constraintdef(oid) LIKE '%''ANNOUNCEMENT_POSTED''%' AS messaging_types_listed
FROM pg_constraint
WHERE conrelid = 'notification'::regclass AND conname = 'notification_type_check';
```

- `t`: the messaging types are already listed. **Skip steps 1 and 2** and start at step 3.
- `f`, or no row: run every step from step 1.

```bash
# 1. (earlier) nudge notification types
psql ... < docker/migrations/2026-11-27_automatic-nudges.sql
# 2. (earlier) messaging notification types
psql ... < docker/migrations/2026-11-27_messaging.sql
# 3. phone verification: attempts, hashed number and IP, all-sends-failed (#28)
psql ... < docker/migrations/2026-12-23_phone-verification-limits.sql
# 4. several cohorts per institution: the admin alert's notification type (#33)
psql ... < docker/migrations/2026-12-23_several-cohorts-alert.sql
# 5. override monitoring: overridden_by column + backfill, new permission and notification type (#36)
#    Must come after step 4. Prints how many overrides it filled and how many it left empty.
psql ... < docker/migrations/2026-12-24_override-monitoring.sql
# 6. consent: withdrawal and GPS consent columns; audit action CONSENT_REVOKED renamed CONSENT_WITHDRAWN (#30)
#    Rebuilds audit_log_action_check, so it must be the last file to rebuild it.
psql ... < docker/migrations/2026-12-25_consent.sql
# 7. at-risk attendance flags: new permission VIEW_AT_RISK_FLAGS and notification type
#    AT_RISK_FLAG_RAISED (B1). Rebuilds both constraints again, so it must come after step 5.
#    No rows change; the attendance_flag table is created by the backend on start.
psql ... < docker/migrations/2026-12-26_at-risk-flags.sql
# 8. disputes: new permission MANAGE_DISPUTES and notification types DISPUTE_RAISED and
#    DISPUTE_RESOLVED; the dispute table and its one-open-dispute-per-item partial index;
#    override_dispute_id on both attendance tables (B2). Rebuilds both constraints again, so it
#    must come after step 7. No existing rows change.
psql ... < docker/migrations/2026-12-27_disputes.sql
```

Before step 1, back up the database. After step 5, record the two numbers it prints. Rows it
can't match stay empty, which is expected.

Step 6 changes one thing for existing accounts. People who joined by accepting a staff invite were
never asked for consent. After this release they can still sign in, but they must agree to the privacy
notice before using anything else.

## 2. Environment variables this release needs

Set these on the production server before starting the new backend. Values are secrets where
marked: never in the repo, chat or logs.

| Variable | Value | Why |
|---|---|---|
| `SPRING_PROFILES_ACTIVE` | `prod` | Marks production. It turns on the startup refusals below. |
| `PII_HASH_SECRET` | random, **at least 32 characters**. **Secret.** | Key for the HMAC hashes of phone numbers and IPs (#40). The `prod` profile won't start without it. Keep it stable: changing it restarts the daily phone-code limits. Generate it with `openssl rand -base64 48`. |
| `EMAIL_PROVIDER` | a real provider: `smtp`, `brevo-api`, `resend-api` or `mailjet-api`, plus the variables that provider needs (README, Email section) | The `prod` profile refuses the `log` provider, whether it was chosen or fell back because a setting was missing (#40). |
| `CONSENT_VERSION` | `v1` (default) | The privacy notice's version (#30). Raise it together with the notice text in the web app: everyone who agreed to an older version is asked again. |
| `AT_RISK_ENABLED` | `false` (default). **Leave it off for this release.** | Turns on the nightly at-risk detection (B1). While it's off the job isn't scheduled, no flags are raised and nobody is notified. Turn it on only once the web app has the at-risk screens; until then its notifications would link to pages that don't exist. The flags API works either way and stays empty. |

These are already documented in the README and still apply:
- The existing secrets: database, JWT and the seeded admins.
- `VAPID_*` for push notifications.
- With `PHONE_VERIFICATION_ENABLED=true`, a real `SMS_PROVIDER`. `prod` refuses `true` with `SMS_PROVIDER=log`.

## 3. What changes for users

- Personal data is kept out of the application log: emails, invite codes and reasons (#40).
- Phone verification gets limits and an off switch (#28). On first deploy, codes issued in the minutes before can't be confirmed, and the daily limits start again.
- Students can be in several cohorts in one institution, and admins get an alert about it (#33). Moving a student between cohorts uses the move endpoint (frontend #22).
- Admins can see and remove facilitator assignments (#32).
- Facilitators' override rates are monitored, and review flags go to the owner or the platform admins (#36).
- The platform console shows pending and suspended separately (frontend #23).
- People must agree to the privacy notice to create an account, and can withdraw it (#30, frontend #26). Accounts that joined through a staff invite are asked at their next sign-in.
- People who withdrew consent get no notifications, push, notification email or invitations; they stay on rosters and their records are kept (#44).
- Anyone can delete their own account from Account Settings or the consent screen, with their password (#45, frontend #27). Admins and super admins have no Account Settings page yet, so for now they can only delete through the API.
- Students can ask about a class's attendance, a daily check-in or a released grade for 14 days (`DISPUTES_WINDOW_DAYS`), and staff answer (B2). Admins need the new `MANAGE_DISPUTES` permission to see and decline disputes; give it to the admin roles that should. `DISPUTE_RESOLVED` joins the default email types, so if production sets `NOTIFICATION_EMAIL_TYPES` itself, add it there. The email says only that the question was answered.
- At-risk attendance flags exist in the backend (#43), but the nightly detection is off (`AT_RISK_ENABLED`) until the screens are built.

### Notifications whose page isn't built yet

- **Override review flags** (`OVERRIDE_REVIEW_FLAGGED`, #36). They're sent when a facilitator's override rate passes the review level, to the institution's owners or the admins holding the review permission. They link to `/dashboard/super-admin/override-reviews/{id}` or `/dashboard/admin/override-reviews/{id}`, but **the web app has no such page in this release**. The flag can be read through the API (`/api/attendance/override-flags`; flags routed to the platform admins are at `/api/platform/override-flags`), and the notification text still says what happened. Nothing is turned off: there's no switch, and these flags are rare. The page is planned in A9.
- **At-risk flags** (`AT_RISK_FLAG_RAISED`, #43) link to `/dashboard/*/at-risk`, which isn't built either. That's why the nightly job ships off (above).

## 4. After the release

1. Check that the backend started with the `prod` profile. A refusal names the missing setting.
2. Sign in, then check one email arrives through the real provider.
3. Then release the frontend.
