/**
 * "Signed in before in this tab" marker. Tokens live only in memory, so after a reload the app tries a
 * silent sign-in, but only for people who were signed in; first visits see the sign-in card instead
 * of a hidden-iframe round trip. Holds no token or personal data.
 */
const KEY = 'mp.signedIn';

export const wasSignedIn = () => sessionStorage.getItem(KEY) === '1';
export const markSignedIn = () => sessionStorage.setItem(KEY, '1');
export const clearSignedIn = () => sessionStorage.removeItem(KEY);
