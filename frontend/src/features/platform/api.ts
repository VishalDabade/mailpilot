import type { MetricUsage } from "@/features/billing/api";
import { api } from "@/shared/api/client";

export type TenantStatus = "TRIAL" | "ACTIVE" | "SUSPENDED" | "CLOSED";

export interface TenantRow {
  id: string;
  code: string;
  name: string;
  status: TenantStatus;
  planName: string | null;
  subscriptionStatus: string | null;
  trialEndsAt: string | null;
  createdAt: string;
}

export interface SubscriptionInfo {
  planId: string;
  planCode: string;
  planName: string;
  status: string;
  currentPeriodStart: string;
  currentPeriodEnd: string;
}

export interface HistoryRow {
  event: string;
  fromPlan: string | null;
  toPlan: string | null;
  occurredAt: string;
  actor: string | null;
}

export interface TenantDetail {
  id: string;
  code: string;
  name: string;
  status: TenantStatus;
  statusReason: string | null;
  statusChangedAt: string | null;
  probation: boolean;
  riskLevel: string;
  trialEndsAt: string | null;
  createdAt: string;
  legalName: string | null;
  website: string | null;
  taxId: string | null;
  workspaces: number;
  subscription: SubscriptionInfo | null;
  history: HistoryRow[];
  version: number;
}

export interface PlanLimit {
  metric: string;
  value: number;
  enforcement: "HARD" | "SOFT";
}

export interface Plan {
  id: string;
  code: string;
  name: string;
  description: string | null;
  tier: string;
  status: "ACTIVE" | "ARCHIVED";
  billingInterval: "MONTHLY" | "YEARLY" | null;
  price: number;
  currency: string;
  trialDays: number | null;
  publicPlan: boolean;
  limits: PlanLimit[];
  features: Record<string, boolean>;
  subscriptions: number;
  updatedAt: string | null;
  version: number;
}

export interface PlanInput {
  code?: string;
  name: string;
  description?: string | null;
  tier: string;
  billingInterval?: string | null;
  price: number;
  currency: string;
  trialDays?: number | null;
  publicPlan: boolean;
  limits: PlanLimit[];
  features: Record<string, boolean>;
}

export interface PlanCatalogue {
  tiers: string[];
  intervals: string[];
  metrics: string[];
  features: Record<string, string>;
}

export interface PlatformSettings {
  platformName: string;
  supportEmail: string | null;
  defaultCurrency: string;
  defaultTimeZone: string;
  defaultLocale: string;
  updatedAt: string | null;
  updatedBy: string | null;
  version: number;
}

export interface StaffMember {
  id: string;
  name: string;
  email: string;
  status: string;
  lastLoginAt: string | null;
  invitedAt: string | null;
  roles: string[];
  mfaEnabled: boolean;
  version: number;
}

export interface RoleOption {
  code: string;
  name: string;
  description: string | null;
}

export interface SignIn {
  outcome: string;
  ip: string | null;
  userAgent: string | null;
  occurredAt: string;
  userId: string | null;
  name: string | null;
}

const PLATFORM = "/api/v1/platform/admin";
const IDENTITY = "/api/v1/identity/admin";

