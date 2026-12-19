import { Button, Flex, Spin, Typography } from 'antd';
import { lazy, Suspense, type ReactNode } from 'react';
import {
  createBrowserRouter,
  RouterProvider,
  useRouteError,
  type RouteObject,
} from 'react-router-dom';
import { ROUTER_FUTURE } from '@/app/routerFuture';
import { AuthCallbackPage } from '@/pages/AuthCallbackPage';
import { HomePage } from '@/pages/HomePage';
import { PreferencesGate } from '@/features/settings/PreferencesGate';
import { NotFoundPage } from '@/pages/NotFoundPage';
import { PlannedPage } from '@/pages/PlannedPage';
import { RequireAuth } from '@/shared/auth/RequireAuth';
import { RequirePermission } from '@/shared/auth/RequirePermission';
import { FullPageMessage } from '@/shared/ui/FullPageMessage';
import { Providers } from './Providers';
import { AppShell } from './shell/AppShell';
import { NAV_ITEMS } from './shell/navigation';

const UsersPage = lazy(() =>
  import('@/features/access/UsersPage').then((m) => ({ default: m.UsersPage })),
);
const UserDetailPage = lazy(() =>
  import('@/features/access/UserDetailPage').then((m) => ({ default: m.UserDetailPage })),
);
const RolesPage = lazy(() =>
  import('@/features/access/RolesPage').then((m) => ({ default: m.RolesPage })),
);
const RoleDetailPage = lazy(() =>
  import('@/features/access/RoleDetailPage').then((m) => ({ default: m.RoleDetailPage })),
);
const PermissionsPage = lazy(() =>
  import('@/features/access/PermissionsPage').then((m) => ({ default: m.PermissionsPage })),
);
const SecurityLogPage = lazy(() =>
  import('@/features/access/SecurityLogPage').then((m) => ({ default: m.SecurityLogPage })),
);
const CampaignsPage = lazy(() =>
  import('@/features/campaigns/CampaignsPage').then((m) => ({ default: m.CampaignsPage })),
);
const NewCampaignPage = lazy(() =>
  import('@/features/campaigns/CampaignsPage').then((m) => ({ default: m.NewCampaignPage })),
);
const CampaignEditorPage = lazy(() =>
  import('@/features/campaigns/CampaignEditorPage').then((m) => ({
    default: m.CampaignEditorPage,
  })),
);
const DomainsPage = lazy(() =>
  import('@/features/delivery/DomainsPage').then((m) => ({ default: m.DomainsPage })),
);
const DomainDetailPage = lazy(() =>
  import('@/features/delivery/DomainDetailPage').then((m) => ({ default: m.DomainDetailPage })),
);
const SendersPage = lazy(() =>
  import('@/features/delivery/SendersPage').then((m) => ({ default: m.SendersPage })),
);
const EmailProvidersPage = lazy(() =>
  import('@/features/delivery/EmailProvidersPage').then((m) => ({
    default: m.EmailProvidersPage,
  })),
);
const RepliesPage = lazy(() =>
  import('@/features/replies/RepliesPage').then((m) => ({ default: m.RepliesPage })),
);
const BouncesPage = lazy(() =>
  import('@/features/delivery/BouncesPage').then((m) => ({ default: m.BouncesPage })),
);
const CompanySettingsPage = lazy(() =>
  import('@/features/settings/CompanySettingsPage').then((m) => ({
    default: m.CompanySettingsPage,
  })),
);
const AuditLogPage = lazy(() =>
  import('@/features/audit/AuditLogPage').then((m) => ({ default: m.AuditLogPage })),
);
const NotificationsPage = lazy(() =>
  import('@/features/notifications/NotificationsPage').then((m) => ({
    default: m.NotificationsPage,
  })),
);
const ContactsPage = lazy(() =>
  import('@/features/audience/ContactsPage').then((m) => ({ default: m.ContactsPage })),
);
const ContactDetailPage = lazy(() =>
  import('@/features/audience/ContactDetailPage').then((m) => ({ default: m.ContactDetailPage })),
);
const SuppressionPage = lazy(() =>
  import('@/features/audience/SuppressionPage').then((m) => ({ default: m.SuppressionPage })),
);
const RecipientCheckPage = lazy(() =>
  import('@/features/audience/RecipientCheckPage').then((m) => ({ default: m.RecipientCheckPage })),
);
const BulkActionsPage = lazy(() =>
  import('@/features/audience/BulkActionsPage').then((m) => ({ default: m.BulkActionsPage })),
);
const DeletedContactsPage = lazy(() =>
  import('@/features/audience/DeletedContactsPage').then((m) => ({
    default: m.DeletedContactsPage,
  })),
);
const FieldsAndTagsPage = lazy(() =>
  import('@/features/audience/FieldsAndTagsPage').then((m) => ({ default: m.FieldsAndTagsPage })),
);
const TemplatesPage = lazy(() =>
  import('@/features/content/TemplatesPage').then((m) => ({ default: m.TemplatesPage })),
);
const BuilderStartPage = lazy(() =>
  import('@/features/content/BuilderStartPage').then((m) => ({ default: m.BuilderStartPage })),
);
const BuilderPage = lazy(() =>
  import('@/features/content/BuilderPage').then((m) => ({ default: m.BuilderPage })),
);
const CodeEditorPage = lazy(() =>
  import('@/features/content/CodeEditorPage').then((m) => ({ default: m.CodeEditorPage })),
);
const MediaLibraryPage = lazy(() =>
  import('@/features/content/MediaLibraryPage').then((m) => ({ default: m.MediaLibraryPage })),
);
const DeletedMediaPage = lazy(() =>
  import('@/features/content/DeletedMediaPage').then((m) => ({ default: m.DeletedMediaPage })),
);
const SegmentsPage = lazy(() =>
  import('@/features/audience/SegmentsPage').then((m) => ({ default: m.SegmentsPage })),
);
const SegmentDetailPage = lazy(() =>
  import('@/features/audience/SegmentDetailPage').then((m) => ({ default: m.SegmentDetailPage })),
);
const SegmentEditorPage = lazy(() =>
  import('@/features/audience/SegmentEditorPage').then((m) => ({ default: m.SegmentEditorPage })),
);
const ListsPage = lazy(() =>
  import('@/features/audience/ListsPage').then((m) => ({ default: m.ListsPage })),
);
const ListDetailPage = lazy(() =>
  import('@/features/audience/ListDetailPage').then((m) => ({ default: m.ListDetailPage })),
);
const DeletedListsPage = lazy(() =>
  import('@/features/audience/DeletedListsPage').then((m) => ({ default: m.DeletedListsPage })),
);
const GroupsPage = lazy(() =>
  import('@/features/audience/GroupsPage').then((m) => ({ default: m.GroupsPage })),
);
const ImportsPage = lazy(() =>
  import('@/features/audience/ImportsPage').then((m) => ({ default: m.ImportsPage })),
);
const ImportPage = lazy(() =>
  import('@/features/audience/ImportPage').then((m) => ({ default: m.ImportPage })),
);
const GroupDetailPage = lazy(() =>
  import('@/features/audience/GroupDetailPage').then((m) => ({ default: m.GroupDetailPage })),
);
const DeletedGroupsPage = lazy(() =>
  import('@/features/audience/DeletedGroupsPage').then((m) => ({ default: m.DeletedGroupsPage })),
);
const CampaignReportsPage = lazy(() =>
  import('@/features/reports/CampaignReportsPage').then((m) => ({
    default: m.CampaignReportsPage,
  })),
);
const CampaignRecipientsPage = lazy(() =>
  import('@/features/reports/CampaignRecipientsPage').then((m) => ({
    default: m.CampaignRecipientsPage,
  })),
);
const ContactReportsPage = lazy(() =>
  import('@/features/reports/ContactReportsPage').then((m) => ({ default: m.ContactReportsPage })),
);
const ProfilePage = lazy(() =>
  import('@/features/me/ProfilePage').then((m) => ({ default: m.ProfilePage })),
);

