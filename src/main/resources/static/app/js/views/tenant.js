import { api } from '../api.js';
import { h, card, table, badge, field, statusLine, money, date, monthLabel } from '../ui.js';

const CATEGORIES = ['PLUMBING', 'ELECTRICAL', 'WATER', 'STRUCTURAL', 'SECURITY', 'NOISE', 'CLEANING', 'OTHER'];

async function pay(button, invoice, status) {
  const question = 'Send an M-Pesa payment prompt for ' + money(invoice.balance) + ' to your registered phone number?';
  if (!window.confirm(question)) return;

  button.disabled = true;
  status.clear();
  try {
    const result = await api('POST', '/api/v1/me/invoices/' + invoice.id + '/pay');
    status.ok(result.message);
  } catch (err) {
    status.fail(err.message);
  } finally {
    button.disabled = false;
  }
}

export async function renderTenantHome(el) {
  const invoices = await api('GET', '/api/v1/me/invoices');

  const payStatus = statusLine();
  const invoiceTable = table([
    { label: 'Month', render: i => monthLabel(i.periodMonth) },
    { label: 'Unit', render: i => i.unitNumber },
    { label: 'Due', render: i => date(i.dueDate) },
    { label: 'Total', align: 'right', render: i => money(i.totalAmount) },
    { label: 'Paid', align: 'right', render: i => money(i.amountPaid) },
    { label: 'Balance', align: 'right', render: i => money(i.balance) },
    { label: 'Status', render: i => badge(i.status) },
    {
      label: '',
      render: i => i.balance > 0
        ? h('button', {
            class: 'btn btn-primary btn-small',
            text: 'Pay with M-Pesa',
            onclick: event => pay(event.currentTarget, i, payStatus),
          })
        : null,
    },
  ], invoices, 'You have no invoices yet.');

  const complaintsBox = h('div', {});
  async function loadComplaints() {
    const list = await api('GET', '/api/v1/me/complaints');
    complaintsBox.replaceChildren(table([
      { label: 'Logged', render: c => date(c.createdAt) },
      { label: 'Category', render: c => c.category },
      { label: 'Title', render: c => c.title },
      { label: 'Status', render: c => badge(c.status) },
      { label: 'Resolution', render: c => c.resolutionNotes || '' },
    ], list, 'You have not reported any problems.'));
  }
  await loadComplaints();

  const category = h('select', {}, CATEGORIES.map(c =>
    h('option', { value: c, text: c.charAt(0) + c.slice(1).toLowerCase() })));
  const title = h('input', { type: 'text', maxlength: 150, required: true });
  const description = h('textarea', { rows: 4, required: true });
  const formStatus = statusLine();
  const submit = h('button', { type: 'submit', class: 'btn btn-primary', text: 'Send report' });

  const form = h('form', {
    class: 'form',
    onsubmit: async event => {
      event.preventDefault();
      formStatus.clear();
      submit.disabled = true;
      try {
        await api('POST', '/api/v1/me/complaints', {
          category: category.value,
          title: title.value.trim(),
          description: description.value.trim(),
        });
        title.value = '';
        description.value = '';
        formStatus.ok('Thank you. Your report has been logged.');
        await loadComplaints();
      } catch (err) {
        formStatus.fail(err.message);
      } finally {
        submit.disabled = false;
      }
    },
  },
    field('Category', category),
    field('Title', title),
    field('Details', description),
    formStatus.el,
    submit);

  el.append(
    h('h1', { text: 'My home' }),
    card('My invoices', payStatus.el, invoiceTable),
    card('Report a problem', form),
    card('My reports', complaintsBox));
}
