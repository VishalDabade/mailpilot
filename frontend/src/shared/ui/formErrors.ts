import type { ApiError } from '@/shared/api/client';

export type FieldErrors = Record<string, string | undefined>;

/** Field errors sent by the backend (VALIDATION_FAILED details), keyed by field path. */
export function serverFieldErrors(error: ApiError): FieldErrors {
  const errors: FieldErrors = {};
  for (const d of error.details) {
    if (d.field && !errors[d.field]) errors[d.field] = d.message;
  }
  return errors;
}
