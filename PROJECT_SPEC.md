# Project Specification: Banking Transaction & Risk API

## 1. Project Overview

The **Banking Transaction & Risk API** is an enterprise-grade backend system built with **Java** and **Spring Boot 3**. It simulates core banking ledger operations—user authentication, account management, atomic fund transfers, transaction history, and real-time fraud/risk scoring.

### Core Engineering Objectives

* **ACID Atomicity:** Fund transfers (debit sender, credit receiver, insert ledger record) execute as a single database transaction.
* **Concurrency Safety:** Prevents double-spending and race conditions under simultaneous requests using database row-level locking (`PESSIMISTIC_WRITE`) and optimistic locking (`@Version`).
* **Idempotency:** Prevents duplicate deductions from network retries using unique transaction reference IDs.
* **Security:** Stateless JWT authentication; sender identity is strictly derived from the authenticated security context, never from request payloads.
* **Risk Evaluation:** A modular, rule-based risk engine evaluates transfers in real time to allow, flag, or block suspicious activity.

---

## 2. Technology Stack & Constraints

* **Language:** Java 21
* **Framework:** Spring Boot 3.5.x (Spring Web, Spring Data JPA, Spring Security 6, Spring Validation, Spring Actuator)
* **Database:** PostgreSQL (Production/Local)
* **Build Tool:** Maven (`./mvnw`)
* **Testing:** JUnit 5, Mockito, MockMvc
* **Containerization & CI/CD:** Docker Compose for local development and GitHub Actions for verification. Vercel deployment is deferred.
* **Strict Financial Constraint:** Floating-point types (`float`, `double`) are **strictly forbidden** for monetary values. All amounts and balances are in INR and must use `java.math.BigDecimal` with `precision = 15, scale = 2`.

---

## 3. System Architecture & Package Structure

The application follows a strict **Layered Architecture** with an isolated **Risk Engine** module. Business logic must never leak into Controllers, and Controllers must never return raw JPA Entities (always use DTOs).

```text
src/main/java/com/banking/
├── BankingTransactionRiskApiApplication.java # Entry point
├── config/                          # CORS, OpenAPI/Swagger, Security beans
├── controller/                      # REST endpoints, HTTP status mapping, @Valid DTOs
│   ├── AuthController.java
│   ├── AccountController.java
│   ├── TransactionController.java
│   └── AdminRiskController.java
├── service/                         # Business logic, @Transactional boundaries
│   ├── AuthService.java
│   ├── AccountService.java
│   └── TransactionService.java
├── repository/                      # Spring Data JPA interfaces & custom locking queries
│   ├── UserRepository.java
│   ├── AccountRepository.java
│   ├── TransactionRepository.java
│   └── RiskAlertRepository.java
├── entity/                          # JPA Entities mapped to PostgreSQL tables
│   ├── User.java
│   ├── Account.java
│   ├── Transaction.java
│   ├── RiskAlert.java
│   └── enums/
│       ├── Role.java                # CUSTOMER, ADMIN
│       ├── AccountStatus.java       # ACTIVE, FROZEN, CLOSED
│       ├── TransactionStatus.java   # PENDING, SUCCESS, FAILED, FLAGGED, BLOCKED
│       ├── RiskLevel.java           # LOW, MEDIUM, HIGH
│       └── ReviewStatus.java        # PENDING_REVIEW, APPROVED, REJECTED
├── dto/                             # Immutable Java records for API Requests/Responses
│   ├── request/
│   └── response/
├── risk/                            # Modular Rule-Based Risk Engine (Strategy Pattern)
│   ├── RiskAssessmentService.java
│   ├── RiskRule.java                # Interface: int evaluate(RiskContext context)
│   └── rules/
│       ├── HighAmountRule.java
│       ├── FrequentTransferRule.java
│       └── NewBeneficiaryRule.java
├── security/                        # JWT issuance, with verification by Spring Security’s resource server
└── exception/                       # GlobalExceptionHandler (@RestControllerAdvice) & custom exceptions

```

---

