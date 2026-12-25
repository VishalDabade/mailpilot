import { cleanup, fireEvent, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { setSession } from '@/shared/auth/session';
import { mockApi, ok, renderPage } from '@/test/render';
import { desktopScreen } from '@/test/screen';
import { ADMIN_CLAIMS, signIn } from '@/test/tokens';
import type { ContactFormField } from './api';
import { ContactsPage } from './ContactsPage';
import { FieldsAndTagsPage } from './FieldsAndTagsPage';

const BASE = '/api/v1/audience';
const MANAGER = {
  ...ADMIN_CLAIMS,
  perms: [
    'audience.contact.view',
    'audience.contact.create',
    'audience.field.view',
    'audience.field.update',
    'audience.tag.view',
  ],
};

function field(
  key: string,
  label: string,
  extra: Partial<ContactFormField> = {},
): ContactFormField {
  return {
    kind: 'STANDARD',
    key,
    id: null,
    label,
    type: 'TEXT',
    choices: [],
    shown: true,
    required: false,
    locked: false,
    position: 0,
    ...extra,
  };
}

const EMAIL = field('email', 'Email', { type: 'EMAIL', required: true, locked: true });
const DEFAULT_FORM = [
  EMAIL,
  field('firstName', 'First name', { required: true }),
  field('phone', 'Phone'),
  field('company', 'Company'),
  field('jobTitle', 'Job title'),
];

beforeEach(() => {
  desktopScreen();
  localStorage.clear();
});
afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
  setSession(null);
});

describe('contact form settings', () => {
  it('hides, requires and moves fields, then saves the whole form', async () => {
    signIn(MANAGER);
    const requests = mockApi({
      [`GET ${BASE}/fields`]: () => ok([]),
      [`GET ${BASE}/fields/form`]: () => ok(DEFAULT_FORM),
      [`PUT ${BASE}/fields/form`]: () => ok(DEFAULT_FORM),
      [`POST ${BASE}/fields/form/reset`]: () => ok(DEFAULT_FORM),
    });
    renderPage(<FieldsAndTagsPage />, '/contacts/fields');

    expect(await screen.findByText('Job title')).toBeInTheDocument();
    expect(screen.getByRole('switch', { name: 'Show Email' })).toBeDisabled();
    const save = screen.getByRole('button', { name: 'Save form' });
    expect(save).toBeDisabled();

    fireEvent.click(screen.getByRole('switch', { name: 'Company required' }));
    fireEvent.click(screen.getByRole('switch', { name: 'Show Phone' }));
    expect(screen.getByRole('switch', { name: 'Phone required' })).toBeDisabled();
    // moved by dragging its row onto another: Job title takes Company's place
    const row = (label: string) => screen.getByText(label).closest('tr') as HTMLElement;
    fireEvent.dragStart(row('Job title'), {
      dataTransfer: { setData: vi.fn(), effectAllowed: '' },
    });
    fireEvent.dragOver(row('Company'), { dataTransfer: { dropEffect: '' } });
    fireEvent.drop(row('Company'), { dataTransfer: {} });
    // or with the keyboard on its handle; nothing goes above the email
    fireEvent.keyDown(screen.getByRole('button', { name: 'Move First name' }), { key: 'ArrowUp' });
    expect(screen.queryByRole('button', { name: 'Move Email' })).not.toBeInTheDocument();
    fireEvent.keyDown(screen.getByRole('button', { name: 'Move Phone' }), { key: 'ArrowDown' });
    fireEvent.keyDown(screen.getByRole('button', { name: 'Move Phone' }), { key: 'ArrowUp' });
    // what each switch means
    expect(screen.getAllByLabelText('About Shown on form').length).toBeGreaterThan(0);
    expect(screen.getAllByLabelText('About Required').length).toBeGreaterThan(0);
    fireEvent.click(save);

    await waitFor(() => expect(requests.some((r) => r.method === 'PUT')).toBe(true));
    expect(requests.find((r) => r.method === 'PUT')?.body).toEqual({
      fields: [
        { kind: 'STANDARD', key: 'firstName', shown: true, required: true },
        { kind: 'STANDARD', key: 'phone', shown: false, required: false },
        { kind: 'STANDARD', key: 'jobTitle', shown: true, required: false },
        { kind: 'STANDARD', key: 'company', shown: true, required: true },
      ],
    });

    fireEvent.click(screen.getByRole('button', { name: /Reset to defaults/ }));
    fireEvent.click(await screen.findByRole('button', { name: 'Reset' }));
    await waitFor(() =>
      expect(requests.some((r) => r.method === 'POST' && r.url.pathname.endsWith('/reset'))).toBe(
        true,
      ),
    );
  });
});

describe('the add contact form', () => {
  it('shows the configured fields in order and asks for the required ones', async () => {
    signIn(MANAGER);
    mockApi({
      [`GET ${BASE}/fields`]: () => ok([]),
      [`GET ${BASE}/fields/form`]: () =>
        ok([
          EMAIL,
          field('company', 'Company', { required: true }),
          field('firstName', 'First name', { required: true }),
          field('phone', 'Phone', { shown: false }),
          field('jobTitle', 'Job title'),
        ]),
      [`GET ${BASE}/tags`]: () => ok([]),
      [`GET ${BASE}/contacts`]: () =>
        ok([], { page: 0, size: 20, totalElements: 0, totalPages: 0 }),
      [`GET ${BASE}/contacts/filters`]: () =>
        ok({ statuses: [], countries: [], owners: [], tags: [] }),
      'GET /api/v1/platform/settings/options': () =>
        ok({
          languages: [],
          dateFormats: [],
          timeFormats: [],
          industries: [],
          countries: [],
          timeZones: ['UTC'],
        }),
    });
    renderPage(<ContactsPage />, '/contacts');

    const add = await screen.findByRole('button', { name: /Add contact/ });
    await waitFor(() => expect(add).toBeEnabled());
    fireEvent.click(add);
    const dialog = await screen.findByRole('dialog');
    const company = await within(dialog).findByRole('textbox', { name: 'Company' });
    const labels = Array.from(dialog.querySelectorAll('label')).map((l) => l.textContent);
    expect(labels.indexOf('Company')).toBeLessThan(labels.indexOf('First name'));
    expect(within(dialog).queryByRole('textbox', { name: 'Phone' })).toBeNull();
    expect(within(dialog).getByRole('textbox', { name: 'Job title' })).toBeInTheDocument();

    fireEvent.change(within(dialog).getByRole('textbox', { name: 'Email' }), {
      target: { value: 'ana@example.com' },
    });
    fireEvent.click(within(dialog).getByRole('button', { name: 'Add contact' }));
    expect(await within(dialog).findByText('Enter company.')).toBeInTheDocument();
    expect(within(dialog).getByText('Enter first name.')).toBeInTheDocument();
    expect(company).toBeInTheDocument();
  });
});
