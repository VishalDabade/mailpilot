"""Phase 1 exit scenario, end to end against the running local stack (plan step B-11).

Drives the real services through the gateway and identity-service's own pages, the way a person would:

  1. a new company signs up and verifies its email (link read from .tools/mail/)
  2. the Owner signs in and is on a trial
  3. the Owner creates a custom role and invites a person with it; the person accepts and signs in
     with exactly that role's permissions
  4. quotas: the trial allows one workspace and has no automation feature
  5. the operator (MailPilot staff, console app) finds the company, creates a plan and moves the
     company to it; the new limits and features reach the company's tokens
  6. the Owner adds a second workspace and switches to it; a workspace outside the token is refused
  7. the users limit of the new plan refuses one more invitation
  8. the operator suspends the company (sign-in refused) and reactivates it
  9. the company's audit log shows what happened

Needs: all services and the web origin as in README (gateway 9080, identity 9083), local profile.
Usage: python tools/e2e/phase1_gate.py   (env MP_ADMIN_EMAIL / MP_ADMIN_PASSWORD override the console login)
Standard library only.
"""

import base64
import email
import email.policy
import hashlib
import http.cookiejar
import json
import os
import pathlib
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid

IDENTITY = os.environ.get("MP_IDENTITY_URL", "http://localhost:9083")
GATEWAY = os.environ.get("MP_GATEWAY_URL", "http://localhost:9080")
ORIGIN = os.environ.get("MP_WEB_ORIGIN", "http://localhost:5174")
MAIL_DIR = pathlib.Path(os.environ.get("MP_MAIL_DIR", pathlib.Path(__file__).resolve().parents[2] / ".tools" / "mail"))
ADMIN_EMAIL = os.environ.get("MP_ADMIN_EMAIL", "admin@mailpilot.local")
ADMIN_PASSWORD = os.environ.get("MP_ADMIN_PASSWORD", "Admin#Local2026")

RUN = uuid.uuid4().hex[:8]
PASSWORD = "Gate#Phase1-" + RUN
passed = []


class GateFailure(AssertionError):
    pass


def check(condition, what):
    if not condition:
        raise GateFailure(what)
    passed.append(what)
    print("  ok  " + what)


def step(title):
    print("\n" + title)


# ---- HTTP ---------------------------------------------------------------------------------------


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        return None


class Browser:
    """A cookie-keeping client that does not follow redirects, so each hop can be checked."""

    def __init__(self, user_agent="MailPilot-Phase1-Gate"):
        self.jar = http.cookiejar.CookieJar()
        self.opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(self.jar), NoRedirect)
        self.user_agent = user_agent

    def send(self, url, data=None, headers=None, method=None):
        headers = dict(headers or {})
        headers.setdefault("User-Agent", self.user_agent)
        request = urllib.request.Request(url, data=data, headers=headers, method=method)
        try:
            response = self.opener.open(request, timeout=30)
        except urllib.error.HTTPError as e:
            response = e
        return response.status, response.headers, response.read().decode("utf-8", "replace")

    def form(self, url, fields):
        body = urllib.parse.urlencode(fields).encode()
        return self.send(url, body, {"Content-Type": "application/x-www-form-urlencoded"})


def csrf_of(html):
    m = re.search(r'name="_csrf"[^>]*value="([^"]+)"', html) or re.search(r'value="([^"]+)"[^>]*name="_csrf"', html)
    if not m:
        raise GateFailure("page has no CSRF token")
    return m.group(1)


