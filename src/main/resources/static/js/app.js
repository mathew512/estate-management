import { api, session, ApiError, ME } from './api.js';
import { h, badge, loading, errorBox, field } from './ui.js';
import { renderDashboard } from './views/dashboard.js';
import { renderCaretaker } from './views/caretaker.js';
import { renderTenantHome } from './views/tenant.js';
import { renderProperties } from './views/properties.js';
import { renderProperty } from './views/property.js';

const STAFF = ['ADMIN', 'PROPERTY_MANAGER', 'ACCOUNTANT'];
const PROPERTY_VIEWERS = ['ADMIN', 'PROPERTY_MANAGER', 'ACCOUNTANT', 'CARETAKER'];

// ':id' matches a record id (a UUID) and is passed to the screen as params.id.
const ID_PATTERN = '([0-9a-fA-F-]{36})';

// Add a screen here and it appears in the menu of every role listed for it.
// A screen marked hidden is reached by a link, not from the menu.
const routes = [
  { path: '/dashboard', title: 'Dashboard', roles: STAFF, render: renderDashboard },
  { path: '/my-work', title: 'My work', roles: ['CARETAKER'], render: renderCaretaker },
  { path: '/my-home', title: 'My home', roles: ['TENANT'], render: renderTenantHome },
  { path: '/properties', title: 'Properties', roles: PROPERTY_VIEWERS, render: renderProperties },
  { path: '/properties/:id', title: 'Property', roles: PROPERTY_VIEWERS, hidden: true, render: renderProperty },
].map(r => ({ ...r, regex: new RegExp('^' + r.path.replace(':id', ID_PATTERN) + '$') }));

const root = document.getElementById('app');
let routeRun = 0;
let validated = false;
let notice = '';

function matchRoute(path) {
  for (const r of routes) {
    const match = r.regex.exec(path);
    if (match) return { def: r, params: { id: match[1] } };
  }
  return null;
}

function homeFor(role) {
  if (STAFF.includes(role)) return '/dashboard';
  return role === 'CARETAKER' ? '/my-work' : '/my-home';
}

function go(path) {
  if (location.hash === '#' + path) route();
  else location.hash = '#' + path;
}

function logout() {
  session.clear();
  validated = false;
  notice = '';
  go('/login');
}

function renderLogin() {
  const error = h('p', { class: 'error', role: 'alert', text: notice });
  notice = '';
  const email = h('input', { type: 'email', required: true, autocomplete: 'username' });
  const password = h('input', { type: 'password', required: true, autocomplete: 'current-password' });
  const button = h('button', { type: 'submit', class: 'btn btn-primary', text: 'Log in' });

  const form = h('form', {
    class: 'login-card',
    onsubmit: async event => {
      event.preventDefault();
      error.textContent = '';
      button.disabled = true;
      try {
        const result = await api('POST', '/api/v1/auth/login', { email: email.value.trim(), password: password.value });
        session.save(result.token, result.user);
        validated = true;
        go(homeFor(result.user.role));
      } catch (err) {
        error.textContent = err.message;
        password.value = '';
      } finally {
        button.disabled = false;
      }
    },
  },
    h('h1', { text: 'Kasa Estate' }),
    h('p', { class: 'muted', text: 'Sign in to continue' }),
    field('Email', email),
    field('Password', password),
    error,
    button);

  document.title = 'Sign in - Kasa Estate';
  root.replaceChildren(h('main', { class: 'login-wrap' }, form));
}

function renderLayout(user, path) {
  const links = routes
    .filter(r => !r.hidden && r.roles.includes(user.role))
    .map(r => h('a', {
      href: '#' + r.path,
      class: (path === r.path || path.startsWith(r.path + '/')) ? 'active' : null,
      text: r.title,
    }));

  const main = h('main', { class: 'container' });
  root.replaceChildren(
    h('header', { class: 'topbar' },
      h('div', { class: 'brand', text: 'Kasa Estate' }),
      h('nav', { class: 'nav' }, links),
      h('div', { class: 'who' },
        h('span', { text: user.email }),
        badge(user.role),
        h('button', { class: 'btn btn-link', text: 'Log out', onclick: logout }))),
    main);
  return main;
}

async function route() {
  const run = ++routeRun;
  const path = (location.hash || '').replace(/^#/, '') || '/';

  if (!session.token) {
    if (path !== '/login') { location.hash = '#/login'; return; }
    renderLogin();
    return;
  }

  // Once per page load, confirm the saved token still works and refresh what we know about the user.
  if (!validated) {
    try {
      const me = await api('GET', ME);
      session.save(session.token, me);
      validated = true;
    } catch (err) {
      if (run !== routeRun) return;
      if (err instanceof ApiError && err.status === 401) { notice = err.message; go('/login'); return; }
      root.replaceChildren(h('main', { class: 'container' }, errorBox(err.message)));
      return;
    }
    if (run !== routeRun) return;
  }

  const user = session.user;
  const found = matchRoute(path);
  if (!found || !found.def.roles.includes(user.role)) { go(homeFor(user.role)); return; }

  const def = found.def;
  document.title = def.title + ' - Kasa Estate';
  const main = renderLayout(user, path);
  main.append(loading());

  const content = h('div', {});
  try {
    await def.render(content, user, found.params);
  } catch (err) {
    if (run !== routeRun) return;
    if (err instanceof ApiError && err.status === 401) { notice = err.message; go('/login'); return; }
    main.replaceChildren(errorBox(err.message || 'Something went wrong.'));
    return;
  }
  if (run !== routeRun) return;
  main.replaceChildren(content);
}

window.addEventListener('hashchange', route);
route();
