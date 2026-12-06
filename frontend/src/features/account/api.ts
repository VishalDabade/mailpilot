import { api } from '@/shared/api/client';

export interface Me {
  id: string;
  email: string;
  name: string;
  userType: string;
  tenantId?: string;
  locale: string;
  timeZone: string;
  lastLoginAt?: string;
  roles: string[];
  permissions: string[];
  permissionScopes: string[];
  workspaceIds: string[];
}

export const accountApi = {
  me: (signal?: AbortSignal) => api.get<Me>('/api/v1/identity/me', { signal }),
};

export interface MfaStatus {
  enabled: boolean;
  required: boolean;
  enabledAt: string | null;
  recoveryCodesLeft: number;
}

export interface MfaEnrollment {
  secret: string;
  otpauthUri: string;
  /** PNG data URL drawn by identity-service. */
  qrCode: string;
}

const MFA = '/api/v1/identity/me/mfa';

export const mfaApi = {
  status: (signal?: AbortSignal) => api.get<MfaStatus>(MFA, { signal }),
  enroll: () => api.post<MfaEnrollment>(`${MFA}/totp:enroll`),
  confirm: (code: string) => api.post<{ recoveryCodes: string[] }>(`${MFA}/totp:confirm`, { code }),
  regenerate: (code: string) => api.post<{ recoveryCodes: string[] }>(`${MFA}/recovery-codes:regenerate`, { code }),
  disable: (code: string) => api.post<void>(`${MFA}:disable`, { code }),
};

export interface SignedInSession {
  id: string;
  ip: string | null;
  userAgent: string | null;
  signedInAt: string;
  lastSeenAt: string;
  current: boolean;
}

const SESSIONS = '/api/v1/identity/me/sessions';

export const sessionsApi = {
  list: (signal?: AbortSignal) => api.get<SignedInSession[]>(SESSIONS, { signal }),
  end: (id: string) => api.post<{ ended: number }>(`${SESSIONS}/${encodeURIComponent(id)}:end`),
  endOthers: () => api.post<{ ended: number }>(`${SESSIONS}:end-others`),
};
