# Private staging and launch

Banking Ledger runs as one Spring Boot HTTP container. It serves the browser UI and the API at the same origin and connects to a separate PostgreSQL database over JDBC.

## Configure private staging

1. Create an unlinked Vercel project using the Container framework. The root `Dockerfile` builds the image. Keep Git auto-deploy and production assignments off during staging.
2. Turn on Vercel Authentication before uploading the first build. Use a protection scope that covers the exact URLs you will test. If a new project requires an initial Production deployment before it accepts previews, deploy a protected static placeholder with `--prod --skip-domain`. Keep the banking source and secrets out of that placeholder. Confirm domain assignment was skipped before deploying the app to Preview.
3. Provision a dedicated PostgreSQL database for staging. If the provider exposes a Data API, put the banking tables in a schema outside the exposed schemas. Use a database login that owns only the staging schema and can run the Flyway migrations there. Use the provider's JDBC connection that supports full PostgreSQL sessions, with TLS and certificate verification configured as the provider documents.
4. Configure these values for the Preview environment only. Enter credentials through the hosting secret settings.

| Variable | Staging value |
| --- | --- |
| `PORT` | `8080` in Vercel project settings, matching the container's exposed port |
| `SPRING_PROFILES_ACTIVE` | `demo,staging` |
| `DB_URL` | Provider JDBC URL for the dedicated staging database |
| `DB_USERNAME` and `DB_PASSWORD` | The staging database login |
| `DB_SCHEMA` | `banking_staging` for a dedicated, unexposed schema |
| `JWT_SECRET` | A new Base64-encoded random value of at least 32 bytes |
| `DEMO_PASSWORD` | A unique test password of 16 to 72 UTF-8 bytes for the seeded users |
| `BANKING_WELCOME_CREDIT_ENABLED` | Set to `true` for the Phase 5 preview. Defaults to `false`. |
| `API_DOCS_ENABLED` | Defaults to `false`. Set `true` for Swagger on the protected preview if needed. |

