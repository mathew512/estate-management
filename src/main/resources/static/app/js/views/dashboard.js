import { api } from '../api.js';
import { h, card, stat, table, money, percent, date, monthLabel } from '../ui.js';

export async function renderDashboard(el) {
  const [summary, arrears] = await Promise.all([
    api('GET', '/api/v1/reports/summary'),
    api('GET', '/api/v1/reports/arrears'),
  ]);

  el.append(
    h('h1', { text: 'Dashboard' }),
    h('p', { class: 'muted', text: 'Figures as of ' + date(summary.asOf) }),
    h('div', { class: 'stats' },
      stat('Occupancy', percent(summary.occupancyRate),
        summary.occupiedUnits + ' of ' + summary.totalUnits + ' units occupied'),
      stat('Invoiced in ' + monthLabel(summary.month), money(summary.invoiced),
        'Collected ' + money(summary.collected) + ' (' + percent(summary.collectionRate) + ')'),
      stat('Overdue invoices', String(summary.overdueInvoices),
        money(summary.totalArrears) + ' outstanding'),
      stat('Open complaints', String(summary.openComplaints), 'Pending or in progress')),
    card('Overdue invoices', table([
      { label: 'Tenant', render: r => h('a', { href: '#/invoices/' + r.invoiceId, text: r.tenantName }) },
      { label: 'Unit', render: r => r.propertyName + ' / ' + r.unitNumber },
      { label: 'Month', render: r => monthLabel(r.periodMonth) },
      { label: 'Due', render: r => date(r.dueDate) },
      { label: 'Days late', align: 'right', render: r => String(r.daysOverdue) },
      { label: 'Balance', align: 'right', render: r => money(r.balance) },
    ], arrears.items, 'No overdue invoices.')));
}
