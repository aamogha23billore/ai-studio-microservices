import Keycloak from 'keycloak-js';

const keycloak = new Keycloak({
  url: process.env.REACT_APP_KEYCLOAK_URL || 'http://localhost:8180',
  realm: 'ai-studio',
  clientId: 'ai-studio-web',
});
let initialization;
export function initializeAuth() {
  if (!initialization) initialization = keycloak.init({ onLoad: 'login-required', pkceMethod: 'S256', checkLoginIframe: false });
  return initialization;
}
export function signOut() {
  return keycloak.logout({ redirectUri: window.location.origin + '/' });
}
export function accountName() {
  return keycloak.tokenParsed?.name || keycloak.tokenParsed?.preferred_username || 'My account';
}
export async function authFetch(url, options = {}) {
  if (!keycloak.authenticated) throw new Error('Sign in required');
  try {
    await keycloak.updateToken(30);
  } catch (error) {
    await keycloak.login();
    throw error;
  }
  const headers = new Headers(options.headers || {});
  headers.set('Authorization', 'Bearer ' + keycloak.token);
  return fetch(url, { ...options, headers });
}
