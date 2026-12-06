import { describe, expect, it, vi } from "vitest";
import { render, screen, within } from "@testing-library/react";
import { App as AntApp } from "antd";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import {
  AuthContext,
  permits,
  type AuthState,
  type SignedInUser,
} from "@/auth/AuthContext";
import { areaOf } from "@/auth/oidc";
import { safeReturnTo } from "@/auth/returnTo";
import { PlatformShell } from "@/app/shell/PlatformShell";
import { TenantDetailPage } from "./TenantDetailPage";
import { PlatformUsersPage } from "./PlatformUsersPage";

function json(body: unknown) {
  return new Response(JSON.stringify(body), {
    status: 200,
    headers: { "Content-Type": "application/json" },
  });
}

const tenant = {
  id: "t1",
  code: "acme-abc123",
  name: "Acme Retail",
  status: "SUSPENDED",
  statusReason: "Spam complaints",
  statusChangedAt: "2026-12-01T10:00:00Z",
  probation: true,
  riskLevel: "NORMAL",
  trialEndsAt: "2026-12-20T10:00:00Z",
  createdAt: "2026-11-20T10:00:00Z",
  legalName: null,
  website: null,
  taxId: null,
  workspaces: 1,
  subscription: {
    planId: "p1",
    planCode: "TRIAL",
    planName: "Free trial",
    status: "TRIALING",
    currentPeriodStart: "2026-11-20T10:00:00Z",
    currentPeriodEnd: "2026-12-20T10:00:00Z",
  },
  history: [],
  version: 1,
};

const usage = [
  {
    metric: "EMAILS_PER_CYCLE",
    limit: 1000,
    enforcement: "HARD",
    used: 700,
    reserved: 300,
    available: 0,
    perCycle: true,
    cycleStart: "2026-11-20T10:00:00Z",
    cycleEnd: "2026-12-20T10:00:00Z",
  },
  {
    metric: "USERS",
    limit: null,
    enforcement: null,
    used: 3,
    reserved: 0,
    available: null,
    perCycle: false,
    cycleStart: null,
    cycleEnd: null,
  },
];

const staff = [
  {
    id: "me",
    name: "Sam Super",
    email: "sam@mailpilot.test",
    status: "ACTIVE",
    lastLoginAt: null,
    invitedAt: null,
    roles: ["PLATFORM_SUPER_ADMIN"],
    mfaEnabled: false,
    version: 0,
  },
  {
    id: "s2",
    name: "Pat Pending",
    email: "pat@mailpilot.test",
    status: "INVITED",
    lastLoginAt: null,
    invitedAt: "2026-12-05T10:00:00Z",
    roles: ["PLATFORM_OPERATOR"],
    mfaEnabled: false,
    version: 0,
  },
];

function renderAs(perms: string[], path: string, routes: React.ReactNode) {
  vi.spyOn(globalThis, "fetch").mockImplementation(async (input) => {
    const url = String(input);
    if (url.includes("/admin/tenants/t1/users"))
      return json({ data: [], meta: { totalElements: 0 } });
    if (url.includes("/admin/tenants/t1/sign-ins")) return json({ data: [] });
    if (url.includes("/admin/tenants/t1/usage")) return json({ data: usage });
    if (url.includes("/admin/tenants/t1")) return json({ data: tenant });
    if (url.includes("/platform-users"))
      return json({ data: staff, meta: { totalElements: 2 } });
    if (url.includes("/platform-roles"))
      return json({
        data: [
          {
            code: "PLATFORM_OPERATOR",
            name: "Platform operator",
            description: null,
          },
        ],
      });
    return json({ data: [] });
  });
  const user: SignedInUser = {
    id: "me",
    name: "Sam",
    roles: ["PLATFORM_SUPER_ADMIN"],
    permissions: perms,
    permissionScopes: [],
    workspaceIds: [],
  };
  const auth: AuthState = {
    status: "signedIn",
    user,
    signIn: vi.fn(),
    signOut: vi.fn(),
    selectWorkspace: vi.fn(),
    hasPermission: (p) => permits(user, p),
  };
  render(
    <AntApp>
      <AuthContext.Provider value={auth}>
        <MemoryRouter initialEntries={[path]}>
          <Routes>{routes}</Routes>
        </MemoryRouter>
      </AuthContext.Provider>
    </AntApp>,
  );
}

