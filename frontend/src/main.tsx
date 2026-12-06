import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { App } from './app/App';
import { Providers } from './app/Providers';
import { isSilentRenewPath, userManager } from './auth/oidc';

if (isSilentRenewPath(window.location.pathname)) {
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
