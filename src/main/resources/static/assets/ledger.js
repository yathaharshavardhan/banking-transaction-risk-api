const main = document.querySelector("#main");
const navigation = document.querySelector("#navigation");
const sessionView = document.querySelector("#session");
const tokenKey = "banking-ledger.access-token";
const currency = new Intl.NumberFormat("en-IN", { style: "currency", currency: "INR" });
const dateTime = new Intl.DateTimeFormat("en-IN", { dateStyle: "medium", timeStyle: "short" });
const customerViews = ["accounts", "transfer", "activity"];

const state = {
    token: null,
    profile: null,
    demoFunding: false,
    emailVerification: false,
    verificationInbox: false,
    passwordReset: false,
    preferredAccount: null,
    receipt: null,
    pending: new Map()
};

const labels = {
    ACTIVE: "Active", FROZEN: "Frozen", CLOSED: "Closed",
    SUCCESS: "Completed", FLAGGED: "Flagged", BLOCKED: "Blocked",
    FAILED: "Failed", PENDING: "Pending", PENDING_REVIEW: "Pending review",
    APPROVED: "Approved", REJECTED: "Rejected",
    HIGH: "High", MEDIUM: "Medium", LOW: "Low"
};

function text(tag, value, className) {
    const element = document.createElement(tag);
    element.textContent = value;
    if (className) element.className = className;
    return element;
}

function rangeMessage(amount) {
    const valid = /^\d{1,13}(\.\d{1,2})?$/.test(amount) && /[1-9]/.test(amount);
    return valid ? "" : "Enter an amount greater than ₹0 with up to two decimal places.";
}

function showFeedback(element, message = "", kind = "error") {
    element.textContent = message;
    element.dataset.kind = kind;
    element.hidden = !message;
}

function setStatus(element, status) {
    element.textContent = labels[status] ?? status;
    const positive = ["ACTIVE", "SUCCESS", "APPROVED", "LOW"];
    const warning = ["FLAGGED", "PENDING", "PENDING_REVIEW", "MEDIUM"];
    const danger = ["BLOCKED", "FAILED", "REJECTED", "FROZEN", "HIGH"];
    element.dataset.tone = positive.includes(status) ? "positive"
        : warning.includes(status) ? "warning" : danger.includes(status) ? "danger" : "neutral";
    return element;
}

function tabToken() {
    try {
        return sessionStorage.getItem(tokenKey);
    } catch {
        return null;
    }
}

function rememberToken(token) {
    try {
        if (token) sessionStorage.setItem(tokenKey, token);
        else sessionStorage.removeItem(tokenKey);
    } catch {
        // In-memory authentication still works when browser storage is unavailable.
    }
}

class RequestError extends Error {
    constructor(message, status, referenceId, retryAfter = 0) {
        super(message);
        this.status = status;
        this.referenceId = referenceId;
        this.retryAfter = retryAfter;
    }
}

async function api(path, { method = "GET", body, token = state.token } = {}) {
    const headers = { Accept: "application/json" };
    if (token) headers.Authorization = "Bearer " + token;
    if (body !== undefined) headers["Content-Type"] = "application/json";

    let response;
    try {
        response = await fetch(path, {
            method, headers, cache: "no-store", credentials: "same-origin",
            body: body === undefined ? undefined : JSON.stringify(body)
        });
    } catch {
        throw new RequestError("Could not reach the server. Check your connection and try again.", 0);
    }

    const data = await response.json().catch(() => null);
    if (response.status === 401 && token && token === state.token) {
        signOut("Your session expired. Sign in again.");
    }
    if (!response.ok) {
        const retryAfter = Number(response.headers.get("Retry-After"));
        throw new RequestError(data?.message ?? "The request could not be completed.", response.status,
            data?.referenceId, retryAfter);
    }
    if (data === null) throw new RequestError("The server response could not be read. Try again.", 0);
    return data;
}

async function action(button, feedback, run) {
    button.disabled = true;
    showFeedback(feedback);
    try {
        await run();
    } catch (error) {
        if (feedback.isConnected) showFeedback(feedback, error.message);
        return error;
    } finally {
        button.disabled = false;
    }
}

async function submitMoney(path, payload) {
    const token = state.token;
    const intent = JSON.stringify([path, payload]);
    const idempotencyKey = state.pending.get(intent) ?? crypto.randomUUID();
    state.pending.set(intent, idempotencyKey);
    try {
        const result = await api(path, { method: "POST", body: { ...payload, idempotencyKey } });
        if (state.token === token) state.pending.delete(intent);
        return result;
    } catch (error) {
        if (state.token === token && error.status >= 400 && error.status < 500 && error.status !== 429) {
            state.pending.delete(intent);
        }
        throw error;
    }
}

