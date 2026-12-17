import { api } from '../api.js';
import { h, card, table, field, statusLine, createPager, dateTime } from '../ui.js';

const PAGE = 50;

/** 12 easy-to-read characters (no 0/O or 1/l/I), made by the browser's secure random generator. */
function randomPassword() {
  const letters = 'abcdefghjkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789';
  const bytes = new Uint32Array(12);
  crypto.getRandomValues(bytes);
  return Array.from(bytes, n => letters[n % letters.length]).join('');
}

export async function renderSiteAccounts(el) {
  const search = h('input', { type: 'search', placeholder: 'Name, email or phone', maxlength: 60 });
  const listStatus = statusLine();
  const totals = h('p', { class: 'totals' });
  const listBox = h('div', {});
  const panel = h('div', {});
  let seq = 0;
  let timer = null;
  const pager = createPager(PAGE, () => refresh());

  async function load() {
    const run = ++seq;
    const params = new URLSearchParams({ limit: String(pager.size), offset: String(pager.offset) });
    if (search.value.trim()) params.set('q', search.value.trim());

    const accounts = await api('GET', '/api/v1/site-accounts?' + params.toString());
    if (run !== seq) return;

    const total = accounts.total === undefined ? accounts.length : accounts.total;
    pager.update(total, accounts.length);
    totals.textContent = total + ' website account(s).';

    listBox.replaceChildren(table([
      { label: 'Name', render: a => a.fullName },
      { label: 'Email', render: a => a.email },
      { label: 'Phone', render: a => a.phoneNumber },
      { label: 'Created', render: a => dateTime(a.createdAt) },
      { label: 'Last sign-in', render: a => (a.lastLoginAt ? dateTime(a.lastLoginAt) : 'never') },
      { label: 'Enquiries', align: 'right', render: a => String(a.enquiries) },
      {
        label: '',
        render: a => h('div', { class: 'actions' },
          h('button', { class: 'btn btn-small', type: 'button', text: 'New password', onclick: () => openReset(a) }),
          h('button', { class: 'btn btn-small', type: 'button', text: 'Delete', onclick: event => remove(a, event.currentTarget) })),
      },
    ], accounts, 'No website accounts match.'));
  }

  function openReset(a) {
    const password = h('input', { type: 'text', maxlength: 64, autocomplete: 'off', value: randomPassword() });
    const status = statusLine();
    const generate = h('button', { class: 'btn btn-small', type: 'button', text: 'Make another', onclick: () => { password.value = randomPassword(); } });
    const save = h('button', { class: 'btn btn-primary', type: 'button', text: 'Set this password' });
    const cancel = h('button', { class: 'btn btn-link', type: 'button', text: 'Cancel', onclick: () => panel.replaceChildren() });

    save.addEventListener('click', async () => {
      const value = password.value;
      if (value.length < 8) {
        status.fail('The password must be at least 8 characters.');
        return;
      }
      if (!window.confirm('Set this new password for ' + a.fullName + '? They will be signed out everywhere.')) return;
      save.disabled = true;
      status.clear();
      try {
        await api('POST', '/api/v1/site-accounts/' + a.id + '/password', { newPassword: value });
        panel.replaceChildren(card('Password changed for ' + a.fullName,
          h('p', {}, 'Their new password is: ', h('strong', { text: value })),
          h('p', { class: 'hint', text: 'Give it to them privately (by phone or SMS). They were signed out everywhere, and this screen will not show it again.' }),
          h('div', { class: 'actions' }, h('button', { class: 'btn', type: 'button', text: 'Close', onclick: () => panel.replaceChildren() }))));
        listStatus.ok('New password set for ' + a.fullName + '.');
      } catch (err) {
        status.fail(err.message);
        save.disabled = false;
      }
    });

    panel.replaceChildren(card('New password for ' + a.fullName + ' (' + a.email + ')',
      h('p', { class: 'hint', text: 'Use this when the client cannot use the SMS code. You choose the password, then tell it to them.' }),
      field('New password', password),
      status.el,
      h('div', { class: 'actions' }, save, generate, cancel)));
    panel.scrollIntoView({ behavior: 'smooth', block: 'start' });
  }

  async function remove(a, button) {
    const question = 'Delete the website account of ' + a.fullName + ' (' + a.email + ')? '
      + 'They will be signed out and cannot sign in again. Enquiries they already sent are kept. This cannot be undone.';
    if (!window.confirm(question)) return;
    button.disabled = true;
    listStatus.clear();
    try {
      await api('DELETE', '/api/v1/site-accounts/' + a.id);
      listStatus.ok('The account of ' + a.fullName + ' was deleted.');
      await load();
    } catch (err) {
      listStatus.fail(err.message);
      button.disabled = false;
    }
  }

  const refresh = () => load().catch(err => listStatus.fail(err.message));
  search.addEventListener('input', () => {
    clearTimeout(timer);
    timer = setTimeout(() => { pager.reset(); refresh(); }, 300);
  });
  await load();

  el.append(
    h('h1', { text: 'Website accounts' }),
    h('p', { class: 'muted', text: 'People who created an account on the public website to enquire about homes. They are separate from tenants and staff. Only an administrator can set a new password or delete an account.' }),
    panel,
    card(null, h('div', { class: 'toolbar' }, field('Search', search)), listStatus.el, totals, listBox, pager.el));
}
