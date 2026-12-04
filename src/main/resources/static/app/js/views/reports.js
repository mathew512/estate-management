import { api } from '../api.js';
import { h, card, stat, table, field, statusLine, monthPicker, money, percent, date, monthLabel, today, downloadCsv } from '../ui.js';

async function occupancySection(el) {
  const report = await api('GET', '/api/v1/reports/occupancy');

  el.append(card('Occupancy',
    h('div', { class: 'stats' },
      stat('Occupancy', percent(report.occupancyRate), report.occupied + ' of ' + report.totalUnits + ' units'),
      stat('Occupied', String(report.occupied)),
      stat('Vacant', String(report.vacant)),
      stat('In maintenance', String(report.maintenance))),
    table([
      { label: 'Property', render: p => h('a', { href: '#/properties/' + p.propertyId, text: p.propertyName }) },
      { label: 'Units', align: 'right', render: p => String(p.totalUnits) },
      { label: 'Occupied', align: 'right', render: p => String(p.occupied) },
      { label: 'Vacant', align: 'right', render: p => String(p.vacant) },
      { label: 'Maintenance', align: 'right', render: p => String(p.maintenance) },
      { label: 'Occupancy', align: 'right', render: p => percent(p.occupancyRate) },
    ], report.properties, 'No properties yet.')));
}

async function collectionsSection(el) {
  const month = monthPicker({ allowAny: false });
  const status = statusLine();
  const results = h('div', {});
  let seq = 0;

  async function load() {
    const run = ++seq;
    status.clear();
    const report = await api('GET', '/api/v1/reports/collections?month=' + month.value + '-01');
    if (run !== seq) return;

    results.replaceChildren(
      h('div', { class: 'stats' },
        stat('Invoiced', money(report.invoiced), report.invoiceCount + ' invoice(s)'),
        stat('Collected', money(report.collected)),
        stat('Outstanding', money(report.outstanding)),
        stat('Collection rate', percent(report.collectionRate))),
      table([
        { label: 'Property', render: p => h('a', { href: '#/properties/' + p.propertyId, text: p.propertyName }) },
        { label: 'Invoices', align: 'right', render: p => String(p.invoiceCount) },
        { label: 'Invoiced', align: 'right', render: p => money(p.invoiced) },
        { label: 'Collected', align: 'right', render: p => money(p.collected) },
        { label: 'Outstanding', align: 'right', render: p => money(p.outstanding) },
        { label: 'Rate', align: 'right', render: p => percent(p.collectionRate) },
      ], report.properties, 'No invoices for ' + monthLabel(report.month) + '.'));
  }

  month.onChange(() => load().catch(err => status.fail(err.message)));
  await load();

  el.append(card('Collections',
    h('div', { class: 'toolbar' }, field('Month', month.el)),
    status.el,
    results));
}

async function arrearsSection(el) {
  const asOf = h('input', { type: 'date', value: today(), required: true });
  const status = statusLine();
  const results = h('div', {});
  const csvButton = h('button', { class: 'btn btn-small', text: 'Download CSV' });
  let current = null;
  let seq = 0;

  async function load() {
    const run = ++seq;
    status.clear();
    if (!asOf.value) return;

    const report = await api('GET', '/api/v1/reports/arrears?asOf=' + asOf.value);
    if (run !== seq) return;

    current = report;
    csvButton.disabled = report.items.length === 0;

    results.replaceChildren(
      h('div', { class: 'stats' },
        stat('Total outstanding', money(report.totalOutstanding), report.invoiceCount + ' overdue invoice(s)'),
        report.aging.map(b => stat(b.label, money(b.balance), b.invoices + ' invoice(s)'))),
      table([
        { label: 'Tenant', render: i => h('a', { href: '#/invoices/' + i.invoiceId, text: i.tenantName }) },
        { label: 'Phone', render: i => i.tenantPhone || '-' },
        { label: 'Unit', render: i => i.propertyName + ' / ' + i.unitNumber },
        { label: 'Month', render: i => monthLabel(i.periodMonth) },
        { label: 'Due', render: i => date(i.dueDate) },
        { label: 'Days late', align: 'right', render: i => String(i.daysOverdue) },
        { label: 'Balance', align: 'right', render: i => money(i.balance) },
      ], report.items, 'Nothing is overdue as of ' + date(report.asOf) + '.'));
  }

  csvButton.addEventListener('click', () => {
    if (!current || current.items.length === 0) return;
    const rows = [['Tenant', 'Phone', 'Property', 'Unit', 'Month', 'Due date', 'Days overdue', 'Balance']];
    for (const i of current.items) {
      rows.push([i.tenantName, i.tenantPhone, i.propertyName, i.unitNumber, i.periodMonth, i.dueDate, i.daysOverdue, i.balance]);
    }
    downloadCsv('arrears-' + current.asOf + '.csv', rows);
  });

  asOf.addEventListener('change', () => load().catch(err => status.fail(err.message)));
  await load();

  el.append(card('Arrears',
    h('div', { class: 'toolbar' }, field('As of', asOf), csvButton),
    status.el,
    results));
}

export async function renderReports(el) {
  el.append(h('h1', { text: 'Reports' }));
  await occupancySection(el);
  await collectionsSection(el);
  await arrearsSection(el);
}