function signOut(message = "") {
    rememberToken(null);
    state.token = null;
    state.profile = null;
    state.preferredAccount = null;
    state.receipt = null;
    state.pending.clear();
    showView("login", message);
}

function currentView() {
    return location.hash.slice(1).split("?", 1)[0];
}

function navigate(view) {
    if (currentView() === view) showView(view);
    else location.hash = view;
}

function renderShell(view) {
    navigation.hidden = !state.profile;
    sessionView.hidden = !state.profile;
    for (const link of navigation.querySelectorAll("[data-view]")) {
        link.hidden = link.dataset.view !== "security" && (state.profile?.role === "ADMIN"
            ? link.dataset.view !== "risk" && !(state.verificationInbox && link.dataset.view === "verification-inbox")
            : !customerViews.includes(link.dataset.view));
        if (link.dataset.view === view) link.setAttribute("aria-current", "page");
        else link.removeAttribute("aria-current");
    }
    if (state.profile) {
        document.querySelector("#session-email").textContent = state.profile.email;
        document.querySelector("#session-role").textContent = state.profile.role === "ADMIN" ? "Administrator" : "Customer";
    }
}

function showView(requested, message = "") {
    const isAuth = !state.profile;
    let view;
    if (requested === "reset-password" && state.passwordReset) view = "reset-password";
    else if (requested === "forgot-password" && state.passwordReset && isAuth) view = "forgot-password";
    else if (requested === "verify-email" && state.emailVerification) view = "verify-email";
    else if (isAuth) view = requested === "register" ? "register" : "login";
    else if (requested === "security") view = "security";
    else if (state.profile.role === "ADMIN") {
        view = requested === "verification-inbox" && state.verificationInbox ? requested : "risk";
    } else view = customerViews.includes(requested) ? requested : "accounts";
    if (view !== currentView()) history.replaceState(null, "", "#" + view);
    renderShell(view);
    const template = document.querySelector("#" + (["login", "register"].includes(view) ? "auth" : view) + "-template");
    main.replaceChildren(template.content.cloneNode(true));
    main.setAttribute("aria-busy", "false");
    main.querySelector("h1").focus();
    if (view === "reset-password" || view === "forgot-password") renderRecovery(view);
    else if (view === "verify-email") renderVerifyEmail();
    else if (isAuth) renderAuth(view, message);
    else if (view === "security") renderSecurity();
    else if (view === "verification-inbox") renderVerificationInbox(message);
    else if (view === "accounts") renderAccounts(message);
    else if (view === "transfer") renderTransfer();
    else if (view === "activity") renderActivity();
    else renderRiskAlerts();
}

function showSignInCooldown(form, address, seconds) {
    const submit = form.querySelector("[data-auth-submit]");
    const feedback = form.querySelector("[data-feedback]");
    const email = form.elements.email;
    const deadline = Date.now() + seconds * 1000;
    const original = submit.textContent;
    showFeedback(feedback, email.readOnly ? "Too many failed attempts. Wait before changing your password."
        : "Too many failed attempts. Sign-in is paused for this email.");

    function tick() {
        if (!form.isConnected) return;
        const remaining = Math.ceil((deadline - Date.now()) / 1000);
        if (remaining <= 0 || email.value.trim().toLowerCase() !== address.toLowerCase()) {
            email.removeEventListener("input", tick);
            clearTimeout(timer);
            submit.disabled = false;
            submit.textContent = original;
            showFeedback(feedback, remaining <= 0 ? "You can try again now." : "", "success");
            return;
        }
        submit.disabled = true;
        submit.textContent = "Try again in " + remaining + (remaining === 1 ? " second" : " seconds");
        clearTimeout(timer);
        timer = setTimeout(tick, 1000);
    }
    let timer;
    email.addEventListener("input", tick);
    tick();
}

