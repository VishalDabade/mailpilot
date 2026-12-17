/// <reference types="vite/client" />

/** MJML's browser compiler (starter designs); it ships no types of its own. */
declare module 'mjml-browser' {
  const mjml2html: (
    mjml: string,
    options?: Record<string, unknown>,
  ) => { html: string; errors: { formattedMessage: string }[] };
  export default mjml2html;
}
