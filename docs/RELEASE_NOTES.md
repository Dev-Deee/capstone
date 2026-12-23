# Release notes: next release (develop to main)

Written 23 Dec 2026 against develop `62d2ed3`. Nothing here has been released. Production is
not touched until the release is approved. The release order from earlier notes still holds:
backend to main, check it, then frontend to main. Never the frontend first.

## 1. Database migrations, in the order they must run

`ddl-auto=update` adds new tables and nullable columns itself, but it never rewrites CHECK
constraints and can't add NOT NULL columns to tables that have rows. Run these by hand on the
production database **before the new backend starts**, one at a time, in this order. Each is
safe to run twice. Several of them rebuild the same constraint (`notification_type_check`), and
the last one to run wins, so the order matters: it is filename order, which
`MigrationConstraintsTest` checks.

Main (`daa62cb`) is missing these five files. Steps 1 and 2 came before this release cycle.
Run them too unless you know they already ran on production. There is no migration-tracking
table to check, and both are safe to run again.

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
```

Before step 1, back up the database. After step 5, record the two numbers it prints. Rows it
can't match stay empty, which is expected.

When #30 (consent) is merged, its `2026-12-23_consent.sql` joins this list. Its place will be
set and checked then, because it rebuilds `audit_log_action_check`.

## 2. Environment variables this release needs

Set these on the production server before starting the new backend. Values are secrets where
marked: never in the repo, chat or logs.

| Variable | Value | Why |
|---|---|---|
| `SPRING_PROFILES_ACTIVE` | `prod` | Marks production. It turns on the startup refusals below. |
| `PII_HASH_SECRET` | random, **at least 32 characters**. **Secret.** | Key for the HMAC hashes of phone numbers and IPs (#40). The `prod` profile won't start without it. Keep it stable: changing it restarts the daily phone-code limits. Generate it with `openssl rand -base64 48`. |
| `EMAIL_PROVIDER` | a real provider: `smtp`, `brevo-api`, `resend-api` or `mailjet-api`, plus the variables that provider needs (README, Email section) | The `prod` profile refuses the `log` provider, whether it was chosen or fell back because a setting was missing (#40). |
| `CONSENT_VERSION` | e.g. `v1` | Arrives with #30. The privacy notice's version; raise it together with the notice text in the web app. Not read by develop yet. |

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

## 4. After the release

1. Check that the backend started with the `prod` profile. A refusal names the missing setting.
2. Sign in, then check one email arrives through the real provider.
3. Then release the frontend.