function renderAuth(view, message) {
    const form = main.querySelector("[data-auth-form]");
    const feedback = form.querySelector("[data-feedback]");
    const submit = form.querySelector("button");
    const register = view === "register";
    main.querySelector("[data-forgot-link]").hidden = register || !state.passwordReset;
    if (register) {
        main.querySelector("[data-auth-title]").textContent = "Create an account";
        main.querySelector("[data-auth-copy]").textContent = "Create your sign-in for the banking simulator.";
        main.querySelector("[data-auth-prompt]").textContent = "Already registered?";
        const link = main.querySelector("[data-auth-link]");
        link.href = "#login";
        link.textContent = "Sign in";
        form.querySelector("[data-name-field]").hidden = false;
        form.elements.name.disabled = false;
        form.elements.name.required = true;
        form.elements.password.minLength = 8;
        form.elements.password.autocomplete = "new-password";
        submit.textContent = "Create account";
    }
    if (message) showFeedback(feedback, message,
        message === "Email verified." || message === passwordUpdated || message === signedOutEverywhere ? "success" : "error");
    form.addEventListener("submit", async event => {
        event.preventDefault();
        if (submit.disabled) return;
        const fields = new FormData(form);
        const credentials = { email: fields.get("email").trim(), password: fields.get("password") };
        const error = await action(submit, feedback, async () => {
            if (register) {
                await api("/api/auth/register", {
                    method: "POST", body: { ...credentials, name: fields.get("name").trim() }, token: null
                });
            }
            const login = await api("/api/auth/login", { method: "POST", body: credentials, token: null });
            const profile = await api("/api/auth/me", { token: login.accessToken });
            if (!form.isConnected) return;
            state.token = login.accessToken;
            state.profile = profile;
            rememberToken(state.token);
            showView("accounts");
            if (register && profile.emailVerificationRequired) {
                main.querySelector("[data-send-verification]")?.click();
            }
        });
        if (form.isConnected && error?.status === 429 && Number.isInteger(error.retryAfter) && error.retryAfter > 0) {
            if (register) {
                showView("login");
                main.querySelector("[data-auth-form]").elements.email.value = credentials.email;
            }
            showSignInCooldown(main.querySelector("[data-auth-form]"), credentials.email, error.retryAfter);
        }
    });
}

const passwordUpdated = "Password updated. Sign in again on each device.";
const signedOutEverywhere = "Signed out on all devices.";

function validNewPassword(form, feedback) {
    const password = form.elements.password.value;
    if (password !== form.elements.confirmation.value) {
        showFeedback(feedback, "The passwords do not match. Enter them again.");
        form.elements.confirmation.focus();
        return false;
    }
    if (new TextEncoder().encode(password).length > 72) {
        showFeedback(feedback, "Password must use at most 72 UTF-8 bytes.");
        return false;
    }
    return true;
}

function renderSecurity() {
    const form = main.querySelector("[data-change-password]");
    const feedback = form.querySelector("[data-feedback]");
    const submit = form.querySelector("[data-auth-submit]");
    form.elements.email.value = state.profile.email;
    form.addEventListener("submit", async event => {
        event.preventDefault();
        if (submit.disabled || !validNewPassword(form, feedback)) return;
        const token = state.token;
        const error = await action(submit, feedback, async () => {
            const body = { currentPassword: form.elements.currentPassword.value, newPassword: form.elements.password.value };
            await api("/api/auth/change-password", { method: "POST", token, body });
            form.reset();
            if (state.token === token) signOut(passwordUpdated);
        });
        if (form.isConnected && error?.status === 429 && error.retryAfter > 0) {
            showSignInCooldown(form, state.profile.email, error.retryAfter);
        }
    });

    const devices = main.querySelector("[data-revoke-sessions]");
    const ask = devices.querySelector("[data-ask]");
    const confirm = devices.querySelector("[data-confirm]");
    const revoke = devices.querySelector("[type=submit]");
    const status = devices.querySelector("[data-feedback]");
    ask.addEventListener("click", () => {
        ask.hidden = true;
        confirm.hidden = false;
        revoke.focus();
    });
    devices.querySelector("[data-cancel]").addEventListener("click", () => {
        if (revoke.disabled) return;
        confirm.hidden = true;
        ask.hidden = false;
        showFeedback(status);
        ask.focus();
    });
    devices.addEventListener("submit", event => {
        event.preventDefault();
        if (confirm.hidden || revoke.disabled) return;
        const token = state.token;
        action(revoke, status, async () => {
            await api("/api/auth/sign-out-everywhere", { method: "POST", token });
            if (state.token === token) signOut(signedOutEverywhere);
        });
    });
}