def sign_in(client_id, user, password, user_agent="MailPilot-Phase1-Gate"):
    """Authorization code + PKCE as the web apps do it. Returns (access token, claims) or (None, reason)."""
    b = Browser(user_agent)
    verifier = base64.urlsafe_b64encode(os.urandom(32)).rstrip(b"=").decode()
    challenge = base64.urlsafe_b64encode(hashlib.sha256(verifier.encode()).digest()).rstrip(b"=").decode()
    callback = ORIGIN + ("/platform/auth/callback" if client_id == "mailpilot-admin" else "/auth/callback")
    authorize = IDENTITY + "/oauth2/authorize?" + urllib.parse.urlencode(
        dict(response_type="code", client_id=client_id, redirect_uri=callback, scope="openid profile",
             state="gate", code_challenge=challenge, code_challenge_method="S256"))
    b.send(authorize)
    _, _, page = b.send(IDENTITY + "/login")
    status, headers, _ = b.form(IDENTITY + "/login", {"username": user, "password": password, "_csrf": csrf_of(page)})
    location = headers.get("Location")
    hops = 0
    while location and not location.startswith(callback) and hops < 6:
        hops += 1
        status, headers, _ = b.send(urllib.parse.urljoin(IDENTITY, location))
        location = headers.get("Location")
    if not location or "code=" not in location:
        return None, "no code (last %s, %s)" % (status, location)
    code = urllib.parse.parse_qs(urllib.parse.urlparse(location).query)["code"][0]
    status, _, body = b.send(
        IDENTITY + "/oauth2/token",
        urllib.parse.urlencode(dict(grant_type="authorization_code", code=code, redirect_uri=callback,
                                    client_id=client_id, code_verifier=verifier)).encode(),
        {"Content-Type": "application/x-www-form-urlencoded", "Origin": ORIGIN})
    if status != 200:
        return None, "token endpoint %s" % status
    token = json.loads(body)["access_token"]
    claims = json.loads(base64.urlsafe_b64decode(token.split(".")[1] + "=="))
    return token, claims


def api(token, method, path, body=None, workspace=None):
    headers = {"Authorization": "Bearer " + token, "Accept": "application/json", "User-Agent": "MailPilot-Phase1-Gate"}
    if workspace:
        headers["X-Workspace-Id"] = workspace
    data = None
    if body is not None:
        headers["Content-Type"] = "application/json"
        data = json.dumps(body).encode()
    request = urllib.request.Request(GATEWAY + path, data=data, headers=headers, method=method)
    try:
        response = urllib.request.urlopen(request, timeout=30)
    except urllib.error.HTTPError as e:
        response = e
    text = response.read().decode("utf-8", "replace")
    try:
        parsed = json.loads(text) if text else None
    except json.JSONDecodeError:
        parsed = text
    return response.status, parsed


def error_code(body):
    return body.get("error", {}).get("code") if isinstance(body, dict) else None


def eventually(probe, what, seconds=20):
    """Events between services travel asynchronously; wait for the effect."""
    deadline = time.time() + seconds
    last = None
    while time.time() < deadline:
        last = probe()
        if last:
            return last
        time.sleep(0.5)
    raise GateFailure("timed out waiting for: " + what)


def mail_link(recipient, path):
    """The newest link to `path` in an email to `recipient` written by notification-service."""

    def find():
        if not MAIL_DIR.exists():
            return None
        for f in sorted(MAIL_DIR.glob("*.eml"), key=lambda p: p.stat().st_mtime, reverse=True)[:40]:
            msg = email.message_from_bytes(f.read_bytes(), policy=email.policy.default)
            if recipient.lower() not in str(msg["To"]).lower():
                continue
            text = msg.get_body(preferencelist=("plain",)).get_content()
            m = re.search(re.escape(IDENTITY + path) + r"\?token=[A-Za-z0-9_\-]+", text)
            if m:
                return m.group(0)
        return None

    return eventually(find, "email with %s to %s" % (path, recipient))


# ---- the scenario -----------------------------------------------------------------------------------


