# Login flow — frontend and backend

This document explains how a person signs in to HRMS today, end to end: the React app, the
identity-service, the gateway, the other services and the database. The last section recommends
how to set up a new project the same way.

Everything in sections 1–7 was checked against the code in this repository. Each section is marked
like this:

- **Current implementation** — what the code does now, with file paths.
- **Recommended for a new project** — advice only (section 8 and a few notes). Not in the code.

Related records: [ADR 0009 — Authentication](../adr/0009-authentication-hrms-issued-tokens.md),
[ADR 0004 — API standard](../adr/0004-api-standard.md), [permission catalog](permission-catalog.md).

---

## Contents

1. [Login flow, step by step](#1-login-flow-step-by-step)
2. [Frontend technologies](#2-frontend-technologies)
3. [Backend technologies](#3-backend-technologies)
4. [Frontend folder structure](#4-frontend-folder-structure)
5. [Backend folder structure](#5-backend-folder-structure)
6. [API integration](#6-api-integration)
7. [Database structure](#7-database-structure)
8. [New project setup (recommendations)](#8-new-project-setup-recommendations)
9. [Quick reference](#9-quick-reference)
10. [Current HRMS folder structure](#10-current-hrms-folder-structure)

---

## 0. The short version

**Current implementation**

- HRMS issues its **own** tokens. There is no Keycloak and no external identity provider (ADR 0009).
- **identity-service** is an OAuth 2.1 / OpenID Connect authorization server built on
  **Spring Authorization Server**. It owns users, roles, passwords and the login page.
- The React app is a **public client** called `hrms-web`. It has no client secret. It signs in with
  the **authorization code flow + PKCE (S256)**.
- The **login page is a server-rendered page** (Thymeleaf) on identity-service, not a React page.
  The React app only shows a "Sign in" button and then redirects.
- The app gets a **JWT access token (RS256, 15 minutes)** and an ID token. Tokens are kept
  **in memory only**. The browser gets **no refresh token**; it renews silently in a hidden iframe
  (`prompt=none`).
- Every API call goes through the **gateway** (port 8080) with `Authorization: Bearer <token>`.
  The gateway checks the token, then sets `X-User-Id` and `X-Tenant-Id` from it.
- **Every service checks the token again** (zero trust) and checks permissions with
  `@RequiresPermission`.

```mermaid
flowchart LR
    B["Browser<br/>React app :5173"] -- "1 redirect /oauth2/authorize" --> I["identity-service :8083<br/>Spring Authorization Server"]
    I -- "2 login page (Thymeleaf)" --> B
    B -- "3 POST /login (email + password)" --> I
    I -- "4 check user" --> DB[("MySQL<br/>hrms_identity")]
    I -- "5 redirect /auth/callback?code" --> B
    B -- "6 POST /oauth2/token (code + verifier)" --> I
    I -- "7 access token + id token" --> B
    B -- "8 /api/** + Bearer token" --> G["gateway :8080"]
    G -- "9 X-User-Id, X-Tenant-Id, token" --> S["services<br/>(core-hr, time, ...)"]
    G -. "JWKS / public key" .-> I
```

---

## 1. Login flow, step by step

### 1.1 Overview sequence

```mermaid
sequenceDiagram
    autonumber
    actor U as User
    participant A as React app (5173)
    participant I as identity-service (8083)
    participant D as MySQL hrms_identity
    participant G as gateway (8080)
    participant S as a service (e.g. core-hr 8087)

    U->>A: Opens a protected page (e.g. /people)
    A->>A: RequireAuth: no user in memory
    alt was signed in before (sessionStorage marker)
        A->>A: try silent sign-in first (see 1.7)
    else first visit
        A->>U: SignInPage "Sign in to HRMS"
    end
    U->>A: Clicks "Sign in"
    A->>A: startLogin(): make state + PKCE verifier,<br/>save in sessionStorage
    A->>I: GET /oauth2/authorize?response_type=code&client_id=hrms-web<br/>&code_challenge=…&code_challenge_method=S256&state=…
    I->>I: No login session yet → save request, redirect
    I->>U: GET /login → Thymeleaf login.html
    U->>I: POST /login (username = email, password, _csrf)
    I->>D: findForLogin(email): user_account + tenant_state
    D-->>I: id, password_hash, enabled, locked
    I->>I: BCrypt check. Success → record sign-in,<br/>reset failed attempts, create HTTP session
    I->>A: 302 /auth/callback?code=…&state=…
    A->>A: AuthCallbackPage → completeLogin(): check state
    A->>I: POST /oauth2/token (code, code_verifier, client_id, redirect_uri)
    I->>D: claimsFor(userId): roles, permissions, scopes
    I-->>A: { access_token, id_token, expires_in }
    A->>A: userFromTokens(), setSession() (memory only)
    A->>U: navigate(returnTo, replace)
    A->>G: GET /api/v1/identity/me<br/>Authorization: Bearer …
    G->>G: validate JWT, strip client X-* headers,<br/>set X-User-Id / X-Tenant-Id, entitlements
    G->>S: forward request + token
    S->>S: validate JWT again, compare headers, check permission
    S-->>A: { data: …, traceId }
```

### 1.2 Step 1 — the user reaches a protected page (frontend)

**Current implementation** — `frontend/src/app/App.tsx`, `frontend/src/shared/auth/RequireAuth.tsx`

Every page except the callback is wrapped in `RequireAuth`. It decides what to show:

| Situation | What `RequireAuth` shows |
|---|---|
| A user is in memory | the page (`children`) |
| No user, but `wasSignedIn()` is true (page reload) or the URL has `?welcome` | "Signing you in…" and a silent sign-in attempt |
| No user and no marker | `SignInPage` |

`SignInPage` (`frontend/src/pages/SignInPage.tsx`) is a small antd `Card` titled
**"Sign in to HRMS"** with one button. The button calls `login()` from `useAuth()`. **There is no
email/password form in the React app.** The form lives on identity-service (step 3).

Pages that need a permission are wrapped in `RequirePermission` (shows a 403 result) and pages of a
paid module in `RequireModule`. These only **hide UI**; the backend always checks again.

### 1.3 Step 2 — start the authorization code + PKCE flow

**Current implementation** — `frontend/src/shared/auth/oidc.ts`, `frontend/src/shared/auth/pkce.ts`

```ts
// pkce.ts (shortened)
export function randomString(byteLength = 32): string {
  const bytes = crypto.getRandomValues(new Uint8Array(byteLength));
  return base64url(bytes);
}
export async function codeChallenge(verifier: string): Promise<string> {
  const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(verifier));
  return base64url(new Uint8Array(digest));
}
```

`startLogin(returnTo)`:

1. Creates a random `state` and a random 48-byte `verifier`.
2. Saves `{ state, verifier, returnTo }` in `sessionStorage` under `hrms.oauth.pending`.
   `returnTo` goes through `safeReturnTo()`, which blocks open redirects (`//…`, `https://…`,
   `/auth/…`).
3. Redirects the whole window to:

```
{identityUrl}/oauth2/authorize
  ?response_type=code
  &client_id=hrms-web
  &redirect_uri=http://localhost:5173/auth/callback
  &scope=openid profile email
  &state=<random>
  &code_challenge=<SHA-256 of verifier, base64url>
  &code_challenge_method=S256
```

Values come from `frontend/src/shared/config.ts`:

```ts
export const config = {
  identityUrl: import.meta.env.VITE_IDENTITY_URL ?? 'http://localhost:8083',
  clientId: import.meta.env.VITE_OAUTH_CLIENT_ID ?? 'hrms-web',
  apiBaseUrl: import.meta.env.VITE_API_BASE_URL ?? '',
  apiTimeoutMs: 15000,
  scopes: 'openid profile email',
};
// redirectUri = origin + '/auth/callback'
// silentRedirectUri = origin + '/silent-callback.html'
// postLogoutRedirectUri = origin + '/'
```

### 1.4 Step 3 — the login page and backend authentication

**Current implementation** — identity-service

identity-service has **two Spring Security filter chains**:

| Order | Class | Paths | Purpose |
|---|---|---|---|
| `@Order(1)` | `authserver/infrastructure/AuthorizationServerConfig` | `/oauth2/authorize`, `/oauth2/token`, `/oauth2/jwks`, `/.well-known/*`, `/userinfo`, `/connect/logout` | OAuth 2.1 / OIDC protocol endpoints. A browser that is not signed in is sent to `/login`. CORS for the app origin. |
| `@Order(2)` | `authserver/infrastructure/LoginConfig` | `/login`, `/logout`, `/error`, `/invite`, `/forgot-password`, `/reset-password` | Form login and the public account pages. |

`GET /login` is served by `account/api/LoginPageController`. It renders the Thymeleaf template
`templates/login.html` and sets `Cache-Control: no-store` and `Referrer-Policy: no-referrer`.

```html
<!-- templates/login.html (shortened) -->
<form method="post" th:action="@{/login}" novalidate>
  <input id="username" name="username" type="email" autocomplete="username" required />
  <input id="password" name="password" type="password" autocomplete="current-password"
         required maxlength="72" />
  <button class="button" type="submit">Sign in</button>
</form>
```

The form is protected by Spring Security's CSRF token (Thymeleaf adds it). `maxlength="72"` matches
the BCrypt input limit. The page also links to "Forgot password".

`POST /login` is handled by Spring Security `formLogin()`:

```mermaid
flowchart TD
    P["POST /login<br/>username=email, password"] --> UDS["UserDetailsService<br/>accounts.findForLogin(email)"]
    UDS -->|not found| BAD["BadCredentialsException<br/>(same message as wrong password)"]
    UDS -->|found| CHK{"enabled? locked?"}
    CHK -->|disabled / tenant suspended or closed| DIS["DisabledException"]
    CHK -->|locked_until in the future| LCK["LockedException"]
    CHK -->|ok| PW{"BCrypt matches?"}
    PW -->|no| BAD
    PW -->|yes| OK["Success handler"]
    BAD --> F["recordFailedLogin(email, 5, 15m)<br/>sign_in_event WRONG_PASSWORD<br/>→ /login?error"]
    DIS --> F2["sign_in_event DISABLED → /login?error"]
    LCK --> F3["sign_in_event LOCKED → /login?error"]
    OK --> S1["recordSuccessfulLogin(userId)<br/>sign_in_event SUCCESS<br/>last_login_at, failed_attempts = 0"]
    S1 --> S2["SavedRequestAwareAuthenticationSuccessHandler<br/>→ back to /oauth2/authorize"]
```

Key facts (`LoginConfig.java`, `AccountService.java`):

- **Username = email.** The email is normalised to lower case.
- The `UserDetails` username is the **user id (UUID)**, not the email. So the token `sub` is the
  user id.
- An **unknown email** gives the same error as a wrong password (no account discovery).
- **Lockout:** 5 wrong passwords → locked for 15 minutes (`hrms.identity.lockout.*`).
  `recordFailedLogin` / `recordSuccessfulLogin` run in their own `REQUIRES_NEW` transaction so they
  are saved even when the login fails.
- **Password encoder:** `PasswordEncoderFactories.createDelegatingPasswordEncoder()`; hashes are
  stored as `{bcrypt}$2a$…`.
- **Sign-in history:** every attempt is saved in `sign_in_event` (outcome, IP, user agent).
- **HTTP session:** identity-service keeps a normal server session (cookie, `http-only`,
  `same-site=lax`). It ends after **8 hours idle** (`server.servlet.session.timeout`) and at the
  latest after **30 days** (`SessionMaxAgeFilter`, `hrms.identity.session-max-age`). This session is
  what makes silent renewal work.

### 1.5 Step 4 — database validation

**Current implementation** — `AccountService.findForLogin`

```java
public Optional<LoginAccount> findForLogin(String email) {
    return users.findByEmail(UserAccount.normalizeEmail(email))
            .map(u -> new LoginAccount(
                    u.getId(),
                    u.getPasswordHash(),
                    u.canLogIn() && tenantAllowsLogin(u),   // enabled
                    u.isLocked(Instant.now(clock))));        // locked
}

private boolean tenantAllowsLogin(UserAccount user) {
    return user.getTenantId() == null            // platform users have no tenant
            || tenantStates.findById(user.getTenantId())
                    .map(TenantState::allowsLogin)   // not SUSPENDED / CLOSED
                    .orElse(true);
}
```

What is checked against the database:

| Check | Table / column |
|---|---|
| The email exists | `user_account.email` (unique, lower case) |
| The account may log in (`ACTIVE`, has a password, not deleted) | `user_account.status`, `password_hash`, `deleted_at` |
| Not locked | `user_account.locked_until` |
| The password matches | `user_account.password_hash` (`{bcrypt}`) |
| The tenant is not suspended or closed | `tenant_state.status` (copied from platform-service events) |

### 1.6 Step 5 — token generation

**Current implementation** — `AuthorizationServerConfig.java`

After login, the browser goes back to `/oauth2/authorize`. Spring Authorization Server makes an
authorization code (stored in `oauth2_authorization`) and redirects to
`http://localhost:5173/auth/callback?code=…&state=…`.

The React page `AuthCallbackPage` calls `completeLogin(location.search)`, which:

1. Reads `hrms.oauth.pending` from `sessionStorage` and checks that `state` matches.
2. Runs only once per code (React StrictMode runs effects twice in development).
3. Calls `exchangeCode`:

```http
POST http://localhost:8083/oauth2/token
Content-Type: application/x-www-form-urlencoded

grant_type=authorization_code
&code=<code>
&redirect_uri=http://localhost:5173/auth/callback
&client_id=hrms-web
&code_verifier=<verifier>
```

The registered client (`hrms-web`) is configured like this:

```java
RegisteredClient.withId(...)
    .clientId("hrms-web")
    .clientAuthenticationMethod(ClientAuthenticationMethod.NONE)   // public client, no secret
    .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
    .authorizationGrantType(AuthorizationGrantType.REFRESH_TOKEN)
    .redirectUris(...)        // /auth/callback and /silent-callback.html
    .scopes(openid, profile, email)
    .clientSettings(ClientSettings.builder()
        .requireProofKey(true)                 // PKCE required
        .requireAuthorizationConsent(false))   // no consent screen
    .tokenSettings(TokenSettings.builder()
        .accessTokenTimeToLive(Duration.ofMinutes(15)))
```

> A public client gets no refresh token from Spring Authorization Server, even though the grant type
> is listed. The web app renews with `prompt=none` instead (ADR 0009, update 2026-12-02).

HRMS claims are added by an `OAuth2TokenCustomizer` bean:

```java
@Bean
public OAuth2TokenCustomizer<JwtEncodingContext> hrmsClaims(AccountService accounts) {
    return ctx -> {
        UUID userId = userIdOf(ctx.getPrincipal());
        if (userId == null) return;
        TokenClaims c = accounts.claimsFor(userId);
        if (!c.mayHaveTokens()) {
            // deactivated user or suspended tenant with a still-open login session
            throw new OAuth2AuthenticationException(
                new OAuth2Error(OAuth2ErrorCodes.ACCESS_DENIED, "This account cannot sign in", null));
        }
        if (OAuth2TokenType.ACCESS_TOKEN.equals(ctx.getTokenType())) {
            ctx.getClaims().claim("user_type", c.userType()).claim("name", c.name());
            if (c.tenantId() != null)   ctx.getClaims().claim("tenant_id", c.tenantId().toString());
            if (c.employeeId() != null) ctx.getClaims().claim("employee_id", c.employeeId().toString());
            ctx.getClaims()
                .claim("roles", new ArrayList<>(c.roles()))
                .claim("perms", new ArrayList<>(c.permissions()));
            if (!c.permissionScopes().isEmpty())
                ctx.getClaims().claim("perm_scopes", new ArrayList<>(c.permissionScopes()));
        }
        // ID token: name and email
    };
}
```

The checks run **every time a token is made** (also on silent renewal), so a disabled user or a
suspended tenant cannot get a new token even with an open session.

**Access token claims** (the contract between identity-service and all services, ADR 0009):

| Claim | Example | Meaning |
|---|---|---|
| `iss` | `http://localhost:8083` | issuer; every service checks it |
| `sub` | `0193…-uuid` | user id |
| `exp`, `iat`, `jti` | | standard |
| `user_type` | `TENANT` or `PLATFORM` | platform staff vs. a customer's user |
| `tenant_id` | `uuid` | required for `TENANT`, absent for `PLATFORM` |
| `employee_id` | `uuid` | optional link to the employee record |
| `name` | `Asha Rao` | display name |
| `roles` | `["HR_ADMIN"]` | role codes |
| `perms` | `["employee.read", …]` | permission codes ([catalog](permission-catalog.md)) |
| `perm_scopes` | `["employee.read@TEAM"]` | permissions limited to part of the organization |

Tokens are signed with **RS256**. The private key comes from `SigningKeys.load(...)` (locally a PEM
file in the git-ignored `.tools/dev-keys/`). The public keys are published at `/oauth2/jwks`.

### 1.7 Step 6 — session in the browser and navigation after login

**Current implementation** — `frontend/src/shared/auth/session.ts`, `AuthProvider.tsx`, `AuthCallbackPage.tsx`

```ts
export interface HrmsUser {
  id: string;
  name: string;
  email?: string;
  userType: 'PLATFORM' | 'TENANT';
  tenantId?: string;
  employeeId?: string;
  roles: string[];
  permissions: string[];
}
export interface Session {
  accessToken: string;
  idToken?: string;
  expiresAt: number;
  user: HrmsUser;
  support?: …;          // support-access session (platform staff helping a tenant)
}
```

- `userFromTokens()` decodes the JWT payload (no signature check in the browser — the server checks)
  and builds `HrmsUser` from `sub`, `name`, `user_type`, `tenant_id`, `employee_id`, `roles`,
  `perms`; `email` comes from the ID token.
- `setSession()` keeps the session **in a module variable (memory)**. Only a marker
  `hrms.signedIn` (no token) is written to `sessionStorage`, so a page reload knows it should try a
  silent sign-in.
- `AuthCallbackPage` then calls `navigate(returnTo, { replace: true })`. The callback URL with the
  code is replaced in history. On error it shows `SignInPage` with the message.
- `AuthProvider` exposes `{ user, expired, login, logout, hasPermission }` through `useAuth()`.
- After navigation, `AppShell` builds the menu from `user.permissions` and the tenant's
  entitlements, and pages load data through the API client (section 6).

```mermaid
stateDiagram-v2
    [*] --> SignedOut
    SignedOut --> Redirecting: click "Sign in" (startLogin)
    Redirecting --> Callback: identity-service redirects with code
    Callback --> SignedIn: code exchanged (setSession)
    Callback --> SignedOut: state mismatch / error
    SignedIn --> SignedIn: silent renewal ok (every ~13 min while used)
    SignedIn --> Expired: renewal says signed out / 401 after retry
    Expired --> Redirecting: "Sign in again"
    SignedIn --> SignedOut: logout()
    SignedOut --> SignedIn: page reload + marker → silent sign-in ok
```

### 1.8 Silent renewal (no refresh token)

**Current implementation** — `frontend/src/shared/auth/renew.ts`, `public/silent-callback.html`,
`public/silent-callback.js`

```mermaid
sequenceDiagram
    participant A as React app
    participant F as hidden iframe
    participant I as identity-service
    A->>A: needsRenewal()? (less than 2 min left)
    A->>F: src = /oauth2/authorize?...&prompt=none<br/>&redirect_uri=/silent-callback.html (new state + PKCE)
    F->>I: request with the identity-service session cookie
    alt session still valid
        I-->>F: 302 /silent-callback.html?code=…&state=…
    else no session
        I-->>F: 302 /silent-callback.html?error=login_required
    end
    F->>A: postMessage({type:'hrms-silent-renewal', search}) — same origin only
    A->>I: POST /oauth2/token (code + verifier)
    I-->>A: new access token
    A->>A: setSession() — only if same user (never swaps users)
```

- Renewal starts **2 minutes before expiry** (`RENEW_BEFORE_MS`), on user activity
  (`pointerdown`, `keydown`, `visibilitychange`) and on a timer. An unattended screen stops renewing,
  so the server session can time out.
- Timeout 10 s. Errors: `RenewError('signedOut' | 'unavailable')`.
- Several callers at once share one renewal (`renewSession()`).
- `silent-callback.js` is a separate file (not inline) so a strict Content-Security-Policy works.
  It hands over the **code or error, never a token**.

### 1.9 Logout

**Current implementation** — `oidc.ts logout()`

1. Clears the in-memory session and the `hrms.signedIn` marker.
2. Redirects to `{identityUrl}/connect/logout?client_id=hrms-web&post_logout_redirect_uri=http://localhost:5173/&id_token_hint=<id token>`.
3. identity-service ends its HTTP session (OIDC RP-initiated logout) and redirects back to `/`.

The access token is not revoked; it simply expires within 15 minutes. It is no longer held by the app.

### 1.10 Other account flows (same service, same login page style)

| Flow | Pages / API | Table |
|---|---|---|
| Invitation (first password) | `GET/POST /invite?token=…` (`InvitePageController`), invitation API in `InvitationController` | `user_invitation` (72 h, token stored as SHA-256 hash) |
| Forgot / reset password | `/forgot-password`, `/reset-password` (`PasswordResetPageController`) | `password_reset` (1 h, hashed token) |
| Current user | `GET /api/v1/identity/me` (`MeController`) | `user_account`, roles |
| Support access (platform staff into a tenant) | `support/` package | `support_access`, `support_access_use` |

---

## 2. Frontend technologies

**Current implementation** — from `frontend/package.json`

| Area | Technology | Version |
|---|---|---|
| Language | TypeScript | 5.8.3 |
| UI library | React | 18.3.1 |
| Build / dev server | Vite | 6.3.5 (port 5173) |
| Component library | Ant Design (`antd`) + `@ant-design/icons` | 6.7.0 / 6.3.4 |
| Routing | react-router-dom (`createBrowserRouter`, lazy routes) | 6.30.1 |
| Dates | dayjs | |
| HTTP | native `fetch` wrapped in `shared/api/client.ts` (no axios) | |
| Auth | own small OIDC code (`shared/auth/*`), Web Crypto for PKCE (no oidc library) | |
| State | React context + hooks (`AuthProvider`, `useApiQuery`); no Redux | |
| Theme | antd `ConfigProvider` with `hrmsTheme(dark)` design tokens (`app/theme.ts`) | |
| Tests | Vitest + jsdom + Testing Library | 3.2.4 |
| Quality | ESLint 9, Prettier 3.5.3 | |
| Runtime | Node ≥ 22 | |

Build settings: path alias `@` → `src`; the dev server proxies `/api` to the gateway
(`HRMS_GATEWAY`, default `http://localhost:8080`). The login itself talks **directly** to
identity-service (`VITE_IDENTITY_URL`), not through the gateway.

---

## 3. Backend technologies

**Current implementation** — from `backend/pom.xml` and module poms

| Area | Technology |
|---|---|
| Language | Java 21 (virtual threads on) |
| Framework | Spring Boot 3.5.6 |
| Build | Maven multi-module |
| Authorization server | Spring Authorization Server (`spring-boot-starter-oauth2-authorization-server`) |
| Resource servers | Spring Security OAuth2 Resource Server (JWT) in every service via `common-security` |
| Gateway | Spring Cloud Gateway (WebFlux, `spring-cloud-starter-gateway-server-webflux`) + reactive Redis for rate limits in production (in memory locally) |
| Login pages | Thymeleaf (identity-service only) |
| Persistence | Spring Data JPA (Hibernate), MySQL 8 (`mysql-connector-j`), one database per service |
| Migrations | Flyway (`db/migration/V*.sql`) |
| Validation | Jakarta Bean Validation (`spring-boot-starter-validation`) |
| Mail | `spring-boot-starter-mail` (invites, password reset) |
| API docs | springdoc-openapi |
| Monitoring | Actuator + Micrometer Prometheus |
| Code quality | Spotless, Checkstyle, JaCoCo, ArchUnit; MapStruct available |
| Tests | JUnit 5, Spring Boot Test, `spring-security-test`, `common-test` (`@HrmsIntegrationTest`, `TestJwt`) |
| Events between services | transactional outbox + HTTP push with HMAC (no Kafka) |

Ports: gateway 8080, platform 8082, **identity 8083**, audit 8084, config 8085, organization 8086,
core-hr 8087, workflow 8088, notification 8090, time 8091.

---

## 4. Frontend folder structure

**Current implementation**

```
frontend/
├── index.html
├── package.json, vite.config.ts, tsconfig*.json, eslint.config.js
├── public/
│   ├── silent-callback.html        ← iframe target for silent renewal
│   └── silent-callback.js          ← posts code/error back to the app
└── src/
    ├── main.tsx
    ├── app/                        ← app wiring
    │   ├── App.tsx                 ← router: RequireAuth / RequirePermission / RequireModule
    │   ├── Providers.tsx           ← ConfigProvider → AntApp → AuthProvider → ToastProvider
    │   ├── shell/                  ← AppShell.tsx (layout, menu), navigation.ts
    │   ├── routerFuture.ts, theme.ts, global.css
    ├── pages/                      ← app-level pages
    │   ├── SignInPage.tsx          ← "Sign in to HRMS" button
    │   ├── AuthCallbackPage.tsx    ← /auth/callback: code → tokens → navigate
    │   ├── HomePage.tsx, NotFoundPage.tsx, SystemStatusPage.tsx
    ├── shared/                     ← used by all features
    │   ├── auth/                   ← LOGIN CODE
    │   │   ├── oidc.ts             ← startLogin, completeLogin, exchangeCode, logout
    │   │   ├── pkce.ts             ← randomString, codeChallenge
    │   │   ├── session.ts          ← in-memory session, HrmsUser, userFromTokens
    │   │   ├── renew.ts            ← silent renewal (iframe, prompt=none)
    │   │   ├── AuthProvider.tsx    ← context: user, expired, login, logout, hasPermission
    │   │   ├── useAuth.ts
    │   │   ├── RequireAuth.tsx
    │   │   └── RequirePermission.tsx
    │   ├── api/                    ← client.ts (the one HTTP client), useApiQuery.ts
    │   ├── config.ts               ← identityUrl, clientId, redirect URIs, timeouts
    │   ├── entitlements/           ← RequireModule (plan modules)
    │   ├── branding/, settings/, hooks/
    │   └── ui/                     ← states (Empty/Error), toast, shared components
    ├── features/<module>/          ← one folder per business module
    │   │   (access, announcements, approvals, attendance, audit, documents, employees,
    │   │    leave, me, notifications, organization, platform, settings, support,
    │   │    system-status, team)
    │   ├── api.ts                  ← typed calls via shared/api/client
    │   ├── *Page.tsx, *Drawer.tsx
    │   └── *.test.tsx
    └── test/                       ← render.tsx (mockApi, ok, fail, renderPage), tokens.ts, setup.ts
```

Rule used in the code: features import from `shared/`, never from another feature's internals; all
HTTP goes through `shared/api/client.ts`.

---

## 5. Backend folder structure

### 5.1 Repository layout

**Current implementation**

```
backend/
├── pom.xml                         ← parent: Java 21, Spring Boot 3.5.6, plugin + library versions
├── platform-libs/                  ← shared libraries (used by every service)
│   ├── common-web/                 ← ApiResponse, ApiErrorResponse, exceptions, GlobalExceptionHandler,
│   │                                  PageQuery, UuidV7, CorrelationIdFilter
│   ├── common-security/            ← resource-server setup, HrmsPrincipal, @RequiresPermission
│   ├── common-tenant/              ← TenantContext, TenantFilter, @TenantId entities, SQL tenant guard
│   ├── common-audit/               ← AuditedEntity, TenantAuditedEntity, audit events
│   ├── common-events/              ← outbox, HMAC event push
│   └── common-test/                ← @HrmsIntegrationTest, TestJwt
├── gateway/                        ← Spring Cloud Gateway, port 8080
└── services/
    ├── identity-service/           ← login, users, roles, tokens (port 8083)
    ├── platform-service/  organization-service/  core-hr-service/  time-service/
    ├── workflow-service/  document-service/  notification-service/  audit-service/
    └── config-service/  hello-service/
```

### 5.2 Package pattern inside a service

Every service uses **feature packages**, each split into four layers:

```
com.hrms.<service>/
└── <feature>/
    ├── api/              ← controllers + request records (DTOs in)
    ├── application/      ← services (use cases, @Transactional) + view records (DTOs out)
    ├── domain/           ← JPA entities, enums, value objects, Spring Data repositories
    └── infrastructure/   ← configuration, Spring Security, adapters, event handlers, schedulers
```

ArchUnit tests keep the direction `api → application → domain`.

### 5.3 identity-service in detail

```
services/identity-service/src/main/
├── java/com/hrms/identity/
│   ├── account/
│   │   ├── api/                    CONTROLLERS
│   │   │   ├── LoginPageController        GET /login (Thymeleaf)
│   │   │   ├── InvitePageController       /invite
│   │   │   ├── PasswordResetPageController /forgot-password, /reset-password
│   │   │   ├── MeController               GET /api/v1/identity/me
│   │   │   ├── UserController, RoleController, InvitationController,
│   │   │   ├── SignInController (sign-in history), TenantAdminsController
│   │   ├── application/            SERVICES + DTOs
│   │   │   ├── AccountService             findForLogin, recordFailed/SuccessfulLogin, claimsFor, me
│   │   │   ├── UserAdminService, RoleService, InvitationService(+Sender, Properties)
│   │   │   ├── PasswordResetService(+Sender, Properties), SeparationService
│   │   │   ├── TenantProvisioningService, BootstrapService, SignInHistory
│   │   │   └── UserSnapshots, AccessViews, AccessSpecifications
│   │   └── domain/                 ENTITIES + REPOSITORIES
│   │       ├── UserAccount (+Repository), Role (+Repository), UserStatus, UserType
│   │       ├── PasswordPolicy, PasswordReset, UserInvitation, SignInEvent, TenantState
│   │       └── PermissionCatalog, RoleTemplates
│   ├── authserver/infrastructure/  SECURITY + CONFIGURATION
│   │   ├── AuthorizationServerConfig   protocol chain, clients, JWK, token customizer, CORS
│   │   ├── LoginConfig                 form-login chain, UserDetailsService, PasswordEncoder, lockout
│   │   ├── SessionMaxAgeFilter         30-day hard session limit
│   │   ├── SigningKeys, IdentityProperties, BootstrapRunner
│   │   └── event handlers (tenant state from platform-service), LinkMail, SignInRetention
│   └── support/{api,application,domain,infrastructure}   support access
└── resources/
    ├── application.yml
    ├── db/migration/V1__…  …  V9__…
    └── templates/  login.html, invite.html, forgot-password.html, reset-password.html,
                    fragments.html, *-invalid.html
```

Mapping to the layers asked for:

| Layer | Where it is in HRMS |
|---|---|
| Controllers | `<feature>/api/*Controller.java` |
| Services | `<feature>/application/*Service.java` |
| Repositories | `<feature>/domain/*Repository.java` (Spring Data JPA interfaces) |
| Entities | `<feature>/domain/*.java` (extend `AuditedEntity` / `TenantAuditedEntity`) |
| DTOs | Java `record`s: requests in `api/`, views (often nested records) in `application/`. Responses are wrapped in `ApiResponse<T>` |
| Configuration | `<feature>/infrastructure/*Config.java`, `*Properties.java`, `application.yml` |
| Security | identity: `authserver/infrastructure`; all services: `platform-libs/common-security`; gateway: `gateway/.../security` |
| Exception handling | `common-web`: `Exceptions` (BadRequest, NotFound, Conflict, PermissionDenied, BusinessRule) + `GlobalExceptionHandler`; security errors: `SecurityErrorWriter`, `SecurityExceptionAdvice` |
| Utilities | `common-web`: `UuidV7`, `Money`, `PageQuery`/`@QuerySpec`, `TraceIds`, `CorrelationIdFilter` |

### 5.4 Security in the gateway and in every service

**Gateway** (`backend/gateway`) — filters in order:

| Filter | Job |
|---|---|
| `CorrelationIdFilter`, `AccessLogFilter` | trace id, access log |
| Spring Security `oauth2ResourceServer().jwt()` | validates signature (JWKS or local PEM), `iss`, `exp` for `/api/**` except `public-paths` |
| `IdentityHeaderFilter` | **removes** any `X-User-Id` / `X-Tenant-Id` sent by the client |
| `TokenIdentityFilter` | sets `X-User-Id = sub`, `X-Tenant-Id = tenant_id` from the validated token |
| `RateLimitFilter` | 300 requests / 60 s |
| `EntitlementFilter` | tenant plan: 403 `TENANT_SUSPENDED`, `TENANT_READ_ONLY`, `MODULE_NOT_ENTITLED` |
| `SupportAccessFilter` | support-access rules |
| `GatewayErrorHandler` | errors in the API error format |

Routes go by path prefix, e.g. `/api/v1/identity/**` → 8083, `/api/v1/platform/**` → 8082,
`/api/v1/org/**` → 8086, `/api/v1/employees/**` → 8087. Public paths: `/api/v1/hello`,
`/api/v1/attendance/machine/punches`.

**Every service** (`common-security`, `HrmsSecurityAutoConfiguration`):

- Stateless chain, CSRF off (Bearer tokens only), `oauth2ResourceServer().jwt()` with
  `HrmsJwtConverter` → `HrmsPrincipal(userId, type, tenantId, employeeId, name, roles,
  permissions, permissionScopes)`.
- `IdentityConsistencyFilter`: header tenant must equal token tenant (else 403 `TENANT_MISMATCH`);
  `X-User-Id` must equal `sub` (else 403 `IDENTITY_MISMATCH`). Then it binds the tenant and the actor
  for the request.
- `@RequiresPermission("…")` on controller methods → `PermissionInterceptor` → 403
  `PERMISSION_DENIED`. `platform.*` permissions count only for `PLATFORM` users.
- `HrmsSecurity.currentUser()` gives the principal to application code.

```java
@GetMapping
@RequiresPermission("employee.read")
public ApiResponse<Page<EmployeeView>> list(...) {
    HrmsPrincipal me = HrmsSecurity.currentUser();
    ...
}
```

---

## 6. API integration

### 6.1 Login endpoints (identity-service, called directly by the browser)

| Endpoint | Method | Called by | Body / params | Response |
|---|---|---|---|---|
| `/oauth2/authorize` | GET (full-page redirect or hidden iframe) | `startLogin`, `renew` | `response_type=code, client_id, redirect_uri, scope, state, code_challenge, code_challenge_method=S256`, optional `prompt=none` | 302 to `/login` or to `redirect_uri?code&state` (or `?error=login_required`) |
| `/login` | GET | browser | — | HTML login page |
| `/login` | POST | login form | `username`, `password`, `_csrf` (form) | 302 back to `/oauth2/authorize`, or `/login?error` |
| `/oauth2/token` | POST | `exchangeCode` | form: `grant_type=authorization_code, code, redirect_uri, client_id, code_verifier` | JSON below |
| `/oauth2/jwks` | GET | gateway, services | — | public signing keys |
| `/.well-known/openid-configuration` | GET | tools | — | OIDC metadata |
| `/connect/logout` | GET | `logout` | `client_id, post_logout_redirect_uri, id_token_hint` | 302 to app `/` |

Token response:

```json
{
  "access_token": "eyJraWQiOi…",
  "token_type": "Bearer",
  "expires_in": 899,
  "scope": "openid profile email",
  "id_token": "eyJraWQiOi…"
}
```

Decoded access token (example):

```json
{
  "iss": "http://localhost:8083",
  "sub": "0193a1f2-…",
  "aud": "hrms-web",
  "exp": 1796457600, "iat": 1796456700, "jti": "…",
  "user_type": "TENANT",
  "tenant_id": "0193a0aa-…",
  "employee_id": "0193a1aa-…",
  "name": "Asha Rao",
  "roles": ["HR_ADMIN"],
  "perms": ["employee.read", "employee.write", "attendance.roster.manage"],
  "perm_scopes": ["employee.read@ALL"]
}
```

### 6.2 Business APIs (through the gateway)

**Current implementation** — `frontend/src/shared/api/client.ts`

All business calls go to `/api/v1/...` on the gateway, with the response envelope of ADR 0004:

```jsonc
// success
{ "data": { … }, "meta": { "page": 0, "size": 20, "total": 132 }, "traceId": "4bf9…" }

// error
{
  "error": {
    "code": "VALIDATION_FAILED",
    "message": "Some fields are not valid.",
    "details": [{ "field": "email", "message": "Enter a valid email." }]
  },
  "traceId": "4bf9…"
}
```

Backend side: `ApiResponse<T>` and `ApiErrorResponse` in `common-web`; `GlobalExceptionHandler` maps
exceptions to these.

Example — the current user after login:

```http
GET /api/v1/identity/me
Authorization: Bearer eyJraWQiOi…
```

```json
{
  "data": {
    "id": "0193a1f2-…",
    "name": "Asha Rao",
    "email": "asha@acme.example",
    "userType": "TENANT",
    "tenantId": "0193a0aa-…",
    "employeeId": "0193a1aa-…",
    "roles": ["HR_ADMIN"],
    "permissions": ["employee.read", "…"],
    "lastLoginAt": "2026-12-05T04:12:09Z"
  },
  "traceId": "…"
}
```

(The exact fields are in `MeView` in `AccountService`.)

### 6.3 Token handling in the API client

```mermaid
flowchart TD
    C["api.get('/api/v1/…')"] --> R{"needsRenewal()?"}
    R -- yes --> RN["renewSession() (shared)"] --> H
    R -- no --> H["add Authorization: Bearer token<br/>timeout 15 s (AbortSignal)"]
    H --> F["fetch via gateway"]
    F --> S{"status"}
    S -- "2xx" --> OK["return { data, meta, traceId }"]
    S -- "401 (first time)" --> RN2["renew once"] --> F
    S -- "401 again" --> UN["notify onUnauthorized → AuthProvider sets expired<br/>→ 'Sign in again'"]
    S -- "4xx/5xx" --> ERR["throw ApiError(kind, message, status, code, details, traceId)"]
```

Rules in `client.ts`:

- One client for the whole app: `api.get/post/put/patch/delete`, `getBlob`, `postForBlob`, and the
  `useApiQuery` hook.
- The access token is added from memory. **The app never sends `X-Tenant-Id` or `X-User-Id`**; the
  gateway sets them from the token.
- Before a call, the token is renewed if it is close to expiry. A `401` triggers **one** renewal and
  one retry; a second `401` marks the session as expired.
- Identical `GET`s in flight are shared (deduplicated).
- Errors become `ApiError` with a `kind`: `unauthorized`, `forbidden`, `notFound`, `validation`,
  `badRequest`, `conflict`, `rateLimited`, `server`, `network`, `timeout`, `cancelled`. Forms show
  `details[].field` messages next to the fields.

```ts
// a feature api.ts
export const employeesApi = {
  list: (q: EmployeeQuery, signal?: AbortSignal) =>
    api.get<EmployeeRow[]>('/api/v1/employees', { query: q, signal }),
};

// in a component
const { data, error, isLoading, reload } = useApiQuery('employees', (s) => employeesApi.list(q, s));
```

### 6.4 Where tokens are and are not stored

| Item | Where | Why |
|---|---|---|
| Access token, ID token | JavaScript memory (`session.ts`) | not readable after XSS-persisted storage; lost on reload by design |
| `hrms.signedIn` marker | `sessionStorage` (no token) | lets a reload try silent sign-in |
| `hrms.oauth.pending` (state, verifier, returnTo) | `sessionStorage`, removed after callback | survives the redirect to identity-service |
| Refresh token | **not issued to the browser** | public client (ADR 0009) |
| Login session | identity-service HTTP-only cookie | 8 h idle / 30 days max; used by `prompt=none` |
| Authorization codes / issued tokens | `oauth2_authorization` table | Spring Authorization Server JDBC store |

---

## 7. Database structure

**Current implementation** — database `hrms_identity` (user `identity_svc`), Flyway migrations
`V1`–`V9` in `identity-service/src/main/resources/db/migration`. Ids are `BINARY(16)` UUID v7.

```mermaid
erDiagram
    user_account ||--o{ user_account_role : has
    role ||--o{ user_account_role : "given to"
    role ||--o{ role_permission : grants
    user_account ||--o{ sign_in_event : "logs"
    user_account ||--o{ user_invitation : "invited by"
    user_account ||--o{ password_reset : "resets"
    tenant_state ||--o{ user_account : "tenant_id (logical)"
    user_account ||--o{ oauth2_authorization : "principal_name = user id"

    user_account {
        binary16 id PK
        binary16 tenant_id "null for PLATFORM"
        varchar user_type "TENANT | PLATFORM"
        varchar email UK "lower case"
        varchar name
        varchar password_hash "{bcrypt}..., null until invite accepted"
        varchar status "INVITED | ACTIVE | DISABLED"
        int failed_attempts
        datetime locked_until
        binary16 employee_id "unique per tenant (V7)"
        datetime last_login_at
        datetime created_at
        datetime updated_at
        bigint version
        datetime deleted_at
    }
    role {
        binary16 id PK
        binary16 tenant_id "null = platform role"
        varchar code
        varchar name
        varchar description
        boolean system_role
        varchar tenant_key "generated; unique (tenant_key, code)"
    }
    role_permission {
        binary16 role_id PK,FK
        varchar permission PK
        varchar scope "OWN | TEAM | DEPARTMENT | LOCATION | LEGAL_ENTITY | ALL (V7)"
    }
    user_account_role {
        binary16 user_id PK,FK
        binary16 role_id PK,FK
    }
    tenant_state {
        binary16 tenant_id PK
        varchar code
        varchar status "ACTIVE | SUSPENDED | CLOSED ..."
        datetime updated_at
    }
    sign_in_event {
        binary16 id PK
        binary16 user_id FK
        datetime occurred_at
        varchar outcome "SUCCESS | WRONG_PASSWORD | LOCKED | DISABLED"
        varchar ip
        varchar user_agent
    }
    user_invitation {
        binary16 id PK
        binary16 user_id FK
        char token_hash "SHA-256"
        datetime expires_at
        datetime accepted_at
        datetime revoked_at
    }
    password_reset {
        binary16 id PK
        binary16 user_id FK
        char token_hash "SHA-256"
        datetime expires_at
        datetime used_at
    }
    oauth2_authorization {
        varchar id PK
        varchar registered_client_id
        varchar principal_name
        varchar authorization_grant_type
        blob authorization_code_value
        blob access_token_value
        blob oidc_id_token_value
    }
```

| Migration | Tables | Purpose |
|---|---|---|
| V1 | `user_account`, `role`, `role_permission`, `user_account_role` | users, roles, permissions (many-to-many) |
| V2 | `oauth2_authorization`, `oauth2_authorization_consent` | Spring Authorization Server standard schema (codes, tokens) |
| V3 | `outbox_event`, `processed_event` | events to/from other services |
| V4 | `tenant_state` | tenant status copied from platform-service; blocks login when suspended/closed |
| V5 | `user_invitation` | invitations (hashed token, 72 h) |
| V6 | `password_reset` | reset links (hashed token, 1 h) |
| V7 | `role_permission.scope`; unique `(tenant_id, employee_id)` | scoped permissions; one login per employee |
| V8 | `sign_in_event` | sign-in history |
| V9 | `support_access`, `support_access_use` | support access by platform staff |

Notes:

- `user_account` is **not** tenant-filtered by Hibernate (login must find a user before the tenant is
  known). Platform users have `tenant_id = NULL`.
- `UserAccount` → `Role` is `@ManyToMany(fetch = EAGER)` through `user_account_role`;
  `Role.permissions` is an `@ElementCollection` on `role_permission`.
- Columns listed in the diagram are the important ones; see the migration files for every column and
  check constraint.
- Other services have **no user tables**. They trust the token and copy what they need (e.g.
  employee names) through events.

---

## 8. New project setup (recommendations)

> Everything in this section is a **recommendation** for a new project that wants the same
> architecture and coding standards. It is not a description of current code.

### 8.1 Decide first

| Question | Recommendation (same as HRMS) | When to choose differently |
|---|---|---|
| Who issues tokens? | Own authorization server with Spring Authorization Server | Use Keycloak / Entra ID / Auth0 if you need SSO/MFA on day 1 and can run or pay for it |
| Browser flow | Authorization code + PKCE (S256), public client | Never use the implicit or password grant |
| Where is the login form? | On the authorization server (server-rendered) | Keep it there: the SPA should never see passwords |
| Token storage | Memory only; renew with `prompt=none` | A BFF (backend-for-frontend) with HTTP-only cookies if the app and auth server cannot share a site |
| Token checks | Gateway **and** every service | — |
| Tenant identity | From the token only, never from client headers | — |

### 8.2 Recommended frontend structure

```
frontend/
├── public/silent-callback.html, silent-callback.js
└── src/
    ├── main.tsx
    ├── app/            App.tsx (router), Providers.tsx, shell/, theme.ts
    ├── pages/          SignInPage, AuthCallbackPage, NotFoundPage
    ├── shared/
    │   ├── config.ts   all env values in one place (VITE_*)
    │   ├── auth/       oidc.ts, pkce.ts, session.ts, renew.ts, AuthProvider.tsx,
    │   │               useAuth.ts, RequireAuth.tsx, RequirePermission.tsx
    │   ├── api/        client.ts (one fetch wrapper), useApiQuery.ts
    │   └── ui/         shared states, toast
    ├── features/<module>/  api.ts, *Page.tsx, *Drawer.tsx, *.test.tsx
    └── test/           render helpers, fake tokens
```

Start-up checklist:

1. `npm create vite@latest` (React + TypeScript), add `antd`, `react-router-dom`, `dayjs`,
   Vitest + Testing Library, ESLint + Prettier. Set the `@` → `src` alias.
2. Copy the pattern of `shared/config.ts`; never hard-code URLs elsewhere.
3. Write `pkce.ts` and `oidc.ts` (about 150 lines in HRMS) — or use a maintained library such as
   `oidc-client-ts` if the team prefers; keep the same rules (PKCE, memory storage, state check,
   safe `returnTo`).
4. Add `RequireAuth` around every route except `/auth/callback`.
5. Build **one** API client that adds the token, renews once on `401`, and maps the error envelope to
   a typed error.
6. Proxy `/api` to the gateway in `vite.config.ts` for local development.
7. Test: `startLogin` builds the right URL, `completeLogin` rejects a wrong `state`, the client
   retries once on `401`, `RequireAuth` shows the sign-in page.

### 8.3 Recommended backend structure

```
backend/
├── pom.xml                       parent: Java 21, Spring Boot 3.5.x, versions, Spotless/Checkstyle/JaCoCo
├── platform-libs/
│   ├── common-web/               ApiResponse, ApiErrorResponse, exceptions, GlobalExceptionHandler
│   ├── common-security/          resource server auto-config, Principal, @RequiresPermission
│   ├── common-tenant/            (only if multi-tenant)
│   └── common-test/              test annotations, TestJwt
├── gateway/                      Spring Cloud Gateway: JWT check, header strip/set, routes, rate limit
└── services/
    ├── identity-service/
    │   └── src/main/java/<base>/identity/
    │       ├── account/{api,application,domain}
    │       └── authserver/infrastructure/
    │           ├── AuthorizationServerConfig.java   @Order(1)
    │           ├── LoginConfig.java                 @Order(2)
    │           ├── SigningKeys.java
    │           └── IdentityProperties.java
    │   └── src/main/resources/{application.yml, db/migration, templates/login.html}
    └── <business>-service/
        └── <feature>/{api,application,domain,infrastructure}
```

Minimum identity-service code (recommended starting point, modelled on the HRMS classes):

```java
@Configuration
class AuthorizationServerConfig {

    @Bean @Order(1)
    SecurityFilterChain authServer(HttpSecurity http) throws Exception {
        var as = OAuth2AuthorizationServerConfigurer.authorizationServer();
        http.securityMatcher(as.getEndpointsMatcher())
            .with(as, s -> s.oidc(Customizer.withDefaults()))
            .authorizeHttpRequests(a -> a.anyRequest().authenticated())
            .exceptionHandling(e -> e.defaultAuthenticationEntryPointFor(
                new LoginUrlAuthenticationEntryPoint("/login"),
                new MediaTypeRequestMatcher(MediaType.TEXT_HTML)))
            .cors(Customizer.withDefaults());
        return http.build();
    }

    @Bean
    RegisteredClientRepository clients(AppProperties p) {
        return new InMemoryRegisteredClientRepository(RegisteredClient
            .withId(UUID.randomUUID().toString())
            .clientId("my-web")
            .clientAuthenticationMethod(ClientAuthenticationMethod.NONE)
            .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
            .redirectUris(u -> u.addAll(p.redirectUris()))
            .scope(OidcScopes.OPENID).scope(OidcScopes.PROFILE).scope(OidcScopes.EMAIL)
            .clientSettings(ClientSettings.builder().requireProofKey(true).build())
            .tokenSettings(TokenSettings.builder().accessTokenTimeToLive(Duration.ofMinutes(15)).build())
            .build());
    }

    @Bean
    OAuth2TokenCustomizer<JwtEncodingContext> claims(AccountService accounts) {
        return ctx -> { /* check the user may have tokens, add tenant_id, roles, perms */ };
    }
}

@Configuration
class LoginConfig {
    @Bean @Order(2)
    SecurityFilterChain login(HttpSecurity http) throws Exception {
        http.authorizeHttpRequests(a -> a
                .requestMatchers("/login", "/error", "/forgot-password", "/reset-password").permitAll()
                .anyRequest().authenticated())
            .formLogin(f -> f.loginPage("/login")
                .successHandler(/* record success, then SavedRequestAware… */)
                .failureHandler(/* count failures, lock after N */));
        return http.build();
    }

    @Bean PasswordEncoder passwords() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    @Bean UserDetailsService users(AccountService accounts) {
        return email -> accounts.findForLogin(email)
            .map(a -> User.withUsername(a.id().toString())   // sub = user id
                .password(a.passwordHash())
                .disabled(!a.enabled()).accountLocked(a.locked()).build())
            .orElseThrow(() -> new UsernameNotFoundException("bad credentials"));
    }
}
```

Every other service only needs the shared security library and two properties:

```yaml
spring.security.oauth2.resourceserver.jwt:
  issuer-uri: https://id.example.com        # or jwk-set-uri
hrms.security.public-paths: /api/v1/hello   # rename for your project
```

### 8.4 Standards to keep

- **Packages:** `<feature>/{api,application,domain,infrastructure}`; enforce with ArchUnit.
- **DTOs:** Java `record`s; never return entities from controllers.
- **One response envelope** (`{data, meta, traceId}` / `{error{code,message,details}, traceId}`) and
  one `GlobalExceptionHandler`.
- **Permissions** as strings (`module.resource.action`) in the token; check with an annotation in
  the service, hide UI with `hasPermission` in the app.
- **One database per service**, Flyway migrations, UUID v7 ids, audit columns, optimistic locking
  (`version`).
- **Secrets:** signing keys, DB passwords and mail passwords from environment / secret store, never
  in git. Local dev keys in a git-ignored folder.
- **Tests:** integration tests with a real MySQL and a test JWT helper (`TestJwt`), frontend tests
  with Vitest and a mocked API.

### 8.5 Before production (recommended)

- Serve identity-service and the app on the **same site** (e.g. `id.example.com` and
  `app.example.com`) so the session cookie works in the silent-renewal iframe.
- Set `secure` cookies, HTTPS only, a strict Content-Security-Policy, and `jwks-uri` everywhere.
- Rotate signing keys (publish old + new in JWKS during rotation).
- Add MFA and SSO (planned in ADR 0009) and run a penetration test of identity-service.
- Keep `INVITE_LOG_LINKS`, `MAIL_ALLOW_PRIVATE_HOSTS`, `DEVICE_ALLOW_PRIVATE_HOSTS` **false** in
  shared environments.

---

## 9. Quick reference

| Setting | Value (local) | Where |
|---|---|---|
| Issuer | `http://localhost:8083` | identity `application.yml` (`hrms.identity.issuer`) |
| Client id | `hrms-web` (public, PKCE) | identity `application.yml`, `VITE_OAUTH_CLIENT_ID` |
| Redirect URIs | `http://localhost:5173/auth/callback`, `/silent-callback.html` | identity `application.yml` |
| Post-logout URI | `http://localhost:5173/` | identity `application.yml` |
| Access token life | 15 min | `hrms.identity.access-token-ttl` |
| Renew before expiry | 2 min | `renew.ts` `RENEW_BEFORE_MS` |
| Login session | 8 h idle, 30 days max | `server.servlet.session.timeout`, `hrms.identity.session-max-age` |
| Lockout | 5 attempts → 15 min | `hrms.identity.lockout.*` |
| Invitation / reset link life | 72 h / 1 h | `hrms.identity.invitations.ttl`, `hrms.identity.password-reset.ttl` |
| Gateway JWT key | JWKS or `.tools/dev-keys/jwt-public.pem` | `gateway/application.yml` |
| API timeout (app) | 15 s | `shared/config.ts` |

Main files to read, in order:

1. `frontend/src/shared/auth/oidc.ts`
2. `frontend/src/shared/auth/session.ts`, `renew.ts`, `AuthProvider.tsx`, `RequireAuth.tsx`
3. `frontend/src/shared/api/client.ts`
4. `backend/services/identity-service/.../authserver/infrastructure/AuthorizationServerConfig.java`
5. `backend/services/identity-service/.../authserver/infrastructure/LoginConfig.java`
6. `backend/services/identity-service/.../account/application/AccountService.java`
7. `backend/gateway/.../security/TokenIdentityFilter.java`
8. `backend/platform-libs/common-security/` (`HrmsSecurityAutoConfiguration`, `IdentityConsistencyFilter`)
9. `docs/adr/0009-authentication-hrms-issued-tokens.md`

---

## 10. Current HRMS folder structure

**Current implementation** — the whole repository as it is today. Items marked 🔐 are part of the
login flow. Build output (`target/`, `dist/`, `node_modules/`) is left out.

```
HRMS-SaaS/
├── README.md
├── .editorconfig, .gitattributes, .gitignore
├── .github/workflows/ci.yml            ← CI build and tests
│
├── frontend/                           ← React + TypeScript + Vite app (port 5173)
│   ├── package.json, vite.config.ts, tsconfig*.json, eslint.config.js, index.html
│   ├── public/
│   │   ├── silent-callback.html        🔐 iframe target for silent token renewal
│   │   └── silent-callback.js          🔐
│   └── src/
│       ├── main.tsx
│       ├── app/                        App.tsx (router) 🔐, Providers.tsx 🔐, shell/, theme.ts
│       ├── pages/                      SignInPage.tsx 🔐, AuthCallbackPage.tsx 🔐, HomePage, NotFoundPage,
│       │                               SystemStatusPage
│       ├── shared/
│       │   ├── auth/                   🔐 oidc.ts, pkce.ts, session.ts, renew.ts, AuthProvider.tsx,
│       │   │                              useAuth.ts, RequireAuth.tsx, RequirePermission.tsx
│       │   ├── api/                    🔐 client.ts (adds Bearer token, renews on 401), useApiQuery.ts
│       │   ├── config.ts               🔐 identity URL, client id, redirect URIs
│       │   ├── entitlements/, branding/, settings/, hooks/, ui/
│       ├── features/                   access, announcements, approvals, attendance, audit, documents,
│       │                               employees, leave, me, notifications, organization, platform,
│       │                               settings, support, system-status, team
│       └── test/                       test helpers (render.tsx, tokens.ts, setup.ts)
│
├── backend/                            ← Maven multi-module, Java 21, Spring Boot 3.5.6
│   ├── pom.xml, mvnw, mvnw.cmd
│   ├── config/checkstyle/              code style rules
│   ├── platform-libs/                  shared libraries
│   │   ├── common-web/                 ApiResponse, errors, GlobalExceptionHandler
│   │   ├── common-security/            🔐 JWT check in every service, @RequiresPermission
│   │   ├── common-tenant/              tenant context and filters
│   │   ├── common-audit/               audit columns and events
│   │   ├── common-events/              outbox + HMAC event push
│   │   └── common-test/                @HrmsIntegrationTest, TestJwt
│   ├── gateway/                        🔐 Spring Cloud Gateway (8080): JWT check, X-User-Id / X-Tenant-Id
│   └── services/                       one MySQL database each
│       ├── identity-service/           🔐 (8083) login, tokens, users, roles
│       │                                  packages: account, authserver, support
│       ├── platform-service/           (8082) tenants, plans, catalog, announcements
│       ├── audit-service/              (8084) audit log
│       ├── config-service/             (8085) settings, custom fields, number sequences
│       ├── organization-service/       (8086) legal entities, locations, org units, positions, calendars
│       ├── core-hr-service/            (8087) employees, profiles, contracts, lifecycle, imports
│       ├── workflow-service/           (8088) approval requests, templates, delegation
│       ├── document-service/           documents, letters
│       ├── notification-service/       (8090) messages, emails
│       ├── time-service/               (8091) shifts, roster, punches, attendance days, leave, holidays
│       └── hello-service/              sample service
│           (each service: src/main/java/com/hrms/<service>/<feature>/{api,application,domain,infrastructure}
│            and src/main/resources/{application.yml, db/migration})
│
├── deploy/
│   ├── local/                          docker-compose.yml, mysql, seaweedfs
│   ├── helm/                           hrms-service chart, values
│   ├── argocd/dev/
│   └── terraform/envs/
│
├── docs/
│   ├── adr/                            decisions 0001–0010 (0004 API standard, 0009 authentication 🔐)
│   ├── architecture/                   domain-model.md, permission-catalog.md 🔐, login-flow.md 🔐
│   ├── design/                         table-template.sql, platform-db.sql, events-schema.sql
│   ├── frd/                            requirements (03-authentication-access.md 🔐, …)
│   ├── qa/test-strategy.md
│   └── HANDOFF.md, sprint-plan.md, module-sprint-check.md, row-module.md, skipped-features.md
│
├── tools/
│   ├── dev-token/DevToken.java         🔐 makes the local RSA keys in .tools/dev-keys
│   ├── dev-stack/                      script to start the backend locally
│   ├── dev-mail/inbox.mjs              local test mail inbox (invites, password reset)
│   └── browser-tests/                  end-to-end tests in headless Edge (e2e-*.mjs)
│
└── .tools/                             (git-ignored) local JDK, Node, logs, dev-keys 🔐 (jwt-private.pem,
                                        jwt-public.pem)
```

How the login pieces sit in this tree:

```mermaid
flowchart LR
    subgraph frontend
        FA["shared/auth"] --> FC["shared/api/client.ts"]
        FP["pages/SignInPage, AuthCallbackPage"] --> FA
    end
    subgraph backend
        ID["services/identity-service"]
        GW["gateway"]
        CS["platform-libs/common-security"]
        SV["services/* (business)"]
    end
    K[".tools/dev-keys (local only)"]
    FA -- "authorize / token / logout" --> ID
    FC -- "/api/** + Bearer" --> GW --> SV
    SV --> CS
    ID -- "signs with" --> K
    GW -- "checks with public key" --> K
```
