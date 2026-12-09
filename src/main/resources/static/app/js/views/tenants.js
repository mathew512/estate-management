import { api } from '../api.js';
import { h, card, table, field, statusLine, createPager } from '../ui.js';

const MANAGERS = ['ADMIN', 'PROPERTY_MANAGER'];
const PAGE = 50;

export async function renderTenants(el, user) {
  const canManage = MANAGERS.includes(user.role);

  const search = h('input', { type: 'search', placeholder: 'Search by name or phone', maxlength: 60 });
  const searchStatus = statusLine();
  const listBox = h('div', {});
  let seq = 0;
  let timer = null;
  const pager = createPager(PAGE, () => refresh());

  async function load() {
    const run = ++seq;
    const q = search.value.trim();
    const params = new URLSearchParams();
    if (q) params.set('q', q);
    params.set('limit', String(pager.size));
    params.set('offset', String(pager.offset));

    const tenants = await api('GET', '/api/v1/tenants?' + params.toString());
    if (run !== seq) return;

    searchStatus.clear();
    pager.update(tenants.total === undefined ? tenants.length : tenants.total, tenants.length);
    listBox.replaceChildren(table([
      { label: 'Name', render: t => t.fullName },
      { label: 'Phone', render: t => t.phoneNumber },
      { label: 'Email', render: t => t.email || '-' },
      { label: 'Current unit', render: t => t.currentUnits || '-' },
      { label: '', render: t => h('a', { href: '#/statements/' + t.id, text: 'Statement' }) },
      {
        label: 'Login',
        render: t => h('span', { class: 'badge' + (t.hasLogin ? ' badge-success' : ''), text: t.hasLogin ? 'has login' : 'no login' }),
      },
    ], tenants, q ? 'No tenants match that search.' : 'No tenants yet.'));
  }

  const refresh = () => load().catch(err => searchStatus.fail(err.message));
  search.addEventListener('input', () => {
    clearTimeout(timer);
    timer = setTimeout(() => { pager.reset(); refresh(); }, 300);
  });
  await load();

  el.append(
    h('h1', { text: 'Tenants' }),
    card(null, h('div', { class: 'toolbar' }, field('Search', search)), searchStatus.el, listBox, pager.el));

  if (!canManage) return;

  // ---- onboard a tenant ----
  const fullName = h('input', { type: 'text', required: true, maxlength: 100 });
  const phone = h('input', { type: 'tel', required: true, maxlength: 20, placeholder: '0712345678' });
  const email = h('input', { type: 'email', maxlength: 100 });
  const nationalId = h('input', { type: 'text', maxlength: 30 });
  const onboardStatus = statusLine();
  const onboardButton = h('button', { type: 'submit', class: 'btn btn-primary', text: 'Add tenant' });

  // ---- give a tenant a login ----
  const loginSelect = h('select', { required: true });
  const loginEmail = h('input', { type: 'email', required: true, maxlength: 100, autocomplete: 'off' });
  const loginPassword = h('input', { type: 'password', required: true, minlength: 8, autocomplete: 'new-password' });
  const loginStatus = statusLine();
  const loginButton = h('button', { type: 'submit', class: 'btn btn-primary', text: 'Create login' });

  async function refreshLoginChoices() {
    const all = await api('GET', '/api/v1/tenants?limit=200');
    const without = all.filter(t => !t.hasLogin);
    loginSelect.replaceChildren(...(without.length
      ? without.map(t => h('option', { value: t.id, text: t.fullName + ' (' + t.phoneNumber + ')' }))
      : [h('option', { value: '', text: 'Every tenant already has a login' })]));
  }
  await refreshLoginChoices();

  const onboardForm = h('form', {
    onsubmit: async event => {
      event.preventDefault();
      onboardStatus.clear();
      onboardButton.disabled = true;
      try {
        await api('POST', '/api/v1/tenants', {
          fullName: fullName.value.trim(),
          phoneNumber: phone.value.trim(),
          email: email.value.trim() || null,
          nationalId: nationalId.value.trim() || null,
        });
        onboardStatus.ok(fullName.value.trim() + ' added.');
        fullName.value = '';
        phone.value = '';
        email.value = '';
        nationalId.value = '';
        await Promise.all([load(), refreshLoginChoices()]);
      } catch (err) {
        onboardStatus.fail(err.message);
      } finally {
        onboardButton.disabled = false;
      }
    },
  },
    h('div', { class: 'form-row' },
      field('Full name', fullName),
      field('Phone number', phone),
      field('Email (optional)', email),
      field('National ID (optional)', nationalId)),
    onboardStatus.el,
    onboardButton);

  const loginForm = h('form', {
    class: 'form',
    onsubmit: async event => {
      event.preventDefault();
      loginStatus.clear();
      loginButton.disabled = true;
      try {
        await api('POST', '/api/v1/tenants/' + loginSelect.value + '/login-account', {
          email: loginEmail.value.trim(),
          password: loginPassword.value,
        });
        loginStatus.ok('Login created. Give the tenant their password in person.');
        loginEmail.value = '';
        loginPassword.value = '';
        await Promise.all([load(), refreshLoginChoices()]);
      } catch (err) {
        loginStatus.fail(err.message);
      } finally {
        loginButton.disabled = false;
      }
    },
  },
    field('Tenant', loginSelect),
    field('Login email', loginEmail),
    field('Password (at least 8 characters)', loginPassword),
    loginStatus.el,
    loginButton);

  el.append(
    h('div', { class: 'two-col' },
      card('Add a tenant', onboardForm),
      card('Give a tenant a login', loginForm)));
}