function renderRecovery(view) {
    const form = main.querySelector("[data-recovery-form]");
    const feedback = main.querySelector("[data-feedback]");
    const submit = form.querySelector("button");
    const reset = view === "reset-password";
    const token = new URLSearchParams(location.hash.split("?")[1]).get("token");
    if (reset) {
        // The secret stays in this form's closure and never goes into a request URL.
        history.replaceState(null, "", "#reset-password");
        if (!token || !/^[A-Za-z0-9_-]{43}$/.test(token)) {
            form.hidden = true;
            showFeedback(feedback, "This password reset link is invalid or expired. Request a new link.");
            return;
        }
    }
    form.addEventListener("submit", event => {
        event.preventDefault();
        action(submit, feedback, async () => {
            if (!reset) {
                const result = await api("/api/auth/forgot-password", {
                    method: "POST", token: null, body: { email: form.elements.email.value.trim() }
                });
                if (form.isConnected) showFeedback(feedback, result.message, "success");
                return;
            }
            const password = form.elements.password.value;
            if (!validNewPassword(form, feedback)) return;
            await api("/api/auth/reset-password", { method: "POST", token: null, body: { token, password } });
            form.reset();
            if (form.isConnected) signOut(passwordUpdated);
        });
    });
}

function renderVerifyEmail() {
    const token = new URLSearchParams(location.hash.split("?")[1]).get("token");
    const confirm = main.querySelector("[data-confirm-email]");
    const feedback = main.querySelector("[data-feedback]");
    const next = main.querySelector("[data-verification-continue]");
    const destination = state.profile?.role === "ADMIN" ? "verification-inbox" : state.profile ? "accounts" : "login";
    next.href = "#" + destination;
    if (destination === "verification-inbox") next.textContent = "Back to verification inbox";
    if (!token || !/^[A-Za-z0-9_-]{43}$/.test(token)) {
        confirm.hidden = true;
        showFeedback(feedback, "This verification link is invalid or expired.");
        return;
    }
    confirm.addEventListener("click", () => action(confirm, feedback, async () => {
        await api("/api/auth/verification/confirm", { method: "POST", body: { token }, token: null });
        if (!confirm.isConnected) return;
        history.replaceState(null, "", "#verify-email");
        confirm.hidden = true;
        if (state.token) state.profile = await api("/api/auth/me");
        if (confirm.isConnected) showView(destination, "Email verified.");
    }));
}

function renderVerificationInbox(message) {
    const form = main.querySelector("[data-inbox-form]");
    const button = form.querySelector("button");
    const feedback = form.querySelector("[data-feedback]");
    const link = form.querySelector("[data-verification-link]");
    const listFeedback = main.querySelector("[data-inbox-feedback]");
    const table = main.querySelector("[data-inbox-table]");
    const refresh = main.querySelector("[data-inbox-refresh]");
    const pages = main.querySelector("[data-pagination]");
    const previous = pages.querySelector("[data-prev]");
    const next = pages.querySelector("[data-next]");
    const endpoint = "/api/admin/verification/inbox";
    let page = 0;

    function lookup(email) {
        return api(endpoint, { method: "POST", body: { email } });
    }

    const columns = [
        { title: "Email", value: entry => entry.email },
        { title: "Requested", value: entry => dateTime.format(new Date(entry.requestedAt)) },
        { title: "Expires", value: entry => dateTime.format(new Date(entry.expiresAt)) },
        { title: "Action", value: entry => {
            const open = text("button", "Open verification link", "button secondary");
            open.type = "button";
            open.setAttribute("aria-label", "Open verification link for " + entry.email);
            open.addEventListener("click", () => action(open, listFeedback, async () => {
                const result = await lookup(entry.email);
                if (open.isConnected) navigate(result.path.slice(2));
            }));
            return open;
        } }
    ];

    async function load() {
        if (refresh.disabled) return;
        refresh.disabled = true;
        pages.hidden = true;
        table.setAttribute("aria-busy", "true");
        table.replaceChildren(text("p", "Loading pending requests…", "loading"));
        try {
            let result = await api(endpoint + "?page=" + page);
            if (page > 0 && !result.content.length) result = await api(endpoint);
            if (!table.isConnected) return;
            page = result.page;
            dataTable(table, columns, result.content, "No pending verification requests.", "Pending verification requests");
            pages.hidden = page === 0 && !result.hasNext;
            previous.disabled = page === 0;
            next.disabled = !result.hasNext;
            pages.querySelector("[data-page-label]").textContent = "Page " + (page + 1);
        } catch (error) {
            if (table.isConnected) {
                table.replaceChildren();
                showFeedback(listFeedback, error.message);
            }
        } finally {
            table.setAttribute("aria-busy", "false");
            refresh.disabled = false;
        }
    }

    form.addEventListener("submit", event => {
        event.preventDefault();
        link.hidden = true;
        action(button, feedback, async () => {
            const result = await lookup(form.elements.email.value.trim());
            if (!form.isConnected) return;
            link.href = result.path;
            link.hidden = false;
        });
    });
    refresh.addEventListener("click", () => { showFeedback(listFeedback); page = 0; load(); });
    previous.addEventListener("click", () => { page--; load(); });
    next.addEventListener("click", () => { page++; load(); });
    if (message) showFeedback(listFeedback, message, "success");
    load();
}

