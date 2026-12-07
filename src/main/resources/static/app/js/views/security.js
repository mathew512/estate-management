import { api } from '../api.js';
import { h, card, table, field, statusLine, dateTime } from '../ui.js';

const KINDS = [['ALL', 'All'], ['LOGIN_FAILED', 'Failed logins'], ['LOGIN_BLOCKED', 'Blocked']];
const LABELS = { LOGIN_FAILED: 'Failed login', LOGIN_BLOCKED: 'Blocked' };

export async function renderSecurity(el) {
  const kind = h('select', {}, KINDS.map(([value, label]) => h('option', { value, text: label })));
  const listStatus = statusLine();
  const count = h('p', { class: 'totals' });
  const listBox = h('div', {});
  let seq = 0;

  async function load() {
    const run = ++seq;
    listStatus.clear();
    const params = new URLSearchParams({ limit: '200' });
    if (kind.value !== 'ALL') params.set('kind', kind.value);

    const events = await api('GET', '/api/v1/security-events?' + params.toString());
    if (run !== seq) return;

    count.textContent = events.length + ' event(s), newest first';
    listBox.replaceChildren(table([
      { label: 'When', render: e => dateTime(e.occurredAt) },
      { label: 'Event', render: e => LABELS[e.kind] || e.kind },
      {
        label: 'Account',
        render: e => (e.knownAccount ? e.account : (e.account ? e.account + ' (no such account)' : '-')),
      },
      { label: 'Address', render: e => e.ipAddress || '-' },
      { label: 'Detail', render: e => h('span', { class: 'wrap-text', text: e.detail }) },
    ], events, 'Nothing recorded.'));
  }

  const refresh = () => load().catch(err => listStatus.fail(err.message));
  kind.addEventListener('change', refresh);
  await load();

  el.append(
    h('h1', { text: 'Security log' }),
    h('p', { class: 'muted', text: 'Failed logins and blocked attempts, with the address they came from. Passwords are never recorded. Entries are deleted automatically after 90 days.' }),
    card(null,
      h('div', { class: 'toolbar' }, field('Show', kind), h('button', { class: 'btn', text: 'Refresh', onclick: refresh })),
      listStatus.el, count, listBox));
}
