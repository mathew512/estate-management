import { api } from '../api.js';
import { h, card, statCard, table, money, percent, date, monthLabel } from '../ui.js';

const PAYMENT_ROLES = ['ADMIN', 'ACCOUNTANT'];

const QUICK = {
  ADMIN: [['Add a tenant', '#/tenants'], ['New lease', '#/leases'], ['Log a complaint', '#/complaints'], ['Record a payment', '#/invoices'], ['Payments', '#/payments']],
  PROPERTY_MANAGER: [['Add a tenant', '#/tenants'], ['New lease', '#/leases'], ['Log a complaint', '#/complaints']],
  ACCOUNTANT: [['Record a payment', '#/invoices'], ['Payments', '#/payments'], ['See reports', '#/reports']],
};

function greeting() {
  const hour = new Date().getHours();
  if (hour < 12) return 'Good morning';
  return hour < 17 ? 'Good afternoon' : 'Good evening';
}

export async function renderDashboard(el, user) {
  const finance = PAYMENT_ROLES.includes(user.role);
  const [summary, arrears, attention, waiting] = await Promise.all([
    api('GET', '/api/v1/reports/summary'),
    api('GET', '/api/v1/reports/arrears'),
    finance ? api('GET', '/api/v1/payments/ledger/attention-count') : Promise.resolve(null),
    finance ? api('GET', '/api/v1/payments/c2b/attention-count') : Promise.resolve(null),
  ]);
  const first = (user.fullName || '').split(' ')[0];

  const notices = [];
  if (attention && attention.count > 0) {
    notices.push(h('p', {},
      h('strong', { text: attention.count + (attention.count === 1 ? ' payment needs' : ' payments need') + ' attention. ' }),
      h('a', { href: '#/payments', text: 'Review them' })));
  }
  if (waiting && waiting.count > 0) {
    notices.push(h('p', {},
      h('strong', { text: waiting.count + (waiting.count === 1 ? ' Paybill or Till payment is' : ' Paybill or Till payments are') + ' waiting to be matched. ' }),
      h('a', { href: '#/paybill', text: 'Review them' })));
  }

  el.append(
    h('div', { class: 'page-head' },
      h('h1', { text: greeting() + (first ? ', ' + first : '') }),
      h('p', { class: 'muted', text: 'Figures as of ' + date(summary.asOf) })),
    notices.length ? card(null, ...notices) : null,
    h('div', { class: 'quick' },
      (QUICK[user.role] || []).map(([label, href]) => h('a', { class: 'btn', href, text: label }))),
    h('div', { class: 'stats' },
      statCard('Occupancy', percent(summary.occupancyRate),
        summary.occupiedUnits + ' of ' + summary.totalUnits + ' units occupied', 'ok', summary.occupancyRate),
      statCard('Invoiced in ' + monthLabel(summary.month), money(summary.invoiced),
        'Collected ' + money(summary.collected) + ' (' + percent(summary.collectionRate) + ')', 'brand', summary.collectionRate),
      statCard('Overdue invoices', String(summary.overdueInvoices),
        money(summary.totalArrears) + ' outstanding', summary.overdueInvoices > 0 ? 'warn' : 'ok'),
      statCard('Open complaints', String(summary.openComplaints), 'Pending or in progress', 'info')),
    card('Overdue invoices', table([
      { label: 'Tenant', render: r => h('a', { href: '#/invoices/' + r.invoiceId, text: r.tenantName }) },
      { label: 'Unit', render: r => r.propertyName + ' / ' + r.unitNumber },
      { label: 'Month', render: r => monthLabel(r.periodMonth) },
      { label: 'Due', render: r => date(r.dueDate) },
      { label: 'Days late', align: 'right', render: r => String(r.daysOverdue) },
      { label: 'Balance', align: 'right', render: r => money(r.balance) },
    ], arrears.items, 'No overdue invoices.')));
}