## 4. Database Schema Design

### `users`

| Column | Type | Constraints |
| --- | --- | --- |
| `id` | `BIGSERIAL` | Primary Key |
| `name` | `VARCHAR(100)` | `NOT NULL` |
| `email` | `VARCHAR(150)` | `UNIQUE, NOT NULL` |
| `password_hash` | `VARCHAR(255)` | `NOT NULL` (BCrypt) |
| `role` | `VARCHAR(20)` | `NOT NULL` (`CUSTOMER`, `ADMIN`) |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL` |

### `accounts`

| Column | Type | Constraints |
| --- | --- | --- |
| `id` | `BIGSERIAL` | Primary Key |
| `account_number` | `VARCHAR(20)` | `UNIQUE, NOT NULL` |
| `user_id` | `BIGINT` | Foreign Key -> `users(id)`, `NOT NULL` |
| `balance` | `NUMERIC(15,2)` | `NOT NULL`, `>= 0.00` |
| `status` | `VARCHAR(20)` | `NOT NULL` (`ACTIVE`, `FROZEN`, `CLOSED`) |
| `version` | `BIGINT` | Optimistic Locking (`@Version`) |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL` |

### `transactions`

| Column | Type | Constraints |
| --- | --- | --- |
| `id` | `BIGSERIAL` | Primary Key |
| `reference_id` | `VARCHAR(36)` | `UNIQUE, NOT NULL` (Idempotency Key / UUID) |
| `source_account_id` | `BIGINT` | Foreign Key -> `accounts(id)`, `NOT NULL` |
| `target_account_id` | `BIGINT` | Foreign Key -> `accounts(id)`, `NOT NULL` |
| `amount` | `NUMERIC(15,2)` | `NOT NULL`, `> 0.00` |
| `status` | `VARCHAR(20)` | `NOT NULL` (`PENDING`, `SUCCESS`, `FAILED`, `FLAGGED`, `BLOCKED`) |
| `description` | `VARCHAR(255)` | Optional |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL` |

### `risk_alerts`

| Column | Type | Constraints |
| --- | --- | --- |
| `id` | `BIGSERIAL` | Primary Key |
| `transaction_id` | `BIGINT` | Foreign Key -> `transactions(id)`, `UNIQUE, NOT NULL` |
| `risk_score` | `INT` | `NOT NULL` |
| `risk_level` | `VARCHAR(20)` | `NOT NULL` (`LOW`, `MEDIUM`, `HIGH`) |
| `reason` | `TEXT` | Comma-separated triggered rules |
| `review_status` | `VARCHAR(20)` | `NOT NULL` (`PENDING_REVIEW`, `APPROVED`, `REJECTED`) |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL` |

---

## 5. Core User Flows

### Flow A: Authentication (Register & Login)

1. Client sends `POST /api/auth/register` with `name`, `email`, `password`.
2. `AuthService` hashes the password using `BCryptPasswordEncoder`, assigns `Role.CUSTOMER`, and saves to `users`.
3. Client sends `POST /api/auth/login` with credentials.
4. `AuthService` authenticates and returns a signed **JWT** containing `userId`, `email`, and `role`.
5. All subsequent protected requests must include `Authorization: Bearer <token>`.

### Sign-in cooldown

Failed sign-ins use a shared PostgreSQL counter per normalized email, including unknown addresses.
The first failure starts a ten-minute window. The fifth failure in that window pauses sign-in for 60 seconds.
The API returns HTTP 429 and a `Retry-After` header in whole seconds on that failure and throughout the pause.
Further attempts leave the deadline unchanged. Successful sign-in, cooldown expiry and completed password
recovery clear the counter. Existing sessions stay valid during the pause. Password reset revokes them.

### Account security

Customers and administrators can open **Security** while signed in. Changing the password checks the
current password against the same failure limit as sign-in. A successful change cancels outstanding
reset links, clears failed attempts and revokes all sessions in one transaction. Sign out everywhere
revokes all sessions for the caller and keeps their password valid. Each action also ends the current
session. Other devices must sign in again on their next authenticated request.

