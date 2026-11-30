// Talks to the backend. The login token lives in sessionStorage, so it is gone when the tab closes.

const TOKEN_KEY = 'kasa.token';
const USER_KEY = 'kasa.user';
export const ME = '/api/v1/auth/me';

export const session = {
  get token() { return sessionStorage.getItem(TOKEN_KEY); },
  get user() {
    try { return JSON.parse(sessionStorage.getItem(USER_KEY) || 'null'); } catch (e) { return null; }
  },
  save(token, user) {
    sessionStorage.setItem(TOKEN_KEY, token);
    sessionStorage.setItem(USER_KEY, JSON.stringify(user));
  },
  clear() {
    sessionStorage.removeItem(TOKEN_KEY);
    sessionStorage.removeItem(USER_KEY);
  },
};

export class ApiError extends Error {
  constructor(status, message) {
    super(message);
    this.status = status;
  }
}

async function send(method, path, body) {
  const headers = { Accept: 'application/json' };
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  if (session.token) headers.Authorization = 'Bearer ' + session.token;
  try {
    return await fetch(path, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) });
  } catch (e) {
    throw new ApiError(0, 'Cannot reach the server. Check your connection and try again.');
  }
}

/** Returns the parsed JSON, or throws an ApiError whose message is safe to show to the user. */
export async function api(method, path, body) {
  const response = await send(method, path, body);

  const text = await response.text();
  let data = null;
  if (text) {
    try { data = JSON.parse(text); } catch (e) { data = null; }
  }

  if (response.ok) return data;

  // The server answers 403 with an empty body both for "not allowed" and for "token no longer valid".
  // Asking who we are tells the two apart.
  if (response.status === 403 && !data && session.token) {
    if (path === ME) {
      session.clear();
      throw new ApiError(401, 'Your session has expired. Please log in again.');
    }
    const probe = await send('GET', ME);
    if (probe.status === 403) {
      session.clear();
      throw new ApiError(401, 'Your session has expired. Please log in again.');
    }
    throw new ApiError(403, 'You do not have access to this.');
  }

  throw new ApiError(response.status, (data && data.message) || ('Request failed (' + response.status + ')'));
}
