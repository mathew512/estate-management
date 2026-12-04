import { api } from '../api.js';
import { h, card, table, badge, date } from '../ui.js';

export async function renderCaretaker(el) {
  const complaints = await api('GET', '/api/v1/complaints/mine');

  el.append(
    h('h1', { text: 'My work' }),
    h('p', { class: 'muted', text: 'Complaints assigned to you. Open one to update it.' }),
    card(null, table([
      { label: 'Logged', render: c => date(c.createdAt) },
      { label: 'Unit', render: c => c.propertyName + ' / ' + c.unitNumber },
      { label: 'Title', render: c => h('a', { href: '#/complaints/' + c.id, text: c.title }) },
      { label: 'Category', render: c => c.category },
      { label: 'Priority', render: c => badge(c.priority) },
      { label: 'Status', render: c => badge(c.status) },
    ], complaints, 'Nothing is assigned to you right now.')));
}
