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

const MONTH_NAMES = ['January', 'February', 'March', 'April', 'May', 'June',
  'July', 'August', 'September', 'October', 'November', 'December'];

/**
 * Month and year pickers. Safari has no month input, so two selects are used.
 * value is 'YYYY-MM', or '' when allowAny is set and no month is chosen.
 */
export function monthPicker(options) {
  const allowAny = !!(options && options.allowAny);
  const now = new Date();

  const monthSelect = h('select', {},
    allowAny ? h('option', { value: '', text: 'Any month' }) : null,
    MONTH_NAMES.map((name, i) => h('option', { value: String(i + 1).padStart(2, '0'), text: name })));

  const years = [];
  for (let y = now.getFullYear() + 1; y >= now.getFullYear() - 3; y--) years.push(y);
  const yearSelect = h('select', {}, years.map(y => h('option', { value: String(y), text: String(y) })));

  yearSelect.value = String(now.getFullYear());
  monthSelect.value = allowAny ? '' : String(now.getMonth() + 1).padStart(2, '0');

  return {
    el: h('div', { class: 'month-picker' }, monthSelect, yearSelect),
    get value() { return monthSelect.value ? yearSelect.value + '-' + monthSelect.value : ''; },
    onChange(fn) {
      monthSelect.addEventListener('change', fn);
      yearSelect.addEventListener('change', fn);
    },
  };
}

export function dateTime(value) {
  if (!value) return '-';
  const d = new Date(value);
  return isNaN(d.getTime())
    ? String(value)
    : d.toLocaleString('en-GB', { day: 'numeric', month: 'short', year: 'numeric', hour: '2-digit', minute: '2-digit' });
}

function csvCell(value) {
  if (value === null || value === undefined) return '';
  let text = String(value);
  // A spreadsheet runs text starting with = + - or @ as a formula, so such text is prefixed with a
  // quote. A plain phone number such as +254722000111 is left alone.
  if (typeof value === 'string' && /^[=+\-@\t\r]/.test(text) && !/^\+[0-9]+$/.test(text)) {
    text = "'" + text;
  }
  return /[",\n\r]/.test(text) ? '"' + text.replace(/"/g, '""') + '"' : text;
}

/** Downloads rows (an array of arrays, header first) as a CSV file that opens correctly in Excel. */
export function downloadCsv(filename, rows) {
  const csv = rows.map(row => row.map(csvCell).join(',')).join('\r\n');
  const blob = new Blob(['\ufeff' + csv], { type: 'text/csv;charset=utf-8' });
  const url = URL.createObjectURL(blob);
  const link = h('a', { href: url, download: filename });
  document.body.append(link);
  link.click();
  link.remove();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}

/** A progress bar. The width is set through the style object, which the page's security policy allows. */
export function meter(percentValue) {
  const known = percentValue !== null && percentValue !== undefined && Number.isFinite(Number(percentValue));
  const value = known ? Math.max(0, Math.min(100, Number(percentValue))) : 0;
  const fill = h('div', { class: 'meter-fill' });
  fill.style.width = value + '%';
  return h('div', { class: 'meter', role: 'img', 'aria-label': known ? value + ' percent' : 'no data' }, fill);
}

/** A summary figure. tone is one of ok, brand, warn, info. meterPercent is optional. */
export function statCard(label, value, note, tone, meterPercent) {
  return h('div', { class: 'stat' + (tone ? ' stat-' + tone : '') },
    h('div', { class: 'stat-label', text: label }),
    h('div', { class: 'stat-value', text: value }),
    note ? h('div', { class: 'stat-note', text: note }) : null,
    meterPercent === undefined ? null : meter(meterPercent));
}

/**
 * Previous / Next controls for a long list. onChange is called when the page changes; the screen then
 * reloads and calls update(total, shown) with the numbers the server reported.
 */
export function createPager(initialSize, onChange) {
  let size = initialSize;
  let offset = 0;
  const info = h('span', { class: 'pager-info' });
  const prev = h('button', { class: 'btn btn-small', type: 'button', text: 'Previous' });
  const next = h('button', { class: 'btn btn-small', type: 'button', text: 'Next' });
  prev.addEventListener('click', () => { offset = Math.max(0, offset - size); onChange(); });
  next.addEventListener('click', () => { offset += size; onChange(); });

  return {
    el: h('div', { class: 'pager' }, info, prev, next),
    get size() { return size; },
    get offset() { return offset; },
    setSize(n) { size = n; offset = 0; },
    reset() { offset = 0; },
    update(total, shown) {
      // a page that no longer exists (rows were deleted): move back to the last one
      if (total > 0 && offset >= total) {
        offset = Math.floor((total - 1) / size) * size;
        onChange();
        return;
      }
      info.textContent = total === 0 ? 'No results' : (offset + 1) + '-' + (offset + shown) + ' of ' + total;
      const onePage = total <= size;
      prev.hidden = onePage;
      next.hidden = onePage;
      prev.disabled = offset === 0;
      next.disabled = offset + shown >= total;
    },
  };
}
