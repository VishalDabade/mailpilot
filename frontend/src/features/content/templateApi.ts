/** Email templates: made in the drag-and-drop builder or as own HTML (content-service, C-02). */
import { api } from '@/shared/api/client';

const BASE = '/api/v1/content/templates';

export const TEMPLATE_PERMS = {
  view: 'design.template.view',
  create: 'design.template.create',
  update: 'design.template.update',
  delete: 'design.template.delete',
} as const;

/** The server refuses more; Gmail cuts emails above about 102 KB and hides the rest behind a link. */
export const MAX_HTML_BYTES = 1_000_000;
export const GMAIL_CLIP_BYTES = 102 * 1024;

export type TemplateEditor = 'BUILDER' | 'CODE';

export const EDITOR_LABELS: Record<TemplateEditor, string> = {
  BUILDER: 'Drag and drop',
  CODE: 'Own HTML',
};

export interface TemplateSummary {
  id: string;
  name: string;
  editor: TemplateEditor;
  htmlBytes: number;
  ownerId: string;
  ownerName: string;
  updatedByName: string;
  createdAt: string;
  updatedAt: string;
  version: number;
  categoryId: string | null;
  categoryName: string | null;
  /** false: only its maker (and a Super Admin) sees it. */
  shared: boolean;
  /** Starred by the person signed in. */
  favorite: boolean;
  /** The campaign whose own email this is (D-03); null for templates. */
  campaignId?: string | null;
}

export interface TemplateDetail {
  template: TemplateSummary;
  /** The builder's project data as JSON text; null for code templates and new builder ones. */
  project: string | null;
  mjml: string | null;
  html: string;
}

export interface SaveResult {
  version: number;
  updatedAt: string;
  htmlBytes: number;
  /** The number of the earlier version kept by this save, if one was. */
  revision: number | null;
}

export interface TemplateContent {
  project: string | null;
  mjml: string | null;
  html: string;
}

export interface Revision {
  id: string;
  number: number;
  htmlBytes: number;
  savedAt: string;
  savedByName: string;
}

export type TemplateSort = 'updatedAt,desc' | 'createdAt,desc' | 'name,asc';

export const TEMPLATE_SORTS: { value: TemplateSort; label: string }[] = [
  { value: 'updatedAt,desc', label: 'Last edited' },
  { value: 'createdAt,desc', label: 'Newest' },
  { value: 'name,asc', label: 'Name' },
];

/** Quick filters: all, made by me, shared by others, starred. */
export type TemplateScope = 'all' | 'mine' | 'shared' | 'favorites';

export const TEMPLATE_SCOPES: { value: TemplateScope; label: string }[] = [
  { value: 'all', label: 'All' },
  { value: 'mine', label: 'Mine' },
  { value: 'shared', label: 'Shared' },
  { value: 'favorites', label: 'Favorites' },
];

/** In the category filter: templates without a category. */
export const NO_CATEGORY = 'none';

export interface TemplateQuery {
  page: number;
  size: number;
  sort: TemplateSort;
  q?: string;
  editor?: TemplateEditor;
  scope?: TemplateScope;
  /** A category id, or {@link NO_CATEGORY}. */
  category?: string;
}

export interface CreateTemplate {
  editor: TemplateEditor;
  name?: string;
  html?: string;
  /** A starter design for the builder to open. */
  mjml?: string;
  categoryId?: string | null;
  /** The email belongs to this campaign and stays out of the template list. */
  campaignId?: string | null;
}

const url = (id: string) => `${BASE}/${encodeURIComponent(id)}`;

export const templatesApi = {
  list: (q: TemplateQuery, signal?: AbortSignal) =>
    api.get<TemplateSummary[]>(BASE, {
      signal,
      query: {
        page: q.page,
        size: q.size,
        sort: q.sort,
        q: q.q,
        filter: [
          q.editor ? `editor:eq:${q.editor}` : null,
          q.scope && q.scope !== 'all' ? `scope:eq:${q.scope}` : null,
          q.category ? `category:eq:${q.category}` : null,
        ].filter((f): f is string => f !== null),
      },
    }),
  get: (id: string, signal?: AbortSignal) => api.get<TemplateDetail>(url(id), { signal }),
  /** Only the HTML that is sent, for previews and list thumbnails. */
  html: (id: string, signal?: AbortSignal) =>
    api.get<{ html: string }>(`${url(id)}/html`, { signal }),
  create: (editor: TemplateEditor, name?: string, html?: string) =>
    api.post<TemplateDetail>(BASE, { editor, name, html }),
  createFrom: (c: CreateTemplate) => api.post<TemplateDetail>(BASE, c),
  /** These three leave the version the editor saves with alone. */
  setCategory: (id: string, categoryId: string | null) =>
    api.put<TemplateSummary>(`${url(id)}/category`, { categoryId }),
  setShared: (id: string, shared: boolean) =>
    api.put<TemplateSummary>(`${url(id)}/sharing`, { shared }),
  setFavorite: (id: string, favorite: boolean) =>
    favorite
      ? api.put<TemplateSummary>(`${url(id)}/favorite`)
      : api.delete<TemplateSummary>(`${url(id)}/favorite`),
  rename: (id: string, version: number, name: string) =>
    api.put<TemplateSummary>(url(id), { version, name }),
  save: (id: string, version: number, content: TemplateContent, checkpoint: boolean) =>
    api.put<SaveResult>(`${url(id)}/content`, { version, ...content, checkpoint }),
  copy: (id: string) => api.post<TemplateDetail>(`${url(id)}/copy`),
  /** A copy for a campaign (kept out of the template list), or a template when campaignId is null. */
  copyTo: (id: string, campaignId: string | null, name?: string) =>
    api.post<TemplateDetail>(`${url(id)}/copy`, { campaignId, name }),
  remove: (id: string) => api.delete<void>(url(id)),
  revisions: (id: string, signal?: AbortSignal) =>
    api.get<Revision[]>(`${url(id)}/revisions`, { signal }),
  revisionHtml: (id: string, revisionId: string, signal?: AbortSignal) =>
    api.get<{ html: string }>(`${url(id)}/revisions/${encodeURIComponent(revisionId)}`, { signal }),
  restore: (id: string, revisionId: string, version: number) =>
    api.post<TemplateDetail>(`${url(id)}/revisions/${encodeURIComponent(revisionId)}/restore`, {
      version,
    }),
};

