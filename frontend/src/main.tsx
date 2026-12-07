import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { App } from './app/App';
import { Providers } from './app/Providers';
import { SILENT_RENEW_PATH, userManager } from './auth/oidc';

if (window.location.pathname === SILENT_RENEW_PATH) {
  // Hidden iframe of a silent renewal: hand the result to the parent window, render nothing.
  void userManager().signinSilentCallback();
} else {
  createRoot(document.getElementById('root')!).render(
    <StrictMode>
      <Providers>
        <App />
      </Providers>
    </StrictMode>,
  );
}
