import { api } from '../api.js';
import { h, card, table, badge, field, statusLine, money } from '../ui.js';
import { renderUnitMedia } from './unitMedia.js';

const MANAGERS = ['ADMIN', 'PROPERTY_MANAGER'];

function roomsText(m) {
  if (!m) return '-';
  const parts = [];
  if (m.bedrooms != null) parts.push(m.bedrooms === 0 ? 'Studio' : m.bedrooms + ' bed');
  if (m.bathrooms != null) parts.push(m.bathrooms + ' bath');
  return parts.length ? parts.join(' / ') : '-';
}

export async function renderProperty(el, user, params) {
  const canManage = MANAGERS.includes(user.role);
  const property = await api('GET', '/api/v1/properties/' + params.id);

  const summary = h('p', { class: 'muted' });
  const unitsBox = h('div', {});
  const unitStatus = statusLine();
  const listingBox = h('div', {});
  const listingStatus = statusLine();
  const picker = h('select', {});
  const editorBox = h('div', { class: 'unit-editor' });
  const editorStatus = statusLine();
  let units = [];
  let media = new Map();
  let editorShown = false;

  // ---- the public website switch ----
  function renderListing(listed) {
    const parts = [
      h('p', {},
        h('span', { class: 'badge' + (listed ? ' badge-success' : ''), text: listed ? 'listed' : 'not listed' }),
        ' ',
        listed
          ? 'The vacant units of this property are shown on the public website.'
          : 'Nothing about this property is shown on the public website.'),
      h('p', { class: 'muted', text: 'When listed, a vacant unit appears with its rent, details and photos. Occupied units and units under maintenance never appear.' }),
    ];

    if (canManage) {
      parts.push(h('button', {
        class: listed ? 'btn' : 'btn btn-primary',
        text: listed ? 'Stop listing' : 'List vacant units on the website',
        onclick: async event => {
          if (!listed && !window.confirm('Show the vacant units of this property, with their rents and photos, to anyone on the internet?')) return;

          const button = event.currentTarget;
          button.disabled = true;
          listingStatus.clear();
          try {
            const updated = await api('PATCH', '/api/v1/properties/' + params.id + '/listing', { publicListing: !listed });
            renderListing(updated.publicListing);
            listingStatus.ok(updated.publicListing ? 'Vacant units are now on the public website.' : 'No longer shown on the public website.');
          } catch (err) {
            listingStatus.fail(err.message);
            button.disabled = false;
          }
        },
      }));
    }
    listingBox.replaceChildren(...parts);
  }
  renderListing(property.publicListing);

  // The server decides whether a change is allowed; this only avoids offering buttons that cannot work.
  function statusControl(unit) {
    if (unit.status === 'OCCUPIED') {
      return h('span', { class: 'muted', text: 'Set by the lease' });
    }
    const target = unit.status === 'VACANT' ? 'MAINTENANCE' : 'VACANT';
    return h('button', {
      class: 'btn btn-small',
      text: target === 'MAINTENANCE' ? 'Mark under maintenance' : 'Mark vacant',
      onclick: async event => {
        const button = event.currentTarget;
        button.disabled = true;
        unitStatus.clear();
        try {
          await api('PATCH', '/api/v1/units/' + unit.id + '/status', { status: target });
          unitStatus.ok('Unit ' + unit.unitNumber + ' is now ' + target.toLowerCase() + '.');
          await refresh();
        } catch (err) {
          unitStatus.fail(err.message);
          button.disabled = false;
        }
      },
    });
  }

  async function fetchUnits() {
    const [list, details] = await Promise.all([
      api('GET', '/api/v1/properties/' + params.id + '/units'),
      api('GET', '/api/v1/properties/' + params.id + '/unit-media'),
    ]);
    units = list;
    media = new Map(details.map(d => [d.unitId, d]));
  }

  function renderUnits() {
    const count = status => units.filter(u => u.status === status).length;
    summary.textContent = units.length + ' units: ' + count('OCCUPIED') + ' occupied, '
      + count('VACANT') + ' vacant, ' + count('MAINTENANCE') + ' in maintenance';

    const columns = [
      { label: 'Unit', render: u => u.unitNumber },
      { label: 'Base rent', align: 'right', render: u => money(u.baseRent) },
      { label: 'Beds / baths', render: u => roomsText(media.get(u.id)) },
      { label: 'Photos', align: 'right', render: u => String(media.has(u.id) ? media.get(u.id).photoCount : 0) },
      { label: 'Water meter', render: u => u.waterMeterNumber || '-' },
      { label: 'Status', render: u => badge(u.status) },
    ];
    if (canManage) columns.push({ label: '', render: u => statusControl(u) });
    unitsBox.replaceChildren(table(columns, units, 'No units yet.'));

    // keep the chosen unit selected while the list refreshes
    const current = picker.value;
    picker.replaceChildren(...(units.length
      ? units.map(u => h('option', { value: u.id, text: 'Unit ' + u.unitNumber }))
      : [h('option', { value: '', text: 'No units yet' })]));
    if (units.some(u => u.id === current)) picker.value = current;
  }

  async function refresh() {
    await fetchUnits();
    renderUnits();
  }

  async function showEditor() {
    editorStatus.clear();
    const unit = units.find(u => u.id === picker.value);
    if (!unit) {
      editorBox.replaceChildren(h('p', { class: 'muted', text: 'Add a unit first.' }));
      return;
    }
    try {
      editorShown = true;
      await renderUnitMedia(editorBox, unit, media.get(unit.id), canManage,
        () => refresh().catch(err => unitStatus.fail(err.message)));
    } catch (err) {
      editorStatus.fail(err.message);
    }
  }

  picker.addEventListener('change', showEditor);
  await fetchUnits();
  renderUnits();
  await showEditor();

  const unitNumber = h('input', { type: 'text', required: true, maxlength: 20 });
  const rent = h('input', { type: 'number', required: true, min: '0.01', step: '0.01' });
  const meter = h('input', { type: 'text', maxlength: 50 });
  const formStatus = statusLine();
  const submit = h('button', { type: 'submit', class: 'btn btn-primary', text: 'Add unit' });

  const form = h('form', {
    onsubmit: async event => {
      event.preventDefault();
      formStatus.clear();
      submit.disabled = true;
      try {
        await api('POST', '/api/v1/properties/' + params.id + '/units', {
          unitNumber: unitNumber.value.trim(),
          baseRent: Number(rent.value),
          waterMeterNumber: meter.value.trim() || null,
        });
        formStatus.ok('Unit ' + unitNumber.value.trim() + ' added.');
        unitNumber.value = '';
        rent.value = '';
        meter.value = '';
        await refresh();
        if (!editorShown) await showEditor();
      } catch (err) {
        formStatus.fail(err.message);
      } finally {
        submit.disabled = false;
      }
    },
  },
    h('div', { class: 'form-row' },
      field('Unit number', unitNumber),
      field('Base rent (KSh)', rent),
      field('Water meter (optional)', meter)),
    formStatus.el,
    submit);

  el.append(
    h('p', {}, h('a', { href: '#/properties', text: '\u2190 All properties' })),
    h('h1', { text: property.name }),
    h('p', { class: 'muted', text: property.location }),
    summary,
    card('Public website', listingStatus.el, listingBox),
    card('Units', unitStatus.el, unitsBox),
    card('Unit details and photos',
      h('div', { class: 'toolbar' }, field('Unit', picker)),
      editorStatus.el,
      editorBox),
    canManage ? card('Add a unit', form) : null);
}
