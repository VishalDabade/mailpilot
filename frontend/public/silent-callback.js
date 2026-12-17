// Hands the answer of a silent token renewal (code or error, never a token) to the app's own window.
if (window.parent !== window) {
  window.parent.postMessage(
    { type: 'mailpilot-silent-renewal', search: window.location.search },
    window.location.origin,
  );
}
