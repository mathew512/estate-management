import { api } from '../api.js';
import { h, card, stat, table, badge, field, statusLine, money, date, monthLabel } from '../ui.js';

const CAN_EDIT = ['ADMIN', 'ACCOUNTANT'];

export async function renderInvoice(el, user, params) {
  const canEdit = CAN_EDIT.includes(user.role);
  const actionStatus = statusLine();
  const body = h('div', {});

  function paymentForm(invoice) {
    const amount = h('input', {
      type: 'number', required: true, min: '0.01', max: String(invoice.balance), step: '0.01',
      value: String(invoice.balance),
    });
    const method = h('select', {}, [['BANK', 'Bank transfer'], ['CASH', 'Cash']]
      .map(([value, label]) => h('option', { value, text: label })));
    const reference = h('input', { type: 'text', maxlength: 100, placeholder: 'Slip or receipt number' });
    const submit = h('button', { type: 'submit', class: 'btn btn-primary', text: 'Record payment' });

    return h('form', {
      onsubmit: async event => {
        event.preventDefault();
        actionStatus.clear();
        const value = Number(amount.value);
        if (!window.confirm('Record a ' + method.value.toLowerCase() + ' payment of ' + money(value) + '?')) return;

        submit.disabled = true;
        try {
          await api('POST', '/api/v1/payments/manual', {
            invoiceId: params.id,
            amount: value,
            method: method.value,
            reference: reference.value.trim() || null,
          });
          actionStatus.ok('Payment of ' + money(value) + ' recorded.');
          await load();
        } catch (err) {
          actionStatus.fail(err.message);
          submit.disabled = false;
        }
      },
    },
      h('div', { class: 'form-row' },
        field('Amount (KSh)', amount),
        field('Method', method),
        field('Reference (optional)', reference)),
      submit);
  }

  function penaltyForm() {
    const amount = h('input', { type: 'number', required: true, min: '0.01', step: '0.01' });
    const submit = h('button', { type: 'submit', class: 'btn', text: 'Add penalty' });

    return h('form', {
      onsubmit: async event => {
        event.preventDefault();
        actionStatus.clear();
        const value = Number(amount.value);
        if (!window.confirm('Add a penalty of ' + money(value) + '? This raises what the tenant owes.')) return;

        submit.disabled = true;
        try {
          await api('PATCH', '/api/v1/invoices/' + params.id + '/penalty', { penaltyAmount: value });
          actionStatus.ok('Penalty of ' + money(value) + ' added.');
          await load();
        } catch (err) {
          actionStatus.fail(err.message);
          submit.disabled = false;
        }
      },
    },
      h('div', { class: 'form-row' }, field('Penalty (KSh)', amount)),
      submit);
  }

  function build(invoice, payments) {
    const parts = [
      h('h1', { text: 'Invoice for ' + monthLabel(invoice.periodMonth) }),
      h('p', { class: 'muted', text: invoice.propertyName + ' / ' + invoice.unitNumber + ' - ' + invoice.tenantName }),
      h('div', { class: 'stats' },
        stat('Total', money(invoice.totalAmount), 'Due ' + date(invoice.dueDate)),
        stat('Paid', money(invoice.amountPaid)),
        stat('Balance', money(invoice.balance)),
        stat('Status', invoice.status.replace(/_/g, ' ').toLowerCase())),
      h('div', { class: 'two-col' },
        card('Breakdown', table([
          { label: 'Item', render: r => r.label },
          { label: 'Amount', align: 'right', render: r => money(r.amount) },
        ], [
          { label: 'Rent', amount: invoice.rentAmount },
          { label: 'Utilities', amount: invoice.utilityAmount },
          { label: 'Penalties', amount: invoice.penaltyAmount },
          { label: 'Total', amount: invoice.totalAmount },
        ])),
        card('Payments', table([
          { label: 'Date', render: p => date(p.paidAt || p.createdAt) },
          { label: 'Method', render: p => p.method },
          { label: 'Amount', align: 'right', render: p => money(p.amount) },
          { label: 'Status', render: p => badge(p.status) },
          { label: 'Reference', render: p => p.mpesaReceiptNumber || p.reference || '' },
        ], payments, 'No payments recorded yet.'))),
    ];

    if (canEdit && invoice.balance > 0) parts.push(card('Record a payment', paymentForm(invoice)));
    if (canEdit && invoice.status !== 'PAID') parts.push(card('Add a penalty', penaltyForm()));
    return parts;
  }

  async function load() {
    const [invoice, payments] = await Promise.all([
      api('GET', '/api/v1/invoices/' + params.id),
      api('GET', '/api/v1/invoices/' + params.id + '/payments'),
    ]);
    body.replaceChildren(...build(invoice, payments));
  }
  await load();

  el.append(
    h('p', { class: 'back' }, h('a', { href: '#/invoices', text: '\u2190 All invoices' })),
    actionStatus.el,
    body);
}
