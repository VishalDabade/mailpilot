import { render } from '@testing-library/react';
import type { ReactElement } from 'react';
import { createMemoryRouter, RouterProvider, type RouteObject } from 'react-router-dom';
import { vi } from 'vitest';
import { ROUTER_FUTURE } from '@/app/routerFuture';
import { Providers } from '@/app/Providers';

/** Renders routes inside the real providers with a data router (needed for useBlocker). */
export function renderRoutes(routes: RouteObject[], path: string) {
  const router = createMemoryRouter(routes, { initialEntries: [path], future: ROUTER_FUTURE });
  const view = render(
    <Providers>
      <RouterProvider router={router} future={{ v7_startTransition: true }} />
    </Providers>,
  );
  return { ...view, router };
}

export function renderPage(element: ReactElement, path = '/', routePath = path) {
  return renderRoutes(
    [
      { path: routePath, element },
      { path: '*', element: <p>Other page</p> },
    ],
    path,
  );
}

export interface RecordedRequest {
  method: string;
  url: URL;
  body: unknown;
}

type Handler = (req: RecordedRequest) => { status?: number; body?: unknown } | undefined;

/**
 * Fake backend: `"GET /api/v1/x"` → handler. Unmatched calls fail the test with a clear message.
 * Returns the list of requests made, for asserting what the screen sent.
 */
export function mockApi(handlers: Record<string, Handler>): RecordedRequest[] {
  const requests: RecordedRequest[] = [];
  vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
    const url = new URL(String(input), 'http://localhost');
    const method = init?.method ?? 'GET';
    const body =
      typeof init?.body === 'string'
        ? (JSON.parse(init.body) as unknown)
        : init?.body instanceof FormData
          ? init.body
          : undefined;
    const req = { method, url, body };
    requests.push(req);
    const handler = handlers[`${method} ${url.pathname}`];
    const result = handler?.(req);
    if (!result) throw new Error(`Unexpected request ${method} ${url.pathname}`);
    if (result.body instanceof Blob) {
      return new Response(result.body, {
        status: result.status ?? 200,
        headers: { 'Content-Type': result.body.type },
      });
    }
    return new Response(result.body === undefined ? null : JSON.stringify(result.body), {
      status: result.status ?? 200,
      headers: { 'Content-Type': 'application/json' },
    });
  });
  return requests;
}

export const ok = (data: unknown, meta?: unknown) => ({ body: { data, meta, traceId: 't' } });
export const fail = (status: number, code: string, message: string, details?: unknown[]) => ({
  status,
  body: { error: { code, message, details }, traceId: 'trace-1' },
});
