import { api } from '../api.js';
import { h, table, field, statusLine, money, date, downloadCsv } from '../ui.js';

export async function renderStatement(el, user, params) {
  const isTenant = user.role === 'TENANT';
  const base = isTenant ? '/api/v1/me/statement' : '/api/v1/tenants/' + params.id + '/statement';

  const from = h('input', { type: 'date' });
  const to = h('input', { type: 'date' });
  const status = statusLine();
  const box = h('div', {});
  let current = null;
  let seq = 0;

  function rowsOf(s) {
    const rows = [];
    if (s.from) rows.push({ date: null, description: 'Opening balance', charge: null, payment: null, balance: s.openingBalance, bold: true });
    rows.push(...s.lines);
    rows.push({ date: null, description: 'Totals and closing balance', charge: s.totalCharges, payment: s.totalPayments, balance: s.closingBalance, bold: true });
    return rows;
  }

  async function load() {
    const run = ++seq;
    status.clear();
    const qs = new URLSearchParams();
    if (from.value) qs.set('from', from.value);
    if (to.value) qs.set('to', to.value);
    const s = await api('GET', base + (qs.toString() ? '?' + qs.toString() : ''));
    if (run !== seq) return;
    current = s;

    const period = (s.from || s.to)
      ? (s.from ? date(s.from) : 'the beginning') + ' to ' + (s.to ? date(s.to) : date(s.asOf))
      : 'All activity, up to ' + date(s.asOf);

    box.replaceChildren(h('div', { class: 'paper' },
      h('div', { class: 'org' },
        h('h2', { text: s.companyName }),
        s.companyContact ? h('p', { class: 'muted', text: s.companyContact }) : null),
      h('h1', { text: 'Statement of account' }),
      h('p', {}, h('strong', { text: s.tenantName }), h('br'), h('span', { class: 'muted', text: period })),
      table([
        { label: 'Date', render: r => (r.date ? date(r.date) : '') },
        { label: 'Description', render: r => (r.bold ? h('strong', { text: r.description }) : r.description) },
        { label: 'Charges', align: 'right', render: r => (r.charge != null ? money(r.charge) : '') },
        { label: 'Payments', align: 'right', render: r => (r.payment != null ? money(r.payment) : '') },
        { label: 'Balance', align: 'right', render: r => money(r.balance) },
      ], rowsOf(s)),
      h('p', { class: 'muted small', text: 'A positive balance is the amount owed. Only payments applied to invoices are listed.' })));
  }

  const refresh = () => load().catch(err => status.fail(err.message));
  from.addEventListener('change', refresh);
  to.addEventListener('change', refresh);
  await load();

  el.append(
    h('p', { class: 'back no-print' }, h('a', { href: isTenant ? '#/my-home' : '#/tenants', text: '\u2190 Back' })),
    h('div', { class: 'toolbar no-print' },
      field('From', from),
      field('To', to),
      h('button', { class: 'btn btn-primary', type: 'button', text: 'Print or save as PDF', onclick: () => window.print() }),
      h('button', {
        class: 'btn', type: 'button', text: 'Download CSV',
        onclick: () => {
          if (!current) return;
          const rows = [['Date', 'Description', 'Charges', 'Payments', 'Balance']];
          for (const r of rowsOf(current)) rows.push([r.date || '', r.description, r.charge ?? '', r.payment ?? '', r.balance]);
          downloadCsv('statement-' + current.tenantName.replace(/[^A-Za-z0-9]+/g, '-') + '.csv', rows);
        },
      })),
    status.el,
    box);
}
