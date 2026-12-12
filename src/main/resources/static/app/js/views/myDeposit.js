import { api } from '../api.js';
import { h, card, table, badge, money, date } from '../ui.js';

export async function renderMyDeposit(el) {
  const items = await api('GET', '/api/v1/me/deposits');

  el.append(
    h('h1', { text: 'My deposit' }),
    h('p', { class: 'muted', text: 'The deposit held for your home, and what has happened to it.' }),
    card(null, table([
      { label: 'Home', render: d => d.propertyName + ' / ' + d.unitNumber },
      { label: 'Lease', render: d => [badge(d.leaseStatus), ' ', date(d.startDate) + (d.endDate ? ' to ' + date(d.endDate) : '')] },
      { label: 'Agreed', align: 'right', render: d => money(d.expected) },
      { label: 'Received', align: 'right', render: d => money(d.received) },
      { label: 'Held now', align: 'right', render: d => money(d.held) },
      { label: '', render: d => h('a', { href: '#/deposits/' + d.leaseId, text: 'View statement' }) },
    ], items, 'No deposit is recorded for you.')));
}
