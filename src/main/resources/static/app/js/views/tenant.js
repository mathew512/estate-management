import { api } from '../api.js';
import { h, card, table, badge, field, statusLine, money, date, monthLabel } from '../ui.js';

const CATEGORIES = ['PLUMBING', 'ELECTRICAL', 'WATER', 'STRUCTURAL', 'SECURITY', 'NOISE', 'CLEANING', 'OTHER'];
const METHOD_NAME = { MPESA: 'M-Pesa', BANK: 'Bank transfer', CASH: 'Cash', CREDIT: 'Credit balance', DEPOSIT: 'Deposit' };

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

/** How to pay by Paybill or Till. Shown only when the business has set its numbers up. */
function paybillCard(info) {
  if (!info.paybillNumber && !info.tillNumber) return null;

  const parts = [];
  if (info.paybillNumber && info.accounts.length > 0) {
    parts.push(
      h('p', {}, 'Open M-Pesa, choose ', h('strong', { text: 'Lipa na M-Pesa, then Pay Bill' }), '. Business number: ',
        h('strong', { text: info.paybillNumber }), '. For the account number, use the payment code for your home:'),
      table([
        { label: 'Home', render: a => a.property + ' / ' + a.unit },
        { label: 'Account number', render: a => h('strong', { text: a.code }) },
      ], info.accounts));
  }
  if (info.tillNumber) {
    parts.push(h('p', {}, 'Or choose ', h('strong', { text: 'Lipa na M-Pesa, then Buy Goods and Services' }),
      ' and use Till number ', h('strong', { text: info.tillNumber }), '. Pay from the phone number we have on file for you.'));
  }
  parts.push(h('p', { class: 'hint', text: 'Payments by Paybill are applied to your oldest unpaid invoice first, and you are sent a receipt by SMS.' }));
  return card('Pay by Paybill or Till', ...parts);
}

/** Shows credit the tenant holds. Nothing is shown when there is none. */
function creditCard(credit) {
  if (!credit || Number(credit.balance) <= 0) return null;
  return card('Your credit',
    h('p', {}, 'You have ', h('strong', { text: money(credit.balance) }),
      ' in credit. It is applied automatically to your next unpaid invoice.'));
}

export async function renderTenantHome(el) {
  const [invoices, payments, info, credit] = await Promise.all([
    api('GET', '/api/v1/me/invoices'),
    api('GET', '/api/v1/me/payments'),
    api('GET', '/api/v1/me/payment-info'),
    api('GET', '/api/v1/me/credit'),
  ]);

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

  const paymentTable = table([
    { label: 'Date', render: p => date(p.paidAt) },
    { label: 'Receipt', render: p => p.receiptNumber },
    { label: 'For', render: p => p.propertyName + ' / ' + p.unitNumber + ', ' + monthLabel(p.periodMonth) },
    { label: 'Method', render: p => METHOD_NAME[p.method] || p.method },
    { label: 'Amount', align: 'right', render: p => money(p.amount) },
    { label: '', render: p => h('a', { href: '#/receipts/' + p.id, text: 'View receipt' }) },
  ], payments, 'No payments yet.');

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
    card('My invoices',
      payStatus.el,
      invoiceTable,
      h('p', {}, h('a', { href: '#/my-statement', text: 'View my statement' }))),
    creditCard(credit),
    paybillCard(info),
    card('My payments', paymentTable),
    card('Report a problem', form),
    card('My reports', complaintsBox));
}
