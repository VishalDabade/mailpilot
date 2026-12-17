import { cleanup, fireEvent, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { RenameDialog } from '@/features/me/RenameDialog';
import { setSession } from '@/shared/auth/session';
import { formatDateTime, setDisplayPreferences } from '@/shared/ui/format';
import { fail, mockApi, ok, renderPage } from '@/test/render';
import { desktopScreen } from '@/test/screen';
import { ADMIN_CLAIMS, signIn } from '@/test/tokens';
import type { Company, CompanyEmail, Preferences, SettingsOptions } from './api';
import { CompanySettingsPage } from './CompanySettingsPage';
import { PreferencesCard } from './PreferencesCard';
import { PreferencesGate } from './PreferencesGate';

const OPTIONS: SettingsOptions = {
  languages: [
    { value: 'en-IN', label: 'English (India)' },
    { value: 'en-US', label: 'English (United States)' },
  ],
  dateFormats: [
    { value: 'DD_MM_YYYY', label: '31-12-2026' },
    { value: 'YYYY_MM_DD', label: '2026-12-31' },
  ],
  timeFormats: [
    { value: 'H12', label: '1:30 PM' },
    { value: 'H24', label: '13:30' },
  ],
  industries: [{ value: 'EDUCATION', label: 'Education' }],
  countries: [
    { value: 'IN', label: 'India' },
    { value: 'US', label: 'United States' },
  ],
  timeZones: ['Asia/Kolkata', 'Europe/London', 'UTC'],
};

const COMPANY: Company = {
  name: 'Acme Learning',
  website: 'https://acme.example',
  industry: 'EDUCATION',
  address: {
    line1: '1 MG Road',
    line2: null,
    city: 'Pune',
    region: 'Maharashtra',
    postalCode: '411001',
    country: 'IN',
  },
  display: {
    timeZone: 'Asia/Kolkata',
    language: 'en-IN',
    dateFormat: 'DD_MM_YYYY',
    timeFormat: 'H12',
  },
  hasLogo: false,
  updatedAt: '2026-12-14T08:00:00Z',
  updatedBy: ADMIN_CLAIMS.sub,
  version: 3,
};

const PREFS: Preferences = {
  own: { timeZone: null, language: null, dateFormat: 'YYYY_MM_DD', timeFormat: null },
  company: COMPANY.display,
  effective: { ...COMPANY.display, dateFormat: 'YYYY_MM_DD' },
  companyName: COMPANY.name,
  version: 2,
};

const CAN_EDIT = {
  ...ADMIN_CLAIMS,
  perms: ['settings.company.view', 'settings.company.update'],
};

/** Formats while rendering, as pages do. */
function Shown() {
  return <p>{formatDateTime('2026-12-31T13:30:00Z')}</p>;
}

async function pick(label: string, option: string) {
  fireEvent.mouseDown(await screen.findByRole('combobox', { name: label }));
  fireEvent.click(
    await waitFor(() => {
      const el = document.querySelector<HTMLElement>(`.ant-select-item-option[title="${option}"]`);
      if (!el) throw new Error(`option ${option} not shown`);
      return el;
    }),
  );
}

beforeEach(() => {
  desktopScreen();
});
afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
  setSession(null);
  setDisplayPreferences(null);
});

const EMAIL: CompanyEmail = {
  enabled: false,
  fromEmail: 'hr@acme.example',
  fromName: 'Acme HR',
  replyTo: null,
  host: 'smtp.acme.example',
  port: 587,
  security: 'STARTTLS',
  username: 'hr@acme.example',
  hasPassword: true,
  lastTestAt: null,
  lastTestOk: null,
  lastTestMessage: null,
  version: 2,
};

