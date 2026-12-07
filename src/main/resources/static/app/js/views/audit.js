import { api } from '../api.js';
import { h, card, table, badge, field, statusLine, createPager, dateTime } from '../ui.js';

const UUID = /^[0-9a-fA-F-]{36}$/;
// Only records that have a screen of their own get a link.
const LINKS = { INVOICE: '#/invoices/', COMPLAINT: '#/complaints/', PROPERTY: '#/properties/' };
const nice = value => value.charAt(0) + value.slice(1).toLowerCase().replace(/_/g, ' ');

function recordCell(entry) {
  const label = nice(entry.entityType);
  if (entry.entityLabel) return label + ': ' + entry.entityLabel;
  if (entry.entityId && UUID.test(entry.entityId) && LINKS[entry.entityType]) {
    return h('a', { href: LINKS[entry.entityType] + entry.entityId, text: label });
  }
  return label;
}

export async function renderAudit(el) {
  const filters = await api('GET', '/api/v1/audit/filters');

  const action = h('select', {},
    h('option', { value: '', text: 'Any action' }),
    filters.actions.map(a => h('option', { value: a, text: nice(a) })));
  const type = h('select', {},
    h('option', { value: '', text: 'Any record' }),
    filters.entityTypes.map(t => h('option', { value: t, text: nice(t) })));
  const record = h('input', { type: 'text', placeholder: 'Paste a record id', maxlength: 64 });
  const from = h('input', { type: 'date' });
  const to = h('input', { type: 'date' });
  const size = h('select', {}, ['50', '100', '250'].map(v => h('option', { value: v, text: v + ' per page' })));
  size.value = '100';
  const listStatus = statusLine();
  const count = h('p', { class: 'totals' });
  const listBox = h('div', {});
  let seq = 0;
  let timer = null;
  const pager = createPager(100, () => refresh());

  async function load() {
    const run = ++seq;
    listStatus.clear();
    const params = new URLSearchParams();
    if (action.value) params.set('action', action.value);
    if (type.value) params.set('entityType', type.value);
    if (record.value.trim()) params.set('entityId', record.value.trim());
    if (from.value) params.set('from', from.value);
    if (to.value) params.set('to', to.value);
    params.set('limit', String(pager.size));
    params.set('offset', String(pager.offset));

    const entries = await api('GET', '/api/v1/audit?' + params.toString());
    if (run !== seq) return;

    const total = entries.total === undefined ? entries.length : entries.total;
    pager.update(total, entries.length);
    count.textContent = total + ' entr' + (total === 1 ? 'y' : 'ies') + ', newest first';

    listBox.replaceChildren(table([
      { label: 'When', render: e => dateTime(e.occurredAt) },
      { label: 'Who', render: e => (e.actorRole ? [e.actor, ' ', badge(e.actorRole)] : e.actor) },
      { label: 'Action', render: e => nice(e.action) },
      { label: 'Record', render: e => recordCell(e) },
      {
        label: 'What happened',
        render: e => h('span', { class: 'wrap-text', text: e.summary + (e.subject ? ' (' + e.subject + ')' : '') }),
      },
    ], entries, 'No entries match these filters.'));
  }

  const refresh = () => load().catch(err => listStatus.fail(err.message));
  const filtersChanged = () => { pager.reset(); refresh(); };
  [action, type, from, to].forEach(control => control.addEventListener('change', filtersChanged));
  size.addEventListener('change', () => { pager.setSize(Number(size.value)); refresh(); });
  record.addEventListener('input', () => {
    clearTimeout(timer);
    timer = setTimeout(filtersChanged, 400);
  });
  await load();

  el.append(
    h('h1', { text: 'Audit log' }),
    h('p', { class: 'muted', text: 'Every change to money, tenancy and accounts. Entries cannot be edited or deleted. Names are looked up when you read the log, and an erased account shows as "(removed account)". Failed logins are in the Security log.' }),
    card(null,
      h('div', { class: 'toolbar' },
        field('Action', action), field('Record', type), field('Record id', record),
        field('From', from), field('To', to), field('Show', size)),
      listStatus.el, count, listBox, pager.el));
}