describe("platform console", () => {
  it("belongs to its own area and never returns into the company app", () => {
    expect(areaOf("/platform")).toBe("platform");
    expect(areaOf("/platform/tenants/1")).toBe("platform");
    expect(areaOf("/platformer")).toBe("tenant");
    expect(areaOf("/team")).toBe("tenant");
    expect(safeReturnTo("/platform/plans", "platform")).toBe("/platform/plans");
    expect(safeReturnTo("/team", "platform")).toBe("/platform");
    expect(safeReturnTo("/platform/plans", "tenant")).toBe("/");
    expect(safeReturnTo("/platform/auth/callback", "platform")).toBe(
      "/platform",
    );
  });

  it("turns away accounts without platform access", () => {
    renderAs(
      ["org.view"],
      "/platform",
      <Route path="/platform" element={<PlatformShell />} />,
    );
    expect(
      screen.getByText("This console is for MailPilot staff"),
    ).toBeInTheDocument();
  });

  it("shows only the sections a role may use", () => {
    renderAs(
      ["platform.tenant.view", "platform.finance.view"],
      "/platform",
      <Route path="/platform" element={<PlatformShell />} />,
    );
    expect(screen.getByText("Companies")).toBeInTheDocument();
    expect(screen.getByText("Plans")).toBeInTheDocument();
    expect(screen.queryByText("Platform users")).not.toBeInTheDocument();
  });

  it("offers reactivation for a suspended company to operators only", async () => {
    renderAs(
      ["platform.tenant.view", "platform.tenant.manage"],
      "/platform/tenants/t1",
      <Route path="/platform/tenants/:id" element={<TenantDetailPage />} />,
    );
    expect(await screen.findByText("Spam complaints")).toBeInTheDocument();
    expect(screen.getByText("Reactivate")).toBeInTheDocument();
    expect(screen.queryByText("Suspend")).not.toBeInTheDocument();
    expect(screen.getByText("Extend trial")).toBeInTheDocument();
    expect(screen.getByText("Change plan")).toBeInTheDocument();
  }, 20000);

  it("shows the company usage against its plan", async () => {
    renderAs(
      ["platform.tenant.view"],
      "/platform/tenants/t1",
      <Route path="/platform/tenants/:id" element={<TenantDetailPage />} />,
    );
    expect(
      await screen.findByText("1,000 of 1,000", {}, { timeout: 10000 }),
    ).toBeInTheDocument();
    expect(screen.getByText("Emails this billing period")).toBeInTheDocument();
    expect(screen.getByText("Resets 20 Dec 2026")).toBeInTheDocument();
    expect(screen.getByText("3 (no limit)")).toBeInTheDocument();
    expect(
      screen.getByLabelText("Emails this billing period: 100% used"),
    ).toBeInTheDocument();
  }, 20000);

  it("is read-only for finance", async () => {
    renderAs(
      ["platform.tenant.view"],
      "/platform/tenants/t1",
      <Route path="/platform/tenants/:id" element={<TenantDetailPage />} />,
    );
    expect(await screen.findByText("Spam complaints")).toBeInTheDocument();
    expect(screen.queryByText("Reactivate")).not.toBeInTheDocument();
    expect(screen.queryByText("Change plan")).not.toBeInTheDocument();
  }, 20000);

  it("lists platform users without actions on yourself", async () => {
    renderAs(
      ["platform.user.manage"],
      "/platform/users",
      <Route path="/platform/users" element={<PlatformUsersPage />} />,
    );
    const me = (await screen.findByText("sam@mailpilot.test")).closest("tr")!;
    const pending = screen.getByText("pat@mailpilot.test").closest("tr")!;
    expect(within(me).queryByText("Deactivate")).not.toBeInTheDocument();
    expect(within(me).getByText("Platform super admin")).toBeInTheDocument();
    expect(within(pending).getByText("Resend")).toBeInTheDocument();
    expect(within(pending).getByText("Deactivate")).toBeInTheDocument();
  }, 20000);
});