describe('company email configuration', () => {
  it('saves the settings, keeping the saved password when left empty', async () => {
    signIn(CAN_EDIT);
    const requests = mockApi({
      'GET /api/v1/platform/company': () => ok(COMPANY),
      'GET /api/v1/platform/settings/options': () => ok(OPTIONS),
      'GET /api/v1/platform/company/email': () => ok(EMAIL),
      'PUT /api/v1/platform/company/email': () => ok({ ...EMAIL, enabled: true, version: 3 }),
    });
    renderPage(<CompanySettingsPage />, '/settings');

    expect(await screen.findByLabelText('From address')).toHaveValue('hr@acme.example');
    expect(screen.getByText('Saved. Leave empty to keep it.')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('switch', { name: 'Use these settings for company emails' }));
    const save = screen.getByRole('button', { name: /Save email settings/ });
    await waitFor(() => expect(save).toBeEnabled());
    fireEvent.click(save);

    expect(
      await screen.findByText(
        'Email settings saved. Invitations now come from your company address.',
      ),
    ).toBeInTheDocument();
    expect(requests.find((r) => r.method === 'PUT')?.body).toEqual({
      version: 2,
      enabled: true,
      fromEmail: 'hr@acme.example',
      fromName: 'Acme HR',
      replyTo: null,
      host: 'smtp.acme.example',
      port: 587,
      security: 'STARTTLS',
      username: 'hr@acme.example',
      password: '',
      clearPassword: false,
    });
  });

  it('asks for the server when switched on without one', async () => {
    signIn(CAN_EDIT);
    const requests = mockApi({
      'GET /api/v1/platform/company': () => ok(COMPANY),
      'GET /api/v1/platform/settings/options': () => ok(OPTIONS),
      'GET /api/v1/platform/company/email': () => ok({ ...EMAIL, host: null }),
    });
    renderPage(<CompanySettingsPage />, '/settings');

    fireEvent.click(
      await screen.findByRole('switch', { name: 'Use these settings for company emails' }),
    );
    const save = screen.getByRole('button', { name: /Save email settings/ });
    await waitFor(() => expect(save).toBeEnabled());
    fireEvent.click(save);

    expect(await screen.findByText('Enter the SMTP server.')).toBeInTheDocument();
    expect(requests.some((r) => r.method === 'PUT')).toBe(false);
  });

  it('sends a test email and shows the result', async () => {
    signIn(CAN_EDIT);
    mockApi({
      'GET /api/v1/platform/company': () => ok(COMPANY),
      'GET /api/v1/platform/settings/options': () => ok(OPTIONS),
      'GET /api/v1/platform/company/email': () => ok(EMAIL),
      'POST /api/v1/platform/company/email/test': () =>
        ok({
          ...EMAIL,
          lastTestAt: '2026-12-16T08:00:00Z',
          lastTestOk: false,
          lastTestMessage: 'The mail server refused the user name or password',
        }),
    });
    renderPage(<CompanySettingsPage />, '/settings');

    fireEvent.click(await screen.findByRole('button', { name: /Send test email/ }));

    expect(
      await screen.findByText('The mail server refused the user name or password'),
    ).toBeInTheDocument();
    expect(screen.getByText(/failed$/)).toBeInTheDocument();
  });
});

describe('company settings', () => {
  it('saves the changed settings with their version, emptied fields as null', async () => {
    signIn(CAN_EDIT);
    const requests = mockApi({
      'GET /api/v1/platform/company': () => ok(COMPANY),
      'GET /api/v1/platform/settings/options': () => ok(OPTIONS),
      'PUT /api/v1/platform/company': () => ok({ ...COMPANY, name: 'Acme Schools', version: 4 }),
    });
    renderPage(<CompanySettingsPage />, '/settings');

    const name = await screen.findByLabelText('Company name');
    expect(name).toHaveValue('Acme Learning');
    const save = screen.getByRole('button', { name: /Save changes/ });
    expect(save).toBeDisabled();

    fireEvent.change(name, { target: { value: '  Acme Schools ' } });
    fireEvent.change(screen.getByLabelText('Postal code'), { target: { value: '' } });
    await pick('Time format', '13:30');
    await waitFor(() => expect(save).toBeEnabled());
    fireEvent.click(save);

    expect(await screen.findByText('Company settings saved.')).toBeInTheDocument();
    expect(requests.find((r) => r.method === 'PUT')?.body).toEqual({
      version: 3,
      name: 'Acme Schools',
      website: 'https://acme.example',
      industry: 'EDUCATION',
      address: { ...COMPANY.address, postalCode: null },
      display: { ...COMPANY.display, timeFormat: 'H24' },
    });
    await waitFor(() => expect(save).toBeDisabled());
  });

  it('shows the settings read-only without the update permission', async () => {
    signIn({ ...ADMIN_CLAIMS, perms: ['settings.company.view'] });
    mockApi({
      'GET /api/v1/platform/company': () => ok(COMPANY),
      'GET /api/v1/platform/settings/options': () => ok(OPTIONS),
    });
    renderPage(<CompanySettingsPage />, '/settings');

    expect(await screen.findByLabelText('Company name')).toBeDisabled();
    expect(screen.getByText(/Changing them needs the Update company settings/)).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /Save changes/ })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /Upload logo/ })).not.toBeInTheDocument();
  });

  it('puts the server’s field errors on the fields, and explains a conflict', async () => {
    signIn(CAN_EDIT);
    let attempt = 0;
    mockApi({
      'GET /api/v1/platform/company': () => ok(COMPANY),
      'GET /api/v1/platform/settings/options': () => ok(OPTIONS),
      'PUT /api/v1/platform/company': () =>
        ++attempt === 1
          ? fail(400, 'VALIDATION_FAILED', 'Check the fields', [
              { field: 'website', code: 'INVALID_VALUE', message: 'Enter a web address.' },
            ])
          : fail(409, 'VERSION_CONFLICT', 'Changed elsewhere'),
    });
    renderPage(<CompanySettingsPage />, '/settings');

    fireEvent.change(await screen.findByLabelText('Website'), { target: { value: 'not a site' } });
    const save = screen.getByRole('button', { name: /Save changes/ });
    await waitFor(() => expect(save).toBeEnabled());
    fireEvent.click(save);
    expect(await screen.findByText('Enter a web address.')).toBeInTheDocument();

    fireEvent.click(save);
    expect(await screen.findByText(/Someone else changed these settings/)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Reload' })).toBeInTheDocument();
  });

  it('checks a logo before sending it, uploads it as a file and shows it', async () => {
    signIn(CAN_EDIT);
    const createObjectURL = vi.fn(() => 'blob:logo');
    Object.assign(URL, { createObjectURL, revokeObjectURL: vi.fn() });
    const requests = mockApi({
      'GET /api/v1/platform/company': () => ok(COMPANY),
      'GET /api/v1/platform/settings/options': () => ok(OPTIONS),
      'PUT /api/v1/platform/company/logo': () => ok({ ...COMPANY, hasLogo: true, version: 4 }),
      'GET /api/v1/platform/company/logo': () => ({
        body: new Blob(['png'], { type: 'image/png' }),
      }),
    });
    const { container } = renderPage(<CompanySettingsPage />, '/settings');
    expect(await screen.findByText('No logo yet')).toBeInTheDocument();
    // The upload control replaces its file input after each choice: look it up every time.
    const input = () => {
      const el = container.querySelector<HTMLInputElement>('input[type="file"]');
      if (!el) throw new Error('no file input');
      return el;
    };

    const svg = new File(['<svg/>'], 'logo.svg', { type: 'image/svg+xml' });
    fireEvent.change(input(), { target: { files: [svg] } });
    expect(await screen.findByText('Choose a PNG, JPEG or WebP image.')).toBeInTheDocument();
    const big = new File([new Uint8Array(1024 * 1024 + 1)], 'big.png', { type: 'image/png' });
    fireEvent.change(input(), { target: { files: [big] } });
    expect(await screen.findByText('The logo can be at most 1 MB.')).toBeInTheDocument();
    expect(requests.some((r) => r.method === 'PUT')).toBe(false);

    const png = new File(['png'], 'logo.png', { type: 'image/png' });
    fireEvent.change(input(), { target: { files: [png] } });
    expect(await screen.findByRole('img', { name: 'Acme Learning logo' })).toHaveAttribute(
      'src',
      'blob:logo',
    );
    const upload = requests.find((r) => r.method === 'PUT');
    expect((upload?.body as FormData).get('file')).toBeInstanceOf(File);
    expect(
      requests
        .find((r) => r.url.pathname.endsWith('/logo') && r.method === 'GET')
        ?.url.searchParams.get('v'),
    ).toBe('4');
    expect(screen.getByRole('button', { name: /Replace logo/ })).toBeInTheDocument();
  });
});

