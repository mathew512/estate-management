import { api } from '../api.js';
import { h, statusLine, money, date, monthLabel } from '../ui.js';

const METHOD_NAME = { MPESA: 'M-Pesa', BANK: 'Bank transfer', CASH: 'Cash', CREDIT: 'Credit balance', DEPOSIT: 'Deposit' };

function row(label, value) {
  return h('div', { class: 'receipt-row' },
    h('span', { class: 'receipt-label', text: label }),
    h('span', { class: 'receipt-value', text: value }));
}

export async function renderReceipt(el, user, params) {
  const isTenant = user.role === 'TENANT';
  const path = isTenant
    ? '/api/v1/me/payments/' + params.id + '/receipt'
    : '/api/v1/payments/ledger/' + params.id + '/receipt';
  const r = await api('GET', path);

  el.append(
    h('p', { class: 'back no-print' }, h('a', { href: isTenant ? '#/my-home' : '#/payments', text: '\u2190 Back' })),
    h('div', { class: 'actions no-print' },
      h('button', { class: 'btn btn-primary', type: 'button', text: 'Print or save as PDF', onclick: () => window.print() })),
    h('div', { class: 'paper' },
      h('div', { class: 'org' },
        h('h2', { text: r.companyName }),
        r.companyContact ? h('p', { class: 'muted', text: r.companyContact }) : null),
      h('h1', { text: 'Payment receipt' }),
      h('div', { class: 'receipt-amount', text: money(r.amount) }),
      row('Receipt number', r.receiptNumber),
      row('Date', date(r.issuedAt)),
      row('Received from', r.tenantName),
      row('For', r.propertyName + ' / ' + r.unitNumber + ', ' + monthLabel(r.periodMonth)),
      row('Method', METHOD_NAME[r.method] || r.method),
      r.reference ? row('Reference', r.reference) : null,
      h('h2', { class: 'receipt-sub', text: 'Invoice position as at ' + date(r.asOf) }),
      row('Invoice total', money(r.invoiceTotal)),
      row('Paid to date', money(r.invoicePaid)),
      row('Balance', money(r.invoiceBalance)),
      h('p', { class: 'muted small', text: 'This receipt confirms a payment received. Thank you.' })));
}
