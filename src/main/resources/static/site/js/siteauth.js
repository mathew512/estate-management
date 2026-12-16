// The visitor's sign-in on the public website. It is separate from the staff and tenant login.
const KEY = 'kasa.site.token';

export function token() {
  try { return localStorage.getItem(KEY); } catch (e) { return null; }
}

export function signedIn() {
  return !!token();
}

export function save(value) {
  try { localStorage.setItem(KEY, value); } catch (e) { /* private browsing: the sign-in lasts until the page closes */ }
}

export function clear() {
  try { localStorage.removeItem(KEY); } catch (e) { /* nothing to clear */ }
}

/** Talks to the visitor-account addresses. Never throws: a network problem comes back as status 0. */
export async function siteApi(method, path, body) {
  const headers = { Accept: 'application/json' };
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  const t = token();
  if (t) headers['X-Site-Token'] = t;
  try {
    const response = await fetch(path, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) });
    let data = null;
    try { data = await response.json(); } catch (e) { data = null; }
    return { status: response.status, data };
  } catch (e) {
    return { status: 0, data: { message: 'We could not reach the server. Check your connection and try again.' } };
  }
}

/** Only addresses on this site are accepted as a place to return to. */
export function safeNext(raw) {
  if (typeof raw === 'string' && raw.startsWith('/') && !raw.startsWith('//') && !raw.includes('\\') && raw.length < 300) {
    return raw;
  }
  return '/units.html';
}

export function enquireHref(unitId) {
  const target = '/contact.html?unit=' + encodeURIComponent(unitId);
  return signedIn() ? target : '/account.html?next=' + encodeURIComponent(target);
}

export function enquireLabel() {
  return signedIn() ? 'Enquire about this home' : 'Sign in to enquire';
}
