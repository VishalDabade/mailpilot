import { api } from '@/shared/api/client';

export interface Organization {
  tenantId: string;
  code: string;
  status: string;
  trialEndsAt?: string;
  displayName: string;
  legalName?: string;
  industry?: string;
  website?: string;
  taxId?: string;
  version: number;
}

export type OrganizationChange = Pick<Organization, 'displayName' | 'legalName' | 'industry' | 'website' | 'taxId'>;

export const organizationApi = {
  get: (signal?: AbortSignal) => api.get<Organization>('/api/v1/platform/organization', { signal }),
  update: (change: OrganizationChange) => api.patch<Organization>('/api/v1/platform/organization', change),
};

export interface SecurityPolicy {
  mfaRequired: boolean;
}

export const securityPolicyApi = {
  get: (signal?: AbortSignal) => api.get<SecurityPolicy>('/api/v1/identity/security-policy', { signal }),
  update: (policy: SecurityPolicy) => api.put<SecurityPolicy>('/api/v1/identity/security-policy', policy),
};

export interface CompanySettings {
  timeZone: string;
  locale: string;
  currency: string;
  dateFormat: string;
  defaultSenderName: string | null;
  defaultSenderEmail: string | null;
  defaultReplyTo: string | null;
  footerText: string | null;
  postalAddress: string | null;
  complianceEmail: string | null;
  brandColor: string | null;
  updatedAt: string | null;
  version: number;
}

export type CompanySettingsChange = Omit<CompanySettings, 'updatedAt'>;

export const DATE_FORMATS = ['DD/MM/YYYY', 'MM/DD/YYYY', 'YYYY-MM-DD', 'D MMM YYYY'];

export const companySettingsApi = {
  get: (signal?: AbortSignal) => api.get<CompanySettings>('/api/v1/platform/company-settings', { signal }),
  update: (change: CompanySettingsChange) => api.put<CompanySettings>('/api/v1/platform/company-settings', change),
};
