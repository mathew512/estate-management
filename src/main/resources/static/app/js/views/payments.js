import { api } from '../api.js';
import { h, card, table, badge, field, statusLine, createPager, money, date, dateTime, monthLabel } from '../ui.js';

const SHOW = [
  ['ATTENTION', 'Needs attention'], ['ALL', 'All payments'], ['SUCCESS', 'Successful'],
  ['PENDING', 'Waiting for M-Pesa'], ['FAILED', 'Failed'],
];
const METHODS = [['ALL', 'Any method'], ['MPESA', 'M-Pesa'], ['BANK', 'Bank'], ['CASH', 'Cash'], ['CREDIT', 'Credit balance'], ['DEPOSIT', 'Deposit']];
const METHOD_NAME = { MPESA: 'M-Pesa', BANK: 'Bank', CASH: 'Cash', CREDIT: 'Credit balance', DEPOSIT: 'Deposit' };
const PAGE = 50;

const waitingForMpesa = p => p.method === 'MPESA' && p.status === 'PENDING';

function amountCell(p) {
  if (p.needsReconciliation) {
    const got = p.receivedAmount != null ? p.receivedAmount : p.amount;
    return [money(got), h('div', { class: 'hint', text: 'prompt was for ' + money(p.amount) })];
  }
  return money(p.amount);
}

function statusCell(p) {
  const parts = [badge(p.status)];
  if (p.needsReconciliation) parts.push(' ', h('span', { class: 'badge badge-failed', text: 'not applied' }));
  else if (p.stuck) parts.push(' ', h('span', { class: 'badge badge-overdue', text: 'no answer' }));
  return parts;
}

function detailText(p) {
  if (p.needsReconciliation) return 'Money received but not applied to any invoice. It needs a decision.';
  if (p.reconciledAt) {
    return 'Resolved by ' + (p.reconciledBy || 'staff') + ' on ' + date(p.reconciledAt)
      + (p.reconciliationNote ? ': ' + p.reconciliationNote : '');
  }
  if (waitingForMpesa(p)) {
    const checked = p.checkAttempts > 0
      ? ' Checked with M-Pesa ' + p.checkAttempts + (p.checkAttempts === 1 ? ' time' : ' times')
        + ', last ' + dateTime(p.lastCheckedAt) + '.'
      : '';
    return (p.stuck ? 'No answer from M-Pesa for over 15 minutes.' : 'Waiting for the customer to answer the prompt.') + checked;
  }
  if (p.status === 'FAILED') return p.resultDescription || '';
  if (p.status === 'SUCCESS' && !p.mpesaReceiptNumber && p.method === 'MPESA') {
    return 'Confirmed by M-Pesa. The receipt number is not known yet.';
  }
  return '';
}