/** A page behind its permissions, loaded lazily. Feature pages use this as they are built. */
function guarded(page: ReactNode, anyOf: string[] = []) {
  const loaded = <Suspense fallback={<PageLoading />}>{page}</Suspense>;
  return anyOf.length ? <RequirePermission anyOf={anyOf}>{loaded}</RequirePermission> : loaded;
}

function PageLoading() {
  return (
    <Flex justify="center" style={{ padding: 64 }}>
      <Spin size="large" aria-label="Loading page" />
    </Flex>
  );
}

function RouteError() {
  const error = useRouteError();
  console.error(error);
  return (
    <FullPageMessage title="Something went wrong">
      <Typography.Paragraph type="secondary">
        This page failed to load. Reload to try again.
      </Typography.Paragraph>
      <Button type="primary" onClick={() => window.location.reload()}>
        Reload
      </Button>
    </FullPageMessage>
  );
}

/** Feature pages built so far (F-02 accounts and sign-in, F-03 access control, F-04 settings, F-05 audit log, F-06 notifications, Audience parts 1 to 4). */
const BUILT: RouteObject[] = [
  { path: 'team/users', element: guarded(<UsersPage />, ['access.user.view']) },
  { path: 'team/users/:id', element: guarded(<UserDetailPage />, ['access.user.view']) },
  { path: 'team/roles', element: guarded(<RolesPage />, ['access.role.view']) },
  { path: 'team/roles/new', element: guarded(<RoleDetailPage />, ['access.role.create']) },
  { path: 'team/roles/:id', element: guarded(<RoleDetailPage />, ['access.role.view']) },
  { path: 'team/permissions', element: guarded(<PermissionsPage />, ['access.permission.view']) },
  {
    path: 'team/security',
    element: guarded(<SecurityLogPage />, ['audit.sign_in.view', 'audit.access.view']),
  },
  { path: 'settings', element: guarded(<CompanySettingsPage />, ['settings.company.view']) },
  { path: 'audit', element: guarded(<AuditLogPage />, ['audit.log.view']) },
  { path: 'notifications', element: guarded(<NotificationsPage />) },
  { path: 'contacts', element: guarded(<ContactsPage />, ['audience.contact.view']) },
  {
    path: 'contacts/recipients',
    element: guarded(<RecipientCheckPage />, ['audience.contact.view']),
  },
  {
    path: 'contacts/bulk',
    element: guarded(<BulkActionsPage />, ['audience.contact.bulk_update']),
  },
  {
    path: 'contacts/deleted',
    element: guarded(<DeletedContactsPage />, ['audience.contact.delete']),
  },
  {
    path: 'contacts/fields',
    element: guarded(<FieldsAndTagsPage />, ['audience.field.view', 'audience.tag.view']),
  },
  {
    path: 'contacts/imports',
    element: guarded(<ImportsPage />, ['audience.contact.import', 'audience.contact.export']),
  },
  {
    path: 'contacts/imports/:id',
    element: guarded(<ImportPage />, ['audience.contact.import']),
  },
  { path: 'contacts/:id', element: guarded(<ContactDetailPage />, ['audience.contact.view']) },
  { path: 'lists', element: guarded(<ListsPage />, ['audience.list.view']) },
  { path: 'lists/deleted', element: guarded(<DeletedListsPage />, ['audience.list.delete']) },
  { path: 'lists/:id', element: guarded(<ListDetailPage />, ['audience.list.view']) },
  { path: 'groups', element: guarded(<GroupsPage />, ['audience.group.view']) },
  { path: 'groups/deleted', element: guarded(<DeletedGroupsPage />, ['audience.group.delete']) },
  { path: 'groups/:id', element: guarded(<GroupDetailPage />, ['audience.group.view']) },
  { path: 'templates', element: guarded(<TemplatesPage />, ['design.template.view']) },
  { path: 'builder', element: guarded(<BuilderStartPage />, ['design.template.create']) },
  { path: 'media', element: guarded(<MediaLibraryPage />, ['design.media.view']) },
  { path: 'media/deleted', element: guarded(<DeletedMediaPage />, ['design.media.delete']) },
  { path: 'segments', element: guarded(<SegmentsPage />, ['audience.segment.view']) },
  { path: 'segments/new', element: guarded(<SegmentEditorPage />, ['audience.segment.create']) },
  { path: 'segments/:id', element: guarded(<SegmentDetailPage />, ['audience.segment.view']) },
  {
    path: 'segments/:id/edit',
    element: guarded(<SegmentEditorPage />, ['audience.segment.update']),
  },
  { path: 'campaigns', element: guarded(<CampaignsPage />, ['campaign.campaign.view']) },
  {
    path: 'campaigns/drafts',
    element: guarded(<CampaignsPage drafts />, ['campaign.campaign.view']),
  },
  {
    path: 'campaigns/scheduled',
    element: guarded(<CampaignsPage scheduled />, ['campaign.campaign.view']),
  },
  { path: 'campaigns/new', element: guarded(<NewCampaignPage />, ['campaign.campaign.create']) },
  { path: 'campaigns/:id', element: guarded(<CampaignEditorPage />, ['campaign.campaign.view']) },
  { path: 'replies', element: guarded(<RepliesPage />, ['campaign.reply.view']) },
  {
    path: 'deliverability/domains',
    element: guarded(<DomainsPage />, ['deliverability.domain.view']),
  },
  {
    path: 'deliverability/domains/:id',
    element: guarded(<DomainDetailPage />, ['deliverability.domain.view']),
  },
  {
    path: 'deliverability/senders',
    element: guarded(<SendersPage />, ['deliverability.sender.view']),
  },
  {
    path: 'deliverability/providers',
    element: guarded(<EmailProvidersPage />, ['deliverability.provider.view']),
  },
  {
    path: 'reports/campaigns',
    element: guarded(<CampaignReportsPage />, ['analytics.report.view']),
  },
  {
    path: 'reports/campaigns/:campaignId',
    element: guarded(<CampaignRecipientsPage />, ['analytics.report.view']),
  },
  {
    path: 'reports/contacts',
    element: guarded(<ContactReportsPage />, ['analytics.report.view']),
  },
  {
    path: 'deliverability/bounces',
    element: guarded(<BouncesPage />, ['deliverability.domain.view']),
  },
  {
    path: 'deliverability/suppression',
    element: guarded(<SuppressionPage />, ['deliverability.suppression.view']),
  },
  { path: 'profile', element: guarded(<ProfilePage />) },
];
const BUILT_PATHS = new Set(BUILT.map((r) => `/${r.path}`));