### Password recovery

Enable recovery with `BANKING_PASSWORD_RESET_ENABLED=true`. The app sends a 15-minute link to the registered
mailbox using the configured HTTPS origin. Each replacement supersedes the previous link. The app stores a
SHA-256 digest and sends the token in a URL fragment. The browser removes the token from the address bar and
submits it only when the user saves a new password. The database consumes the link, replaces the BCrypt hash,
and increments the user's session version in one transaction. Each authenticated request checks the token's
session version against the database, so all earlier sign-ins for this user lose access after a reset.

### Flow B: Account Management

1. Authenticated user sends `POST /api/accounts` to open a new account.
2. `AccountService` generates a unique `account_number`, links it to the authenticated `user_id`, sets `status = ACTIVE`, and initializes `balance` at ₹0.00. A customer may open multiple accounts. Pre-funded demo accounts are provided by the local `demo` profile.
3. User retrieves their accounts via `GET /api/accounts/me` or a specific account via `GET /api/accounts/{id}` (verifying ownership).

### Flow C: Atomic Fund Transfer (Core Critical Path)

1. Client sends `POST /api/transactions/transfer` with `sourceAccountId`, `receiverAccountNumber`, `amount`, optional `description`, and optional UUID `idempotencyKey` (stored as `referenceId`). Without a key the server generates a reference.
2. **Idempotency Check:** `TransactionService` takes a PostgreSQL transaction-scoped advisory lock on the reference before acquiring account locks. An existing reference replays the recorded result for the original customer and same payload, including `422` for a blocked transfer. A mismatch returns `409 Conflict` with no details of the original transaction.
3. **Locking & Validation (inside `@Transactional`):**
* Read the customer ID from the authenticated JWT principal and verify ownership of the source account.
* Acquire **Pessimistic Write Locks** (`SELECT ... FOR UPDATE`) on both sender and receiver accounts. *Deadlock Prevention Rule:* Always lock accounts in deterministic order (sort by account ID before locking).
* Require two different accounts, both `ACTIVE`, a positive amount within the money precision, and sufficient sender balance. Transfers between a customer’s own accounts are allowed.


4. **Risk Engine Evaluation:**
* Pass transfer context to `RiskAssessmentService`.
* **Score 0–29 (`LOW`):** Proceed normally. Status = `SUCCESS`.
* **Score 30–59 (`MEDIUM`):** Proceed with transfer, set Status = `FLAGGED`, and create a `RiskAlert` record (`PENDING_REVIEW`).
* **Score 60+ (`HIGH`):** Save a `BLOCKED` transaction and a pending `RiskAlert` in the current transaction with both balances untouched. After the service commits, the controller returns HTTP `422` with the reference.


5. **Ledger Execution:**
* Deduct `amount` from sender `balance`.
* Add `amount` to receiver `balance`.
* Save `Account` updates and `Transaction` record.
* Commit transaction and return `TransferResponse`.



### Flow D: Admin Risk Review

1. Admin user (`Role.ADMIN`) calls `GET /api/admin/risk/alerts` to view `FLAGGED` and `BLOCKED` transactions.
2. Admin updates `review_status` to `APPROVED` or `REJECTED` via `PATCH /api/admin/risk/alerts/{id}`. Review affects only the alert. Repeating the same decision succeeds and changing a finalized decision returns `409`.

---

## 6. Risk Engine Specification

Implemented using the **Strategy Pattern** so new rules can be added as Spring `@Component` beans without modifying `RiskAssessmentService`.

| Rule Class | Condition | Risk Points |
| --- | --- | --- |
| `HighAmountRule` | Transfer amount `> 50,000.00` | `+30` |
| `FrequentTransferRule` | Source account made `>= 3` `SUCCESS` or `FLAGGED` outbound transfers in the last 60 seconds | `+25` |
| `NewBeneficiaryRule` | Source account has no previous `SUCCESS` or `FLAGGED` transfer to this receiver | `+15` |

---

## 7. API Endpoints Reference

