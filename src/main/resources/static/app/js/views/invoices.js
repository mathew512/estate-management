import { api } from '../api.js';
import { h, card, table, badge, field, statusLine, monthPicker, createPager, money, date, monthLabel } from '../ui.js';

const STATUSES = [
  ['ALL', 'All'], ['PENDING', 'Pending'], ['PARTIALLY_PAID', 'Partially paid'], ['OVERDUE', 'Overdue'], ['PAID', 'Paid'],
];
const PAGE = 50;

export async function renderInvoices(el, user) {
  const status = h('select', {}, STATUSES.map(([value, label]) => h('option', { value, text: label })));
  const month = monthPicker({ allowAny: true });
  const search = h('input', { type: 'search', placeholder: 'Tenant, unit or property', maxlength: 60 });
  const listStatus = statusLine();
  const totals = h('p', { class: 'totals' });
  const listBox = h('div', {});
  let seq = 0;
  let timer = null;
  const pager = createPager(PAGE, () => refresh());

  async function load() {
    const run = ++seq;
    const params = new URLSearchParams();
    if (status.value !== 'ALL') params.set('status', status.value);
    if (month.value) params.set('month', month.value + '-01');
    if (search.value.trim()) params.set('q', search.value.trim());
    params.set('limit', String(pager.size));
    params.set('offset', String(pager.offset));

    const invoices = await api('GET', '/api/v1/invoices?' + params.toString());
    if (run !== seq) return;

    const total = invoices.total === undefined ? invoices.length : invoices.total;
    pager.update(total, invoices.length);

    const invoiced = invoices.reduce((sum, i) => sum + i.totalAmount, 0);
    const outstanding = invoices.reduce((sum, i) => sum + i.balance, 0);
    totals.textContent = total + ' invoice(s) match. On this page: invoiced ' + money(invoiced)
      + ', outstanding ' + money(outstanding) + '.';

    listBox.replaceChildren(table([
      { label: 'Month', render: i => h('a', { href: '#/invoices/' + i.id, text: monthLabel(i.periodMonth) }) },
      { label: 'Unit', render: i => i.propertyName + ' / ' + i.unitNumber },
      { label: 'Tenant', render: i => i.tenantName },
      { label: 'Due', render: i => date(i.dueDate) },
      { label: 'Total', align: 'right', render: i => money(i.totalAmount) },
      { label: 'Paid', align: 'right', render: i => money(i.amountPaid) },
      { label: 'Balance', align: 'right', render: i => money(i.balance) },
      { label: 'Status', render: i => badge(i.status) },
    ], invoices, 'No invoices match these filters.'));
  }

  const refresh = () => load().catch(err => listStatus.fail(err.message));
  const filtersChanged = () => { pager.reset(); refresh(); };
  status.addEventListener('change', filtersChanged);
  month.onChange(filtersChanged);
  search.addEventListener('input', () => {
    clearTimeout(timer);
    timer = setTimeout(filtersChanged, 300);
  });
  await load();

  el.append(
    h('h1', { text: 'Invoices' }),
    card(null,
      h('div', { class: 'toolbar' }, field('Status', status), field('Month', month.el), field('Search', search)),
      listStatus.el, totals, listBox, pager.el));

  if (user.role !== 'ADMIN') return;

  // ---- administrator tools: the same jobs the scheduler runs ----
  const genMonth = monthPicker({ allowAny: false });
  const toolStatus = statusLine();
  const genButton = h('button', { class: 'btn btn-primary', text: 'Generate invoices' });
  const sweepButton = h('button', { class: 'btn', text: 'Mark overdue invoices now' });

  genButton.addEventListener('click', async () => {
    const chosen = genMonth.value;
    const question = 'Create invoices for ' + monthLabel(chosen + '-01')
      + ' for every active lease that does not have one yet? Each tenant is sent an SMS.';
    if (!window.confirm(question)) return;

    genButton.disabled = true;
    toolStatus.clear();
    try {
      const result = await api('POST', '/api/v1/billing/run-monthly-invoices?month=' + chosen + '-01');
      toolStatus.ok(result.invoicesCreated + ' invoice(s) created for ' + monthLabel(result.month) + '.');
      await load();
    } catch (err) {
      toolStatus.fail(err.message);
    } finally {
      genButton.disabled = false;
    }
  });

  sweepButton.addEventListener('click', async () => {
    if (!window.confirm('Mark every unpaid invoice past its due date as overdue? Each tenant is sent a reminder SMS.')) return;

    sweepButton.disabled = true;
    toolStatus.clear();
    try {
      const result = await api('POST', '/api/v1/billing/run-overdue-sweep');
      toolStatus.ok(result.invoicesFlaggedOverdue + ' invoice(s) marked overdue.');
      await load();
    } catch (err) {
      toolStatus.fail(err.message);
    } finally {
      sweepButton.disabled = false;
    }
  });

  el.append(card('Administrator tools',
    h('p', { class: 'muted', text: 'These run automatically (invoices on the 1st, overdue checks daily). Use them to run a job by hand.' }),
    h('div', { class: 'toolbar' }, field('Month', genMonth.el), genButton),
    h('div', { class: 'toolbar' }, sweepButton),
    toolStatus.el));
}