export async function renderPayments(el) {
  const counts = await api('GET', '/api/v1/payments/ledger/attention-count');
  const c2b = await api('GET', '/api/v1/payments/c2b/attention-count');
  const c2bNotice = c2b.count > 0
    ? card(null, h('p', {}, h('strong', { text: c2b.count + (c2b.count === 1 ? ' Paybill or Till payment needs' : ' Paybill or Till payments need') + ' matching. ' }), h('a', { href: '#/paybill', text: 'Review them' })))
    : null;

  const show = h('select', {}, SHOW.map(([value, label]) => h('option', { value, text: label })));
  show.value = counts.count > 0 ? 'ATTENTION' : 'ALL';
  const method = h('select', {}, METHODS.map(([value, label]) => h('option', { value, text: label })));
  const from = h('input', { type: 'date' });
  const to = h('input', { type: 'date' });
  const search = h('input', { type: 'search', placeholder: 'Tenant, unit, reference or receipt', maxlength: 60 });
  const listStatus = statusLine();
  const totals = h('p', { class: 'totals' });
  const listBox = h('div', {});
  const panel = h('div', {});
  let seq = 0;
  let timer = null;
  const pager = createPager(PAGE, () => refresh());

  function actionCell(p) {
    if (p.needsReconciliation) {
      return h('button', { class: 'btn btn-small btn-primary', type: 'button', text: 'Resolve', onclick: () => openResolve(p) });
    }
    if (waitingForMpesa(p)) {
      return h('button', {
        class: 'btn btn-small', type: 'button', text: 'Check with M-Pesa',
        onclick: event => checkWithMpesa(p, event.currentTarget),
      });
    }
    if (p.status === 'SUCCESS') return h('a', { href: '#/receipts/' + p.id, text: 'Receipt' });
    return null;
  }

  async function checkWithMpesa(p, button) {
    button.disabled = true;
    listStatus.clear();
    try {
      const result = await api('POST', '/api/v1/payments/ledger/' + p.id + '/check');
      if (result.outcome === 'FAILED') listStatus.fail(result.message);
      else listStatus.ok(result.message);
      await load();
    } catch (err) {
      listStatus.fail(err.message);
      button.disabled = false;
    }
  }

  async function load() {
    const run = ++seq;
    const params = new URLSearchParams();
    if (show.value === 'ATTENTION') params.set('attention', 'true');
    else if (show.value !== 'ALL') params.set('status', show.value);
    if (method.value !== 'ALL') params.set('method', method.value);
    if (from.value) params.set('from', from.value);
    if (to.value) params.set('to', to.value);
    if (search.value.trim()) params.set('q', search.value.trim());
    params.set('limit', String(pager.size));
    params.set('offset', String(pager.offset));

    const payments = await api('GET', '/api/v1/payments/ledger?' + params.toString());
    if (run !== seq) return;

    const total = payments.total === undefined ? payments.length : payments.total;
    pager.update(total, payments.length);
    const sum = payments.filter(p => p.status === 'SUCCESS' && !p.needsReconciliation)
      .reduce((acc, p) => acc + Number(p.amount), 0);
    totals.textContent = total + ' payment(s) match. Successful payments on this page: ' + money(sum) + '.';

    listBox.replaceChildren(table([
      { label: 'When', render: p => dateTime(p.paidAt || p.createdAt) },
      { label: 'Tenant', render: p => p.tenantName },
      { label: 'Invoice', render: p => h('a', { href: '#/invoices/' + p.invoiceId, text: monthLabel(p.periodMonth) + ' - ' + p.propertyName + ' / ' + p.unitNumber }) },
      { label: 'Method', render: p => METHOD_NAME[p.method] || p.method },
      { label: 'Amount', align: 'right', render: p => amountCell(p) },
      { label: 'Reference', render: p => p.mpesaReceiptNumber || p.reference || '' },
      { label: 'Status', render: p => statusCell(p) },
      { label: 'Details', render: p => h('span', { class: 'wrap-text', text: detailText(p) }) },
      { label: '', render: p => actionCell(p) },
    ], payments, show.value === 'ATTENTION' ? 'Nothing needs attention.' : 'No payments match these filters.'));
  }

  async function openResolve(p) {
    const received = p.receivedAmount != null ? Number(p.receivedAmount) : Number(p.amount);
    let candidates;
    try {
      candidates = await api('GET', '/api/v1/payments/ledger/' + p.id + '/candidate-invoices');
    } catch (err) {
      listStatus.fail(err.message);
      return;
    }

    const status = statusLine();
    const choose = h('select', {}, candidates.length
      ? candidates.map(c => h('option', {
          value: c.id,
          text: monthLabel(c.periodMonth) + ' - ' + c.propertyName + ' / ' + c.unitNumber + ' (owes ' + money(c.balance) + ')',
        }))
      : [h('option', { value: '', text: 'This tenant has no open invoices' })]);
    if (candidates.some(c => c.id === p.invoiceId)) choose.value = p.invoiceId;
    const note = h('textarea', { rows: 3, maxlength: 500, placeholder: 'What happened and what you did' });
    const hint = h('p', { class: 'hint' });
    const apply = h('button', { class: 'btn btn-primary', type: 'button', text: 'Apply to this invoice' });
    const handled = h('button', { class: 'btn', type: 'button', text: 'Mark as handled outside the system' });
    const cancel = h('button', { class: 'btn btn-link', type: 'button', text: 'Cancel', onclick: () => panel.replaceChildren() });

    function check() {
      const c = candidates.find(x => x.id === choose.value);
      if (!c) {
        apply.disabled = true;
        hint.textContent = 'Choose an invoice.';
      } else if (Number(c.balance) < received) {
        apply.disabled = true;
        hint.textContent = 'This invoice owes ' + money(c.balance) + ', less than the ' + money(received)
          + ' received. Choose another invoice, or mark the payment as handled outside the system (for example refunded).';
      } else {
        apply.disabled = false;
        hint.textContent = money(received) + ' will be applied to this invoice, and the tenant is sent a receipt by SMS.';
      }
    }
    choose.addEventListener('change', check);
    check();

    apply.addEventListener('click', async () => {
      if (!window.confirm('Apply ' + money(received) + ' to the chosen invoice? This cannot be undone.')) return;
      apply.disabled = true;
      handled.disabled = true;
      status.clear();
      try {
        await api('POST', '/api/v1/payments/ledger/' + p.id + '/reconcile', {
          invoiceId: choose.value,
          note: note.value.trim() || null,
        });
        panel.replaceChildren();
        listStatus.ok('Payment applied. The tenant was sent a receipt.');
        await load();
      } catch (err) {
        status.fail(err.message);
        handled.disabled = false;
        check();
      }
    });

    handled.addEventListener('click', async () => {
      if (!note.value.trim()) {
        status.fail('Write a note first, for example "Refunded to the tenant on 12 Dec".');
        return;
      }
      if (!window.confirm('Mark this payment as handled outside the system? The money will NOT be applied to any invoice.')) return;
      apply.disabled = true;
      handled.disabled = true;
      status.clear();
      try {
        await api('POST', '/api/v1/payments/ledger/' + p.id + '/resolve', { note: note.value.trim() });
        panel.replaceChildren();
        listStatus.ok('Payment marked as handled outside the system.');
        await load();
      } catch (err) {
        status.fail(err.message);
        handled.disabled = false;
        check();
      }
    });

    panel.replaceChildren(card('Resolve this payment',
      h('p', {}, h('strong', { text: money(received) }), ' from ', h('strong', { text: p.tenantName }),
        p.mpesaReceiptNumber ? ' (M-Pesa receipt ' + p.mpesaReceiptNumber + ')' : '',
        ', received ' + dateTime(p.paidAt || p.createdAt) + '.'),
      p.receivedAmount != null && Number(p.receivedAmount) !== Number(p.amount)
        ? h('p', { class: 'hint', text: 'The prompt was for ' + money(p.amount) + ' but ' + money(p.receivedAmount) + ' was received.' })
        : null,
      field('Apply to', choose),
      hint,
      field('Note (required if handled outside the system)', note),
      status.el,
      h('div', { class: 'actions' }, apply, handled, cancel)));
    panel.scrollIntoView({ behavior: 'smooth', block: 'start' });
  }

  const refresh = () => load().catch(err => listStatus.fail(err.message));
  const filtersChanged = () => { pager.reset(); refresh(); };
  [show, method, from, to].forEach(control => control.addEventListener('change', filtersChanged));
  search.addEventListener('input', () => {
    clearTimeout(timer);
    timer = setTimeout(filtersChanged, 300);
  });
  await load();

  el.append(
    h('h1', { text: 'Payments' }),
    h('p', { class: 'muted', text: 'Every payment received. Money that arrives but cannot be applied automatically waits under "Needs attention" until someone decides where it belongs. M-Pesa prompts with no answer are checked with Safaricom every few minutes.' }),
    c2bNotice,
    panel,
    card(null,
      h('div', { class: 'toolbar' },
        field('Show', show), field('Method', method), field('From', from), field('To', to), field('Search', search)),
      listStatus.el, totals, listBox, pager.el));
}
