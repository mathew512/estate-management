import { api } from '../api.js';
import { h, card, table, badge, field, statusLine, dateTime } from '../ui.js';

const STATUSES = [['ALL', 'All'], ['PENDING', 'Waiting'], ['SENT', 'Sent'], ['FAILED', 'Failed']];
const nice = value => value.charAt(0) + value.slice(1).toLowerCase().replace(/_/g, ' ');
const SNIPPET = 90;

function detail(n) {
  if (n.status === 'SENT') return 'Sent ' + dateTime(n.sentAt);
  if (n.lastError) return n.lastError;
  if (n.status === 'PENDING') return 'Next try ' + dateTime(n.nextAttemptAt);
  return '';
}

export async function renderNotifications(el) {
  const status = h('select', {}, STATUSES.map(([value, label]) => h('option', { value, text: label })));
  const listStatus = statusLine();
  const count = h('p', { class: 'totals' });
  const listBox = h('div', {});
  let seq = 0;

  async function load() {
    const run = ++seq;
    listStatus.clear();
    const notifications = await api('GET', '/api/v1/notifications' + (status.value === 'ALL' ? '' : '?status=' + status.value));
    if (run !== seq) return;

    count.textContent = 'Showing the latest ' + notifications.length + ' message(s).';
    listBox.replaceChildren(table([
      { label: 'Created', render: n => dateTime(n.createdAt) },
      { label: 'Channel', render: n => nice(n.channel) },
      { label: 'To', render: n => n.recipient },
      { label: 'Type', render: n => nice(n.type) },
      { label: 'Status', render: n => badge(n.status) },
      { label: 'Tries', align: 'right', render: n => String(n.attempts) },
      { label: 'Detail', render: n => h('span', { class: 'wrap-text', text: detail(n) }) },
      {
        label: 'Message',
        render: n => h('span', {
          class: 'wrap-text',
          text: n.body && n.body.length > SNIPPET ? n.body.slice(0, SNIPPET) + '...' : (n.body || ''),
        }),
      },
    ], notifications, 'No messages match.'));
  }

  const refresh = () => load().catch(err => listStatus.fail(err.message));
  status.addEventListener('change', refresh);
  await load();

  el.append(
    h('h1', { text: 'Notifications' }),
    h('p', { class: 'muted', text: 'SMS and email sent to tenants. Failed messages are retried automatically. Password reset messages are hidden.' }),
    card(null,
      h('div', { class: 'toolbar' },
        field('Show', status),
        h('button', { class: 'btn', text: 'Refresh', onclick: refresh })),
      listStatus.el, count, listBox));
}