function renderAccounts(message) {
    const grid = main.querySelector("[data-accounts]");
    const feedback = main.querySelector("[data-feedback]");
    const open = main.querySelector("[data-open-account]");
    const funding = main.querySelector("[data-funding-panel]");
    const form = funding.querySelector("form");
    const fundingFeedback = form.querySelector("[data-feedback]");
    const submit = form.querySelector("[type=submit]");
    if (message) showFeedback(feedback, message, "success");
    const verification = main.querySelector("[data-verify-panel]");
    if (state.emailVerification && !state.profile.emailVerified) {
        verification.hidden = false;
        const required = state.profile.emailVerificationRequired;
        open.disabled = required;
        const purpose = required
            ? "Confirm your email before opening your first account."
            : "Confirm that you have access to your email address.";
        verification.querySelector("[data-verify-copy]").textContent = state.verificationInbox
            ? purpose + " On staging, your link is available to an admin under Verification inbox."
            : purpose;
        const send = verification.querySelector("[data-send-verification]");
        if (state.verificationInbox) send.textContent = "Create staging link";
        const status = verification.querySelector("[data-feedback]");
        send.addEventListener("click", () => action(send, status, async () => {
            const result = await api("/api/auth/verification/send", { method: "POST" });
            if (status.isConnected) {
                showFeedback(status, result.message, "success");
                send.textContent = state.verificationInbox ? "Create new staging link" : "Resend verification link";
            }
        }));
    }
    let fundingAccount;
    let trigger;
    let accountVersion = 0;

    function closeFunding(restoreFocus) {
        funding.hidden = true;
        form.reset();
        showFeedback(fundingFeedback);
        if (restoreFocus && trigger?.isConnected) trigger.focus();
    }

    async function loadAccounts() {
        const version = ++accountVersion;
        try {
            const accounts = await api("/api/accounts/me");
            if (!grid.isConnected || version !== accountVersion) return;
            grid.replaceChildren();
            if (accounts.length === 0) {
                grid.append(text("p", state.profile.emailVerificationRequired
                    ? "Verify your email to open your first account."
                    : "No accounts yet. Open an account to get started.", "empty"));
            }
            for (const account of accounts) {
                const card = document.querySelector("#account-template").content.cloneNode(true);
                card.querySelector("[data-account-number]").textContent = account.accountNumber;
                card.querySelector("[data-account-balance]").textContent = currency.format(account.balance);
                setStatus(card.querySelector("[data-account-status]"), account.status);
                const transfer = card.querySelector("[data-transfer]");
                transfer.disabled = account.status !== "ACTIVE";
                transfer.addEventListener("click", () => {
                    state.preferredAccount = account.id;
                    navigate("transfer");
                });
                const topUp = card.querySelector("[data-top-up]");
                topUp.hidden = !state.demoFunding;
                topUp.disabled = account.status !== "ACTIVE";
                topUp.addEventListener("click", () => {
                    if (submit.disabled) return;
                    fundingAccount = account;
                    trigger = topUp;
                    funding.querySelector("[data-funding-account]").textContent = account.accountNumber;
                    form.reset();
                    showFeedback(fundingFeedback);
                    funding.hidden = false;
                    form.elements.amount.focus();
                });
                grid.append(card);
            }
        } catch (error) {
            if (grid.isConnected && version === accountVersion) {
                grid.replaceChildren();
                showFeedback(feedback, error.message);
            }
        }
    }

    open.addEventListener("click", () => action(open, feedback, async () => {
        const account = await api("/api/accounts", { method: "POST" });
        if (!grid.isConnected) return;
        const credit = account.balance > 0
            ? " Welcome credit: " + currency.format(account.balance) + " in simulated funds."
            : "";
        showFeedback(feedback, "Opened account " + account.accountNumber + "." + credit, "success");
        await loadAccounts();
    }));

    funding.querySelector("[data-cancel-funding]").addEventListener("click", () => {
        if (!submit.disabled) closeFunding(true);
    });
    form.addEventListener("submit", event => {
        event.preventDefault();
        const amount = form.elements.amount.value.trim();
        const error = rangeMessage(amount);
        if (error) {
            showFeedback(fundingFeedback, error);
            form.elements.amount.focus();
            return;
        }
        const account = fundingAccount;
        action(submit, fundingFeedback, async () => {
            const receipt = await submitMoney("/api/accounts/" + account.id + "/top-ups", { amount });
            if (!grid.isConnected) return;
            closeFunding(false);
            showFeedback(feedback, "Added " + currency.format(receipt.amount) + " to " + account.accountNumber + ".", "success");
            await loadAccounts();
            open.focus();
        });
    });
    loadAccounts();
}

