import { api, session, ApiError, ME } from './api.js';
import { h, badge, loading, errorBox, field } from './ui.js';
import { routes, homeFor, GROUPS } from './routes.js';

const root = document.getElementById('app');
const BADGE_ROLES = ['ADMIN', 'PROPERTY_MANAGER'];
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

/** Shows how many website enquiries are new next to the menu item. A failure here never disturbs the page. */
async function refreshBadges(user) {
  if (!user || !BADGE_ROLES.includes(user.role)) return;
  try {
    const result = await api('GET', '/api/v1/enquiries/new-count');
    const link = document.querySelector('a[data-route="/enquiries"]');
    if (!link) return;
    const old = link.querySelector('.nav-badge');
    if (old) old.remove();
    if (result.count > 0) link.append(h('span', { class: 'nav-badge', text: String(result.count) }));
  } catch (e) {
    // the badge is a convenience only
  }
}
window.addEventListener('kasa:badges', () => refreshBadges(session.user));

function renderLogin() {
  const error = h('p', { class: 'error', role: 'alert', text: notice });
  notice = '';
  const email = h('input', { type: 'email', required: true, autocomplete: 'username' });
  const password = h('input', { type: 'password', required: true, autocomplete: 'current-password' });
  const button = h('button', { type: 'submit', class: 'btn btn-primary', text: 'Log in' });

  const form = h('form', {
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
    h('h1', { text: 'Welcome back' }),
    h('p', { class: 'muted', text: 'Sign in to your Kasa Estate account.' }),
    field('Email', email),
    field('Password', password),
    error,
    button);

  document.title = 'Sign in - Kasa Estate';
  root.replaceChildren(
    h('main', { class: 'login-wrap' },
      h('div', { class: 'login-card' },
        h('img', { class: 'login-logo', src: '/site/img/logo.svg', alt: 'Kasa Estate' }),
        form,
        h('p', { class: 'login-back' }, h('a', { href: '/', text: '\u2190 Back to the website' })))));
}

function isActive(routePath, path) {
  return path === routePath || path.startsWith(routePath + '/');
}

function renderLayout(user, path, def) {
  const shell = h('div', { class: 'shell' });

  const groups = [];
  for (const group of GROUPS) {
    const items = routes.filter(r => !r.hidden && r.group === group && r.roles.includes(user.role));
    if (items.length === 0) continue;
    groups.push(h('div', { class: 'nav-group' },
      h('div', { class: 'nav-group-label', text: group }),
      items.map(r => h('a', {
        href: '#' + r.path,
        'data-route': r.path,
        class: isActive(r.path, path) ? 'active' : null,
        text: r.title,
      }))));
  }

  const main = h('main', { id: 'main', class: 'page' });

  shell.append(
    h('aside', { class: 'sidebar' },
      h('a', { class: 'sidebar-brand', href: '#' + homeFor(user.role) },
        h('img', { src: '/site/img/logo-light.svg', alt: 'Kasa Estate' })),
      h('nav', { class: 'nav', 'aria-label': 'Main' }, groups),
      h('div', { class: 'sidebar-foot' }, h('a', { href: '/', text: 'View public website' }))),
    h('div', { class: 'scrim', onclick: () => shell.classList.remove('nav-open') }),
    h('div', { class: 'content-area' },
      h('header', { class: 'topbar' },
        h('button', {
          class: 'menu-toggle', type: 'button', 'aria-label': 'Open menu', text: '\u2630',
          onclick: () => shell.classList.toggle('nav-open'),
        }),
        h('div', { class: 'topbar-title', text: def.title }),
        h('div', { class: 'who' },
          h('span', { class: 'who-name', text: user.fullName }),
          badge(user.role),
          h('a', { href: '#/account', text: 'Account' }),
          h('button', { class: 'btn btn-small', type: 'button', text: 'Log out', onclick: logout }))),
      main));

  root.replaceChildren(shell);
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
  const main = renderLayout(user, path, def);
  main.append(loading());
  refreshBadges(user);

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
