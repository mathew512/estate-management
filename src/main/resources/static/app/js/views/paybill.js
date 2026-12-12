import { api } from '../api.js';
import { h, card, table, field, statusLine, createPager, money, monthLabel, dateTime } from '../ui.js';

const SHOW = [
  ['ATTENTION', 'Needs matching'], ['ALL', 'All'], ['APPLIED', 'Applied'],
  ['PARTIAL', 'Partly applied'], ['UNMATCHED', 'Not matched'], ['RESOLVED', 'Resolved by staff'],
];
const PAGE = 50;

const BADGE = { APPLIED: 'badge-success', RESOLVED: 'badge-success', PARTIAL: 'badge-pending', UNMATCHED: 'badge-failed', RECEIVED: 'badge-pending' };
const LABEL = { APPLIED: 'applied', RESOLVED: 'resolved', PARTIAL: 'partly applied', UNMATCHED: 'not matched', RECEIVED: 'processing' };

const statusBadge = s => h('span', { class: 'badge ' + (BADGE[s] || ''), text: LABEL[s] || s.toLowerCase() });
const waiting = p => p.status === 'PARTIAL' || p.status === 'UNMATCHED';

export async function renderPaybill(el, user) {
  const [setup, counts] = await Promise.all([
    api('GET', '/api/v1/payments/c2b/setup'),
    api('GET', '/api/v1/payments/c2b/attention-count'),
  ]);

  const show = h('select', {}, SHOW.map(([value, label]) => h('option', { value, text: label })));
  show.value = counts.count > 0 ? 'ATTENTION' : 'ALL';
  const search = h('input', { type: 'search', placeholder: 'Reference, account typed, name or tenant', maxlength: 60 });
  const listStatus = statusLine();
  const totals = h('p', { class: 'totals' });
  const listBox = h('div', {});
  const panel = h('div', {});
  let seq = 0;
  let timer = null;
  const pager = createPager(PAGE, () => refresh());

  async function load() {
    const run = ++seq;
    const params = new URLSearchParams();
    if (show.value === 'ATTENTION') params.set('attention', 'true');
    else if (show.value !== 'ALL') params.set('status', show.value);
    if (search.value.trim()) params.set('q', search.value.trim());
    params.set('limit', String(pager.size));
    params.set('offset', String(pager.offset));

    const items = await api('GET', '/api/v1/payments/c2b?' + params.toString());
    if (run !== seq) return;

    pager.update(items.total === undefined ? items.length : items.total, items.length);
    totals.textContent = (items.total === undefined ? items.length : items.total) + ' payment(s) match.';

    listBox.replaceChildren(table([
      { label: 'When', render: p => dateTime(p.transTime || p.receivedAt) },
      { label: 'Reference', render: p => p.transId },
      { label: 'Amount', align: 'right', render: p => money(p.amount) },
      { label: 'Applied', align: 'right', render: p => money(p.appliedAmount) },
      { label: 'Account typed', render: p => p.billRef || 'none (Till)' },
      { label: 'Tenant', render: p => (p.tenantName ? p.tenantName + ' (' + p.unitLabel + ')' : '-') },
      { label: 'Payer', render: p => p.payer || '-' },
      { label: 'Status', render: p => statusBadge(p.status) },
      { label: 'Note', render: p => h('span', { class: 'wrap-text', text: p.note || '' }) },
      {
        label: '',
        render: p => (waiting(p)
          ? h('button', { class: 'btn btn-small btn-primary', type: 'button', text: 'Resolve', onclick: () => openResolve(p) })
          : null),
      },
    ], items, show.value === 'ATTENTION' ? 'Nothing is waiting.' : 'No payments match.'));
  }

  async function openResolve(p) {
    const unapplied = Number(p.unappliedAmount);
    const status = statusLine();
    const searchTenant = h('input', { type: 'search', placeholder: 'Tenant name or phone', maxlength: 60 });
    const tenantSelect = h('select', {});
    const invoiceSelect = h('select', {});
    const note = h('textarea', { rows: 3, maxlength: 500, placeholder: 'What happened and what you did' });
    const hint = h('p', { class: 'hint' });
    const apply = h('button', { class: 'btn btn-primary', type: 'button', text: 'Apply to this invoice' });
    const handled = h('button', { class: 'btn', type: 'button', text: 'Mark as handled outside the system' });
    const hold = h('button', { class: 'btn', type: 'button', text: 'Hold as credit for the tenant' });
    const cancel = h('button', { class: 'btn btn-link', type: 'button', text: 'Cancel', onclick: () => panel.replaceChildren() });
    let invoices = [];
    let tseq = 0;
    let tTimer = null;

    function check() {
      const c = invoices.find(x => x.id === invoiceSelect.value);
      if (!c) {
        apply.disabled = true;
        hint.textContent = 'Choose a tenant and an invoice.';
      } else if (Number(c.balance) < unapplied) {
        apply.disabled = true;
        hint.textContent = 'This invoice owes ' + money(c.balance) + ', less than the ' + money(unapplied)
          + ' waiting. Choose another invoice, or mark the payment as handled outside the system (for example refunded).';
      } else {
        apply.disabled = false;
        hint.textContent = money(unapplied) + ' will be applied to this invoice, and the tenant is sent a receipt by SMS.';
      }
    }

    async function loadInvoices() {
      invoices = tenantSelect.value
        ? await api('GET', '/api/v1/payments/c2b/open-invoices?tenantId=' + tenantSelect.value)
        : [];
      invoiceSelect.replaceChildren(...(invoices.length
        ? invoices.map(c => h('option', {
            value: c.id,
            text: monthLabel(c.periodMonth) + ' - ' + c.propertyName + ' / ' + c.unitNumber + ' (owes ' + money(c.balance) + ')',
          }))
        : [h('option', { value: '', text: 'No open invoices' })]));
      check();
    }

    async function loadTenants() {
      const run = ++tseq;
      const q = searchTenant.value.trim();
      const list = await api('GET', '/api/v1/tenants?limit=20' + (q ? '&q=' + encodeURIComponent(q) : ''));
      if (run !== tseq) return;
      tenantSelect.replaceChildren(...(list.length
        ? list.map(t => h('option', { value: t.id, text: t.fullName + ' (' + t.phoneNumber + ')' }))
        : [h('option', { value: '', text: 'No tenant found' })]));
      if (p.tenantId && !q && list.some(t => t.id === p.tenantId)) tenantSelect.value = p.tenantId;
      await loadInvoices();
    }

    searchTenant.addEventListener('input', () => {
      clearTimeout(tTimer);
      tTimer = setTimeout(() => loadTenants().catch(err => status.fail(err.message)), 300);
    });
    tenantSelect.addEventListener('change', () => loadInvoices().catch(err => status.fail(err.message)));
    invoiceSelect.addEventListener('change', check);

    apply.addEventListener('click', async () => {
      if (!window.confirm('Apply ' + money(unapplied) + ' to the chosen invoice? This cannot be undone.')) return;
      apply.disabled = true;
      handled.disabled = true;
      status.clear();
      try {
        await api('POST', '/api/v1/payments/c2b/' + p.id + '/assign', { invoiceId: invoiceSelect.value, note: note.value.trim() || null });
        panel.replaceChildren();
        listStatus.ok('Payment applied. The tenant was sent a receipt.');
        await load();
      } catch (err) {
        status.fail(err.message);
        handled.disabled = false;
        check();
      }
    });

    hold.addEventListener('click', async () => {
      if (!window.confirm('Hold ' + money(unapplied) + ' as credit for this tenant? It pays their unpaid invoices automatically.')) return;
      apply.disabled = true;
      handled.disabled = true;
      hold.disabled = true;
      status.clear();
      try {
        const chosen = p.tenantId || tenantSelect.value || null;
        const result = await api('POST', '/api/v1/payments/credit/c2b/' + p.id, { tenantId: chosen, note: note.value.trim() || null });
        panel.replaceChildren();
        listStatus.ok(money(unapplied) + ' held as credit' + (Number(result.applied) > 0 ? ', and ' + money(result.applied) + ' was applied to unpaid invoices' : '') + '.');
        await load();
      } catch (err) {
        status.fail(err.message);
        handled.disabled = false;
        hold.disabled = false;
        check();
      }
    });

    handled.addEventListener('click', async () => {
      if (!note.value.trim()) {
        status.fail('Write a note first, for example "Refunded to the payer on 12 Dec".');
        return;
      }
      if (!window.confirm('Mark this payment as handled outside the system? The money will NOT be applied to any invoice.')) return;
      apply.disabled = true;
      handled.disabled = true;
      status.clear();
      try {
        await api('POST', '/api/v1/payments/c2b/' + p.id + '/resolve', { note: note.value.trim() });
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
      h('p', {}, h('strong', { text: money(unapplied) }), ' is waiting (reference ' + p.transId + ').'),
      p.billRef ? h('p', { class: 'hint', text: 'Account number typed by the payer: ' + p.billRef }) : null,
      p.payer ? h('p', { class: 'hint', text: 'Payer name from M-Pesa: ' + p.payer }) : null,
      p.note ? h('p', { class: 'hint', text: p.note }) : null,
      field('Find the tenant', searchTenant),
      field('Tenant', tenantSelect),
      field('Apply to', invoiceSelect),
      hint,
      field('Note (required if handled outside the system)', note),
      status.el,
      h('div', { class: 'actions' }, apply, hold, handled, cancel)));
    panel.scrollIntoView({ behavior: 'smooth', block: 'start' });
    loadTenants().catch(err => status.fail(err.message));
  }

  const refresh = () => load().catch(err => listStatus.fail(err.message));
  const filtersChanged = () => { pager.reset(); refresh(); };
  show.addEventListener('change', filtersChanged);
  search.addEventListener('input', () => {
    clearTimeout(timer);
    timer = setTimeout(filtersChanged, 300);
  });
  await load();

  const where = [];
  if (setup.paybillNumber) where.push('Paybill ' + setup.paybillNumber);
  if (setup.tillNumber) where.push('Till ' + setup.tillNumber);

  el.append(
    h('h1', { text: 'Paybill and Till payments' }),
    h('p', { class: 'muted', text: 'Money tenants send to your ' + (where.length ? where.join(' and ') : 'Paybill or Till')
      + '. Payments with a valid payment code are applied automatically, oldest invoice first. The rest wait here for a person.' }),
    panel,
    card(null,
      h('div', { class: 'toolbar' }, field('Show', show), field('Search', search)),
      listStatus.el, totals, listBox, pager.el));

  if (user.role !== 'ADMIN') return;

  // ---- administrator tools ----
  const toolStatus = statusLine();
  const register = h('button', { class: 'btn btn-primary', type: 'button', text: 'Register addresses with Safaricom' });
  register.addEventListener('click', async () => {
    if (!window.confirm('Tell Safaricom to send Paybill and Till confirmations to this system?')) return;
    register.disabled = true;
    toolStatus.clear();
    try {
      const result = await api('POST', '/api/v1/payments/c2b/register-urls');
      toolStatus.ok('Safaricom answered: ' + result.message);
    } catch (err) {
      toolStatus.fail(err.message);
    } finally {
      register.disabled = false;
    }
  });

  const checklist = h('ul', { class: 'hint' },
    [
      [setup.mpesaConfigured, 'M-Pesa keys are set'],
      [setup.secretSet, 'The callback secret is set'],
      [setup.publicAddressSet, 'The public address of this system is set'],
      [setup.shortcodeSet, 'The Paybill or Till number for payments is set'],
    ].map(([ok, text]) => h('li', { text: (ok ? 'Done: ' : 'Missing: ') + text })));

  const adminCards = [card('Administrator tools',
    h('p', { class: 'muted', text: 'Register once (and again if the address of this system changes) so that Safaricom knows where to send payments.' }),
    checklist,
    register,
    toolStatus.el)];

  if (setup.sandbox) {
    const kind = h('select', {}, [['PAYBILL', 'Paybill (with an account number)'], ['TILL', 'Till (no account number)']]
      .map(([value, label]) => h('option', { value, text: label })));
    const amount = h('input', { type: 'number', min: '1', step: '1', value: '100', required: true });
    const account = h('input', { type: 'text', maxlength: 20, placeholder: "The tenant's payment code" });
    const phone = h('input', { type: 'tel', maxlength: 20, placeholder: '254708374149 (the sandbox test number)' });
    const simStatus = statusLine();
    const send = h('button', { class: 'btn', type: 'submit', text: 'Simulate a payment' });
    const form = h('form', {
      onsubmit: async event => {
        event.preventDefault();
        simStatus.clear();
        send.disabled = true;
        try {
          const result = await api('POST', '/api/v1/payments/c2b/simulate', {
            kind: kind.value, amount: Number(amount.value), account: account.value.trim() || null, phone: phone.value.trim() || null,
          });
          simStatus.ok('Safaricom answered: ' + result.message + ' The payment should appear in the list within a few seconds.');
        } catch (err) {
          simStatus.fail(err.message);
        } finally {
          send.disabled = false;
        }
      },
    },
      h('div', { class: 'form-row' }, field('Type', kind), field('Amount (KSh)', amount), field('Account number', account), field('Payer phone', phone)),
      simStatus.el,
      send);
    adminCards.push(card('Test in the sandbox', h('p', { class: 'muted', text: 'Safaricom sends a pretend payment to this system, exactly as a real one would arrive. Only available against the sandbox.' }), form));
  }
  el.append(...adminCards);
}