function renderTransfer() {
    const form = main.querySelector("[data-transfer-form]");
    const feedback = main.querySelector("[data-feedback]");
    const source = form.elements.sourceAccountId;
    const submit = form.querySelector("button");
    const receiptView = main.querySelector("[data-receipt]");
    submit.disabled = true;

    function showReceipt(receipt) {
        if (!receipt) return;
        setStatus(receiptView.querySelector("[data-receipt-status]"), receipt.status);
        receiptView.querySelector("[data-receipt-reference]").textContent = receipt.referenceId;
        receiptView.querySelector("[data-receipt-amount]").textContent = currency.format(receipt.amount);
        receiptView.querySelector("[data-receipt-empty]").hidden = true;
        receiptView.querySelector("[data-receipt-details]").hidden = false;
        receiptView.querySelector("[data-receipt-link]").hidden = false;
    }

    async function loadSources(selectedId) {
        try {
            const accounts = (await api("/api/accounts/me")).filter(account => account.status === "ACTIVE");
            if (!form.isConnected) return;
            source.replaceChildren(...accounts.map(account => {
                const option = text("option", account.accountNumber + " · " + currency.format(account.balance));
                option.value = account.id;
                return option;
            }));
            if (accounts.some(account => String(account.id) === String(selectedId))) source.value = selectedId;
            if (!accounts.length) showFeedback(feedback, "Open an active account before sending a transfer.");
            submit.disabled = accounts.length === 0;
        } catch (error) {
            if (form.isConnected) {
                showFeedback(feedback, error.message);
                source.replaceChildren();
                submit.disabled = true;
            }
        }
    }

    form.addEventListener("submit", event => {
        event.preventDefault();
        const fields = new FormData(form);
        const payload = {
            sourceAccountId: Number(fields.get("sourceAccountId")),
            receiverAccountNumber: fields.get("receiverAccountNumber").trim(),
            amount: fields.get("amount").trim(),
            description: fields.get("description").trim() || null
        };
        const error = rangeMessage(payload.amount);
        if (error) {
            showFeedback(feedback, error);
            form.elements.amount.focus();
            return;
        }
        const operation = action(submit, feedback, async () => {
            try {
                const receipt = await submitMoney("/api/transactions/transfer", payload);
                if (!form.isConnected) return;
                state.receipt = receipt;
                showReceipt(receipt);
                form.reset();
                showFeedback(feedback, receipt.status === "FLAGGED"
                    ? "Transfer completed and flagged for review." : "Transfer completed.", "success");
            } catch (error) {
                if (error.status === 422 && error.referenceId && form.isConnected) {
                    state.receipt = { status: "BLOCKED", referenceId: error.referenceId, amount: payload.amount };
                    showReceipt(state.receipt);
                }
                throw error;
            }
        });
        operation.then(() => {
            if (form.isConnected) loadSources(payload.sourceAccountId);
        });
    });
    showReceipt(state.receipt);
    loadSources(state.preferredAccount);
}

function dataTable(container, columns, entries, emptyMessage, caption) {
    container.replaceChildren();
    if (entries.length === 0) {
        container.append(text("p", emptyMessage, "empty"));
        container.removeAttribute("tabindex");
        container.removeAttribute("aria-label");
        return;
    }
    container.tabIndex = 0;
    container.setAttribute("aria-label", caption);
    const table = document.createElement("table");
    const head = table.createTHead().insertRow();
    for (const column of columns) {
        const heading = text("th", column.title);
        heading.scope = "col";
        head.append(heading);
    }
    const body = table.createTBody();
    for (const entry of entries) {
        const row = body.insertRow();
        for (const column of columns) {
            const cell = row.insertCell();
            const value = column.value(entry);
            if (value instanceof Node) cell.append(value);
            else cell.textContent = value;
        }
    }
    container.append(table);
}

function setPagination(scope, result) {
    const pagination = scope.querySelector("[data-pagination]");
    pagination.hidden = result.totalPages <= 1;
    pagination.querySelector("[data-prev]").disabled = result.page <= 0;
    pagination.querySelector("[data-next]").disabled = result.page >= result.totalPages - 1;
    pagination.querySelector("[data-page-label]").textContent = "Page " + (result.page + 1) + " of " + result.totalPages;
}