describe('personal preferences', () => {
  it('offers the company default for each choice and saves empty choices as null', async () => {
    signIn();
    const requests = mockApi({
      'GET /api/v1/platform/me/preferences': () => ok(PREFS),
      'GET /api/v1/platform/settings/options': () => ok(OPTIONS),
      'PUT /api/v1/platform/me/preferences': () =>
        ok({ ...PREFS, own: { ...PREFS.own, dateFormat: null }, version: 3 }),
    });
    renderPage(<PreferencesCard />, '/profile');

    await pick('Date format', 'Company default (31-12-2026)');
    fireEvent.click(screen.getByRole('button', { name: 'Save preferences' }));

    expect(await screen.findByText('Preferences saved.')).toBeInTheDocument();
    expect(requests.find((r) => r.method === 'PUT')?.body).toEqual({
      version: 2,
      timeZone: null,
      language: null,
      dateFormat: null,
      timeFormat: null,
    });
  });

  it('applies the effective formats to the whole app, and falls back to the browser’s', async () => {
    signIn();
    mockApi({ 'GET /api/v1/platform/me/preferences': () => ok(PREFS) });
    renderPage(
      <PreferencesGate>
        <Shown />
      </PreferencesGate>,
    );
    expect(await screen.findByText('2026-12-31, 7:00 PM')).toBeInTheDocument();
    cleanup();
    vi.restoreAllMocks();

    setDisplayPreferences(null);
    mockApi({ 'GET /api/v1/platform/me/preferences': () => fail(503, 'UNAVAILABLE', 'Down') });
    renderPage(
      <PreferencesGate>
        <p>App still works</p>
      </PreferencesGate>,
    );
    expect(await screen.findByText('App still works')).toBeInTheDocument();
  });
});

describe('own name', () => {
  it('changes your own name', async () => {
    signIn();
    const requests = mockApi({ 'PUT /api/v1/identity/me': () => ok({}) });
    const onDone = vi.fn();
    renderPage(<RenameDialog name="Super Admin" onClose={() => {}} onDone={onDone} />);

    const dialog = await screen.findByRole('dialog');
    fireEvent.change(within(dialog).getByLabelText('Full name'), {
      target: { value: 'Asha Rao ' },
    });
    fireEvent.click(within(dialog).getByRole('button', { name: 'Save name' }));

    await waitFor(() => expect(onDone).toHaveBeenCalled());
    expect(requests.find((r) => r.method === 'PUT')?.body).toEqual({ name: 'Asha Rao' });
  });
});
