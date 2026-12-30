# Banking Ledger: INR transfers and risk review

**[Try the live simulator on Vercel](https://banking-ledger-six.vercel.app)**

Banking Ledger is a banking simulator with a web app and a REST API. Customers open accounts, transfer simulated Indian rupees (INR), and track their balances. A rule-based risk engine scores each transfer before money moves. Administrators can see which rules triggered an alert and record their review.

The backend uses **Java 21, Spring Boot 3.5, and PostgreSQL**. It records the debit, credit, and transfer receipt in a single database transaction. If a request times out, retrying it with the same idempotency key and payload returns the recorded result without debiting the sender twice.

## Try the live app

1. [Create a customer login](https://banking-ledger-six.vercel.app/#register) and confirm your email using the link in your inbox.
2. Open two accounts. The first receives a one-time **₹10,000 simulated welcome credit** and the second starts at ₹0.
3. Copy the second account number. On the first account, choose **Send money**, enter that number and ₹500, then select **Send transfer**.
4. Check the receipt and **Activity**. The two balances should be ₹9,500 and ₹500. Select **Show funding** to see the welcome credit.

All balances are simulated. Use an email address you control and keep real banking details out of the app. Public registration creates customers. The demo credentials and top-ups below are for local use only.

## Features

| Area | What you can do |
| --- | --- |
| Accounts | Open multiple INR accounts per customer, check balances and account status, and view funding receipts. |
| Transfers | Send money to another customer or between your own accounts. The app rejects same-account transfers and insufficient funds. |
| Activity | View paginated transfers, look up a transaction by ID, and match each receipt to its reference. Senders can also see blocked attempts. |
| Risk review | Admins can inspect a transfer's score, triggered rules, and status, then approve or reject a pending alert. |
| Sign-in and recovery | Verify your email, request a one-time password reset link, change your password, or sign out on all devices. Five failed attempts in ten minutes trigger a 60-second countdown. |
| Access control | Spring Security checks JWTs, session versions, roles, and account ownership. A password change or reset revokes earlier sessions and cancels outstanding reset links. |
| Ledger consistency | PostgreSQL row locks prevent concurrent transfers from overspending a balance. Matching retries reuse a receipt. Conflicting uses of a recorded key return HTTP 409. |

## How transfer risk works

The simulator adds points for each rule that matches a transfer.

| Rule | Points |
| --- | ---: |
| Amount exceeds ₹50,000 | 30 |
| The source account has already sent at least three completed or flagged transfers in the past 60 seconds | 25 |
| The source account has never completed a transfer to this recipient | 15 |

A **score below 30** completes the transfer. A **score of 30–59** moves the funds and flags the transfer for review. A **score of 60 or more** blocks the transfer, records an alert, and leaves both balances unchanged. Approving or rejecting an alert changes the review status only. It never reverses a completed transfer or releases a blocked one.

To see a flagged transfer with the welcome credit, open a third account. Within 60 seconds, send ₹10 three times from the first account to the second, then ₹10 from the first to the new third account. The fourth transfer scores 40 points for frequency and a new recipient.

[Project specification](PROJECT_SPEC.md) · [Privacy Policy](https://banking-ledger-six.vercel.app/privacy.html) · [Terms and Conditions](https://banking-ledger-six.vercel.app/terms.html) · [Staging and release guide](docs/staging.md)

## Run locally

For the first run from the repository root, use Docker Compose and OpenSSL.

```sh
printf 'JWT_SECRET=%s\n' "$(openssl rand -base64 32)" > .env
docker compose up --build -d
curl -f --retry 15 --retry-connrefused --retry-delay 1 http://localhost:8080/actuator/health/readiness
```

Compose binds the API to localhost and runs PostgreSQL with a persistent volume. The first startup runs Flyway migrations and seeds the demo accounts. Swagger UI is at `http://localhost:8080/swagger-ui.html`. Use `docker compose down` to stop the stack and keep its data. To keep existing JWTs valid across restarts, reuse the same `.env`.

### Local web app and demo logins

Open [Banking Ledger](http://localhost:8080/) after Compose reports readiness. Create a sign-in, open an account, then use **Top up** in the demo profile. Use **Send money** to transfer funds and **Activity** to check both transfers and top-ups. Demo admins are taken to **Risk alerts** after signing in.

The following sign-ins work with the local `demo` profile. Use the local Swagger UI for the API examples below.

| Demo login | Role | Accounts and opening balance |
| --- | --- | --- |
| `alice@banking.example` | Customer | `DEMO-ALICE-1` ₹250,000.00 and `DEMO-ALICE-2` ₹5,000.00 |
| `bob@banking.example` | Customer | `DEMO-BOB-1` ₹10,000.00 |
| `admin@banking.example` | Admin | Admin access to risk alerts |

The demo password is `BankingDemo123!` for all three users. Keep the `demo` profile on a local database. Public registration always creates customers.

### Test the welcome credit

Run `BANKING_WELCOME_CREDIT_ENABLED=true docker compose up --build -d` locally, then register a new user. Open two accounts. The first opens with ₹10,000.00 in simulated funds and the second starts at ₹0.00. In **Activity → Show funding**, select the first account to see its welcome credit receipt. Send ₹500.00 to your second account and check for balances of ₹9,500.00 and ₹500.00. Users who registered before the feature was enabled keep their existing balances and receive no welcome credit.

### Fund a new account in Swagger with welcome credit disabled

1. Register at `POST /api/auth/register`, then call `POST /api/auth/login` with the same credentials. In Swagger, click **Authorize** and paste the `accessToken` value.
2. Call `POST /api/accounts` and copy the new account's `id`. Its balance is ₹0.00.
3. Call `POST /api/accounts/{id}/top-ups` with that ID and a new UUID. For example:

   ```json
   {
     "amount": 1000.00,
     "idempotencyKey": "253a3daf-e29b-441c-9987-e66ec70cc970"
   }
   ```

4. Use the new account as `sourceAccountId` in `POST /api/transactions/transfer`. For example, send ₹125.50 to `DEMO-BOB-1`.
5. Check `GET /api/accounts/me` for the remaining ₹874.50, `GET /api/accounts/{id}/top-ups` for the funding receipt, and `GET /api/transactions/history` for the transfer.

Top-ups are simulated and available only with the `demo` profile. Both top-up routes require an account owned by the caller. A matching retry returns the original receipt, including its `balanceAfter`, even after later transfers. Reusing a top-up key with a different account or amount returns `409 Conflict`. Use a new UUID for each new top-up.

### Try a transfer with curl

Log in as Alice with `POST /api/auth/login` and JSON `{"email":"alice@banking.example","password":"BankingDemo123!"}`. Set `TOKEN` to the returned `accessToken`, then get Alice’s account IDs.

```sh
curl -sS http://localhost:8080/api/accounts/me \
  -H "Authorization: Bearer $TOKEN"
```

Set `SOURCE_ACCOUNT_ID` to the ID for `DEMO-ALICE-1`.

```sh
KEY=$(uuidgen | tr '[:upper:]' '[:lower:]')
curl -sS http://localhost:8080/api/transactions/transfer \
  -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d "{\"sourceAccountId\":$SOURCE_ACCOUNT_ID,\"receiverAccountNumber\":\"DEMO-BOB-1\",\"amount\":125.50,\"idempotencyKey\":\"$KEY\"}"
```

Reuse the same key and payload to replay the outcome. A different amount, source, receiver, description or originating customer returns `409 Conflict` for a previously recorded key. Requests that omit the key receive a generated reference. Validation and insufficient-funds errors that create no ledger entry leave the key available for another attempt.

## API reference

Use `Authorization: Bearer <accessToken>` for authenticated requests. The browser reads the enabled features from `GET /app/config`.

| Method | Path | Access |
| --- | --- | --- |
| POST | `/api/auth/register`, `/api/auth/login` | Public |
| GET | `/api/auth/me` | Signed in |
| POST | `/api/auth/verification/send` | Customer with verification enabled |
| POST | `/api/auth/verification/confirm` | Verification link holder |
| POST | `/api/auth/forgot-password`, `/api/auth/reset-password` | Public recovery request and one-time reset link |
| POST | `/api/auth/change-password`, `/api/auth/sign-out-everywhere` | Signed in |
| GET, POST | `/api/admin/verification/inbox` | Admin on private staging with email capture enabled |
| POST | `/api/accounts` | Customer |
| GET | `/api/accounts/me`, `/api/accounts/{id}` | Customer |
| GET | `/api/accounts/{id}/funding` | Customer |
| POST | `/api/accounts/{id}/top-ups` | Customer (demo profile) |
| GET | `/api/accounts/{id}/top-ups` | Customer (demo profile) |
| POST | `/api/transactions/transfer` | Customer |
| GET | `/api/transactions/{id}`, `/api/transactions/history` | Customer |
| GET | `/api/admin/risk/alerts` | Admin |
| PATCH | `/api/admin/risk/alerts/{id}` | Admin |
| GET | `/actuator/health` | Public |
| GET | `/actuator/health/readiness` | Public |

History and alert lists support zero-based `page` and `size` (1–100). Settled transfers appear in both participants’ history. Blocked attempts appear in the sender’s history and return `422` with their `referenceId`. Admins can submit `{"reviewStatus":"APPROVED"}` or `{"reviewStatus":"REJECTED"}`. Review changes the alert status only.

## Development and testing

The browser UI uses HTML, CSS, and JavaScript served by Spring Boot. Spring Data JPA and JDBC share the PostgreSQL database, and Flyway applies schema migrations. The [GitHub Actions workflow](.github/workflows/ci.yml) runs the Maven tests against an isolated database. The [release checks](scripts/verify-release.py) verify the deployed site, database readiness, SMTP connection, and access controls.

### Run with Maven

For an existing PostgreSQL database, set `DB_URL` to its JDBC URL, set `DB_USERNAME` and `DB_PASSWORD`, and set `JWT_SECRET` to a Base64-encoded secret of at least 32 bytes. Then run `./mvnw spring-boot:run`. The database user needs permission to run Flyway migrations. The demo data requires `SPRING_PROFILES_ACTIVE=demo`. Set `API_DOCS_ENABLED=true` to enable Swagger and `CORS_ALLOWED_ORIGINS` to a comma-separated list of allowed browser origins if needed.

Run unit tests with `./mvnw test`. To include the PostgreSQL integration suite, point it at a dedicated test database.

```sh
BANKING_TEST_DB_URL=jdbc:postgresql://localhost:5432/banking_test \
BANKING_TEST_DB_USERNAME=banking_test BANKING_TEST_DB_PASSWORD=banking_test \
./mvnw verify
```

The integration suite applies migrations and writes test data. Use a dedicated database separate from staging and production.