For Supabase, use the host from the **Session pooler** connection panel (port `5432`) and the username format `<role>.<project-reference>`. Set `DB_URL` to `jdbc:postgresql://<pooler-host>:5432/postgres?sslmode=verify-full&sslrootcert=/app/certs/supabase-prod-ca-2021.crt`. The container includes the [public Supabase root CA](https://supabase-downloads.s3-ap-southeast-1.amazonaws.com/prod/ssl/prod-ca-2021.crt) with SHA-256 fingerprint `807025ad50d4ed219d2c9c7d299c004f824eb00cf7f65afef607d07b72e6cafa`.

The demo profile creates Alice, Bob, an admin, and their opening balances in a fresh database. The seed skips existing records. Changing `DEMO_PASSWORD` in the project settings does not rotate previously seeded passwords.

## Verify the deployed build

1. Use the exact preview URL. Check from a signed-out browser that both the home page and the readiness endpoint require Vercel authentication. Sign in through Vercel, then check that `/actuator/health/readiness` returns `UP`. A cold container can briefly return `503 OUT_OF_SERVICE` while Spring Boot initializes and checks the database. Retry readiness before running the workflow tests.
2. Register with test information in Banking Ledger. Open a zero-balance account and top it up by ₹1,000. Send ₹125.50 to `DEMO-BOB-1`. Check ₹874.50 remaining and confirm both activity entries.
3. Replay a top-up using its original UUID through the API and verify it returns the same receipt without a second credit. If testing through Swagger, keep it on the protected preview.
4. Verify an admin can review an alert and that policy pages and the favicon load. Record the deployment URL and commit SHA, then check Vercel runtime logs for application errors.
5. Keep the previous verified preview available for rollback. For this single-container app, roll back by deploying the previous known-good commit as a protected preview. Flyway does not reverse schema changes. Before future schema changes, make a staging backup and check that the previous app version can use the new schema.
6. For Phase 5, register a fresh customer on the preview with welcome credit enabled. Open two accounts, confirm the ₹10,000.00 welcome receipt in **Activity → Show funding**, and send ₹500.00 to the unfunded account. Confirm the resulting balances are ₹9,500.00 and ₹500.00. A previously registered customer opening an account still starts at ₹0.00.

## Test email verification in private staging

Set `SPRING_PROFILES_ACTIVE=staging`, `BANKING_WELCOME_CREDIT_ENABLED=true`,
`BANKING_EMAIL_VERIFICATION_ENABLED=true`, and `BANKING_EMAIL_VERIFICATION_CAPTURE=true` on the protected preview.
Use a fresh test email address. Open **Accounts** and confirm the **Open account** button is disabled until the email is verified.
The app requests a link after browser signup. A signed-in customer can also request another link after one minute.

In a separate browser session, sign in as a staging admin and open **Verification inbox**. Pending requests appear newest first.
Use **Open verification link** on the test address, or find it using **Search by email**. Choose **Confirm email** to return to the
inbox with the request removed. Then refresh **Accounts** in the customer session and open an account.
Verify that only the first account receives the welcome credit. A used or expired link is rejected. Existing customers can
verify voluntarily and retain access to their accounts.

The staging inbox captures test links inside the private app. For real delivery, set `BANKING_EMAIL_VERIFICATION_CAPTURE=false`,
configure `SPRING_MAIL_HOST`, `SPRING_MAIL_PORT`, `SPRING_MAIL_USERNAME`, and `SPRING_MAIL_PASSWORD`, then set the provider's
sender address in `BANKING_EMAIL_VERIFICATION_FROM` and the app's HTTPS origin in `BANKING_EMAIL_VERIFICATION_BASE_URL`.
The SMTP connection requires authenticated STARTTLS. Keep mail credentials in the hosting environment. The verification
flag defaults to `false`; leave it off until a real sender has been configured and tested.

## Test password recovery on private staging

Set `BANKING_PASSWORD_RESET_ENABLED=true` for the protected staging preview. Use the SMTP settings above and
set the HTTPS origin to the stable staging address. Password reset links go to the registered mailbox. The
staging admin inbox only handles email verification.

1. Sign in to a test account in two browser sessions. In a fresh tab, choose **Forgot password?** and enter its email.
2. Check the inbox for **Reset your Banking Ledger password**. Allow one minute between sends. The app allows up
   to five links per account in an hour. Only the latest link works, and it expires in 15 minutes.
3. Open the link and complete Vercel authentication if prompted. Enter the new password twice and save it.
4. Return to both earlier sessions and request account data. Both should require a new sign-in. Check the old
   password fails, the new one works, and reusing a consumed link fails.
5. Check that balances, verification status and welcome credit history are preserved.

## Test the sign-in cooldown on private staging

Use a dedicated test email. Keep one session signed in and use a second browser for the checks.

1. Submit four incorrect passwords for the same email within ten minutes. Each should return the same
   invalid credentials message. Change the capitalization of the email for the fifth failure.
2. Check that the sign-in button counts down from 60 seconds. Forgot password stays available.
   Another browser should show the remaining time for the same address. Retrying should not restart the timer.
3. Check the original session still works. After the countdown ends, sign in with the correct password.
4. Repeat the cooldown and complete a password reset. A new sign-in with the new password should work immediately,
   and the previous session should require sign-in again.

## Phase 7 account security checks

Run `./mvnw verify` with the isolated PostgreSQL test environment configured as in CI.
The recovery integration tests check both authenticated actions, session isolation, pending reset links,
the shared cooldown and access with a new sign-in. On a protected preview, use a dedicated test customer
to verify that both earlier sessions get HTTP 401 after **Security** → **Change password**. Sign in with
the new password, choose **Sign out everywhere**, confirm, and verify that the same password works again.
The sidebar **Sign out** button clears only the current tab.

## Phase 8 production settings

The public simulator uses the `banking-ledger` Vercel project, the dedicated `banking-ledger-prod` Supabase
database in Sydney and the `banking_production` schema. Its restricted login owns the application tables.
Keep `SPRING_PROFILES_ACTIVE=production` and `BANKING_WELCOME_CREDIT_ENABLED=true` for the one-time simulated
₹10,000 credit. Production startup rejects demo profiles, email capture, disabled verification or recovery,
and missing SMTP credentials.

Use the Production environment for `SPRING_MAIL_USERNAME`, `BANKING_EMAIL_VERIFICATION_FROM` (same sender)
and `SPRING_MAIL_PASSWORD` (a sensitive Google App Password). The production profile uses Gmail on port 587
with STARTTLS. Set `BANKING_EMAIL_VERIFICATION_BASE_URL` when switching both email flows from
`https://banking-ledger-six.vercel.app` to a new HTTPS origin.

## Phase 9 automated release checks

1. Run the CI PostgreSQL suite against an isolated database. The production-profile test uses an in-memory
   mailbox and verifies the public verification link, first account credit and second account balance.
2. From a clean checkout linked to `banking-ledger`, build with `vercel deploy --prod --skip-domain`.
   Keep generated deployment addresses protected. Use the exact candidate URL for the next command.
3. Run `python3 scripts/verify-release.py https://<candidate-host> --protected` using the authenticated Vercel CLI.
   Readiness checks PostgreSQL. Overall health also checks SMTP connectivity. Resolve failed checks before promotion.
4. Promote that tested deployment with `vercel promote <deployment-id>`. Run
   `python3 scripts/verify-release.py https://banking-ledger-six.vercel.app` without authentication.
   It checks release flags, the sign-in page, the favicon, policy links, static assets and API access controls.
5. Record the successful build and commit in the release notes. Roll back to a previously verified, compatible
   production build if necessary. Keep the private staging project separate.

Vercel documents [the Docker container runtime](https://vercel.com/docs/functions/runtimes/container) and [deployment protection](https://vercel.com/docs/deployment-protection).