def main():
    owner_email = "owner-%s@gate.test" % RUN
    company = "Gate Co %s" % RUN

    step("1. Sign-up and email verification")
    b = Browser()
    _, _, page = b.send(IDENTITY + "/signup")
    status, headers, _ = b.form(IDENTITY + "/signup", {
        "_csrf": csrf_of(page), "companyName": company, "name": "Gita Owner", "email": owner_email,
        "password": PASSWORD, "timeZone": "Asia/Kolkata", "acceptedTerms": "true"})
    check(status in (200, 302, 303), "sign-up form accepted (%s)" % status)
    status, _, page = b.send(mail_link(owner_email, "/verify-email"))
    check(status == 200 and "verified" in page.lower(), "verification link confirms the email")

    step("2. Owner signs in on a trial")
    # The plan reaches identity-service as an event just after the company is set up; wait for it.
    owner, claims = eventually(
        lambda: (lambda r: r if r[0] and r[1].get("plan") == "TRIAL" else None)(sign_in("mailpilot-web", owner_email, PASSWORD)),
        "company provisioned and its plan in the Owner's token")
    tenant = claims["tenant_id"]
    check(claims.get("user_type") == "TENANT" and "TENANT_OWNER" in claims.get("roles", []), "Owner token for the new company")
    check("automation" not in claims.get("features", []), "token carries the trial plan, without automation")
    status, sub = api(owner, "GET", "/api/v1/platform/subscription")
    check(status == 200 and sub["data"]["status"] == "TRIALING" and sub["data"]["planCode"] == "TRIAL", "company is on a trial")
    status, org = api(owner, "GET", "/api/v1/platform/organization")
    check(status == 200 and org["data"]["displayName"] == company, "company profile carries the sign-up name")

    step("3. Custom role, invitation, acceptance")
    status, role = api(owner, "POST", "/api/v1/identity/roles", {
        "name": "Gate reviewers", "description": "Read people and workspaces",
        "grants": [{"permission": "user.view", "scope": "ALL"}, {"permission": "workspace.view", "scope": "ALL"}]})
    check(status == 201, "Owner creates a custom role")
    role_id = role["data"]["id"]
    invitee_email = "rita-%s@gate.test" % RUN
    status, invited = api(owner, "POST", "/api/v1/identity/invitations",
                          {"email": invitee_email, "name": "Rita Reviewer", "roles": [{"roleId": role_id}]})
    check(status == 201 and invited["data"]["status"] == "INVITED", "Owner invites a person with that role")
    link = mail_link(invitee_email, "/invite")
    ib = Browser()
    _, _, page = ib.send(link)
    token = urllib.parse.parse_qs(urllib.parse.urlparse(link).query)["token"][0]
    status, headers, _ = ib.form(IDENTITY + "/invite",
                                 {"_csrf": csrf_of(page), "token": token, "name": "Rita Reviewer", "password": PASSWORD})
    check(status in (200, 302, 303), "invitation accepted with a password")
    rita, rclaims = sign_in("mailpilot-web", invitee_email, PASSWORD)
    check(rita is not None, "invited person signs in")
    check(set(rclaims.get("perms", [])) == {"user.view", "workspace.view"},
          "their token holds exactly the custom role's permissions")
    check(api(rita, "GET", "/api/v1/identity/users")[0] == 200, "allowed: list people")
    status, body = api(rita, "PUT", "/api/v1/identity/security-policy", {"mfaRequired": False})
    check(status == 403 and error_code(body) == "PERMISSION_DENIED", "refused: change the security policy")

    step("4. Quotas on the trial")
    status, body = api(owner, "POST", "/api/v1/platform/workspaces",
                       {"name": "Second", "timeZone": "Asia/Kolkata", "locale": "en"})
    check(status == 422, "trial allows one workspace: the second is refused (%s %s)" % (status, error_code(body)))
    # The gateway refuses paths of features outside the plan (FEATURE_NOT_IN_PLAN). No gated service runs
    # yet (automation arrives in Stage J), so that refusal is proven by
    # GatewayIdentityTest.featuresOutsideThePlanAreRefused; here the plan's features reach the token.
    check("automation" not in claims.get("features", []), "trial token has no automation feature for the gateway to allow")

    step("5. Operator moves the company to a new plan")
    admin, aclaims = sign_in("mailpilot-admin", ADMIN_EMAIL, ADMIN_PASSWORD)
    check(admin is not None and aclaims.get("user_type") == "PLATFORM", "operator signs in to the console")
    check(api(owner, "GET", "/api/v1/platform/admin/tenants")[0] == 403, "company token is refused on console APIs")
    status, tenants = api(admin, "GET", "/api/v1/platform/admin/tenants?q=" + urllib.parse.quote(company))
    check(status == 200 and any(t["id"] == tenant for t in tenants["data"]), "operator finds the new company")
    code = ("GATE" + RUN).upper()
    status, plan = api(admin, "POST", "/api/v1/platform/admin/plans", {
        "code": code, "name": "Gate Growth " + RUN, "description": "Phase 1 gate", "tier": "GROWTH",
        "billingInterval": "MONTHLY", "price": 999.00, "currency": "INR", "publicPlan": False,
        "limits": [{"metric": "USERS", "value": 2, "enforcement": "HARD"},
                   {"metric": "WORKSPACES", "value": 3, "enforcement": "HARD"},
                   {"metric": "EMAILS_PER_CYCLE", "value": 10000, "enforcement": "HARD"}],
        "features": {"automation": True}})
    check(status == 201, "operator creates a plan")
    status, _ = api(admin, "POST", "/api/v1/platform/admin/tenants/%s/subscription:change-plan" % tenant,
                    {"planId": plan["data"]["id"]})
    check(status == 200, "operator moves the company to it")
    owner, claims = eventually(
        lambda: (lambda r: r if r[0] and r[1].get("plan") == code else None)(sign_in("mailpilot-web", owner_email, PASSWORD)),
        "new plan in the Owner's token")
    check("automation" in claims.get("features", []), "token carries the new plan's automation feature")

    step("6. Second workspace and switching")
    status, ws = api(owner, "POST", "/api/v1/platform/workspaces", {"name": "Pune Store", "timeZone": "Asia/Kolkata", "locale": "en"})
    check(status == 201, "Owner adds a second workspace under the new limit")
    second = ws["data"]["id"]
    owner, claims = eventually(
        lambda: (lambda r: r if r[0] and second in r[1].get("ws", []) else None)(sign_in("mailpilot-web", owner_email, PASSWORD)),
        "second workspace in the Owner's token")
    check(len(claims["ws"]) == 2, "token lists both workspaces")
    check(api(owner, "GET", "/api/v1/platform/workspaces", workspace=second)[0] == 200, "switching to the second workspace works")
    status, body = api(owner, "GET", "/api/v1/platform/workspaces", workspace=str(uuid.uuid4()))
    check(status == 403, "a workspace outside the token is refused (%s)" % error_code(body))

    step("7. Users limit of the new plan")
    status, body = api(owner, "POST", "/api/v1/identity/invitations",
                       {"email": "third-%s@gate.test" % RUN, "name": "Third Person", "roles": [{"roleId": role_id}]})
    check(status == 422, "a third person is refused at the 2-user limit (%s)" % error_code(body))
    status, usage = api(owner, "GET", "/api/v1/platform/usage")
    users = next(m for m in usage["data"] if m["metric"] == "USERS")
    check(users["used"] == 2 and users["limit"] == 2, "usage shows 2 of 2 users")

    step("8. Suspend and reactivate")
    status, _ = api(admin, "POST", "/api/v1/platform/admin/tenants/%s:suspend" % tenant, {"reason": "Phase 1 gate check"})
    check(status == 200, "operator suspends the company")
    eventually(lambda: sign_in("mailpilot-web", owner_email, PASSWORD)[0] is None, "sign-in refused while suspended")
    check(True, "sign-in is refused while suspended")
    status, _ = api(admin, "POST", "/api/v1/platform/admin/tenants/%s:reactivate" % tenant, {"reason": "Done"})
    check(status == 200, "operator reactivates the company")
    owner, _ = eventually(lambda: (lambda r: r if r[0] else None)(sign_in("mailpilot-web", owner_email, PASSWORD)),
                          "sign-in allowed again")
    check(owner is not None, "Owner signs in again after reactivation")

    step("9. Audit trail")
    actions = eventually(lambda: (lambda r: {e["action"] for e in r[1]["data"]} if r[0] == 200 and
                                  {"identity.role.created", "identity.user.invited", "platform.workspace.created",
                                   "platform.subscription.plan_changed"} <= {e["action"] for e in r[1]["data"]} else None)(
        api(owner, "GET", "/api/v1/audit/events?size=50")), "audit records")
    check(True, "company audit log shows the role, invitation, workspace and plan change (%d actions)" % len(actions))

    print("\nPhase 1 exit scenario: %d checks passed (company %s)" % (len(passed), company))


if __name__ == "__main__":
    try:
        main()
    except GateFailure as failure:
        print("\nFAILED: %s (after %d passed checks)" % (failure, len(passed)))
        sys.exit(1)
