import { api } from "@/shared/api/client";

export interface PlanLimit {
  metric: string;
  limit: number;
  enforcement: "HARD" | "SOFT";
}

export interface Subscription {
  planCode: string;
  planName: string;
  status: string;
  currentPeriodStart: string;
  currentPeriodEnd: string;
  cancelAtPeriodEnd: boolean;
  limits: PlanLimit[];
}

export interface MetricUsage {
  metric: string;
  /** null = no limit on this plan */
  limit: number | null;
  enforcement: "HARD" | "SOFT" | null;
  used: number;
  /** held by work in progress (a campaign being sent) */
  reserved: number;
  available: number | null;
  perCycle: boolean;
  cycleStart: string | null;
  cycleEnd: string | null;
}

export const billingApi = {
  usage: (signal?: AbortSignal) =>
    api.get<MetricUsage[]>("/api/v1/platform/usage", { signal }),
  subscription: (signal?: AbortSignal) =>
    api.get<Subscription>("/api/v1/platform/subscription", { signal }),
};
