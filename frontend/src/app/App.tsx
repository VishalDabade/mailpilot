import { createBrowserRouter, Navigate, RouterProvider } from 'react-router-dom';
import { CallbackPage } from '@/auth/CallbackPage';
import { CALLBACK_PATH } from '@/auth/oidc';
import { RequireAuth } from '@/auth/RequireAuth';
import { HomePage } from '@/home/HomePage';

/** Router: the OIDC callback is public; everything else needs a signed-in user. */
export const router = createBrowserRouter([
  { path: CALLBACK_PATH, element: <CallbackPage /> },
  {
    path: '/',
    element: (
      <RequireAuth>
        <HomePage />
      </RequireAuth>
    ),
  },
  { path: '*', element: <Navigate to="/" replace /> },
]);

export function App() {
  return <RouterProvider router={router} />;
}