export function byteSize(text: string): number {
  return new TextEncoder().encode(text).length;
}

/** Where the editors go back to: the campaign an email belongs to, or the templates. */
export function exitPath(t: Pick<TemplateSummary, 'campaignId'>): { to: string; label: string } {
  return t.campaignId
    ? { to: `/campaigns/${t.campaignId}`, label: 'Back to campaign' }
    : { to: '/templates', label: 'Back to templates' };
}

/** Where a template is edited. */
export function editorPath(t: Pick<TemplateSummary, 'id' | 'editor'>): string {
  return t.editor === 'CODE' ? `/builder/${t.id}/code` : `/builder/${t.id}`;
}

/** A starting point for own HTML: a centred 600 px table layout most email programs show well. */
export const STARTER_HTML = `<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Email</title>
<style>
  body { margin: 0; padding: 0; background: #f4f5f7; }
  .container { width: 100%; max-width: 600px; }
  @media (max-width: 620px) { .content { padding: 16px !important; } }
</style>
</head>
<body>
<table role="presentation" width="100%" cellpadding="0" cellspacing="0" style="background:#f4f5f7;">
  <tr>
    <td align="center" style="padding:24px 12px;">
      <table role="presentation" class="container" width="600" cellpadding="0" cellspacing="0" style="background:#ffffff;">
        <tr>
          <td class="content" style="padding:32px;font-family:Arial,Helvetica,sans-serif;color:#1f2937;">
            <h1 style="margin:0 0 16px;font-size:26px;">Your headline</h1>
            <p style="margin:0 0 16px;font-size:16px;line-height:1.5;">Write your message here.</p>
            <a href="https://example.com" style="display:inline-block;background:#1677ff;color:#ffffff;padding:12px 24px;border-radius:6px;text-decoration:none;font-weight:bold;">Call to action</a>
          </td>
        </tr>
      </table>
      <p style="font-family:Arial,Helvetica,sans-serif;font-size:12px;color:#6b7280;margin:16px 0 0;">
        You get this email because you signed up. <a href="{{unsubscribe_url}}" style="color:#6b7280;">Unsubscribe</a>
      </p>
    </td>
  </tr>
</table>
</body>
</html>
`;

/** The name a new template gets unless another is typed. */
export const DEFAULT_TEMPLATE_NAME = 'Untitled template';
export const MAX_TEMPLATE_NAME = 200;

/** A row saved to reuse in other emails (MJML of one mj-section). */
export interface SavedSection {
  id: string;
  name: string;
  mjml: string;
  mjmlBytes: number;
  ownerName: string;
  version: number;
}

const SECTIONS = '/api/v1/content/sections';

export const sectionsApi = {
  list: (signal?: AbortSignal) => api.get<SavedSection[]>(SECTIONS, { signal }),
  create: (name: string, mjml: string) => api.post<SavedSection>(SECTIONS, { name, mjml }),
  remove: (id: string) => api.delete<void>(`${SECTIONS}/${encodeURIComponent(id)}`),
};

/** Builder and preview widths. */
export type PreviewDevice = 'desktop' | 'tablet' | 'mobile';
export const PREVIEW_WIDTH: Record<PreviewDevice, number | string> = {
  desktop: '100%',
  tablet: 768,
  mobile: 375,
};

/** A category templates are filed in; one flat list shared by everyone. */
export interface TemplateCategory {
  id: string;
  name: string;
  /** How many of the templates you can see are in it. */
  templates: number;
  version: number;
}

export const MAX_CATEGORIES = 50;
export const MAX_CATEGORY_NAME = 60;

const CATEGORIES = '/api/v1/content/template-categories';
const categoryUrl = (id: string) => `${CATEGORIES}/${encodeURIComponent(id)}`;

export const categoriesApi = {
  list: (signal?: AbortSignal) => api.get<TemplateCategory[]>(CATEGORIES, { signal }),
  create: (name: string) => api.post<TemplateCategory>(CATEGORIES, { name }),
  rename: (id: string, version: number, name: string) =>
    api.put<TemplateCategory>(categoryUrl(id), { version, name }),
  remove: (id: string) => api.delete<void>(categoryUrl(id)),
};
