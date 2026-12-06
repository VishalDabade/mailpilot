import { describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { App as AntApp } from 'antd';
import { AuthContext, permits, type AuthState, type SignedInUser } from '@/auth/AuthContext';
import { CompanySettingsCard } from './CompanySettingsCard';

const settings = {
  timeZone: 'Asia/Kolkata',
  locale: 'en-IN',
  currency: 'INR',
  dateFormat: 'DD/MM/YYYY',
  defaultSenderName: 'Acme News',
  defaultSenderEmail: 'news@acme.example',
  defaultReplyTo: null,
  footerText: null,
  postalAddress: '1 MG Road, Pune',
  complianceEmail: null,
  brandColor: '#1F6FEB',
  updatedAt: null,
  version: 3,
};

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });
}

function renderAs(perms: string[], fetchMock = vi.spyOn(globalThis, 'fetch').mockResolvedValue(json({ data: settings }))) {
  const user: SignedInUser = { id: 'u', name: 'U', roles: [], permissions: perms, permissionScopes: [], workspaceIds: [] };
  const auth: AuthState = {
    status: 'signedIn',
    user,
    signIn: vi.fn(),
    signOut: vi.fn(),
    selectWorkspace: vi.fn(),
    hasPermission: (p) => permits(user, p),
  };
  render(
    <AntApp>
      <AuthContext.Provider value={auth}>
        <CompanySettingsCard />
      </AuthContext.Provider>
    </AntApp>,
  );
  return fetchMock;
}

describe('CompanySettingsCard', () => {
  it('is read-only without settings.manage', async () => {
    renderAs(['settings.view']);
    expect(await screen.findByDisplayValue('news@acme.example')).toBeDisabled();
    expect(screen.queryByRole('button', { name: 'Save' })).not.toBeInTheDocument();
    expect(screen.getByText('You can view these settings but not change them.')).toBeInTheDocument();
  });

  it('shows server field errors next to the field', async () => {
    const fetchMock = vi
      .spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(json({ data: settings }))
      .mockResolvedValueOnce(
        json(
          {
            error: {
              code: 'VALIDATION_FAILED',
              message: 'Check the highlighted fields.',
              details: [{ field: 'currency', message: 'Enter a 3-letter currency code, such as INR.' }],
            },
          },
          400,
        ),
      );
    renderAs(['settings.view', 'settings.manage'], fetchMock);
    await screen.findByDisplayValue('news@acme.example');
    fireEvent.click(screen.getByRole('button', { name: 'Save' }));
    expect(await screen.findByText('Enter a 3-letter currency code, such as INR.')).toBeInTheDocument();
    await waitFor(() => expect(fetchMock).toHaveBeenCalledTimes(2));
    const sent = JSON.parse(String(fetchMock.mock.calls[1]?.[1]?.body)) as { version: number; postalAddress: string };
    expect(sent.version).toBe(3);
    expect(sent.postalAddress).toBe('1 MG Road, Pune');
  });
});
