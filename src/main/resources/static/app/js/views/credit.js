import { api } from '../api.js';
import { h, card, table, field, statusLine, money, dateTime, monthLabel } from '../ui.js';

const KIND = {
  OVERPAYMENT: 'Overpayment held',
  APPLIED: 'Used for an invoice',
  REFUNDED: 'Refunded to the tenant',
  ADJUSTMENT: 'Adjustment',
};

export async function renderCredit(el) {
  const listStatus = statusLine();
  const listBox = h('div', {});
  const panel = h('div', {});

  function actionsFor(t) {
    const buttons = [];
    if (t.openInvoices > 0) {
      buttons.push(h('button', {
        class: 'btn btn-small btn-primary', type: 'button', text: 'Apply now',
        onclick: async event => {
          const button = event.currentTarget;
          button.disabled = true;
          listStatus.clear();
          try {
            const result = await api('POST', '/api/v1/payments/credit/tenants/' + t.tenantId + '/apply');
            listStatus.ok(money(result.applied) + ' of ' + t.tenantName + "'s credit was applied to unpaid invoices.");
            await load();
          } catch (err) {
            listStatus.fail(err.message);
            button.disabled = false;
          }
        },
      }));
    }
    buttons.push(h('button', { class: 'btn btn-small', type: 'button', text: 'Refund', onclick: () => openRefund(t) }));
    buttons.push(h('button', { class: 'btn btn-small', type: 'button', text: 'History', onclick: () => openHistory(t) }));
    return h('div', { class: 'actions' }, buttons);
  }

  async function load() {
    const holders = await api('GET', '/api/v1/payments/credit');
    listBox.replaceChildren(table([
      { label: 'Tenant', render: t => t.tenantName },
      { label: 'Credit', align: 'right', render: t => money(t.balance) },
      { label: 'Unpaid invoices', align: 'right', render: t => String(t.openInvoices) },
      { label: 'Last change', render: t => dateTime(t.lastEntry) },
      { label: '', render: t => actionsFor(t) },
    ], holders, 'No tenant holds any credit.'));
  }

  function openRefund(t) {
    const amount = h('input', { type: 'number', min: '0.01', step: '0.01', required: true, value: String(t.balance) });
    const note = h('textarea', { rows: 3, maxlength: 500, placeholder: 'How and when it was paid, for example: sent by M-Pesa on 12 Dec, ref QXY12' });
    const status = statusLine();
    const save = h('button', { class: 'btn btn-primary', type: 'button', text: 'Record the refund' });
    save.addEventListener('click', async () => {
      if (!note.value.trim()) {
        status.fail('Write a note saying how and when the money was paid back.');
        return;
      }
      if (!window.confirm('Record a refund of ' + money(Number(amount.value)) + ' to ' + t.tenantName + '? This does not send any money; pay it first, then record it here.')) return;
      save.disabled = true;
      status.clear();
      try {
        await api('POST', '/api/v1/payments/credit/tenants/' + t.tenantId + '/refund', { amount: Number(amount.value), note: note.value.trim() });
        panel.replaceChildren();
        listStatus.ok('Refund recorded.');
        await load();
      } catch (err) {
        status.fail(err.message);
        save.disabled = false;
      }
    });
    panel.replaceChildren(card('Refund credit to ' + t.tenantName,
      h('p', { class: 'hint', text: 'This system does not send the money. Pay the tenant yourself (M-Pesa or bank), then record it here so the balance is correct.' }),
      field('Amount (KSh), at most ' + money(t.balance), amount),
      field('Note (required)', note),
      status.el,
      h('div', { class: 'actions' }, save, h('button', { class: 'btn btn-link', type: 'button', text: 'Cancel', onclick: () => panel.replaceChildren() }))));
    panel.scrollIntoView({ behavior: 'smooth', block: 'start' });
  }

  async function openHistory(t) {
    try {
      const history = await api('GET', '/api/v1/payments/credit/tenants/' + t.tenantId);
      panel.replaceChildren(card('Credit history: ' + history.tenantName,
        h('p', {}, 'Balance now: ', h('strong', { text: money(history.balance) })),
        table([
          { label: 'When', render: e => dateTime(e.createdAt) },
          { label: 'What', render: e => (KIND[e.kind] || e.kind) + (e.invoiceMonth ? ' (' + monthLabel(e.invoiceMonth) + ')' : '') },
          { label: 'Amount', align: 'right', render: e => money(e.amount) },
          { label: 'By', render: e => e.createdBy || 'automatic' },
          { label: 'Note', render: e => h('span', { class: 'wrap-text', text: e.note || '' }) },
        ], history.entries, 'Nothing recorded.'),
        h('div', { class: 'actions' }, h('button', { class: 'btn btn-link', type: 'button', text: 'Close', onclick: () => panel.replaceChildren() }))));
      panel.scrollIntoView({ behavior: 'smooth', block: 'start' });
    } catch (err) {
      listStatus.fail(err.message);
    }
  }

  await load();

  el.append(
    h('h1', { text: 'Tenant credit' }),
    h('p', { class: 'muted', text: 'Money held for tenants because it had no unpaid invoice to go to. It pays their invoices automatically, oldest first, and can be refunded. Hold a Paybill overpayment as credit from the Paybill and Till page.' }),
    panel,
    card(null, listStatus.el, listBox));
}
