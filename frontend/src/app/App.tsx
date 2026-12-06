import { lazy, Suspense } from 'react';
import { Spin } from 'antd';
import { createBrowserRouter, Navigate, RouterProvider } from 'react-router-dom';
import { CallbackPage } from '@/auth/CallbackPage';
import { CALLBACK_PATH, PLATFORM_CALLBACK_PATH, PLATFORM_ROOT } from '@/auth/oidc';
import { RequireAuth } from '@/auth/RequireAuth';
import { NotFoundPage } from '@/pages/NotFoundPage';
import { PlatformShell } from './shell/PlatformShell';
import { TenantShell } from './shell/TenantShell';

const SystemStatusPage = lazy(() =>
  import('@/features/system-status/SystemStatusPage').then((m) => ({ default: m.SystemStatusPage })),
);
const AccountPage = lazy(() => import('@/features/account/AccountPage').then((m) => ({ default: m.AccountPage })));
const OrganizationPage = lazy(() =>
  import('@/features/organization/OrganizationPage').then((m) => ({ default: m.OrganizationPage })),
);
const WorkspacesPage = lazy(() =>
  import('@/features/workspaces/WorkspacesPage').then((m) => ({ default: m.WorkspacesPage })),
);
const TeamPage = lazy(() => import('@/features/team/TeamPage').then((m) => ({ default: m.TeamPage })));
const SubscriptionPage = lazy(() =>
  import('@/features/billing/SubscriptionPage').then((m) => ({ default: m.SubscriptionPage })),
);

const AuditLogPage = lazy(() => import('@/features/audit/AuditLogPage').then((m) => ({ default: m.AuditLogPage })));
const PlatformAuditPage = lazy(() =>
  import('@/features/platform/PlatformAuditPage').then((m) => ({ default: m.PlatformAuditPage })),
);

const TenantsPage = lazy(() => import('@/features/platform/TenantsPage').then((m) => ({ default: m.TenantsPage })));
const TenantDetailPage = lazy(() =>
  import('@/features/platform/TenantDetailPage').then((m) => ({ default: m.TenantDetailPage })),
);
const PlansPage = lazy(() => import('@/features/platform/PlansPage').then((m) => ({ default: m.PlansPage })));
const PlatformUsersPage = lazy(() =>
  import('@/features/platform/PlatformUsersPage').then((m) => ({ default: m.PlatformUsersPage })),
);
const PlatformSettingsPage = lazy(() =>
  import('@/features/platform/PlatformSettingsPage').then((m) => ({ default: m.PlatformSettingsPage })),
);

const page = (node: React.ReactNode) => <Suspense fallback={<Spin />}>{node}</Suspense>;

/**
 * Router. The tenant shell needs a signed-in user; the OIDC callbacks do not. The platform console
 * lives under /platform and signs in with its own client (mailpilot-admin, D-11).
 */
export const router = createBrowserRouter([
  { path: CALLBACK_PATH, element: <CallbackPage /> },
  { path: PLATFORM_CALLBACK_PATH, element: <CallbackPage /> },
  {
    path: PLATFORM_ROOT,
    element: (
      <RequireAuth>
        <PlatformShell />
      </RequireAuth>
    ),
    children: [
      { index: true, element: <Navigate to="tenants" replace /> },
      { path: 'tenants', element: page(<TenantsPage />) },
      { path: 'tenants/:id', element: page(<TenantDetailPage />) },
      { path: 'plans', element: page(<PlansPage />) },
      { path: 'users', element: page(<PlatformUsersPage />) },
      { path: 'settings', element: page(<PlatformSettingsPage />) },
      { path: 'audit', element: page(<PlatformAuditPage />) },
      { path: '*', element: <NotFoundPage /> },
    ],
  },
  {
    path: '/',
    element: (
      <RequireAuth>
        <TenantShell />
      </RequireAuth>
    ),
    children: [
      { index: true, element: <Navigate to="/system-status" replace /> },
      { path: 'system-status', element: page(<SystemStatusPage />) },
      { path: 'account', element: page(<AccountPage />) },
      { path: 'settings', element: page(<OrganizationPage />) },
      { path: 'workspaces', element: page(<WorkspacesPage />) },
      { path: 'billing', element: page(<SubscriptionPage />) },
      { path: 'team', element: page(<TeamPage />) },
      { path: 'audit-log', element: page(<AuditLogPage />) },
      { path: '*', element: <NotFoundPage /> },
    ],
  },
]);

export function App() {
  return <RouterProvider router={router} />;
}
