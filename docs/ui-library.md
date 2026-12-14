# MailPilot — UI Library Guide (Ant Design 6)

| | |
|---|---|
| Version | 1.0, 2026-12-14 |
| UI library | **Ant Design 6** (`antd` 6.7.0, `@ant-design/icons` 6.3.4), the same as HRMS |
| Reference code | `D:\new-hrms\HRMS-SaaS\frontend\src` (theme, providers, shell, shared UI, API client, list pages) |
| Rules | [`coding-standards.md`](coding-standards.md) section 12 |

This guide says **how every MailPilot screen is built**. It copies the HRMS frontend setup and adds what an email marketing app needs (builders, charts, campaign and contact statuses).

---

## 1. Packages

Same versions as HRMS (`D:\new-hrms\HRMS-SaaS\frontend\package.json`), so its code can be copied unchanged.

| Package | Version | Use |
|---|---|---|
| `react`, `react-dom` | 18.3.1 | UI framework |
| `antd` | 6.7.0 | **All components**: layout, menu, table, form, modal, drawer, tabs, cards, tags, date pickers, upload, steps, result, empty |
| `@ant-design/icons` | 6.3.4 | All icons |
| `react-router-dom` | 6.30.1 | Routing, URL state for tables |
| `dayjs` | 1.11.x | Dates (Ant Design's date library) |
| `typescript` | 5.8.x | Strict mode |
| `vite` | 6.3.x | Dev server and build |
| `vitest`, `@testing-library/react`, `jsdom` | as HRMS | Component tests |
| `eslint`, `prettier` | as HRMS | Lint and format |
| `@playwright/test` | latest | End-to-end tests |

Added for MailPilot only, because HRMS has no such screens. Each one loads only on its own page (lazy route):

| Package | Use | Where |
|---|---|---|
| `grapesjs`, `grapesjs-mjml` | Drag-and-drop email builder | Step C-02 |
| `grapesjs` (web preset) | Landing page builder | Step G-03 |
| `@xyflow/react` (React Flow) | Automation workflow builder | Step AU-01 |
| `@dnd-kit/core` | Signup form field ordering | Step G-01 |
| `echarts`, `echarts-for-react` | Charts on the dashboard and reports | Step T-03 |

**Not used:** other UI kits (MUI, shadcn, Bootstrap), CSS frameworks (Tailwind), and state or data libraries (Redux, TanStack Query). The HRMS client and `useApiQuery` cover data loading.

---

## 2. Folder layout

```
frontend/
 ├── package.json · vite.config.ts · tsconfig.json · eslint.config.js · .prettierrc
 ├── index.html · public/silent-callback.html
 └── src/
     ├── main.tsx
     ├── app/
     │    ├── App.tsx              routes (lazy-loaded per module)
     │    ├── Providers.tsx        ConfigProvider (theme + locale) · AntApp · AuthProvider · ToastProvider
     │    ├── theme.ts             mailpilotTheme(dark) + usePrefersDark()
     │    ├── global.css           only a few globals (.tabular numbers, body font)
     │    └── shell/
     │         ├── AppShell.tsx    Layout: Sider (menu) + Header (search, notifications, user) + Content
     │         └── navigation.ts   NAV_ITEMS: the module.md sidebar, filtered by permission
     ├── shared/
     │    ├── config.ts            env values (VITE_*)
     │    ├── api/                 client.ts (one API client) · useApiQuery.ts
     │    ├── auth/                PKCE sign-in, session, AuthProvider, useAuth, RequireAuth, RequirePermission
     │    ├── hooks/               useDebouncedValue · useUnsavedChangesWarning
     │    └── ui/                  PageHeader · states (ErrorState, EmptyState) · StatusBadge · ToastProvider/toast
     │                             · FullPageMessage · BrandMark · formErrors · format · csv
     ├── features/<module>/       api.ts · <Thing>ListPage.tsx · <Thing>DetailPage.tsx · <Thing>Dialog.tsx
     │                             · <module>Forms.ts (validation + query parsing) · *.test.tsx
     ├── pages/                   HomePage · SignInPage · AuthCallbackPage · NotFoundPage
     └── test/                    setup.ts · helpers (render with Providers, fake API)
```

Feature folders follow the sidebar: `dashboard`, `contacts`, `lists`, `groups`, `segments`, `campaigns`, `templates`, `builder`, `automation`, `forms`, `landing-pages`, `analytics`, `deliverability`, `integrations`, `team`, `settings`, `audit`, `notifications`, `system`.

---

## 3. Theme

Copy `D:\new-hrms\HRMS-SaaS\frontend\src\app\theme.ts` and rename `hrmsTheme` to `mailpilotTheme`. Keep the token structure; only the brand values may change.

```ts
// src/app/theme.ts
import { theme, type ThemeConfig } from 'antd';

/** MailPilot design tokens on top of Ant Design. Change the brand here only. */
const BRAND = {
  colorPrimary: '#2f5bd3',
  colorInfo: '#2f5bd3',
  colorSuccess: '#16a34a',
  colorWarning: '#d97706',
  colorError: '#dc2626',
  borderRadius: 6,
  fontFamily: "Inter, system-ui, -apple-system, 'Segoe UI', Roboto, 'Helvetica Neue', Arial, sans-serif",
};

export function mailpilotTheme(dark: boolean): ThemeConfig {
  return {
    algorithm: dark ? theme.darkAlgorithm : theme.defaultAlgorithm,
    token: {
      ...BRAND,
      motion: import.meta.env.MODE !== 'test', // jsdom never fires antd animation events
      colorBgLayout: dark ? '#0b0d12' : '#f5f6f8',
      colorBorderSecondary: dark ? '#262a33' : '#eceef1',
    },
    components: {
      Layout: { headerBg: dark ? '#141414' : '#ffffff', siderBg: dark ? '#141414' : '#ffffff', headerHeight: 60, headerPadding: '0 20px' },
      Menu: {
        itemBg: 'transparent', itemBorderRadius: 6, itemMarginInline: 8,
        groupTitleColor: dark ? '#7d8594' : '#8a93a3',
        itemSelectedBg: dark ? '#1f2d4d' : '#eaf0fd', itemSelectedColor: dark ? '#8fb0ff' : '#2f5bd3',
      },
      Table: { headerBg: dark ? '#1a2029' : '#f8fafc', headerColor: dark ? '#9aa3b2' : '#5c6575', rowHoverBg: dark ? '#1c2330' : '#f5f8ff' },
      Card: { headerFontSize: 15, headerHeight: 52 },
      Descriptions: { labelBg: dark ? '#1a2029' : '#f8fafc' },
      Tabs: { horizontalMargin: '0 0 20px 0' },
    },
  };
}
// usePrefersDark(): copy unchanged from HRMS (follows the OS light/dark setting, live).
```

Rules:
- **Colours only through tokens.** In components use `theme.useToken()` (`token.colorBorderSecondary`, `token.colorTextTertiary`, …). No hex values in feature code.
- Light and dark mode both work on every screen.
- Spacing in multiples of 4 (8, 12, 16, 20, 24).

---

## 4. Providers

Copy `D:\new-hrms\HRMS-SaaS\frontend\src\app\Providers.tsx`:

```tsx
export function Providers({ children }: { children: ReactNode }) {
  const dark = usePrefersDark();
  return (
    <ConfigProvider theme={mailpilotTheme(dark)} locale={DEFAULT_ANTD_LOCALE}>
      <AntApp>
        <AuthProvider>
          <ToastProvider>{children}</ToastProvider>
        </AuthProvider>
      </AntApp>
    </ConfigProvider>
  );
}
```

Tests render screens inside the same `Providers`, so tests and the app look the same.

---

## 5. App shell and sidebar

`AppShell` (copied from HRMS) is an antd `Layout`:
- `Sider` with the menu, collapsible, and a drawer on phones;
- `Header` with global search, notifications bell and user menu (profile, sessions, sign out);
- `Content` with the page.

The menu comes from `navigation.ts`. Each item lists the permissions that show it. **Hiding a link is a convenience, not security**: the backend checks every request.

```ts
// src/app/shell/navigation.ts (MailPilot sidebar from module.md)
export interface NavItem {
  to: string;
  label: string;
  icon: NavIcon;            // name mapped to an @ant-design/icons component in AppShell
  section: NavSection;
  anyPermission?: string[]; // shown when the user has at least one
}

export const NAV_ITEMS: NavItem[] = [
  { to: '/', label: 'Dashboard', icon: 'dashboard', section: 'Main', anyPermission: ['dashboard.overview.view'] },

  { to: '/contacts', label: 'All contacts', icon: 'contacts', section: 'Contacts', anyPermission: ['audience.contact.view'] },
  { to: '/contacts/imports', label: 'Import / export', icon: 'import', section: 'Contacts', anyPermission: ['audience.contact.import', 'audience.contact.export'] },
  { to: '/lists', label: 'Lists', icon: 'lists', section: 'Contacts', anyPermission: ['audience.list.view'] },
  { to: '/groups', label: 'Groups', icon: 'groups', section: 'Contacts', anyPermission: ['audience.group.view'] },
  { to: '/segments', label: 'Segments', icon: 'segments', section: 'Contacts', anyPermission: ['audience.segment.view'] },

  { to: '/campaigns', label: 'All campaigns', icon: 'campaigns', section: 'Campaigns', anyPermission: ['campaign.campaign.view'] },
  { to: '/campaigns/new', label: 'Create campaign', icon: 'create', section: 'Campaigns', anyPermission: ['campaign.campaign.create'] },
  { to: '/campaigns?status=SCHEDULED', label: 'Scheduled', icon: 'scheduled', section: 'Campaigns', anyPermission: ['campaign.campaign.view'] },
  { to: '/campaigns?status=DRAFT', label: 'Drafts', icon: 'drafts', section: 'Campaigns', anyPermission: ['campaign.campaign.view'] },
  { to: '/ab-tests', label: 'A/B testing', icon: 'abtest', section: 'Campaigns', anyPermission: ['campaign.abtest.view'] },

  { to: '/builder', label: 'Email builder', icon: 'builder', section: 'Email design', anyPermission: ['design.template.create'] },
  { to: '/templates', label: 'Templates', icon: 'templates', section: 'Email design', anyPermission: ['design.template.view'] },

  { to: '/automation', label: 'Workflows', icon: 'workflows', section: 'Automation', anyPermission: ['automation.workflow.view'] },
  { to: '/automation/history', label: 'Execution history', icon: 'history', section: 'Automation', anyPermission: ['automation.execution.view'] },

  { to: '/forms', label: 'Signup forms', icon: 'forms', section: 'Forms & pages', anyPermission: ['growth.form.view'] },
  { to: '/landing-pages', label: 'Landing pages', icon: 'pages', section: 'Forms & pages', anyPermission: ['growth.landing_page.view'] },

  { to: '/reports/campaigns', label: 'Campaign reports', icon: 'reports', section: 'Analytics', anyPermission: ['analytics.report.view'] },
  { to: '/reports/contacts', label: 'Contact reports', icon: 'reports', section: 'Analytics', anyPermission: ['analytics.report.view'] },
  { to: '/reports/automation', label: 'Automation reports', icon: 'reports', section: 'Analytics', anyPermission: ['analytics.report.view'] },

  { to: '/deliverability/domains', label: 'Domains', icon: 'domains', section: 'Deliverability', anyPermission: ['deliverability.domain.view'] },
  { to: '/deliverability/senders', label: 'Senders', icon: 'senders', section: 'Deliverability', anyPermission: ['deliverability.sender.view'] },
  { to: '/deliverability/suppression', label: 'Suppression', icon: 'suppression', section: 'Deliverability', anyPermission: ['deliverability.suppression.view'] },

  { to: '/integrations', label: 'Apps', icon: 'apps', section: 'Integrations', anyPermission: ['integration.app.view'] },
  { to: '/integrations/api-keys', label: 'API keys', icon: 'apiKeys', section: 'Integrations', anyPermission: ['integration.api_key.view'] },
  { to: '/integrations/webhooks', label: 'Webhooks', icon: 'webhooks', section: 'Integrations', anyPermission: ['integration.webhook.view'] },

  { to: '/team/users', label: 'Users', icon: 'users', section: 'Team & roles', anyPermission: ['access.user.view'] },
  { to: '/team/roles', label: 'Roles', icon: 'roles', section: 'Team & roles', anyPermission: ['access.role.view'] },
  { to: '/team/permissions', label: 'Permission catalog', icon: 'permissions', section: 'Team & roles', anyPermission: ['access.permission.view'] },

  { to: '/settings', label: 'Settings', icon: 'settings', section: 'Settings', anyPermission: ['settings.company.view'] },
  { to: '/audit', label: 'Audit log', icon: 'audit', section: 'Settings', anyPermission: ['audit.log.view', 'audit.sign_in.view', 'audit.access.view'] },

  { to: '/system', label: 'System admin', icon: 'system', section: 'System', anyPermission: ['system.monitoring.view', 'system.config.configure'] },
];
```

Suggested icons (`@ant-design/icons`): Dashboard `DashboardOutlined` · Contacts `TeamOutlined` · Import `CloudUploadOutlined` · Lists `UnorderedListOutlined` · Groups `AppstoreOutlined` · Segments `FilterOutlined` · Campaigns `SendOutlined` · Scheduled `ClockCircleOutlined` · Drafts `EditOutlined` · A/B `ExperimentOutlined` · Builder `LayoutOutlined` · Templates `FileTextOutlined` · Workflows `ApartmentOutlined` · History `HistoryOutlined` · Forms `FormOutlined` · Pages `GlobalOutlined` · Reports `BarChartOutlined` · Domains `SafetyCertificateOutlined` · Senders `MailOutlined` · Suppression `StopOutlined` · Apps `ApiOutlined` · API keys `KeyOutlined` · Webhooks `LinkOutlined` · Users `UserOutlined` · Roles `IdcardOutlined` · Permissions `LockOutlined` · Settings `SettingOutlined` · Audit `AuditOutlined` · System `ToolOutlined`.

---

## 6. Shared UI pieces (copy from HRMS `src/shared/ui`)

| Piece | Use | Rule |
|---|---|---|
| `PageHeader` | Breadcrumb, title, subtitle, tags and actions at the top of **every** page | Never build a page header by hand |
| `ErrorState` | API failure with "Try again" and the trace reference | Every data screen; `compact` inside cards |
| `EmptyState` | No data, with a next action (e.g. "Import contacts") | Every list |
| `StatusBadge` | Status as a tag with **icon and text** (never colour alone) | Every status column |
| `ToastProvider` / `useToast()` | Success and error messages | After every save, delete or action |
| `FullPageMessage` | Signing in, signed out, no access | Auth pages |
| `formErrors.serverFieldErrors()` | Puts backend `VALIDATION_FAILED` details on the right fields | Every form |
| `format.ts` | `formatDate`, `formatDateTime`, `humanize`, numbers | Never format dates by hand |
| `csv.ts` | Small client-side CSV for one page of data | Large exports use a background job |

### 6.1 Status colours for MailPilot

Add these to `StatusBadge` (HRMS already has ACTIVE, DRAFT, PENDING, CANCELLED, INVITED, DISABLED, INACTIVE):

| Status | Colour | Icon |
|---|---|---|
| Campaign `DRAFT` | default | `EditOutlined` |
| `SCHEDULED` | processing | `ClockCircleOutlined` |
| `PROCESSING`, `SENDING` | processing | `SyncOutlined` (spin) |
| `SENT` | success | `CheckCircleOutlined` |
| `PAUSED` | warning | `PauseCircleOutlined` |
| `CANCELLED` | default | `StopOutlined` |
| `FAILED` | error | `CloseCircleOutlined` |
| Contact `SUBSCRIBED` | success | `CheckCircleOutlined` |
| `UNSUBSCRIBED` | default | `MinusCircleOutlined` |
| `PENDING` (double opt-in) | processing | `ClockCircleOutlined` |
| `BOUNCED` | error | `ExclamationCircleOutlined` |
| `COMPLAINED` | error | `WarningOutlined` |
| `SUPPRESSED` | default | `StopOutlined` |
| Domain `VERIFIED` / `FAILED` / `PENDING` | success / error / processing | as above |
| Workflow `ACTIVE` / `PAUSED` / `STOPPED` | success / warning / default | as above |

---

## 7. Screen patterns

Every screen is one of these patterns. Copy the HRMS page named in each.

### 7.1 List page with a server-side table

Reference: `features/access/UsersPage.tsx`.

- `PageHeader` with the main action (e.g. "New campaign"), shown only with the create permission.
- A `Card` with no body padding: a toolbar (search, filters, refresh, column chooser), then the `Table`.
- **All paging, sorting, filtering and search happen on the server**, and the state lives in the URL (`useSearchParams`), so a reload or a shared link shows the same view.
- Search is debounced (`useDebouncedValue`, 350 ms) and resets to page 1.

```tsx
const PAGE_SIZES = [10, 20, 50, 100];

export function ContactsPage() {
  const { hasPermission } = useAuth();
  const [params, setParams] = useSearchParams();
  const query = readContactQuery(params);              // page, size, sort, filters, q (validated)
  const [search, setSearch] = useState(query.q ?? '');
  const debounced = useDebouncedValue(search.trim());

  const { data, meta, error, isLoading, isRefreshing, reload } = useApiQuery(
    JSON.stringify(query),
    (signal) => contactsApi.list(query, signal),
  );

  return (
    <>
      <PageHeader title="Contacts" breadcrumb={[{ label: 'Contacts' }]}
        extra={hasPermission('audience.contact.create') && <Button type="primary" icon={<PlusOutlined />}>New contact</Button>} />
      <Card styles={{ body: { padding: 0 } }}>
        {/* toolbar: Input.Search, Select filters, refresh, columns */}
        {error && !data ? (
          <ErrorState error={error} onRetry={reload} />
        ) : (
          <Table<ContactSummary>
            rowKey="id"
            columns={columns}
            dataSource={data ?? []}
            loading={isLoading || isRefreshing}
            scroll={{ x: 'max-content' }}
            rowSelection={hasPermission('audience.contact.bulk_update') ? rowSelection : undefined}
            onChange={(pagination, _filters, sorter) => update({ page: (pagination.current ?? 1) - 1, size: pagination.pageSize, sort: sortParam(sorter) }, false)}
            pagination={{
              current: (meta?.page ?? 0) + 1,
              pageSize: meta?.size ?? 20,
              total: meta?.totalElements ?? 0,
              showSizeChanger: true,
              pageSizeOptions: PAGE_SIZES,
              showQuickJumper: (meta?.totalPages ?? 0) > 5,
              showTotal: (all, [from, to]) => `${from.toLocaleString()}–${to.toLocaleString()} of ${all.toLocaleString()} contacts`,
              placement: ['bottomEnd'],
            }}
            locale={{ emptyText: isLoading ? <div style={{ height: 160 }} /> : <EmptyState title="No contacts yet." /> }}
          />
        )}
      </Card>
    </>
  );
}
```

Table rules:
- Numbered pagination, rows per page (10/20/50/100), jump to page, "x–y of N".
- `responsive: ['md']` on secondary columns, so phones show fewer columns.
- Numbers right-aligned with the `tabular` class.
- Row click opens the detail page (but not when a link or button inside the row is clicked).
- Bulk actions appear in a bar above the table when rows are selected.
- Small fixed lists (roles: up to 200) may sort and search in the browser, as HRMS `RolesPage.tsx` does. Contacts, campaigns, events and logs **never** do.

### 7.2 Detail page

Reference: HRMS user and role detail pages.

`PageHeader` with breadcrumb, `StatusBadge` in `tags`, and actions (Edit, Duplicate, Delete) in `extra`. Body uses `Tabs` (Overview, Activity, Reports…), `Descriptions` for fields, `Card` for sections. Activity uses cursor paging with "Load more".

### 7.3 Create and edit forms

Reference: HRMS `InviteUserDialog.tsx`, role edit page.

- Small forms (up to ~6 fields): `Modal` with `Form`.
- Large forms: their own page, or `Drawer` for side edits.
- Multi-step flows (create campaign, import contacts): `Steps` + one `Form` per step, with a summary step at the end.

```tsx
<Form form={form} layout="vertical" noValidate requiredMark="optional" onFinish={submit} disabled={saving}>
  <Form.Item name="name" label="List name" rules={[{ required: true, message: 'Enter a name' }, { max: 120 }]}>
    <Input autoFocus maxLength={120} />
  </Form.Item>
</Form>
```

- Always `noValidate` (browser checks must not silently block submit).
- Rules mirror the backend, from `<module>Forms.ts`.
- On `VALIDATION_FAILED`: `form.setFields(...)` from `serverFieldErrors(error)`.
- Submit button `loading` while saving; no double submit.
- `useUnsavedChangesWarning(form.isFieldsTouched())` on full-page forms.
- Send `version` on update; on 409, show "Changed by someone else. Reload" with a reload button.

### 7.4 Delete and risky actions

- `Modal.confirm` (through `App.useApp().modal`) naming the item: "Delete list 'Newsletter'? Its 1,240 contacts are kept."
- Danger button style (`danger`).
- Sending a campaign, cancelling a send, deleting contacts in bulk: the confirm shows counts, and the user types or ticks to confirm.

### 7.5 Wizards for long jobs

Import contacts, export, send campaign: `Steps` + `Progress` that polls the job, with clear final states (`Result` success with counts, or error with the failed-rows download).

### 7.6 Builders and charts

- **GrapesJS (email builder, landing pages):** wrapped in one React component per builder; full-height page; antd `Layout` around it (top bar with Save, Preview, Send test); the builder canvas follows the antd theme colours where possible. Auto-save with a "Saved" indicator.
- **React Flow (automation):** antd `Card` nodes, side `Drawer` to edit a step, toolbar with Activate/Pause.
- **ECharts (reports, dashboard):** one shared `Chart` wrapper that reads colours from antd tokens and switches with dark mode. Every chart has a table or numbers next to it (accessibility).

### 7.7 Dashboard

`Row`/`Col` grid; `Card` + `Statistic` for numbers (contacts, sent, open rate, click rate, bounce rate, unsubscribe rate); chart cards; lists of upcoming, draft and failed campaigns with `StatusBadge`; quick actions (Create campaign, Import contacts).

---

## 8. Permissions in the UI

- `RequireAuth` wraps every route except the sign-in callback.
- `RequirePermission anyOf={[...]}` wraps pages; without permission it shows the 403 result.
- Buttons and row actions check `useAuth().hasPermission(code)` and are **hidden**, not disabled, when the user lacks the permission (disabled with a tooltip only when the reason is not permissions, e.g. "Verify a domain first").
- Permission codes are constants in `features/<module>/api.ts` (`CONTACT_PERMS.create`), never typed inline twice.

---

## 9. Accessibility and devices

- Every input has a label; icon-only buttons have `aria-label` and a `Tooltip`.
- Keyboard: every action reachable; dialogs trap focus (antd does this); visible focus.
- Status never by colour alone (`StatusBadge` has icon and text).
- Check each screen at desktop (1440 px), tablet (768 px) and phone (390 px), in light and dark mode.
- Tables scroll horizontally on small screens (`scroll={{ x: 'max-content' }}`) and hide secondary columns.

---

## 10. Do and don't

| Do | Don't |
|---|---|
| Use antd components for everything | Hand-make tables, pagination, dialogs, dropdowns or date pickers |
| Use `PageHeader`, `ErrorState`, `EmptyState`, `StatusBadge` | Build one-off headers or status pills |
| Page, sort and filter on the server | Load all contacts and filter in React |
| Keep table state in the URL | Keep it only in component state |
| Use theme tokens | Hard-code colours |
| Map server errors to fields | Show only "Something went wrong" |
| Lazy-load builders and charts | Put GrapesJS or ECharts in the main bundle |
| Test in Playwright on desktop, phone, dark mode | Report a screen done after unit tests only |
