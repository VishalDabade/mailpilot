import type { FormInstance } from 'antd';
import { ApiError } from './client';

/** Puts server field errors on the form; returns the message to show when none matched a field. */
export function applyFieldErrors(form: FormInstance, error: unknown): string {
  if (!(error instanceof ApiError)) return 'Something went wrong. Try again.';
  const known = new Set(Object.keys(form.getFieldsValue(true) as object));
  const fields = error.details.filter((d) => d.field && known.has(d.field));
  if (fields.length > 0) {
    form.setFields(fields.map((d) => ({ name: d.field!, errors: [d.message] })));
  }
  const trace = error.traceId ? ` (trace id ${error.traceId})` : '';
  return fields.length === error.details.length && fields.length > 0 ? '' : `${error.message}${trace}`;
}