| Method | Endpoint | Access | Purpose |
| --- | --- | --- | --- |
| `POST` | `/api/auth/register` | Public | Register a new customer |
| `POST` | `/api/auth/login` | Public | Authenticate and receive JWT, or return 429 with Retry-After during cooldown |
| `POST` | `/api/auth/change-password` | Signed in | Submit `currentPassword` and `newPassword` to change the password and end all sessions |
| `POST` | `/api/auth/sign-out-everywhere` | Signed in | Revoke the caller’s sessions on every device |
| `POST` | `/api/auth/forgot-password` | Public when enabled | Request a reset link with a generic HTTP 202 acknowledgement |
| `POST` | `/api/auth/reset-password` | Reset link holder | Submit a one-time token and new password |
| `POST` | `/api/accounts` | Customer | Create a new bank account |
| `GET` | `/api/accounts/me` | Customer | List authenticated user's accounts |
| `GET` | `/api/accounts/{id}` | Customer | Get specific account details |
| `POST` | `/api/accounts/{id}/top-ups` | Customer (demo profile) | Credit simulated funds to an owned account |
| `GET` | `/api/accounts/{id}/funding` | Customer | List funding receipts for an owned account |
| `GET` | `/api/accounts/{id}/top-ups` | Customer (demo profile) | Get paginated top-up receipts for an owned account |
| `POST` | `/api/transactions/transfer` | Customer | Execute atomic fund transfer |
| `GET` | `/api/transactions/{id}` | Customer | Get single transaction details |
| `GET` | `/api/transactions/history` | Customer | Get paginated transaction history |
| `GET` | `/api/admin/risk/alerts` | Admin | View flagged/blocked risk alerts |
| `PATCH` | `/api/admin/risk/alerts/{id}` | Admin | Review an alert |
| `GET` | `/actuator/health` | Public | Health check for cloud deployment |
| `GET` | `/actuator/health/readiness` | Public | Check startup completion and database connectivity |

---

Settled transfers are visible to both parties. Blocked attempts are visible to the sender and risk admins. History and risk alerts are paginated.

### Simulated funding

When `BANKING_WELCOME_CREDIT_ENABLED=true`, new customers are enrolled at registration. Their first account receives ₹10,000.00 in simulated funds. Creating the account, consuming eligibility, and writing the welcome receipt commit together. A conditional update to the customer's eligibility allows at most one credit across concurrent requests. Existing customers, seeded demo accounts, and subsequent accounts receive no welcome credit.

The `demo` profile exposes funding and receipt history for customer-owned accounts. A top-up requires an active account, a positive INR amount with at most two decimal places, and a client-supplied UUID. The service coordinates retries by UUID, locks the account row, and commits the balance credit and `account_top_ups` ledger entry together.

Each entry stores its UUID reference, account ID, amount, balance immediately after the credit, and timestamp. Matching retries replay this receipt. Reusing a top-up UUID for a different account or amount returns `409`. Funding and transfer references have independent namespaces. Top-up receipts appear in account funding history, and transfers continue to appear in transaction history.

## 8. Agent Development Guidelines

When generating or modifying code in this repository, adhere strictly to these rules:

1. **No Entity Exposure:** Always map Entities to Request/Response DTOs (`record` classes) in the Service layer.
2. **Global Exception Handling:** Throw domain-specific exceptions (`AccountNotFoundException`, `InsufficientBalanceException`, `DuplicateTransactionException`, `RiskRuleViolationException`) and handle them centrally in `GlobalExceptionHandler` returning a consistent JSON error structure (`timestamp`, `status`, `error`, `message`, `path`).
3. **Constructor Injection:** Always use constructor injection for Spring beans; avoid field injection (`@Autowired` on fields).
4. **Testing:** Every new Service method and Risk Rule must include unit tests in `src/test/java/com/banking/` using JUnit 5 and Mockito.
5. **Environment Variables:** Never hardcode database credentials or JWT secrets in `application.properties`. Always use `${ENV_VAR:default_value}` syntax.