function renderActivity() {
    const panel = main.querySelector(".activity-panel");
    const heading = panel.querySelector("h2");
    const toggle = panel.querySelector("[data-change-history]");
    const select = panel.querySelector("select");
    const feedback = panel.querySelector("[data-feedback]");
    const table = panel.querySelector("[data-table]");
    let showFunding = false;
    let page = 0;
    let version = 0;

    const transfers = [
        { title: "Date", value: entry => dateTime.format(new Date(entry.createdAt)) },
        { title: "Transfer", value: entry => {
            const value = text("div", entry.sourceAccountNumber + " to " + entry.receiverAccountNumber);
            if (entry.description) value.append(text("div", entry.description, "table-detail"));
            return value;
        } },
        { title: "Amount", value: entry => currency.format(entry.amount) },
        { title: "Status", value: entry => setStatus(text("span", "", "status"), entry.status) }
    ];
    const funding = [
        { title: "Date", value: entry => dateTime.format(new Date(entry.createdAt)) },
        { title: "Amount", value: entry => currency.format(entry.amount) },
        { title: "Funding", value: entry => text("span",
            entry.kind === "WELCOME_CREDIT" ? "Welcome credit · Simulated funds" : "Demo top-up") },
        { title: "Balance after credit", value: entry => currency.format(entry.balanceAfter) },
        { title: "Reference", value: entry => text("span", entry.referenceId, "reference") }
    ];

    async function load() {
        const request = ++version;
        panel.setAttribute("aria-busy", "true");
        panel.querySelector("[data-pagination]").hidden = true;
        showFeedback(feedback);
        table.replaceChildren(text("p", "Loading activity…", "loading"));
        if (showFunding && !select.value) {
            dataTable(table, [], [], "Open an account to see its funding history.", "Funding history");
            panel.setAttribute("aria-busy", "false");
            return;
        }
        const path = showFunding ? "/api/accounts/" + select.value + "/funding" : "/api/transactions/history";
        try {
            const result = await api(path + "?size=10&page=" + page);
            if (!panel.isConnected || request !== version) return;
            page = result.page;
            dataTable(table, showFunding ? funding : transfers, result.content,
                showFunding ? "No funding entries for this account yet." : "No transfers yet.", heading.textContent);
            setPagination(panel, result);
        } catch (error) {
            if (panel.isConnected && request === version) {
                table.replaceChildren();
                showFeedback(feedback, error.message);
            }
        } finally {
            if (request === version) panel.setAttribute("aria-busy", "false");
        }
    }

    panel.querySelector("[data-prev]").addEventListener("click", () => { page--; load(); });
    panel.querySelector("[data-next]").addEventListener("click", () => { page++; load(); });
    select.addEventListener("change", () => { page = 0; load(); });
    toggle.addEventListener("click", () => {
        showFunding = !showFunding;
        page = 0;
        heading.textContent = showFunding ? "Funding history" : "Transfer history";
        toggle.textContent = showFunding ? "Show transfers" : "Show funding";
        select.closest("label").hidden = !showFunding;
        load();
    });
    load();
    api("/api/accounts/me").then(accounts => {
        if (!panel.isConnected) return;
        select.replaceChildren(...accounts.map(account => {
            const option = text("option", account.accountNumber);
            option.value = account.id;
            return option;
        }));
        toggle.hidden = false;
    }).catch(error => {
        if (panel.isConnected) showFeedback(feedback, error.message);
    });
}