/** Menu pages not built yet: a placeholder naming the step that delivers them. */
const PLANNED: RouteObject[] = NAV_ITEMS.filter(
  (item) => item.to !== '/' && !BUILT_PATHS.has(item.to),
).map((item) => ({
  path: item.to.slice(1),
  element: guarded(<PlannedPage title={item.label} step={item.step} />, item.anyPermission),
}));

/** The editors take the whole window, without the menu. */
function fullScreen(page: ReactNode, anyOf: string[]) {
  return (
    <RequireAuth>
      <PreferencesGate>{guarded(page, anyOf)}</PreferencesGate>
    </RequireAuth>
  );
}

const routes: RouteObject[] = [
  { path: '/auth/callback', element: <AuthCallbackPage />, errorElement: <RouteError /> },
  {
    path: '/builder/:id',
    element: fullScreen(<BuilderPage />, ['design.template.update']),
    errorElement: <RouteError />,
  },
  {
    path: '/builder/:id/code',
    element: fullScreen(<CodeEditorPage />, ['design.template.update']),
    errorElement: <RouteError />,
  },
  {
    path: '/',
    element: (
      <RequireAuth>
        <PreferencesGate>
          <AppShell />
        </PreferencesGate>
      </RequireAuth>
    ),
    errorElement: <RouteError />,
    children: [
      { index: true, element: <HomePage /> },
      ...BUILT,
      ...PLANNED,
      { path: '*', element: <NotFoundPage /> },
    ],
  },
];

const router = createBrowserRouter(routes, { future: ROUTER_FUTURE });

export function App() {
  return (
    <Providers>
      <RouterProvider router={router} future={{ v7_startTransition: true }} />
    </Providers>
  );
}