export const tenantsApi = {
  list: (
    query: { search?: string; status?: string; page: number; size: number },
    signal?: AbortSignal,
  ) => api.get<TenantRow[]>(`${PLATFORM}/tenants`, { query, signal }),
  get: (id: string, signal?: AbortSignal) =>
    api.get<TenantDetail>(`${PLATFORM}/tenants/${id}`, { signal }),
  suspend: (id: string, reason: string) =>
    api.post<TenantDetail>(`${PLATFORM}/tenants/${id}:suspend`, { reason }),
  reactivate: (id: string) =>
    api.post<TenantDetail>(`${PLATFORM}/tenants/${id}:reactivate`),
  close: (id: string, reason: string) =>
    api.post<TenantDetail>(`${PLATFORM}/tenants/${id}:close`, { reason }),
  changePlan: (id: string, planId: string) =>
    api.post<TenantDetail>(
      `${PLATFORM}/tenants/${id}/subscription:change-plan`,
      { planId },
    ),
  extendTrial: (id: string, days: number) =>
    api.post<TenantDetail>(
      `${PLATFORM}/tenants/${id}/subscription:extend-trial`,
      { days },
    ),
  people: (
    id: string,
    query: { page: number; size: number },
    signal?: AbortSignal,
  ) =>
    api.get<StaffMember[]>(`${IDENTITY}/tenants/${id}/users`, {
      query,
      signal,
    }),
  signIns: (id: string, signal?: AbortSignal) =>
    api.get<SignIn[]>(`${IDENTITY}/tenants/${id}/sign-ins`, { signal }),
  usage: (id: string, signal?: AbortSignal) =>
    api.get<MetricUsage[]>(`${PLATFORM}/tenants/${id}/usage`, { signal }),
};

export const plansApi = {
  list: (signal?: AbortSignal) =>
    api.get<Plan[]>(`${PLATFORM}/plans`, { signal }),
  catalogue: (signal?: AbortSignal) =>
    api.get<PlanCatalogue>(`${PLATFORM}/plans/catalogue`, { signal }),
  create: (input: PlanInput) => api.post<Plan>(`${PLATFORM}/plans`, input),
  update: (id: string, input: PlanInput) =>
    api.put<Plan>(`${PLATFORM}/plans/${id}`, input),
  archive: (id: string) => api.post<Plan>(`${PLATFORM}/plans/${id}:archive`),
  restore: (id: string) => api.post<Plan>(`${PLATFORM}/plans/${id}:restore`),
};

export const settingsApi = {
  get: (signal?: AbortSignal) =>
    api.get<PlatformSettings>(`${PLATFORM}/settings`, { signal }),
  update: (input: Omit<PlatformSettings, "updatedAt" | "updatedBy">) =>
    api.put<PlatformSettings>(`${PLATFORM}/settings`, input),
};

export const staffApi = {
  roles: (signal?: AbortSignal) =>
    api.get<RoleOption[]>(`${IDENTITY}/platform-roles`, { signal }),
  list: (
    query: { search?: string; status?: string; page: number; size: number },
    signal?: AbortSignal,
  ) => api.get<StaffMember[]>(`${IDENTITY}/platform-users`, { query, signal }),
  invite: (input: { email: string; name: string; role: string }) =>
    api.post<StaffMember>(`${IDENTITY}/platform-users`, input),
  resend: (id: string) =>
    api.post<StaffMember>(`${IDENTITY}/platform-users/${id}/invitation:resend`),
  changeRole: (id: string, role: string) =>
    api.put<StaffMember>(`${IDENTITY}/platform-users/${id}/role`, { role }),
  deactivate: (id: string) =>
    api.post<StaffMember>(`${IDENTITY}/platform-users/${id}:deactivate`),
  activate: (id: string) =>
    api.post<StaffMember>(`${IDENTITY}/platform-users/${id}:activate`),
  signIns: (signal?: AbortSignal) =>
    api.get<SignIn[]>(`${IDENTITY}/platform-sign-ins`, { signal }),
};

export const formatDate = (value: string | null | undefined) =>
  value
    ? new Date(value).toLocaleDateString(undefined, {
        day: "numeric",
        month: "short",
        year: "numeric",
      })
    : "—";

export const formatDateTime = (value: string | null | undefined) =>
  value
    ? new Date(value).toLocaleString(undefined, {
        dateStyle: "medium",
        timeStyle: "short",
      })
    : "—";

export const statusColor: Record<string, string> = {
  TRIAL: "blue",
  ACTIVE: "green",
  SUSPENDED: "orange",
  CLOSED: "default",
  TRIALING: "blue",
  INVITED: "gold",
  DISABLED: "default",
  ARCHIVED: "default",
};
