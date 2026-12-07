import { api } from '../api.js';
import { h, card, table, badge, field, statusLine, createPager, date } from '../ui.js';

const FILTERS = [
  ['OPEN', 'Open'], ['ALL', 'All'], ['PENDING', 'Pending'],
  ['IN_PROGRESS', 'In progress'], ['RESOLVED', 'Resolved'], ['CLOSED', 'Closed'],
];
const CATEGORIES = ['PLUMBING', 'ELECTRICAL', 'WATER', 'STRUCTURAL', 'SECURITY', 'NOISE', 'CLEANING', 'OTHER'];
const PRIORITIES = ['LOW', 'NORMAL', 'HIGH', 'URGENT'];
const PAGE = 25;

const nice = value => value.charAt(0) + value.slice(1).toLowerCase().replace(/_/g, ' ');

export async function renderComplaints(el) {
  const filter = h('select', {}, FILTERS.map(([value, label]) => h('option', { value, text: label })));
  const search = h('input', { type: 'search', placeholder: 'Tenant, unit, property or title', maxlength: 60 });
  const listStatus = statusLine();
  const listBox = h('div', {});
  let seq = 0;
  let timer = null;
  const pager = createPager(PAGE, () => refresh());

  async function load() {
    const run = ++seq;
    const params = new URLSearchParams();
    if (filter.value === 'OPEN') params.set('open', 'true');
    else if (filter.value !== 'ALL') params.set('status', filter.value);
    if (search.value.trim()) params.set('q', search.value.trim());
    params.set('limit', String(pager.size));
    params.set('offset', String(pager.offset));

    const complaints = await api('GET', '/api/v1/complaints?' + params.toString());
    if (run !== seq) return;

    pager.update(complaints.total === undefined ? complaints.length : complaints.total, complaints.length);
    listBox.replaceChildren(table([
      { label: 'Logged', render: c => date(c.createdAt) },
      { label: 'Unit', render: c => c.propertyName + ' / ' + c.unitNumber },
      { label: 'Tenant', render: c => c.tenantName },
      { label: 'Title', render: c => h('a', { href: '#/complaints/' + c.id, text: c.title }) },
      { label: 'Category', render: c => nice(c.category) },
      { label: 'Priority', render: c => badge(c.priority) },
      { label: 'Status', render: c => badge(c.status) },
      { label: 'Assigned to', render: c => c.assignedToName || h('span', { class: 'muted', text: 'Unassigned' }) },
    ], complaints, 'No complaints match these filters.'));
  }

  const refresh = () => load().catch(err => listStatus.fail(err.message));
  const filtersChanged = () => { pager.reset(); refresh(); };
  filter.addEventListener('change', filtersChanged);
  search.addEventListener('input', () => {
    clearTimeout(timer);
    timer = setTimeout(filtersChanged, 300);
  });
  await load();

  el.append(
    h('h1', { text: 'Complaints' }),
    card(null, h('div', { class: 'toolbar' }, field('Show', filter), field('Search', search)), listStatus.el, listBox, pager.el));

  // ---- log a complaint for a tenant, for example one that was phoned in ----
  const leases = await api('GET', '/api/v1/leases?status=ACTIVE');
  if (leases.length === 0) {
    el.append(card('Log a complaint for a tenant', h('p', { class: 'muted', text: 'There are no active leases yet.' })));
    return;
  }

  const lease = h('select', { required: true }, leases.map(l =>
    h('option', { value: l.id, text: l.propertyName + ' / ' + l.unitNumber + ' - ' + l.tenantName })));
  const category = h('select', {}, CATEGORIES.map(c => h('option', { value: c, text: nice(c) })));
  const priority = h('select', {}, PRIORITIES.map(p => h('option', { value: p, text: nice(p) })));
  priority.value = 'NORMAL';
  const title = h('input', { type: 'text', required: true, maxlength: 150 });
  const description = h('textarea', { rows: 4, required: true });
  const formStatus = statusLine();
  const submit = h('button', { type: 'submit', class: 'btn btn-primary', text: 'Log complaint' });

  const form = h('form', {
    onsubmit: async event => {
      event.preventDefault();
      formStatus.clear();
      submit.disabled = true;
      try {
        const chosen = leases.find(l => l.id === lease.value);
        await api('POST', '/api/v1/complaints', {
          unitId: chosen.unitId,
          tenantId: chosen.tenantId,
          category: category.value,
          priority: priority.value,
          title: title.value.trim(),
          description: description.value.trim(),
        });
        formStatus.ok('Complaint logged.');
        title.value = '';
        description.value = '';
        await load();
      } catch (err) {
        formStatus.fail(err.message);
      } finally {
        submit.disabled = false;
      }
    },
  },
    h('div', { class: 'form-row' },
      field('Unit and tenant', lease),
      field('Category', category),
      field('Priority', priority)),
    field('Title', title),
    field('Details', description),
    formStatus.el,
    submit);

  el.append(card('Log a complaint for a tenant', form));
}
