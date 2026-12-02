// Small helpers for building the page safely. Everything is created with createElement and
// textContent, never innerHTML, so text that comes from the server can never run as code.

export function h(tag, props, ...children) {
  const el = document.createElement(tag);
  for (const [key, value] of Object.entries(props || {})) {
    if (value === undefined || value === null || value === false) continue;
    if (key === 'class') el.className = value;
    else if (key === 'text') el.textContent = value;
    else if (key.startsWith('on') && typeof value === 'function') el.addEventListener(key.slice(2), value);
    else el.setAttribute(key, value === true ? '' : String(value));
  }
  for (const child of children.flat(Infinity)) {
    if (child === null || child === undefined || child === false) continue;
    el.append(child instanceof Node ? child : document.createTextNode(String(child)));
  }
  return el;
}

const numberFormat = new Intl.NumberFormat('en-US', { minimumFractionDigits: 0, maximumFractionDigits: 2 });

export function money(value) {
  return value === null || value === undefined ? '-' : 'KSh ' + numberFormat.format(value);
}

export function percent(value) {
  return value === null || value === undefined ? 'n/a' : value + '%';
}

function toDate(value) {
  const d = new Date(typeof value === 'string' && value.length === 10 ? value + 'T00:00:00' : value);
  return isNaN(d.getTime()) ? null : d;
}

export function date(value) {
  if (!value) return '-';
  const d = toDate(value);
  return d ? d.toLocaleDateString('en-GB', { day: 'numeric', month: 'short', year: 'numeric' }) : String(value);
}

export function monthLabel(value) {
  const d = value ? toDate(value) : null;
  return d ? d.toLocaleDateString('en-GB', { month: 'long', year: 'numeric' }) : '-';
}

export function badge(status) {
  const text = String(status || '');
  return h('span', {
    class: 'badge badge-' + text.toLowerCase().replace(/_/g, '-'),
    text: text.replace(/_/g, ' ').toLowerCase(),
  });
}

export function card(title, ...content) {
  return h('section', { class: 'card' }, title ? h('h2', { text: title }) : null, ...content);
}

export function stat(label, value, note) {
  return h('div', { class: 'stat' },
    h('div', { class: 'stat-label', text: label }),
    h('div', { class: 'stat-value', text: value }),
    note ? h('div', { class: 'stat-note', text: note }) : null);
}

export function field(label, input) {
  return h('label', { class: 'field' }, h('span', { text: label }), input);
}

/** columns: [{ label, align?: 'right', render: row => Node | string | null }] */
export function table(columns, rows, emptyText) {
  if (!rows || rows.length === 0) {
    return h('p', { class: 'muted', text: emptyText || 'Nothing to show.' });
  }
  return h('div', { class: 'table-wrap' },
    h('table', {},
      h('thead', {}, h('tr', {}, columns.map(c => h('th', { class: c.align === 'right' ? 'num' : null, text: c.label })))),
      h('tbody', {}, rows.map(row =>
        h('tr', {}, columns.map(c => h('td', { class: c.align === 'right' ? 'num' : null }, c.render(row))))))));
}

export function loading() {
  return h('p', { class: 'muted', text: 'Loading...' });
}

export function errorBox(message) {
  return h('p', { class: 'error', role: 'alert', text: message });
}

/** A line for success or error messages next to an action. */
export function statusLine() {
  const el = h('p', { class: 'status-line', role: 'status' });
  return {
    el,
    ok(message) { el.className = 'status-line ok'; el.textContent = message; },
    fail(message) { el.className = 'status-line error'; el.textContent = message; },
    clear() { el.className = 'status-line'; el.textContent = ''; },
  };
}

/** Today's date as yyyy-mm-dd in the browser's own time zone, for date inputs. */
export function today() {
  const d = new Date();
  return d.getFullYear() + '-' + String(d.getMonth() + 1).padStart(2, '0') + '-' + String(d.getDate()).padStart(2, '0');
}
