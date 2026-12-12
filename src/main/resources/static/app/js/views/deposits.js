import { api } from '../api.js';
import { h, card, table, badge, field, statusLine, createPager, money, date } from '../ui.js';

const VIEWS = [
  ['TO_REFUND', 'To settle (lease ended)'],
  ['MISSING', 'Not fully received'],
  ['ALL', 'All deposits'],
];
const PAGE = 50;

export async function renderDeposits(el) {
  const counts = await api('GET', '/api/v1/payments/deposits/attention-count');

  const view = h('select', {}, VIEWS.map(([value, label]) => h('option', { value, text: label })));
  view.value = counts.count > 0 ? 'TO_REFUND' : 'MISSING';
  const search = h('input', { type: 'search', placeholder: 'Tenant, unit or property', maxlength: 60 });
  const listStatus = statusLine();
  const totals = h('p', { class: 'totals' });
  const listBox = h('div', {});
  let seq = 0;
  let timer = null;
  const pager = createPager(PAGE, () => refresh());

  async function load() {
    const run = ++seq;
    const params = new URLSearchParams({ view: view.value, limit: String(pager.size), offset: String(pager.offset) });
    if (search.value.trim()) params.set('q', search.value.trim());

    const items = await api('GET', '/api/v1/payments/deposits?' + params.toString());
    if (run !== seq) return;

    const total = items.total === undefined ? items.length : items.total;
    pager.update(total, items.length);
    totals.textContent = total + ' lease(s) match.';

    listBox.replaceChildren(table([
      { label: 'Tenant', render: d => d.tenantName },
      { label: 'Home', render: d => d.propertyName + ' / ' + d.unitNumber },
      { label: 'Lease', render: d => [badge(d.leaseStatus), ' ', date(d.startDate) + (d.endDate ? ' to ' + date(d.endDate) : '')] },
      { label: 'Agreed', align: 'right', render: d => money(d.expected) },
      { label: 'Received', align: 'right', render: d => money(d.received) },
      { label: 'Held', align: 'right', render: d => money(d.held) },
      { label: '', render: d => h('a', { href: '#/deposits/' + d.leaseId, text: 'Open' }) },
    ], items, view.value === 'TO_REFUND' ? 'No ended lease is holding a deposit.' : 'No deposits match.'));
  }

  const refresh = () => load().catch(err => listStatus.fail(err.message));
  const filtersChanged = () => { pager.reset(); refresh(); };
  view.addEventListener('change', filtersChanged);
  search.addEventListener('input', () => {
    clearTimeout(timer);
    timer = setTimeout(filtersChanged, 300);
  });
  await load();

  el.append(
    h('h1', { text: 'Deposits' }),
    h('p', { class: 'muted', text: 'The deposit each lease asks for, what has been received, and what is left to settle once the lease ends. A deposit that was collected before this page existed has to be recorded once, from the lease\'s page.' }),
    card(null,
      h('div', { class: 'toolbar' }, field('Show', view), field('Search', search)),
      listStatus.el, totals, listBox, pager.el));
}
