import { api } from '../api.js';
import { h, card, table, field, statusLine, money, date, dateTime, monthLabel } from '../ui.js';

const KIND = { RECEIVED: 'Deposit received', DEDUCTION: 'Deduction', APPLIED: 'Used for unpaid rent', REFUNDED: 'Refunded to the tenant' };
const REASON = { DAMAGE: 'Damage', CLEANING: 'Cleaning', KEYS: 'Keys', OTHER: 'Other' };

function row(label, value) {
  return h('div', { class: 'receipt-row' },
    h('span', { class: 'receipt-label', text: label }),
    h('span', { class: 'receipt-value', text: value }));
}

function describe(e) {
  return (KIND[e.kind] || e.kind)
    + (e.category ? ' (' + (REASON[e.category] || e.category) + ')' : '')
    + (e.invoiceMonth ? ' - ' + monthLabel(e.invoiceMonth) : '');
}

export async function renderDeposit(el, user, params) {
  const isTenant = user.role === 'TENANT';
  const base = (isTenant ? '/api/v1/me/deposits/' : '/api/v1/payments/deposits/') + params.id;
  const pageStatus = statusLine();
  const box = h('div', {});
  let current = null;

  /** A small form with one button. submit() returns the message to show, or null if the person backed out. */
  function formCard(title, hint, controls, buttonText, submit) {
    const status = statusLine();
    const button = h('button', { class: 'btn btn-primary', type: 'button', text: buttonText });
    button.addEventListener('click', async () => {
      status.clear();
      button.disabled = true;
      try {
        const message = await submit();
        if (message === null) {
          button.disabled = false;
          return;
        }
        await load();
        pageStatus.ok(message);
      } catch (err) {
        status.fail(err.message);
        button.disabled = false;
      }
    });
    return card(title, hint ? h('p', { class: 'hint', text: hint }) : null, ...controls, status.el,
      h('div', { class: 'actions' }, button));
  }

  function forms(s) {
    const cards = [];
    const held = Number(s.held);
    const remaining = Math.max(0, Number(s.expected) - Number(s.received));
    const seen = 'The tenant can see this note on their deposit statement. ';

    if (remaining > 0) {
      const amount = h('input', { type: 'number', min: '0.01', step: '0.01', value: String(remaining) });
      const note = h('textarea', { rows: 2, maxlength: 500, placeholder: 'For example: cash, receipt book 14; or M-Pesa QXY12' });
      cards.push(formCard('Record deposit received', seen + 'At most ' + money(remaining) + ' more is expected.',
        [field('Amount (KSh)', amount), field('How it was paid (required)', note)], 'Record', async () => {
          if (!note.value.trim()) throw new Error('Say how the deposit was paid.');
          await api('POST', base + '/receive', { amount: Number(amount.value), note: note.value.trim() });
          return money(Number(amount.value)) + ' recorded as received.';
        }));
    }

    if (s.leaseStatus === 'ACTIVE') {
      cards.push(card('At the end of the lease',
        h('p', { class: 'hint', text: 'Deductions, rent settled from the deposit and refunds become available once the lease has ended.' })));
      return cards;
    }
    if (held <= 0) return cards;

    const dAmount = h('input', { type: 'number', min: '0.01', step: '0.01' });
    const dReason = h('select', {}, Object.entries(REASON).map(([value, label]) => h('option', { value, text: label })));
    const dNote = h('textarea', { rows: 2, maxlength: 500, placeholder: 'For example: replaced a broken window, quote 2210' });
    cards.push(formCard('Deduct from the deposit', seen + 'This is money the landlord keeps.',
      [field('Amount (KSh)', dAmount), field('Reason', dReason), field('What for (required)', dNote)], 'Deduct', async () => {
        if (!dNote.value.trim()) throw new Error('Say what the deduction is for.');
        if (!window.confirm('Deduct ' + money(Number(dAmount.value)) + ' from the deposit? This cannot be undone.')) return null;
        await api('POST', base + '/deduct', { amount: Number(dAmount.value), category: dReason.value, note: dNote.value.trim() });
        return money(Number(dAmount.value)) + ' deducted.';
      }));

    if (Number(s.unpaidInvoices) > 0) {
      const aAmount = h('input', { type: 'number', min: '0.01', step: '0.01', placeholder: 'Leave empty: as much as is owed' });
      cards.push(formCard('Use the deposit for unpaid rent',
        'Unpaid invoices on this lease: ' + money(s.unpaidInvoices) + '. They are paid oldest first.',
        [field('Amount (KSh), optional', aAmount)], 'Apply to unpaid invoices', async () => {
          const body = aAmount.value ? { amount: Number(aAmount.value) } : {};
          if (!window.confirm('Pay unpaid invoices from the deposit? This cannot be undone.')) return null;
          const result = await api('POST', base + '/apply', body);
          return money(result.applied) + ' of the deposit was applied to unpaid invoices.';
        }));
    }

    const rAmount = h('input', { type: 'number', min: '0.01', step: '0.01', value: String(held) });
    const rNote = h('textarea', { rows: 2, maxlength: 500, placeholder: 'How and when it was paid, for example: M-Pesa on 12 Dec, ref QXY12' });
    cards.push(formCard('Refund the deposit', seen + 'This system does not send the money. Pay the tenant yourself, then record it here.',
      [field('Amount (KSh), at most ' + money(held), rAmount), field('How and when it was paid (required)', rNote)], 'Record the refund', async () => {
        if (!rNote.value.trim()) throw new Error('Say how and when the refund was paid.');
        if (!window.confirm('Record a refund of ' + money(Number(rAmount.value)) + '? This cannot be undone.')) return null;
        await api('POST', base + '/refund', { amount: Number(rAmount.value), note: rNote.value.trim() });
        return 'Refund of ' + money(Number(rAmount.value)) + ' recorded.';
      }));
    return cards;
  }

  async function load() {
    const s = await api('GET', base);
    current = s;
    const entryColumns = [
      { label: 'Date', render: e => dateTime(e.createdAt) },
      { label: 'What', render: e => describe(e) },
      { label: 'Amount', align: 'right', render: e => money(e.amount) },
      { label: 'Note', render: e => h('span', { class: 'wrap-text', text: e.note || '' }) },
    ];
    if (!isTenant) entryColumns.splice(3, 0, { label: 'By', render: e => e.createdBy || '' });

    box.replaceChildren(
      h('div', { class: 'paper' },
        h('div', { class: 'org' },
          h('h2', { text: s.companyName }),
          s.companyContact ? h('p', { class: 'muted', text: s.companyContact }) : null),
        h('h1', { text: 'Deposit statement' }),
        row('Tenant', s.tenantName),
        row('Home', s.propertyName + ' / ' + s.unitNumber),
        row('Lease', (s.leaseStatus === 'ACTIVE' ? 'Active' : 'Ended') + ', from ' + date(s.startDate) + (s.endDate ? ' to ' + date(s.endDate) : '')),
        row('Deposit agreed', money(s.expected)),
        row('Received', money(s.received)),
        row('Held now', money(s.held)),
        h('h2', { class: 'receipt-sub', text: 'What happened' }),
        table(entryColumns, s.entries, 'Nothing recorded yet.'),
        h('p', { class: 'muted small', text: 'As at ' + date(s.asOf) + '. Money held is what was received, less deductions, rent paid from the deposit and refunds.' })),
      ...(isTenant ? [] : forms(s).map(c => h('div', { class: 'no-print' }, c))));
  }
  await load();

  el.append(
    h('p', { class: 'back no-print' }, h('a', { href: isTenant ? '#/my-deposit' : '#/deposits', text: '\u2190 Back' })),
    h('div', { class: 'actions no-print' },
      h('button', { class: 'btn btn-primary', type: 'button', text: 'Print or save as PDF', onclick: () => window.print() })),
    h('div', { class: 'no-print' }, pageStatus.el),
    box);
}