function renderRiskAlerts() {
    const list = main.querySelector(".activity-panel");
    const table = list.querySelector("[data-table]");
    const feedback = list.querySelector("[data-feedback]");
    const refresh = main.querySelector("[data-refresh]");
    const panel = main.querySelector("[data-review-panel]");
    const reviewFeedback = panel.querySelector("[data-feedback]");
    const heading = panel.querySelector("h2");
    const details = panel.querySelector("[data-review-details]");
    const decisions = Array.from(panel.querySelectorAll("[data-decision]"));
    const close = panel.querySelector("[data-close-review]");
    let selected;
    let page = 0;
    let loading = false;
    let reviewing = false;

    const columns = [
        { title: "Date", value: alert => dateTime.format(new Date(alert.createdAt)) },
        { title: "Transfer", value: alert => setStatus(text("span", "", "status"), alert.transactionStatus) },
        { title: "Risk", value: alert => setStatus(text("span", "", "status"), alert.riskLevel) },
        { title: "Review", value: alert => setStatus(text("span", "", "status"), alert.reviewStatus) },
        { title: "Details", value: alert => {
            const button = text("button", "Alert #" + alert.id, "button secondary");
            button.type = "button";
            button.addEventListener("click", () => {
                if (reviewing) return;
                selected = alert;
                showFeedback(reviewFeedback);
                renderSelection();
                heading.focus();
            });
            return button;
        } }
    ];

    function renderSelection() {
        panel.hidden = false;
        heading.textContent = "Alert #" + selected.id;
        const reasons = selected.reason.split(",").map(reason => {
            const labels = { HighAmountRule: "High amount", FrequentTransferRule: "Frequent transfers", NewBeneficiaryRule: "New beneficiary" };
            return labels[reason.trim()] ?? reason.trim();
        }).filter(Boolean);
        const fields = [
            ["Transaction", "#" + selected.transactionId],
            ["Reference", text("span", selected.referenceId, "reference")],
            ["Risk level", setStatus(text("span", "", "status"), selected.riskLevel)],
            ["Risk score", String(selected.riskScore)],
            ["Review status", setStatus(text("span", "", "status"), selected.reviewStatus)],
            ["Triggered rules", reasons.join(", ") || "No rule details recorded."]
        ];
        details.replaceChildren(...fields.map(([label, value]) => {
            const group = document.createElement("div");
            const description = document.createElement("dd");
            description.append(value);
            group.append(text("dt", label), description);
            if (label === "Triggered rules") group.className = "reason";
            return group;
        }));
        for (const button of decisions) button.hidden = selected.reviewStatus !== "PENDING_REVIEW";
    }

    async function load() {
        if (loading) return;
        loading = true;
        refresh.disabled = true;
        list.setAttribute("aria-busy", "true");
        showFeedback(feedback);
        try {
            const result = await api("/api/admin/risk/alerts?size=10&page=" + page);
            if (!panel.isConnected) return;
            page = result.page;
            dataTable(table, columns, result.content, "No risk alerts yet.", "Risk alerts table");
            setPagination(list, result);
            const updated = result.content.find(alert => alert.id === selected?.id);
            if (updated) {
                selected = updated;
                renderSelection();
            }
        } catch (error) {
            if (panel.isConnected) showFeedback(feedback, error.message);
        } finally {
            list.setAttribute("aria-busy", "false");
            refresh.disabled = false;
            loading = false;
        }
    }

    for (const button of decisions) {
        button.addEventListener("click", async () => {
            if (reviewing || !selected) return;
            reviewing = true;
            for (const control of [...decisions, close]) control.disabled = true;
            try {
                selected = await api("/api/admin/risk/alerts/" + selected.id, {
                    method: "PATCH", body: { reviewStatus: button.dataset.decision }
                });
                if (!panel.isConnected) return;
                renderSelection();
                showFeedback(reviewFeedback, "Alert marked " + labels[selected.reviewStatus].toLowerCase() + ".", "success");
                heading.focus();
                await load();
            } catch (error) {
                if (!panel.isConnected) return;
                showFeedback(reviewFeedback, error.message);
                if (error.status === 409) await load();
            } finally {
                reviewing = false;
                for (const control of [...decisions, close]) control.disabled = false;
            }
        });
    }
    close.addEventListener("click", () => {
        selected = undefined;
        panel.hidden = true;
        refresh.focus();
    });
    refresh.addEventListener("click", load);
    list.querySelector("[data-prev]").addEventListener("click", () => { if (!loading) { page--; load(); } });
    list.querySelector("[data-next]").addEventListener("click", () => { if (!loading) { page++; load(); } });
    load();
}

async function start() {
    const config = await api("/app/config", { token: null }).catch(() => ({ demoFunding: false }));
    state.demoFunding = config.demoFunding;
    state.emailVerification = config.emailVerification === true;
    state.verificationInbox = config.verificationInbox === true;
    state.passwordReset = config.passwordReset === true;
    if (currentView() === "reset-password" && state.passwordReset) {
        showView("reset-password");
        return;
    }
    const token = tabToken();
    if (token) {
        try {
            state.profile = await api("/api/auth/me", { token });
            state.token = token;
        } catch (error) {
            if (error.status === 401) rememberToken(null);
            if (currentView() === "verify-email" && state.emailVerification) showView("verify-email");
            else showView("login", error.status === 401 ? "Your session expired. Sign in again." : error.message);
            return;
        }
    }
    showView(currentView());
}

document.querySelector("#sign-out").addEventListener("click", () => signOut());
document.querySelector(".skip-link").addEventListener("click", event => {
    event.preventDefault();
    main.focus();
});
window.addEventListener("hashchange", () => showView(currentView()));
window.addEventListener("focus", () => {
    // The API signs out a revoked session when the user returns to an idle tab.
    if (state.token && state.passwordReset && currentView() !== "reset-password") {
        api("/api/auth/me").catch(() => {});
    }
});
start();
